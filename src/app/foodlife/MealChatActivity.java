package app.foodlife;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.SpeechRecognizer;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.text.InputFilter;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MealChatActivity extends Activity {
    private static final int VOICE = 601;
    private static final int MIC_PERMISSION = 602;
    private static final Locale TRADITIONAL_CHINESE = Locale.TAIWAN;
    private static final int PAPER = 0xfff4f7f1, DARK = 0xff175c49, INK = 0xff183229, MINT = 0xffe4eee6;

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private JSONArray history = new JSONArray();
    private LocalDate journalDate;
    private FoodData data;
    private Map<String, Ingredients.Item> ingredients;
    private String pending = "";
    private String sending = "";
    private String notice = "";
    private String latestReply = "";
    private ScrollView scroll;
    private LinearLayout conversation;
    private EditText input;
    private Button send;
    private Button voice;
    private Button read;
    private Button confirm;
    private TextView voiceStatus;
    private SpeechRecognizer recognizer;
    private boolean askedForMicrophone;
    private boolean systemVoicePending;
    private String partialSpeech = "";
    private final Handler voiceHandler = new Handler(Looper.getMainLooper());
    private final Runnable voiceTimeout = () -> {
        if (recognizer != null) handleVoiceError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT);
    };
    private LoadingStatus progress;
    private TextToSpeech speech;
    private boolean speechReady;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        try {
            data = new FoodData(this);
            ingredients = Ingredients.load(this);
            String day = getIntent().getStringExtra("date");
            journalDate = day == null ? LocalDate.now() : LocalDate.parse(day);
            if (state != null) {
                history = new JSONArray(state.getString("history", "[]"));
                pending = state.getString("pending", "");
                notice = state.getString("notice", "");
                latestReply = state.getString("reply", "");
                askedForMicrophone = state.getBoolean("askedForMicrophone");
                systemVoicePending = state.getBoolean("systemVoicePending");
                String savedDate = state.getString("savedDate");
                if (savedDate != null) setSavedDate(savedDate);
            }
        } catch (JSONException | java.time.DateTimeException invalid) {
            setContentView(label("無法讀取飲食日記。", 16, INK));
            return;
        }
        LinearLayout root = column();
        root.setPadding(dp(15), dp(8), dp(15), dp(8));
        root.setBackgroundColor(PAPER);
        root.setFocusableInTouchMode(true);
        LinearLayout top = new LinearLayout(this);
        Button back = button("‹ 返回");
        back.setOnClickListener(view -> finish());
        top.addView(back);
        TextView title = label("AI 飲食助理", 22, INK);
        title.setPadding(dp(10), dp(8), 0, 0);
        top.addView(title);
        root.addView(top);

        scroll = new ScrollView(this);
        conversation = column();
        scroll.setFillViewport(true);
        scroll.addView(conversation);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        progress = new LoadingStatus(this, "正在整理飲食紀錄…", DARK);
        root.addView(progress);
        confirm = button("確認加入日記");
        confirm.setTextColor(Color.WHITE);
        confirm.setBackgroundTintList(android.content.res.ColorStateList.valueOf(DARK));
        root.addView(confirm, new LinearLayout.LayoutParams(-1, -2));

        input = new EditText(this);
        input.setHint("例如 早餐喝無糖豆漿 1 杯，午餐吃雞肉飯半碗");
        input.setContentDescription("輸入飲食訊息");
        input.setMaxLines(4);
        input.setFilters(new InputFilter[] {new InputFilter.LengthFilter(1600)});
        if (state != null) input.setText(state.getString("input", ""));
        root.addView(input, new LinearLayout.LayoutParams(-1, -2));
        voiceStatus = label("", 13, DARK);
        voiceStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        root.addView(voiceStatus);
        showVoiceStatus(state == null ? "" : state.getString("voiceStatus", ""));

        LinearLayout actions = new LinearLayout(this);
        voice = action(actions, "語音輸入", this::openVoiceInput);
        read = action(actions, "朗讀回覆", () -> speakLatest());
        send = action(actions, "送出", () -> sendMessage());
        send.setTextColor(Color.WHITE);
        send.setBackgroundTintList(android.content.res.ColorStateList.valueOf(DARK));
        root.addView(actions);
        setContentView(root);
        root.requestFocus();
        update();
    }

    private String savedDate;
    private void setSavedDate(String date) {
        savedDate = date;
        setResult(RESULT_OK, new Intent().putExtra("date", date));
    }

    private void sendMessage() {
        if (!sending.isEmpty() || recognizer != null || systemVoicePending) return;
        String text = input.getText().toString().trim();
        if (text.isEmpty()) return;
        if (!PhotoAiSettings.isConfigured(this)) {
            PhotoAiSettings.edit(this, () -> toast("已完成設定，可再點送出。"));
            return;
        }
        JSONArray request;
        try {
            request = new JSONArray(history.toString()).put(MealChatAi.message("user", text));
        } catch (JSONException invalid) {
            toast("無法整理訊息，請再試一次。");
            return;
        }
        String context = pending;
        sending = text;
        showVoiceStatus("");
        input.setText("");
        notice = "";
        ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(input.getWindowToken(), 0);
        update();
        worker.execute(() -> {
            String raw;
            try {
                PhotoAiSettings.Config config = PhotoAiSettings.read(this);
                if (config == null) throw new IOException("Missing configuration");
                raw = MealChatAi.respond(config, LocalDate.now(), journalDate, request, context);
                MealChatAi.Answer answer = MealChatAi.parse(raw);
                request.put(MealChatAi.message("assistant", answer.reply));
                runOnUiThread(() -> {
                    if (!closed()) {
                        history = recent(request);
                        pending = raw;
                        latestReply = answer.reply;
                        sending = "";
                        update();
                    }
                });
            } catch (MealPhotoAi.ServiceError error) {
                fail(error.displayMessage());
            } catch (IOException | JSONException | java.security.GeneralSecurityException | RuntimeException error) {
                fail("未能收到可用回覆。訊息已保留，可再送出。");
            }
        });
    }

    private static JSONArray recent(JSONArray all) {
        JSONArray list = new JSONArray();
        for (int i = Math.max(0, all.length() - 8); i < all.length(); i++) list.put(all.optJSONObject(i));
        return list;
    }

    private void fail(String message) {
        runOnUiThread(() -> {
            if (closed()) return;
            input.setText(sending);
            sending = "";
            notice = message;
            update();
        });
    }

    private void update() {
        conversation.removeAllViews();
        confirm.setVisibility(View.GONE);
        confirm.setOnClickListener(null);
        addText("說出或輸入吃了什麼、餐別和份量。確認清單後會加入日記。", INK);
        for (int i = 0; i < history.length(); i++) {
            JSONObject turn = history.optJSONObject(i);
            if (turn == null) continue;
            boolean user = "user".equals(turn.optString("role"));
            addText((user ? "你 · " : "助理 · ") + turn.optString("content"), user ? DARK : INK);
        }
        if (!sending.isEmpty()) addText("你 · " + sending, DARK);
        if (!notice.isEmpty()) addText(notice, DARK);
        if (savedDate != null && pending.isEmpty() && sending.isEmpty()) {
            Button diary = button("查看已儲存的日記");
            diary.setOnClickListener(view -> finish());
            conversation.addView(diary);
        }
        if (!pending.isEmpty()) {
            try {
                renderDrafts(MealChatAi.parse(pending));
            } catch (JSONException invalid) {
                addText("這次的待確認資料無法讀取。", INK);
            }
        }
        updateInputControls();
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    private void updateInputControls() {
        boolean idle = sending.isEmpty();
        boolean voiceBusy = recognizer != null || systemVoicePending;
        progress.setVisibility(idle ? View.GONE : View.VISIBLE);
        send.setEnabled(idle && !voiceBusy);
        voice.setEnabled(idle && !systemVoicePending);
        voice.setText(recognizer == null ? "語音輸入" : "取消聆聽");
        input.setEnabled(idle && !voiceBusy);
        read.setEnabled(idle && !voiceBusy && !latestReply.isEmpty());
        if (confirm.getVisibility() == View.VISIBLE) confirm.setEnabled(idle && !voiceBusy);
    }

    private void showVoiceStatus(String message) {
        voiceStatus.setText(message);
        voiceStatus.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void renderDrafts(MealChatAi.Answer answer) {
        List<FoodData.Food> foods = data.foods();
        List<FoodData.DiaryDraft> drafts = new ArrayList<>();
        List<CheckBox> choices = new ArrayList<>();
        int skipped = answer.skipped;
        if (!answer.items.isEmpty()) addText("待確認的飲食紀錄", DARK);
        for (MealChatAi.Item item : answer.items) {
            FoodData.DiaryDraft draft = item.resolve(foods, ingredients);
            if (draft == null) {
                skipped++;
                continue;
            }
            CheckBox check = new CheckBox(this);
            check.setTextColor(INK);
            check.setChecked(true);
            check.setText(item.date + " · " + FoodData.MEALS[item.meal] + " · " + draft.food.name
                    + "\n" + item.caption + " · "
                    + number(draft.food.nutrients.calories * draft.portions) + " 大卡 · " + draft.food.sourceNote);
            conversation.addView(check);
            drafts.add(draft);
            choices.add(check);
        }
        if (skipped > 0) addText("有 " + skipped + " 項未能整理，可補充品名、份量或餐別後重試。", INK);
        if (!drafts.isEmpty()) {
            addText("尚未寫入日記。核對後請點下方「確認加入日記」。", INK);
            confirm.setVisibility(View.VISIBLE);
            confirm.setEnabled(sending.isEmpty());
            confirm.setOnClickListener(view -> {
                if (pending.isEmpty() || !sending.isEmpty()) return;
                List<FoodData.DiaryDraft> selected = new ArrayList<>();
                for (int i = 0; i < choices.size(); i++) if (choices.get(i).isChecked()) selected.add(drafts.get(i));
                if (selected.isEmpty()) {
                    toast("請勾選要加入的紀錄。");
                    return;
                }
                try {
                    data.refresh();
                    data.addDiaryEntries(selected);
                    setSavedDate(selected.get(selected.size() - 1).date.toString());
                    pending = "";
                    history = new JSONArray();
                    notice = "已加入 " + selected.size() + " 項飲食紀錄。";
                    update();
                } catch (JSONException invalid) {
                    toast("無法儲存日記，請再試一次。");
                }
            });
        } else {
            addText("這次尚未加入任何紀錄。", INK);
        }
    }

    private void openVoiceInput() {
        if (recognizer != null) {
            finishVoice("已取消語音輸入。");
            return;
        }
        if (systemVoicePending || !sending.isEmpty()) return;
        if (speech != null) speech.stop();
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            openSystemVoiceInput();
        } else if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            if (askedForMicrophone && !shouldShowRequestPermissionRationale(android.Manifest.permission.RECORD_AUDIO)) {
                openSystemVoiceInput();
                return;
            }
            askedForMicrophone = true;
            requestPermissions(new String[] {android.Manifest.permission.RECORD_AUDIO}, MIC_PERMISSION);
        } else {
            startListening();
        }
    }

    private Intent speechRequest() {
        return new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-TW")
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                .putExtra(RecognizerIntent.EXTRA_PROMPT, "說出今天吃了什麼");
    }

    private void startListening() {
        try {
            SpeechRecognizer session = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer = session;
            partialSpeech = "";
            showVoiceStatus("正在開啟麥克風…");
            updateInputControls();
            session.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle params) {
                    if (active(session)) showVoiceStatus("正在聆聽，請說出餐點和份量。");
                }
                @Override public void onBeginningOfSpeech() {}
                @Override public void onRmsChanged(float rms) {}
                @Override public void onBufferReceived(byte[] bytes) {}
                @Override public void onEndOfSpeech() {
                    if (active(session)) showVoiceStatus("正在轉成文字…");
                }
                @Override public void onError(int error) {
                    if (active(session)) handleVoiceError(error);
                }
                @Override public void onResults(Bundle result) {
                    if (!active(session)) return;
                    String answer = bestTranscript(result == null ? null : result.getStringArrayList(
                            SpeechRecognizer.RESULTS_RECOGNITION));
                    if (answer.isEmpty()) handleVoiceError(SpeechRecognizer.ERROR_NO_MATCH);
                    else {
                        finishVoice("");
                        insertTranscript(answer, false);
                    }
                }
                @Override public void onPartialResults(Bundle result) {
                    if (!active(session) || result == null) return;
                    String answer = bestTranscript(result.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION));
                    if (!answer.isEmpty()) partialSpeech = answer;
                }
                @Override public void onEvent(int type, Bundle params) {}
            });
            voiceHandler.postDelayed(voiceTimeout, 20000);
            session.startListening(speechRequest().putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true));
        } catch (RuntimeException unsupported) {
            finishVoice("");
            openSystemVoiceInput();
        }
    }

    private boolean active(SpeechRecognizer session) {
        return !closed() && recognizer == session;
    }

    private void handleVoiceError(int error) {
        String partial = partialSpeech;
        finishVoice("");
        if (!partial.isEmpty()) {
            insertTranscript(partial, true);
            return;
        }
        switch (error) {
            case SpeechRecognizer.ERROR_CLIENT:
            case SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED:
            case SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE:
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                openSystemVoiceInput();
                break;
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
            case SpeechRecognizer.ERROR_NO_MATCH:
                showVoiceStatus("沒有辨識到文字。請再說一次，或直接打字。");
                break;
            case SpeechRecognizer.ERROR_NETWORK:
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
                showVoiceStatus("語音服務連線失敗。可再試一次，或直接打字。");
                break;
            case SpeechRecognizer.ERROR_AUDIO:
                showVoiceStatus("麥克風暫時無法使用。請確認麥克風權限後再試。");
                break;
            default:
                showVoiceStatus("語音服務暫時無法使用。可再試一次，或直接打字。");
        }
    }

    private void finishVoice(String status) {
        voiceHandler.removeCallbacks(voiceTimeout);
        SpeechRecognizer session = recognizer;
        recognizer = null;
        partialSpeech = "";
        if (session != null) {
            session.cancel();
            session.destroy();
        }
        if (voiceStatus != null) {
            showVoiceStatus(status);
            updateInputControls();
        }
    }

    private void openSystemVoiceInput() {
        systemVoicePending = true;
        showVoiceStatus("正在使用手機語音輸入…");
        updateInputControls();
        try {
            startActivityForResult(speechRequest(), VOICE);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            systemVoicePending = false;
            showVoiceStatus("手機沒有可用的語音輸入服務，可以直接打字。");
            updateInputControls();
        }
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request != MIC_PERMISSION || closed()) return;
        if (results.length > 0 && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            startListening();
        } else {
            showVoiceStatus("尚未允許 FoodLife 使用麥克風。可用打字，或再點語音輸入試用手機的語音服務。");
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent intent) {
        super.onActivityResult(request, result, intent);
        if (request != VOICE || input == null) return;
        systemVoicePending = false;
        updateInputControls();
        if (result != RESULT_OK) {
            showVoiceStatus("已結束語音輸入，可再試一次。");
            return;
        }
        String answer = bestTranscript(intent == null ? null : intent.getStringArrayListExtra(
                RecognizerIntent.EXTRA_RESULTS));
        if (answer.isEmpty()) showVoiceStatus("沒有辨識到文字。請再說一次，或直接打字。");
        else insertTranscript(answer, false);
    }

    private static String bestTranscript(ArrayList<String> matches) {
        if (matches != null) {
            for (String text : matches) {
                if (text != null && !text.trim().isEmpty()) return text.trim();
            }
        }
        return "";
    }

    private void insertTranscript(String answer, boolean partial) {
        String before = input.getText().toString().trim();
        input.setText(before.isEmpty() ? answer : before + "\n" + answer);
        input.setSelection(input.length());
        showVoiceStatus(partial ? "已帶入部分語音結果。請確認內容後點「送出」。"
                : "已帶入語音文字。可修改，確認後點「送出」。");
    }

    private void speakLatest() {
        if (latestReply.isEmpty()) return;
        if (speechReady) {
            speech.speak(latestReply, TextToSpeech.QUEUE_FLUSH, null, "foodlife-chat-reply");
        } else if (speech == null) {
            speech = new TextToSpeech(this, status -> new android.os.Handler(getMainLooper()).post(() -> {
                if (closed() || speech == null) return;
                speechReady = status == TextToSpeech.SUCCESS && speech.setLanguage(TRADITIONAL_CHINESE) >= 0;
                if (speechReady) speakLatest();
                else {
                    speech.shutdown();
                    speech = null;
                    toast("手機目前無法朗讀中文回覆。");
                }
            }));
        }
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("history", history.toString());
        out.putString("pending", pending);
        out.putString("reply", latestReply);
        out.putString("notice", notice);
        out.putString("savedDate", savedDate);
        out.putBoolean("askedForMicrophone", askedForMicrophone);
        out.putBoolean("systemVoicePending", systemVoicePending);
        if (voiceStatus != null && recognizer == null) out.putString("voiceStatus", voiceStatus.getText().toString());
        if (input != null) out.putString("input", sending.isEmpty() ? input.getText().toString() : sending);
    }

    @Override protected void onStop() {
        if (recognizer != null) finishVoice("語音輸入已停止。可再點一次繼續。");
        super.onStop();
    }

    @Override protected void onDestroy() {
        if (recognizer != null) finishVoice("");
        worker.shutdownNow();
        if (speech != null) speech.shutdown();
        super.onDestroy();
    }

    private boolean closed() { return isDestroyed() || isFinishing(); }

    private Button action(LinearLayout parent, String title, Runnable run) {
        Button button = button(title);
        button.setOnClickListener(view -> run.run());
        parent.addView(button, new LinearLayout.LayoutParams(0, -2, 1));
        return button;
    }

    private Button button(String title) {
        Button button = new Button(this);
        button.setText(title);
        button.setAllCaps(false);
        button.setTextColor(DARK);
        return button;
    }

    private LinearLayout column() {
        LinearLayout result = new LinearLayout(this);
        result.setOrientation(LinearLayout.VERTICAL);
        return result;
    }

    private TextView label(String title, int size, int color) {
        TextView view = new TextView(this);
        view.setText(title);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private void addText(String message, int color) {
        TextView text = label(message, 15, color);
        text.setPadding(dp(8), dp(7), dp(8), dp(7));
        if (color == DARK) text.setBackgroundColor(MINT);
        conversation.addView(text);
    }

    private int dp(int size) { return Math.round(size * getResources().getDisplayMetrics().density); }
    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); }

    private static String number(double value) {
        return new DecimalFormat("0.##", DecimalFormatSymbols.getInstance(Locale.TAIWAN)).format(value);
    }
}
