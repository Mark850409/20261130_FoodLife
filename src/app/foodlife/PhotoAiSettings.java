package app.foodlife;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.text.InputType;
import android.util.Base64;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.regex.Pattern;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class PhotoAiSettings {
    private static final String KEY_ALIAS = "foodlife.gemini.api-key";
    private static final String KEYSTORE = "AndroidKeyStore";
    private static final Pattern PASTE_EDGES = Pattern.compile(
            "^[\\s\\p{Z}\\u200B\\uFEFF]+|[\\s\\p{Z}\\u200B\\uFEFF]+$");
    private static final Pattern HEADER_VALUE = Pattern.compile("[\\x21-\\x7E]+");

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("photo_ai", Context.MODE_PRIVATE);
    }

    static boolean isConfigured(Context context) {
        return preferences(context).contains("ciphertext");
    }

    private static SecretKey key(boolean create) throws GeneralSecurityException, java.io.IOException {
        KeyStore store = KeyStore.getInstance(KEYSTORE);
        store.load(null);
        SecretKey stored = (SecretKey) store.getKey(KEY_ALIAS, null);
        if (stored != null || !create) return stored;
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE);
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build());
        return generator.generateKey();
    }

    static String read(Context context) throws GeneralSecurityException, java.io.IOException {
        SharedPreferences prefs = preferences(context);
        String ciphertext = prefs.getString("ciphertext", null);
        if (ciphertext == null) return null;
        SecretKey stored = key(false);
        if (stored == null) throw new GeneralSecurityException("Missing key");
        byte[] iv = Base64.decode(prefs.getString("iv", ""), Base64.NO_WRAP);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, stored, new GCMParameterSpec(128, iv));
        return new String(cipher.doFinal(Base64.decode(ciphertext, Base64.NO_WRAP)), StandardCharsets.UTF_8);
    }

    private static void save(Context context, String value) throws GeneralSecurityException, java.io.IOException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key(true));
        String ciphertext = Base64.encodeToString(cipher.doFinal(value.getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP);
        String iv = Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP);
        if (!preferences(context).edit().putString("ciphertext", ciphertext).putString("iv", iv).commit()) {
            throw new java.io.IOException("Unable to save key");
        }
    }

    static String normalizePastedKey(CharSequence pasted) {
        return PASTE_EDGES.matcher(pasted).replaceAll("");
    }

    static void edit(Activity activity, Runnable updated) {
        boolean configured = isConfigured(activity);
        LinearLayout form = new LinearLayout(activity);
        form.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(23 * activity.getResources().getDisplayMetrics().density);
        form.setPadding(padding, padding / 3, padding, 0);
        TextView info = new TextView(activity);
        info.setText("離線辨識免金鑰。雲端拆解需使用你在 Google AI Studio 建立的 Gemini API 金鑰。"
                + "金鑰加密保存在這支手機，只有你確認送出時才會上傳選定的照片。費用依 Google 方案而定。");
        form.addView(info);
        EditText input = new EditText(activity);
        input.setSingleLine();
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setImportantForAutofill(EditText.IMPORTANT_FOR_AUTOFILL_NO);
        input.setSaveEnabled(false);
        input.setHint(configured ? "已儲存金鑰，可輸入新金鑰" : "輸入 Gemini API 金鑰");
        form.addView(input);

        AlertDialog.Builder builder = new AlertDialog.Builder(activity).setTitle("拍照 AI 設定")
                .setView(form).setNegativeButton("取消", null).setPositiveButton("儲存金鑰", null);
        if (configured) builder.setNeutralButton("移除金鑰", null);
        AlertDialog dialog = builder.create();
        if (dialog.getWindow() != null) dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String value = normalizePastedKey(input.getText());
            if (value.isEmpty()) {
                input.setError("請貼上 Google AI Studio 的 Gemini API 金鑰");
                return;
            }
            // The provider defines the key format. Validate only that it can be sent as a header.
            if (!HEADER_VALUE.matcher(value).matches()) {
                input.setError("金鑰中含有空白或非半形字元，請在 Google AI Studio 重新複製金鑰");
                return;
            }
            try {
                save(activity, value);
                input.getText().clear();
                dialog.dismiss();
                updated.run();
            } catch (GeneralSecurityException | java.io.IOException | RuntimeException error) {
                input.setError("無法安全儲存金鑰，請稍後再試");
            }
        });
        if (configured) dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            if (preferences(activity).edit().clear().commit()) {
                dialog.dismiss();
                updated.run();
            } else {
                Toast.makeText(activity, "無法移除金鑰，請稍後再試", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private PhotoAiSettings() {}
}
