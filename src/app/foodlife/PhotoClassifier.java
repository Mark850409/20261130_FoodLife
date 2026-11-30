package app.foodlife;

import android.content.Context;
import android.graphics.Bitmap;

import org.tensorflow.lite.DataType;
import org.tensorflow.lite.Interpreter;
import org.tensorflow.lite.Tensor;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class PhotoClassifier {
    static final class Candidate {
        final String code;
        final double grams;
        final float score;

        Candidate(String code, double grams, float score) {
            this.code = code;
            this.grams = grams;
            this.score = score;
        }
    }

    private final Context context;

    PhotoClassifier(Context context) {
        this.context = context.getApplicationContext();
    }

    List<Candidate> scan(Bitmap bitmap, int region) throws IOException {
        Bitmap crop = crop(bitmap, region);
        try {
            List<Candidate> found = new ArrayList<>();
            try (BufferedReader input = new BufferedReader(new InputStreamReader(
                    context.getAssets().open("photo_candidates.tsv"), StandardCharsets.UTF_8))) {
                float[] ingredients = predict(crop, "ingredients");
                float[] dishes = predict(crop, "dishes");
                String line;
                while ((line = input.readLine()) != null) {
                    String[] metadata = line.split("\\t");
                    boolean ingredientModel = metadata[0].equals("ingredients");
                    float[] scores = ingredientModel ? ingredients : dishes;
                    float score = scores[Integer.parseInt(metadata[1])];
                    if (score >= (ingredientModel ? 0.09f : 0.18f)) {
                        found.add(new Candidate(metadata[2], Double.parseDouble(metadata[3]), score));
                    }
                }
            }
            found.sort(Comparator.comparingDouble((Candidate item) -> item.score).reversed());
            List<Candidate> unique = new ArrayList<>();
            Set<String> codes = new HashSet<>();
            for (Candidate candidate : found) {
                if (codes.add(candidate.code)) unique.add(candidate);
                if (unique.size() == 4) break;
            }
            return unique;
        } finally {
            if (crop != bitmap) crop.recycle();
        }
    }

    private static Bitmap crop(Bitmap photo, int region) {
        if (region == 0) return photo;
        int width = Math.max(1, (int) (photo.getWidth() * 0.62));
        int height = Math.max(1, (int) (photo.getHeight() * 0.62));
        int x = region == 2 || region == 4 ? photo.getWidth() - width : 0;
        int y = region == 3 || region == 4 ? photo.getHeight() - height : 0;
        return Bitmap.createBitmap(photo, x, y, width, height);
    }

    private float[] predict(Bitmap bitmap, String model) throws IOException {
        ByteBuffer weights = asset(model + ".tflite");
        try (Interpreter interpreter = new Interpreter(weights, new Interpreter.Options().setNumThreads(2))) {
            Tensor input = interpreter.getInputTensor(0);
            Tensor output = interpreter.getOutputTensor(0);
            int[] shape = input.shape();
            int width = shape[2];
            int height = shape[1];
            int[] pixels = new int[width * height];
            Bitmap resized = Bitmap.createScaledBitmap(bitmap, width, height, true);
            resized.getPixels(pixels, 0, width, 0, 0, width, height);
            if (resized != bitmap) resized.recycle();

            boolean quant = input.dataType() == DataType.UINT8;
            ByteBuffer rgb = ByteBuffer.allocateDirect(width * height * 3 * (quant ? 1 : 4)).order(ByteOrder.nativeOrder());
            Tensor.QuantizationParams quantization = input.quantizationParams();
            for (int pixel : pixels) {
                channel(rgb, (pixel >> 16) & 255, quant, quantization);
                channel(rgb, (pixel >> 8) & 255, quant, quantization);
                channel(rgb, pixel & 255, quant, quantization);
            }
            rgb.rewind();
            int size = output.shape()[1];
            int elementBytes = output.dataType() == DataType.UINT8 ? 1 : 4;
            ByteBuffer result = ByteBuffer.allocateDirect(size * elementBytes).order(ByteOrder.nativeOrder());
            interpreter.run(rgb, result);
            result.rewind();
            float[] scores = new float[size];
            Tensor.QuantizationParams outputScale = output.quantizationParams();
            for (int i = 0; i < size; i++) {
                scores[i] = elementBytes == 1 ? ((result.get() & 255) - outputScale.getZeroPoint()) * outputScale.getScale()
                        : result.getFloat();
            }
            return scores;
        }
    }

    private static void channel(ByteBuffer input, int raw, boolean quant, Tensor.QuantizationParams scale) {
        if (quant) {
            int value = Math.round((raw / 128.0f - 1) / scale.getScale()) + scale.getZeroPoint();
            input.put((byte) Math.max(0, Math.min(255, value)));
        } else {
            input.putFloat(raw);
        }
    }

    private ByteBuffer asset(String name) throws IOException {
        try (InputStream stream = context.getAssets().open(name);
             ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
            byte[] block = new byte[65536];
            int count;
            while ((count = stream.read(block)) != -1) buffer.write(block, 0, count);
            byte[] bytes = buffer.toByteArray();
            ByteBuffer direct = ByteBuffer.allocateDirect(bytes.length).order(ByteOrder.nativeOrder());
            direct.put(bytes);
            direct.rewind();
            return direct;
        }
    }
}
