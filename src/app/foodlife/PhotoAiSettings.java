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
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Map;
import java.util.regex.Pattern;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class PhotoAiSettings {
    private static final String KEY_ALIAS = "foodlife.litellm.api-key";
    private static final String KEYSTORE = "AndroidKeyStore";
    private static final String DEFAULT_BASE = "";
    private static final String DEFAULT_MODEL = "foodlife-vision";
    private static final Pattern PASTE_EDGES = Pattern.compile(
            "^[\\s\\p{Z}\\u200B\\uFEFF]+|[\\s\\p{Z}\\u200B\\uFEFF]+$");
    private static final Pattern HEADER_VALUE = Pattern.compile("[\\x21-\\x7E]+");
    private static final Pattern MODEL = Pattern.compile("[A-Za-z0-9._:/-]{1,128}");

    static final class Config {
        final URI endpoint;
        final String model;
        final String key;

        Config(URI endpoint, String model, String key) {
            this.endpoint = endpoint;
            this.model = model;
            this.key = key;
        }
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("photo_ai_litellm", Context.MODE_PRIVATE);
    }

    static String configuredModel(Context context) {
        SharedPreferences prefs = preferences(context);
        return prefs.contains("ciphertext") ? prefs.getString("model", "") : "";
    }

    static boolean isConfigured(Context context) {
        return !configuredModel(context).isEmpty();
    }

    static URI completionEndpoint(String base) {
        URI uri = URI.create(base);
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                || uri.getPort() == 0 || uri.getPort() > 65535) {
            throw new IllegalArgumentException("Expected an HTTPS LiteLLM URL");
        }
        String clean = uri.normalize().toASCIIString().replaceFirst("/+$", "");
        if (clean.endsWith("/v1/chat/completions")) return URI.create(clean);
        if (!clean.endsWith("/v1")) clean += "/v1";
        return URI.create(clean + "/chat/completions");
    }

    private static SecretKey key(boolean create) throws GeneralSecurityException, IOException {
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

    static Config read(Context context) throws GeneralSecurityException, IOException {
        Map<String, ?> prefs = preferences(context).getAll();
        String ciphertext = (String) prefs.get("ciphertext");
        if (ciphertext == null) return null;
        SecretKey stored = key(false);
        if (stored == null) throw new GeneralSecurityException("Missing key");
        byte[] iv = Base64.decode((String) prefs.get("iv"), Base64.NO_WRAP);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, stored, new GCMParameterSpec(128, iv));
        String value = new String(cipher.doFinal(Base64.decode(ciphertext, Base64.NO_WRAP)), StandardCharsets.UTF_8);
        return new Config(completionEndpoint((String) prefs.get("base")), (String) prefs.get("model"), value);
    }

    private static void save(Context context, String base, String model, String value)
            throws GeneralSecurityException, IOException {
        SharedPreferences.Editor changes = preferences(context).edit().putString("base", base).putString("model", model);
        if (!value.isEmpty()) {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key(true));
            String ciphertext = Base64.encodeToString(cipher.doFinal(value.getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP);
            changes.putString("ciphertext", ciphertext)
                    .putString("iv", Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP));
        }
        if (!changes.commit()) throw new IOException("Unable to save LiteLLM settings");
    }

    private static String normalize(CharSequence pasted) {
        return PASTE_EDGES.matcher(pasted).replaceAll("");
    }

    private static EditText field(LinearLayout form, String label, String hint, int type) {
        TextView title = new TextView(form.getContext());
        title.setText(label);
        EditText input = new EditText(form.getContext());
        input.setId(EditText.generateViewId());
        title.setLabelFor(input.getId());
        input.setSingleLine();
        input.setInputType(type);
        input.setHint(hint);
        form.addView(title);
        form.addView(input);
        return input;
    }

    static void edit(Activity activity, Runnable updated) {
        SharedPreferences prefs = preferences(activity);
        boolean configured = isConfigured(activity);
        String previousBase = prefs.getString("base", DEFAULT_BASE);
        LinearLayout form = new LinearLayout(activity);
        form.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(23 * activity.getResources().getDisplayMetrics().density);
        form.setPadding(padding, padding / 3, padding, padding / 2);
        TextView info = new TextView(activity);
        info.setText("確認送出後，照片會交給你設定的 LiteLLM 伺服器。離線辨識可直接使用。");
        form.addView(info);

        EditText base = field(form, "LiteLLM 伺服器網址", "https://你的伺服器",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        base.setText(previousBase);
        EditText model = field(form, "模型名稱", DEFAULT_MODEL, InputType.TYPE_CLASS_TEXT);
        model.setText(prefs.getString("model", DEFAULT_MODEL));
        EditText input = field(form, "LiteLLM API 金鑰", configured ? "留空可保留已儲存的金鑰" : "貼上 LiteLLM 金鑰",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setImportantForAutofill(EditText.IMPORTANT_FOR_AUTOFILL_NO);
        input.setSaveEnabled(false);

        ScrollView scroll = new ScrollView(activity);
        scroll.addView(form);
        AlertDialog.Builder builder = new AlertDialog.Builder(activity).setTitle("拍照 AI · LiteLLM")
                .setView(scroll).setNegativeButton("取消", null).setPositiveButton("儲存設定", null);
        if (configured) builder.setNeutralButton("清除設定", null);
        AlertDialog dialog = builder.create();
        if (dialog.getWindow() != null) dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String address = normalize(base.getText());
            URI endpoint;
            try {
                endpoint = completionEndpoint(address);
            } catch (IllegalArgumentException error) {
                base.setError("請輸入有效的 HTTPS 網址");
                return;
            }
            String name = normalize(model.getText());
            if (!MODEL.matcher(name).matches()) {
                model.setError("請輸入 LiteLLM 的模型名稱");
                return;
            }
            String value = normalize(input.getText());
            if (value.isEmpty() && (!configured || !endpoint.equals(completionEndpoint(previousBase)))) {
                input.setError("請輸入這個伺服器的 LiteLLM 金鑰");
                return;
            }
            if (!value.isEmpty() && !HEADER_VALUE.matcher(value).matches()) {
                input.setError("金鑰含有空白或非半形字元，請重新複製");
                return;
            }
            try {
                save(activity, endpoint.toString(), name, value);
                input.getText().clear();
                dialog.dismiss();
                updated.run();
            } catch (GeneralSecurityException | IOException | RuntimeException error) {
                input.setError("無法安全儲存設定，請稍後再試");
            }
        });
        if (configured) dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            if (prefs.edit().clear().commit()) {
                dialog.dismiss();
                updated.run();
            } else {
                Toast.makeText(activity, "無法清除設定，請稍後再試", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private PhotoAiSettings() {}
}
