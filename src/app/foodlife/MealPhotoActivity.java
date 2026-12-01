package app.foodlife;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.io.InputStream;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public final class MealPhotoActivity extends Activity {
    private static final int CAMERA = 501;
    private static final int GALLERY = 502;
    private static final int PHOTO_MAX_EDGE = 1920;
    private static final int FOREST = 0xff175c49, DARK = 0xff143f33, MINT = 0xffe4eee6, CITRUS = 0xffeaf4c7;
    private static final int PAPER = 0xfff4f7f1, WHITE = 0xfffdfdf9, INK = 0xff182a24, MUTED = 0xff50635b;
    private static final int RED = 0xffa24532;
    private static final String[] REGIONS = {"整張", "左上", "右上", "左下", "右下"};

    private static final class Portion {
        final String id;
        String grams;

        Portion(String id, String grams) {
            this.id = id;
            this.grams = grams;
        }
    }

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ExecutorService cloudWorker = Executors.newSingleThreadExecutor();
    private final List<Portion> portions = new ArrayList<>();
    private Map<String, Ingredients.Item> ingredients;
    private FoodData foodData;
    private MealPhotoAi.Analysis lastAnalysis;
    private List<FoodData.Food> mealCatalog = Collections.emptyList();
    private FoodData.Food wholeMeal;
    private String wholeMealPortions = "1";
    private Uri pending;
    private Uri current;
    private Bitmap image;
    private int sequence;
    private int region;
    private String day;
    private Spinner meals;
    private ImageView preview;
    private LinearLayout regions;
    private LinearLayout candidates;
    private LinearLayout cloudResults;
    private EditText dishName;
    private Button cloud;
    private boolean cloudBusy;
    private Future<?> localTask;
    private Button cameraButton;
    private Button galleryButton;
    private LoadingStatus recognitionProgress;
    private LinearLayout selected;
    private TextView totals;
    private TextView macros;
    private Button save;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        day = getIntent().getStringExtra("date");
        int meal = getIntent().getIntExtra("meal", 0);
        ingredients = Ingredients.load(this);
        try {
            foodData = new FoodData(this);
            reloadMealCatalog();
        } catch (org.json.JSONException invalid) {
            // The bundled per-gram ingredient flow remains available.
        }
        if (state != null) {
            meal = state.getInt("meal", meal);
            String uri = state.getString("image");
            current = uri == null ? null : Uri.parse(uri);
            uri = state.getString("pending");
            pending = uri == null ? null : Uri.parse(uri);
            region = state.getInt("region");
            String wholeMealId = state.getString("wholeMealId");
            if (wholeMealId != null) {
                for (FoodData.Food food : mealCatalog) {
                    if (food.id.equals(wholeMealId)) {
                        wholeMeal = food;
                        wholeMealPortions = state.getString("wholeMealPortions", "1");
                        break;
                    }
                }
            }
            ArrayList<String> ids = state.getStringArrayList("ids");
            ArrayList<String> amounts = state.getStringArrayList("amounts");
            if (ids != null && amounts != null) {
                for (int i = 0; i < ids.size(); i++) {
                    if (ingredients.containsKey(ids.get(i))) portions.add(new Portion(ids.get(i), amounts.get(i)));
                }
            }
        }
        content(meal);
        if (state != null) dishName.setText(state.getString("dishName", ""));
        if (current != null) loadImage(current, region);
    }

    private void content(int meal) {
        LinearLayout root = column();
        root.setBackgroundColor(PAPER);
        root.setFocusableInTouchMode(true);
        LinearLayout header = row();
        header.setPadding(dp(13), dp(6), dp(15), dp(5));
        Button back = button("‹ 返回", MINT, FOREST);
        back.setOnClickListener(view -> finish());
        header.addView(back);
        TextView title = text("拍照估營養", 22, INK, true);
        title.setPadding(dp(10), 0, 0, 0);
        header.addView(title);
        root.addView(header);

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = column();
        body.setPadding(dp(15), dp(4), dp(15), dp(20));
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout choose = row();
        cameraButton = addAction(choose, "拍攝照片", FOREST, Color.WHITE, () -> openImage(true));
        galleryButton = addAction(choose, "從相簿選取", MINT, FOREST, () -> openImage(false));
        body.addView(choose);
        preview = new ImageView(this);
        preview.setContentDescription("餐點照片");
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        preview.setVisibility(View.GONE);
        body.addView(preview, new LinearLayout.LayoutParams(-1, dp(180)));
        dishName = new EditText(this);
        dishName.setSingleLine(true);
        dishName.setTextSize(15);
        dishName.setFilters(new InputFilter[]{new InputFilter.LengthFilter(60)});
        dishName.setHint("指定菜名（選填），例如 榨菜肉絲麵");
        dishName.setVisibility(View.GONE);
        add(body, dishName, 5);
        cloud = button("辨識餐點", FOREST, Color.WHITE);
        cloud.setVisibility(View.GONE);
        cloud.setOnClickListener(view -> confirmCloud());
        add(body, cloud, 6);
        cloudResults = column();
        add(body, cloudResults, 4);
        regions = row();
        add(body, regions, 6);
        candidates = column();
        add(body, candidates, 5);
        add(candidates, text("拍照或選一張餐點照片，辨識會在手機上執行。", 14, MUTED, false), 3);
        add(body, text("先確認候選食物，再調整可食克數。建議克數來自常見份量。", 13, MUTED, false), 9);
        add(body, text("營養依資料庫每 100 g 的樣品值換算。請核對克數，並確認醬料或炒料用油。", 13, MUTED, false), 5);
        add(body, text("已確認食物", 18, INK, true), 12);
        selected = column();
        add(body, selected, 5);
        Button manual = button("＋ 搜尋營養資料", MINT, FOREST);
        manual.setOnClickListener(view -> chooseIngredient());
        add(body, manual, 9);
        Button mealSearch = button("搜尋整份餐點", MINT, FOREST);
        mealSearch.setOnClickListener(view -> {
            String query = dishName.getText().toString().trim();
            chooseWholeMeal(query.isEmpty() && lastAnalysis != null ? lastAnalysis.mealName : query);
        });
        add(body, mealSearch, 6);
        add(body, text("要加入的餐別", 14, INK, true), 11);
        meals = new Spinner(this);
        ArrayAdapter<String> options = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, FoodData.MEALS);
        options.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        meals.setAdapter(options);
        meals.setSelection(meal);
        meals.setMinimumHeight(dp(48));
        add(body, meals, 3);

        LinearLayout footer = column();
        footer.setPadding(dp(15), dp(8), dp(15), dp(9));
        footer.setBackgroundColor(DARK);
        recognitionProgress = new LoadingStatus(this, "正在辨識餐點，請稍候…", CITRUS);
        recognitionProgress.setPadding(0, dp(4), 0, dp(7));
        recognitionProgress.setVisibility(View.GONE);
        footer.addView(recognitionProgress);
        totals = text("", 19, Color.WHITE, true);
        macros = text("", 13, CITRUS, false);
        footer.addView(totals);
        add(footer, macros, 2);
        save = button("加入日記", CITRUS, DARK);
        save.setOnClickListener(view -> submit());
        add(footer, save, 5);
        root.addView(footer);
        setContentView(root);
        root.requestFocus();
        renderPortions();
    }

    private void openImage(boolean camera) {
        Intent intent;
        if (camera) {
            try {
                pending = MealPhotoProvider.newCapture(this);
            } catch (RuntimeException error) {
                toast("無法準備拍照，請改用相簿。");
                return;
            }
            intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            intent.putExtra(MediaStore.EXTRA_OUTPUT, pending);
            intent.setClipData(ClipData.newRawUri("FoodLife", pending));
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } else {
            intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
        }
        try {
            startActivityForResult(intent, camera ? CAMERA : GALLERY);
        } catch (ActivityNotFoundException | SecurityException missing) {
            clean(pending);
            pending = null;
            toast(camera ? "無法開啟相機，可以從相簿選取照片。" : "這台裝置無法開啟相簿。");
        }
    }

    @Override protected void onActivityResult(int request, int status, Intent result) {
        super.onActivityResult(request, status, result);
        if (request != CAMERA && request != GALLERY) return;
        Uri supplied = request == CAMERA ? pending : result == null ? null : result.getData();
        pending = null;
        if (status != RESULT_OK || supplied == null) {
            clean(supplied);
            return;
        }
        if (!supplied.equals(current)) {
            clean(current);
            dishName.setText("");
            if (wholeMeal != null) {
                wholeMeal = null;
                renderPortions();
            }
        }
        current = supplied;
        loadImage(supplied, 0);
    }

    private void loadImage(Uri uri, int selection) {
        int token = ++sequence;
        image = null;
        lastAnalysis = null;
        updateCloudButton();
        cloudResults.removeAllViews();
        regions.removeAllViews();
        preview.setImageDrawable(null);
        preview.setVisibility(View.GONE);
        showLocalProgress("正在讀取照片…");
        if (localTask != null) localTask.cancel(false);
        localTask = worker.submit(() -> {
            try {
                Bitmap decoded = readImage(uri);
                runOnUiThread(() -> {
                    if (token != sequence || isDestroyed()) {
                        decoded.recycle();
                        return;
                    }
                    image = decoded;
                    preview.setImageBitmap(image);
                    preview.setVisibility(View.VISIBLE);
                    updateCloudButton();
                    scan(selection);
                });
            } catch (IOException | RuntimeException error) {
                runOnUiThread(() -> {
                    if (token == sequence && !isDestroyed()) showCandidateMessage("無法讀取這張照片，請重新拍攝或選取。");
                });
            }
        });
    }

    private Bitmap readImage(Uri photo) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream in = getContentResolver().openInputStream(photo)) {
            BitmapFactory.decodeStream(in, null, options);
        }
        if (options.outWidth < 1 || options.outHeight < 1) throw new IOException("Invalid image");
        int edge = Math.max(options.outWidth, options.outHeight);
        options.inSampleSize = 1;
        while (edge / options.inSampleSize > PHOTO_MAX_EDGE * 3 / 2) options.inSampleSize *= 2;
        options.inJustDecodeBounds = false;
        Bitmap bitmap;
        try (InputStream in = getContentResolver().openInputStream(photo)) {
            bitmap = BitmapFactory.decodeStream(in, null, options);
        }
        if (bitmap == null) throw new IOException("Unsupported photo");
        int bitmapEdge = Math.max(bitmap.getWidth(), bitmap.getHeight());
        if (bitmapEdge > PHOTO_MAX_EDGE) {
            float scale = (float) PHOTO_MAX_EDGE / bitmapEdge;
            Bitmap resized = Bitmap.createScaledBitmap(bitmap,
                    Math.max(1, Math.round(bitmap.getWidth() * scale)),
                    Math.max(1, Math.round(bitmap.getHeight() * scale)), true);
            if (resized != bitmap) bitmap.recycle();
            bitmap = resized;
        }
        try (InputStream in = getContentResolver().openInputStream(photo)) {
            ExifInterface exif = new ExifInterface(in);
            int orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            Matrix rotation = new Matrix();
            if (orientation == ExifInterface.ORIENTATION_ROTATE_90 || orientation == ExifInterface.ORIENTATION_TRANSPOSE) {
                rotation.setRotate(90);
            } else if (orientation == ExifInterface.ORIENTATION_ROTATE_180 || orientation == ExifInterface.ORIENTATION_FLIP_VERTICAL) {
                rotation.setRotate(180);
            } else if (orientation == ExifInterface.ORIENTATION_ROTATE_270 || orientation == ExifInterface.ORIENTATION_TRANSVERSE) {
                rotation.setRotate(270);
            }
            if (orientation == ExifInterface.ORIENTATION_FLIP_HORIZONTAL || orientation == ExifInterface.ORIENTATION_FLIP_VERTICAL
                    || orientation == ExifInterface.ORIENTATION_TRANSPOSE || orientation == ExifInterface.ORIENTATION_TRANSVERSE) {
                rotation.postScale(-1, 1);
            }
            if (!rotation.isIdentity()) {
                Bitmap upright = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), rotation, true);
                if (upright != bitmap) bitmap.recycle();
                return upright;
            }
        } catch (IOException unsupportedExif) {
            return bitmap;
        }
        return bitmap;
    }

    private void scan(int selection) {
        if (image == null) return;
        region = selection;
        regions.removeAllViews();
        for (int i = 0; i < REGIONS.length; i++) {
            int area = i;
            addAction(regions, REGIONS[i], i == region ? FOREST : MINT, i == region ? Color.WHITE : FOREST, () -> scan(area));
        }
        int token = ++sequence;
        Bitmap photo = image;
        showLocalProgress("正在離線辨識 · " + REGIONS[selection] + "…");
        if (localTask != null) localTask.cancel(false);
        localTask = worker.submit(() -> {
            if (Thread.currentThread().isInterrupted()) return;
            try {
                List<PhotoClassifier.Candidate> found = new PhotoClassifier(this).scan(photo, selection);
                runOnUiThread(() -> {
                    if (token == sequence && !isDestroyed()) displayCandidates(found);
                });
            } catch (IOException | RuntimeException | LinkageError error) {
                runOnUiThread(() -> {
                    if (token == sequence && !isDestroyed()) {
                        showCandidateMessage("這張照片暫時無法辨識，可以搜尋食材後試算。");
                    }
                });
            }
        });
    }

    private void showLocalProgress(String message) {
        candidates.removeAllViews();
        add(candidates, new LoadingStatus(this, message, FOREST), 7);
    }

    private void showCandidateMessage(String message) {
        candidates.removeAllViews();
        add(candidates, text(message, 14, MUTED, false), 3);
    }

    private void displayCandidates(List<PhotoClassifier.Candidate> found) {
        if (found.isEmpty()) {
            showCandidateMessage("目前沒有把握的候選食物。可換一個分區，或手動搜尋。");
            return;
        }
        candidates.removeAllViews();
        add(candidates, text("離線候選食物 · 點選確認", 17, INK, true), 4);
        for (PhotoClassifier.Candidate match : found) {
            Ingredients.Item item = ingredients.get(match.code);
            if (item == null) continue;
            Button pick = button("＋ " + item.food.name + "　約 " + format(match.grams) + " g", WHITE, FOREST);
            pick.setOnClickListener(view -> addPortion(match.code, match.grams));
            add(candidates, pick, 4);
        }
    }

    private void updateCloudButton() {
        cloud.setVisibility(image == null ? View.GONE : View.VISIBLE);
        dishName.setVisibility(cloud.getVisibility());
        dishName.setEnabled(!cloudBusy);
        cloud.setEnabled(!cloudBusy);
        cameraButton.setEnabled(!cloudBusy);
        galleryButton.setEnabled(!cloudBusy);
        recognitionProgress.setVisibility(cloudBusy ? View.VISIBLE : View.GONE);
        cloud.setText(cloudBusy ? "正在辨識餐點…" : "辨識餐點");
    }

    private void confirmCloud() {
        Bitmap photo = image;
        if (photo == null || cloudBusy) return;
        if (!PhotoAiSettings.isConfigured(this)) {
            PhotoAiSettings.edit(this, "AI 服務設定",
                    "確認送出後，照片會交給你設定的辨識服務。離線辨識可直接使用。", () -> {});
            return;
        }
        String correction = dishName.getText().toString().trim();
        String upload = correction.isEmpty() ? "這張照片" : "這張照片和指定菜名「" + correction + "」";
        new AlertDialog.Builder(this).setTitle("送出照片進行辨識？")
                .setMessage("將送出" + upload + "到你設定的辨識服務，用來辨識食材和估算份量。")
                .setNegativeButton("取消", null)
                .setPositiveButton("上傳並辨識", (dialog, which) -> startCloud(photo, correction)).show();
    }

    private void startCloud(Bitmap photo, String correction) {
        if (photo != image || cloudBusy) return;
        cloudBusy = true;
        lastAnalysis = null;
        dishName.clearFocus();
        ((android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                .hideSoftInputFromWindow(dishName.getWindowToken(), 0);
        updateCloudButton();
        cloudResults.removeAllViews();
        cloudWorker.execute(() -> {
            PhotoAiSettings.Config config;
            try {
                config = PhotoAiSettings.read(this);
            } catch (java.security.GeneralSecurityException | IOException | RuntimeException error) {
                finishCloud(photo, null, "無法讀取金鑰，請到拍照 AI 設定重新儲存。");
                return;
            }
            if (config == null) {
                finishCloud(photo, null, "請先設定辨識服務的網址和 API 金鑰。");
                return;
            }
            try {
                finishCloud(photo, MealPhotoAi.recognize(photo, correction, config, ingredients), null);
            } catch (MealPhotoAi.ServiceError error) {
                finishCloud(photo, null, error.displayMessage());
            } catch (java.net.SocketTimeoutException error) {
                finishCloud(photo, null, "餐點辨識逾時，請稍後重試。");
            } catch (IOException error) {
                finishCloud(photo, null, "無法連上辨識服務。請確認伺服器網址和網路，也可以使用離線辨識。");
            } catch (org.json.JSONException | RuntimeException error) {
                finishCloud(photo, null, "這次沒有取得可用的辨識結果，請換個角度重拍或手動搜尋。");
            }
        });
    }

    private void finishCloud(Bitmap photo, MealPhotoAi.Analysis found, String error) {
        runOnUiThread(() -> {
            if (isDestroyed() || isFinishing()) return;
            cloudBusy = false;
            updateCloudButton();
            if (photo != image) return;
            if (error != null) showCloudMessage(error);
            else if (found.ingredients.isEmpty() && found.mealName.isEmpty()) {
                showCloudMessage("目前看不清足以辨識的食材。可選原始照片，或近拍餐點與配料。");
            }
            else displayCloud(found);
        });
    }

    private void showCloudMessage(String message) {
        cloudResults.removeAllViews();
        add(cloudResults, text(message, 14, MUTED, false), 4);
    }

    private void displayCloud(MealPhotoAi.Analysis analysis) {
        cloudResults.removeAllViews();
        lastAnalysis = analysis;
        LinearLayout overview = column();
        overview.setBackground(round(MINT));
        overview.setPadding(dp(12), dp(9), dp(12), dp(11));
        add(overview, text("AI 餐點解析", 19, DARK, true), 0);
        String title;
        switch (analysis.identification) {
            case VISUAL_MATCH:
                title = "可能是 " + analysis.mealName;
                break;
            case USER_PROVIDED:
                title = "指定菜名 " + analysis.mealName;
                break;
            default:
                title = analysis.mealName.isEmpty() ? "菜名待確認" : "菜名待確認 · " + analysis.mealName;
                break;
        }
        add(overview, text(title, 17, INK, true), 4);
        if (!analysis.summary.isEmpty()) add(overview, text(analysis.summary, 14, INK, false), 4);
        if (analysis.identification == MealPhotoAi.Identification.UNCERTAIN) {
            add(overview, text("可近拍肉類、配菜或切面，讓辨識更有依據。", 13, MUTED, false), 4);
        }
        TextView previewTotal = text("", 15, FOREST, true);
        add(overview, previewTotal, 7);
        add(overview, text("份量依照片估算。請核對食材及份量。", 13, MUTED, false), 4);
        List<FoodData.Food> nearbyMeals = findWholeMeals(analysis.mealName, false);
        FoodData.Food matched = preferredMeal(analysis, nearbyMeals);
        Button whole = button("用整份餐點估算", FOREST, Color.WHITE);
        if (matched != null) {
            add(overview, text("已找到營養參考 · " + matched.name, 14, INK, true), 7);
            add(overview, text(matched.serving + " · " + nutritionText(matched.nutrients), 13, MUTED, false), 3);
            if (wholeMeal == null && portions.isEmpty()) {
                wholeMeal = matched;
                wholeMealPortions = "1";
                renderPortions();
            }
        } else {
            if (!nearbyMeals.isEmpty()) {
                add(overview, text("整餐候選 · " + nearbyMeals.get(0).name, 14, INK, false), 7);
            }
            if (analysis.mealEstimate != null && !analysis.mealName.isEmpty()) {
                add(overview, text("AI 整餐估算 · " + analysis.mealEstimate.serving, 14, INK, true), 7);
                add(overview, text(nutritionText(analysis.mealEstimate.nutrients), 13, MUTED, false), 3);
                Button useEstimate = button("核對並選用估算", WHITE, FOREST);
                useEstimate.setEnabled(foodData != null);
                useEstimate.setOnClickListener(view -> createMealFromPhoto(
                        analysis.mealName, analysis.mealEstimate, null));
                add(overview, useEstimate, 4);
            }
        }
        whole.setOnClickListener(view -> chooseWholeMeal(analysis.mealName));
        add(overview, whole, 8);
        add(cloudResults, overview, 5);
        if (analysis.ingredients.isEmpty()) {
            previewTotal.setText("可用整份餐點估算，或在下方搜尋食材。");
            return;
        }
        add(cloudResults, text("食材明細", 16, INK, true), 9);
        add(cloudResults, text("勾選要採用的食材。加入後可改克數或移除。", 13, MUTED, false), 3);
        List<CheckBox> choices = new ArrayList<>();
        List<MealPhotoAi.Suggestion> matches = new ArrayList<>();
        List<FoodData.Nutrients> estimates = new ArrayList<>();
        boolean needsMatch = false;
        for (MealPhotoAi.Suggestion suggestion : analysis.ingredients) {
            String estimate = suggestion.name + "　約 " + format(suggestion.grams) + " g"
                    + (suggestion.inferred ? "（推測）" : "");
            LinearLayout detail = column();
            detail.setBackground(round(WHITE));
            detail.setPadding(dp(8), dp(4), dp(8), dp(7));
            Ingredients.Item item = ingredients.get(suggestion.code);
            if (item == null) {
                needsMatch = true;
                Button match = button(estimate + "\n自行配對營養資料", MINT, FOREST);
                match.setOnClickListener(view -> chooseIngredient(suggestion.name, suggestion.grams, () -> {
                    match.setText(estimate + "\n已加入，可於下方調整");
                    match.setEnabled(false);
                }));
                add(detail, match, 0);
            } else {
                CheckBox use = new CheckBox(this);
                use.setText(estimate + "\n" + item.food.brand + "：" + item.food.name);
                use.setTextColor(INK);
                use.setChecked(!suggestion.inferred);
                choices.add(use);
                matches.add(suggestion);
                double amount = grams(format(suggestion.grams));
                FoodData.Nutrients nutrition = item.food.nutrients.times(amount / 100);
                estimates.add(nutrition);
                add(detail, use, 0);
                add(detail, text(format(nutrition.calories) + " 大卡 · 蛋白質 " + format(nutrition.protein) + " g",
                        14, FOREST, true), 2);
            }
            if (!suggestion.basis.isEmpty()) {
                add(detail, text(suggestion.basis, 13, MUTED, false), 3);
            }
            add(cloudResults, detail, 5);
        }
        if (needsMatch) add(overview, text("待配對的食材可手動選擇資料，食材試算只加總已配對且勾選的項目。", 13, MUTED, false), 4);
        if (matches.isEmpty()) {
            previewTotal.setText("可用整份餐點估算，或在下方逐項配對食材。");
            return;
        }
        Runnable refreshPreview = () -> {
            FoodData.Nutrients total = new FoodData.Nutrients(0, 0, 0, 0);
            boolean hasSelection = false;
            for (int i = 0; i < choices.size(); i++) {
                CheckBox choice = choices.get(i);
                if (!choice.isEnabled() || !choice.isChecked()) continue;
                total = total.plus(estimates.get(i));
                hasSelection = true;
            }
            previewTotal.setText(hasSelection
                    ? "勾選試算 " + format(total.calories) + " 大卡 · 蛋白質 " + format(total.protein)
                            + " g\n碳水 " + format(total.carbs) + " g · 脂肪 " + format(total.fat) + " g"
                    : "勾選尚未加入的食材即可試算。");
        };
        for (CheckBox choice : choices) choice.setOnCheckedChangeListener((view, checked) -> refreshPreview.run());
        refreshPreview.run();
        Button apply = button("加入勾選食材", FOREST, Color.WHITE);
        apply.setOnClickListener(view -> {
            boolean added = false;
            for (int i = 0; i < choices.size(); i++) {
                CheckBox choice = choices.get(i);
                if (!choice.isEnabled() || !choice.isChecked()) continue;
                MealPhotoAi.Suggestion suggestion = matches.get(i);
                portions.add(new Portion(suggestion.code, format(suggestion.grams)));
                choice.setEnabled(false);
                added = true;
            }
            if (added) {
                wholeMeal = null;
                refreshPreview.run();
                renderPortions();
            } else toast("請先勾選要加入的食材");
        });
        add(cloudResults, apply, 6);
    }

    private static String nutritionText(FoodData.Nutrients facts) {
        return format(facts.calories) + " 大卡 · 蛋白質 " + format(facts.protein) + " g · 碳水 "
                + format(facts.carbs) + " g · 脂肪 " + format(facts.fat) + " g";
    }

    private static FoodData.Food preferredMeal(MealPhotoAi.Analysis analysis, List<FoodData.Food> candidates) {
        if (analysis.identification == MealPhotoAi.Identification.UNCERTAIN) return null;
        String query = mealSearchName(analysis.mealName);
        if (query.isEmpty()) return null;
        String[] terms = FoodData.Food.searchTerms(analysis.mealName);
        FoodData.Food closeMatch = null;
        for (FoodData.Food candidate : candidates) {
            int rank = mealSearchRank(candidate, query, terms);
            if (rank == 0) return candidate;
            if (closeMatch == null && candidate.brand.isEmpty() && candidate.channel != FoodData.CUSTOM
                    && query.length() >= 4 && mealSearchName(candidate.name).length() <= query.length() + 3
                    && rank < 200) closeMatch = candidate;
        }
        return closeMatch;
    }

    private void reloadMealCatalog() {
        mealCatalog = foodData.foods();
        mealCatalog.removeIf(food -> food.channel == FoodData.INGREDIENTS);
    }

    private List<FoodData.Food> findWholeMeals(String text, boolean onlyCustom) {
        String query = mealSearchName(text);
        List<FoodData.Food> matches = new ArrayList<>();
        if (query.isEmpty() && !onlyCustom) return matches;
        String[] terms = FoodData.Food.searchTerms(text);
        Map<FoodData.Food, Integer> ranks = new HashMap<>();
        for (FoodData.Food food : mealCatalog) {
            if (onlyCustom && food.channel != FoodData.CUSTOM) continue;
            int rank = query.isEmpty() ? 0 : mealSearchRank(food, query, terms);
            if (rank != Integer.MAX_VALUE) {
                matches.add(food);
                ranks.put(food, rank);
            }
        }
        matches.sort(Comparator.comparing((FoodData.Food food) -> food.channel != FoodData.CUSTOM)
                .thenComparingInt(ranks::get));
        return matches;
    }

    private static int mealSearchRank(FoodData.Food food, String query, String[] terms) {
        String name = mealSearchName(food.name);
        if (name.equals(query)) return 0;
        if (name.contains(query)) return 1 + name.length() - query.length();
        // Models and menus can list the sauce and main ingredient in different orders.
        if (query.length() >= 3) {
            StringBuilder remaining = new StringBuilder(name);
            for (int i = 0; i < query.length(); i++) {
                int position = remaining.indexOf(String.valueOf(query.charAt(i)));
                if (position < 0) break;
                remaining.deleteCharAt(position);
                if (i == query.length() - 1) return 100 + remaining.length();
            }
        }
        return food.matches(terms) ? 200 + name.length() : Integer.MAX_VALUE;
    }

    private static String mealSearchName(String text) {
        return Ingredients.normalizeName(text).replace("咖喱", "咖哩").replaceAll("[^\\p{L}\\p{N}]", "");
    }

    private void chooseWholeMeal(String initial) {
        LinearLayout form = column();
        form.setPadding(dp(17), dp(4), dp(17), dp(8));
        add(form, text("以資料庫的一份餐點為基準，可調整吃了幾份。", 14, MUTED, false), 3);
        EditText query = new EditText(this);
        query.setSingleLine();
        query.setHint("例如 咖哩豬排飯");
        query.setFilters(new InputFilter[] {new InputFilter.LengthFilter(80)});
        add(form, query, 5);
        CheckBox customOnly = new CheckBox(this);
        customOnly.setText("我的自訂食物");
        customOnly.setTextColor(INK);
        add(form, customOnly, 2);
        LinearLayout matches = column();
        ScrollView results = new ScrollView(this);
        results.addView(matches);
        form.addView(results, new LinearLayout.LayoutParams(-1, dp(220)));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("搜尋整份餐點")
                .setView(form).setNegativeButton("取消", null).setNeutralButton("新增自訂食物", null).show();
        Button create = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
        create.setEnabled(foodData != null);
        create.setOnClickListener(view -> {
            String term = query.getText().toString().trim();
            String name = term.isEmpty() ? initial : term;
            MealPhotoAi.MealEstimate estimate = lastAnalysis != null
                    && mealSearchName(name).equals(mealSearchName(lastAnalysis.mealName))
                    ? lastAnalysis.mealEstimate : null;
            createMealFromPhoto(name, estimate, dialog);
        });
        Runnable refresh = () -> {
            matches.removeAllViews();
            String term = query.getText().toString().trim();
            List<FoodData.Food> options = findWholeMeals(term, customOnly.isChecked());
            if (options.isEmpty()) {
                String empty = customOnly.isChecked() ? "這裡沒有符合的自訂食物。可新增一筆。"
                        : term.isEmpty() ? "輸入菜名或關鍵字，也可以查看自己的自訂食物。"
                        : "找不到相近餐點。可改搜尋條件或新增自訂食物。";
                add(matches, text(empty, 14, MUTED, false), 5);
                return;
            }
            for (int i = 0; i < Math.min(24, options.size()); i++) {
                FoodData.Food food = options.get(i);
                String brand = food.channel == FoodData.CUSTOM ? "自訂" : food.brand;
                String title = brand.isEmpty() ? food.name : food.name + " · " + brand;
                Button pick = button(title + "\n" + food.serving + " · " + format(food.nutrients.calories) + " 大卡",
                        WHITE, FOREST);
                pick.setOnClickListener(view -> selectWholeMeal(food, dialog));
                add(matches, pick, 4);
            }
            if (options.size() > 24) add(matches, text("請縮小搜尋範圍，查看更多相符結果。", 13, MUTED, false), 5);
        };
        query.setText(initial);
        query.setSelection(query.length());
        change(query, refresh);
        String[] previousQuery = {initial};
        customOnly.setOnCheckedChangeListener((view, checked) -> {
            if (checked) previousQuery[0] = query.getText().toString();
            query.setText(checked ? "" : previousQuery[0]);
            query.setSelection(query.length());
        });
        refresh.run();
    }

    private void createMealFromPhoto(String name, MealPhotoAi.MealEstimate estimate, AlertDialog picker) {
        CustomFoodDialog.show(this, name, "儲存並選用", estimate, food -> {
            foodData.refresh();
            foodData.saveCustomFood(food);
            reloadMealCatalog();
            selectWholeMeal(food, picker);
            toast("已儲存並選用自訂食物");
        });
    }

    private void selectWholeMeal(FoodData.Food food, AlertDialog dialog) {
        if (wholeMeal == null || !wholeMeal.id.equals(food.id)) wholeMealPortions = "1";
        wholeMeal = food;
        if (dialog != null) dialog.dismiss();
        renderPortions();
        selected.post(() -> selected.requestRectangleOnScreen(
                new Rect(0, 0, selected.getWidth(), Math.min(selected.getHeight(), dp(220))), true));
    }

    private void renderWholeMeal() {
        LinearLayout card = column();
        card.setPadding(dp(10), dp(8), dp(10), dp(8));
        card.setBackground(round(MINT));
        add(card, text("整餐估算 · " + wholeMeal.name, 16, INK, true), 0);
        add(card, text(wholeMeal.serving + " · " + wholeMeal.sourceNote, 13, MUTED, false), 4);
        LinearLayout count = row();
        count.addView(text("食用份數", 15, INK, true), new LinearLayout.LayoutParams(0, -2, 1));
        EditText amount = new EditText(this);
        amount.setSingleLine(true);
        amount.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        amount.setText(wholeMealPortions);
        amount.setContentDescription("食用份數");
        count.addView(amount, new LinearLayout.LayoutParams(dp(75), dp(48)));
        add(card, count, 0);
        change(amount, () -> {
            wholeMealPortions = amount.getText().toString();
            updateTotal();
        });
        Button split = button("改用逐項食材", WHITE, FOREST);
        split.setOnClickListener(view -> {
            wholeMeal = null;
            renderPortions();
        });
        add(card, split, 5);
        add(selected, card, 3);
    }

    private static double servingCount(String text) {
        double count = grams(text);
        return count >= 0.01 && count <= 100 ? count : 0;
    }

    private void chooseIngredient() {
        chooseIngredient("", 0, () -> {});
    }

    private void chooseIngredient(String initial, double amount, Runnable confirmed) {
        LinearLayout body = column();
        body.setPadding(dp(17), dp(4), dp(17), dp(8));
        EditText query = new EditText(this);
        query.setSingleLine(true);
        query.setHint("例如 白飯、雞胸肉、雞水煮蛋");
        body.addView(query);
        LinearLayout matches = column();
        ScrollView list = new ScrollView(this);
        list.addView(matches);
        body.addView(list, new LinearLayout.LayoutParams(-1, dp(286)));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("搜尋營養資料").setView(body)
                .setNegativeButton("取消", null).show();
        change(query, () -> ingredientMatches(query.getText().toString(), matches, dialog, 22, amount, confirmed));
        if (initial.isEmpty()) add(matches, text("請輸入食物名稱，也可搜尋食材別名。", 14, MUTED, false), 8);
        else query.setText(initial);
    }

    private void ingredientMatches(String text, LinearLayout view, AlertDialog dialog, int maxItems,
                                   double amount, Runnable confirmed) {
        view.removeAllViews();
        String query = text.trim().toLowerCase(Locale.ROOT);
        if (query.isEmpty()) return;
        List<Map.Entry<String, Ingredients.Item>> items = new ArrayList<>();
        for (Map.Entry<String, Ingredients.Item> entry : ingredients.entrySet()) {
            if (entry.getValue().searchRank(query) < 4) items.add(entry);
        }
        items.sort(Comparator.comparingInt(item -> item.getValue().searchRank(query)));
        int limit = Math.min(maxItems, items.size());
        for (int i = 0; i < limit; i++) {
            Map.Entry<String, Ingredients.Item> entry = items.get(i);
            Ingredients.Item item = entry.getValue();
            Button pick = button(item.food.name, WHITE, FOREST);
            pick.setOnClickListener(v -> {
                dialog.dismiss();
                addPortion(entry.getKey(), amount > 0 ? amount : item.grams);
                confirmed.run();
            });
            add(view, pick, 3);
        }
        if (limit == 0) add(view, text("找不到符合的食材，請換個關鍵字。", 14, MUTED, false), 8);
        if (items.size() > limit) {
            Button more = button("顯示更多食材", MINT, FOREST);
            more.setOnClickListener(v -> ingredientMatches(text, view, dialog, maxItems + 22, amount, confirmed));
            add(view, more, 6);
        }
    }

    private void addPortion(String id, double amount) {
        wholeMeal = null;
        portions.add(new Portion(id, format(amount)));
        renderPortions();
    }

    private void renderPortions() {
        selected.removeAllViews();
        if (wholeMeal != null) {
            renderWholeMeal();
            updateTotal();
            return;
        }
        if (portions.isEmpty()) {
            add(selected, text("目前尚未選擇食物。", 14, MUTED, false), 4);
        }
        for (Portion portion : portions) {
            Ingredients.Item item = ingredients.get(portion.id);
            LinearLayout card = column();
            card.setPadding(dp(8), dp(5), dp(8), dp(5));
            card.setBackground(round(WHITE));
            LinearLayout line = row();
            TextView name = text(item.food.name, 15, INK, true);
            line.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            EditText grams = new EditText(this);
            grams.setSingleLine(true);
            grams.setTextSize(15);
            grams.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
            grams.setText(portion.grams);
            grams.setContentDescription(item.food.name + "克數");
            line.addView(grams, new LinearLayout.LayoutParams(dp(65), dp(48)));
            line.addView(text("g", 14, INK, false));
            Button remove = button("×", WHITE, RED);
            remove.setContentDescription("移除 " + item.food.name);
            remove.setOnClickListener(v -> {
                portions.remove(portion);
                renderPortions();
            });
            line.addView(remove, new LinearLayout.LayoutParams(dp(45), -2));
            card.addView(line);
            TextView info = text("", 12, MUTED, false);
            setPortionInfo(info, item, portion);
            add(card, info, 1);
            change(grams, () -> {
                portion.grams = grams.getText().toString();
                setPortionInfo(info, item, portion);
                updateTotal();
            });
            add(selected, card, 6);
        }
        updateTotal();
    }

    private static void setPortionInfo(TextView view, Ingredients.Item item, Portion portion) {
        double amount = grams(portion.grams);
        if (amount <= 0) {
            view.setText("請輸入 0 至 10,000 g 之間的可食重量");
            return;
        }
        FoodData.Nutrients values = item.food.nutrients.times(amount / 100);
        view.setText(format(values.calories) + " 大卡 · 蛋白質 " + format(values.protein) + " g");
    }

    private void updateTotal() {
        FoodData.Nutrients total = new FoodData.Nutrients(0, 0, 0, 0);
        boolean invalid = false;
        String label = "合計 ";
        if (wholeMeal != null) {
            double count = servingCount(wholeMealPortions);
            invalid = count == 0;
            total = wholeMeal.nutrients.times(count);
            label = "整餐估算 ";
        } else {
            for (Portion entry : portions) {
                double amount = grams(entry.grams);
                if (amount <= 0) invalid = true;
                else total = total.plus(ingredients.get(entry.id).food.nutrients.times(amount / 100));
            }
        }
        String error = wholeMeal == null ? "請確認每項食物的份量" : "請輸入 0.01 到 100 份";
        totals.setText(invalid ? error : label + format(total.calories) + " 大卡");
        macros.setText("蛋白質 " + format(total.protein) + " g  ·  碳水 " + format(total.carbs) + " g  ·  脂肪 " + format(total.fat) + " g");
        save.setEnabled((wholeMeal != null || !portions.isEmpty()) && !invalid);
        save.setAlpha(save.isEnabled() ? 1 : 0.5f);
    }

    private void submit() {
        if (!save.isEnabled()) return;
        Intent result = new Intent().putExtra("meal", meals.getSelectedItemPosition()).putExtra("date", day);
        if (wholeMeal != null) {
            result.putExtra("wholeMealId", wholeMeal.id).putExtra("wholeMealCount", servingCount(wholeMealPortions));
            setResult(RESULT_OK, result);
            finish();
            return;
        }
        ArrayList<String> codes = new ArrayList<>();
        double[] values = new double[portions.size()];
        for (int i = 0; i < values.length; i++) {
            codes.add(portions.get(i).id);
            values[i] = grams(portions.get(i).grams);
        }
        result.putStringArrayListExtra("codes", codes).putExtra("grams", values);
        setResult(RESULT_OK, result);
        finish();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (pending != null) state.putString("pending", pending.toString());
        if (current != null) state.putString("image", current.toString());
        state.putString("dishName", dishName.getText().toString());
        state.putInt("region", region);
        state.putInt("meal", meals.getSelectedItemPosition());
        if (wholeMeal != null) {
            state.putString("wholeMealId", wholeMeal.id);
            state.putString("wholeMealPortions", wholeMealPortions);
        }
        ArrayList<String> ids = new ArrayList<>();
        ArrayList<String> amounts = new ArrayList<>();
        for (Portion row : portions) {
            ids.add(row.id);
            amounts.add(row.grams);
        }
        state.putStringArrayList("ids", ids);
        state.putStringArrayList("amounts", amounts);
    }

    @Override protected void onDestroy() {
        sequence++;
        worker.shutdownNow();
        cloudWorker.shutdownNow();
        if (isFinishing()) {
            clean(current);
            clean(pending);
        }
        super.onDestroy();
    }

    private void clean(Uri photo) {
        if (MealPhotoProvider.isCapture(photo)) {
            revokeUriPermission(photo, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            getContentResolver().delete(photo, null, null);
        }
    }

    private static double grams(String input) {
        try {
            double value = Double.parseDouble(input.replace(',', '.'));
            return Double.isFinite(value) && value > 0 && value <= 10000 ? value : 0;
        } catch (NumberFormatException error) {
            return 0;
        }
    }

    private static String format(double value) {
        return new DecimalFormat("0.##", DecimalFormatSymbols.getInstance(Locale.TAIWAN)).format(value);
    }

    private Button addAction(LinearLayout row, String name, int color, int ink, Runnable action) {
        Button button = button(name, color, ink);
        button.setOnClickListener(view -> action.run());
        LinearLayout.LayoutParams space = new LinearLayout.LayoutParams(0, -2, 1);
        space.setMarginEnd(dp(4));
        row.addView(button, space);
        return button;
    }

    private void change(EditText input, Runnable updated) {
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { updated.run(); }
            @Override public void afterTextChanged(Editable s) {}
        });
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextColor(color);
        view.setTextSize(size);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private Button button(String value, int color, int ink) {
        Button view = new Button(this);
        view.setText(value);
        view.setAllCaps(false);
        view.setTextSize(14);
        view.setTextColor(ink);
        view.setMinWidth(0);
        view.setMinimumHeight(dp(48));
        view.setPadding(dp(4), dp(4), dp(4), dp(4));
        view.setBackground(round(color));
        view.setStateListAnimator(null);
        return view;
    }

    private GradientDrawable round(int color) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(13));
        return drawable;
    }

    private void add(LinearLayout parent, View view, int gap) {
        LinearLayout.LayoutParams space = new LinearLayout.LayoutParams(-1, -2);
        space.topMargin = dp(gap);
        parent.addView(view, space);
    }

    private LinearLayout row() {
        LinearLayout layout = new LinearLayout(this);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        layout.setBaselineAligned(false);
        return layout;
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); }
}
