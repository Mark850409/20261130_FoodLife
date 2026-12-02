package app.foodlife;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.SpeechRecognizer;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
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
import java.time.format.DateTimeFormatter;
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
    private static final int WHITE = 0xfffcfcf8, MUTED = 0xff52665b, LINE = 0xffd8e4da;
    private static final DateTimeFormatter DISPLAY_DATE = DateTimeFormatter.ofPattern("M/d（E）", TRADITIONAL_CHINESE);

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
        root.setBackgroundColor(PAPER);
        root.setFocusableInTouchMode(true);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(12), dp(8), dp(12), dp(8));
        Button back = button("‹ 返回");
        back.setOnClickListener(view -> finish());
        top.addView(back, new LinearLayout.LayoutParams(-2, dp(44)));
        LinearLayout title = column();
        title.setPadding(dp(10), 0, dp(4), 0);
        title.addView(heading("AI 飲食助理", 20));
        title.addView(label(journalDate.format(DISPLAY_DATE) + " 的日記", 12, MUTED));
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        read = button("朗讀回覆");
        read.setTextSize(12);
        read.setOnClickListener(view -> speakLatest());
        top.addView(read, new LinearLayout.LayoutParams(-2, dp(44)));
        root.addView(top);
        addDivider(root);

        scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setFillViewport(true);
        conversation = column();
        conversation.setPadding(dp(16), dp(15), dp(16), dp(15));
        scroll.addView(conversation);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        addDivider(root);
        LinearLayout composer = column();
        composer.setBackgroundColor(WHITE);
        composer.setPadding(dp(14), dp(8), dp(14), dp(10));
        progress = new LoadingStatus(this, "正在整理飲食紀錄…", DARK);
        composer.addView(progress);
        confirm = button("確認加入日記");
        applyPrimaryStyle(confirm);
        add(composer, confirm, 0);

        input = new EditText(this);
        input.setHint("輸入餐點、份量和餐別…");
        input.setContentDescription("輸入飲食訊息");
        input.setTextColor(INK);
        input.setHintTextColor(MUTED);
        input.setTextSize(16);
        input.setPadding(dp(13), dp(10), dp(13), dp(10));
        input.setMinimumHeight(dp(48));
        input.setBackground(surface(PAPER, LINE, 17));
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMaxLines(4);
        input.setFilters(new InputFilter[] {new InputFilter.LengthFilter(1600)});
        if (state != null) input.setText(state.getString("input", ""));
        add(composer, input, 5);
        voiceStatus = label("", 13, DARK);
        voiceStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(composer, voiceStatus, 5);
        showVoiceStatus(state == null ? "" : state.getString("voiceStatus", ""));

        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        voice = button("語音輸入");
        voice.setOnClickListener(view -> openVoiceInput());
        actions.addView(voice, new LinearLayout.LayoutParams(-2, dp(44)));
        actions.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        send = button("送出");
        send.setMinWidth(dp(82));
        applyPrimaryStyle(send);
        send.setOnClickListener(view -> sendMessage());
        actions.addView(send, new LinearLayout.LayoutParams(-2, dp(44)));
        add(composer, actions, 7);
        root.addView(composer);

        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {
                updateInputControls();
            }
            @Override public void afterTextChanged(Editable value) {}
        });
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
        if (history.length() == 0 && pending.isEmpty() && sending.isEmpty() && savedDate == null) {
            showWelcome();
        }
        for (int i = 0; i < history.length(); i++) {
            JSONObject turn = history.optJSONObject(i);
            if (turn == null) continue;
            boolean user = "user".equals(turn.optString("role"));
            addBubble(turn.optString("content"), user);
        }
        if (!sending.isEmpty()) addBubble(sending, true);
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
        scroll.post(() -> scroll.scrollTo(0, conversation.getHeight()));
    }

    private void updateInputControls() {
        boolean idle = sending.isEmpty();
        boolean voiceBusy = recognizer != null || systemVoicePending;
        progress.setVisibility(idle ? View.GONE : View.VISIBLE);
        send.setEnabled(idle && !voiceBusy && !input.getText().toString().trim().isEmpty());
        send.setAlpha(send.isEnabled() ? 1f : 0.46f);
        voice.setEnabled(idle && !systemVoicePending);
        voice.setText(recognizer == null ? "語音輸入" : "取消聆聽");
        input.setEnabled(idle && !voiceBusy);
        read.setVisibility(latestReply.isEmpty() ? View.GONE : View.VISIBLE);
        read.setEnabled(idle && !voiceBusy);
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
        LinearLayout draftCard = column();
        draftCard.setPadding(dp(13), dp(12), dp(13), dp(12));
        draftCard.setBackground(surface(WHITE, LINE, 17));
        for (MealChatAi.Item item : answer.items) {
            FoodData.DiaryDraft draft = item.resolve(foods, ingredients);
            if (draft == null) {
                skipped++;
                continue;
            }
            CheckBox check = new CheckBox(this);
            check.setTextColor(INK);
            check.setTextSize(14);
            check.setMinHeight(dp(56));
            check.setButtonTintList(ColorStateList.valueOf(DARK));
            check.setPadding(0, dp(4), 0, dp(4));
            check.setChecked(true);
            check.setText(draft.food.name + " · " + FoodData.MEALS[item.meal]
                    + "\n" + item.date + " · " + item.caption + " · "
                    + number(draft.food.nutrients.calories * draft.portions) + " 大卡 · " + draft.food.sourceNote);
            if (draftCard.getChildCount() > 0) addDivider(draftCard);
            draftCard.addView(check);
            drafts.add(draft);
            choices.add(check);
        }
        if (skipped > 0) addText("有 " + skipped + " 項未能整理，可補充品名、份量或餐別後重試。", INK);
        if (!drafts.isEmpty()) {
            draftCard.addView(heading("確認飲食清單", 17), 0);
            add(conversation, draftCard, 11);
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

    private void showWelcome() {
        LinearLayout welcome = column();
        welcome.setPadding(dp(16), dp(14), dp(16), dp(14));
        welcome.setBackground(surface(WHITE, LINE, 18));
        welcome.addView(heading("今天吃了什麼？", 22));
        add(welcome, label("用語音或文字告訴我餐點和份量，我會整理成可確認的日記清單。", 14, MUTED), 6);
        Button example = button("早餐喝了 1 杯無糖豆漿");
        example.setOnClickListener(view -> {
            input.setText(example.getText());
            input.setSelection(input.length());
            input.requestFocus();
        });
        add(welcome, example, 11);
        add(conversation, welcome, 0);
    }

    private void addBubble(String message, boolean user) {
        LinearLayout row = new LinearLayout(this);
        TextView bubble = label(message, 16, user ? Color.WHITE : INK);
        bubble.setContentDescription((user ? "你：" : "助理：") + message);
        bubble.setPadding(dp(13), dp(10), dp(13), dp(10));
        bubble.setLineSpacing(dp(2), 1f);
        bubble.setBackground(surface(user ? DARK : WHITE, user ? Color.TRANSPARENT : LINE, 17));
        View margin = new View(this);
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(0, 1, 0.12f);
        LinearLayout.LayoutParams content = new LinearLayout.LayoutParams(0, -2, 0.88f);
        if (user) row.addView(margin, gap);
        row.addView(bubble, content);
        if (!user) row.addView(margin, gap);
        add(conversation, row, 8);
    }

    private Button button(String title) {
        Button button = new Button(this);
        button.setText(title);
        button.setAllCaps(false);
        button.setTextColor(DARK);
        button.setTextSize(14);
        button.setPadding(dp(12), 0, dp(12), 0);
        button.setBackground(touch(MINT));
        button.setStateListAnimator(null);
        return button;
    }

    private void applyPrimaryStyle(Button button) {
        button.setTextColor(Color.WHITE);
        button.setBackground(touch(DARK));
    }

    private RippleDrawable touch(int color) {
        return new RippleDrawable(ColorStateList.valueOf(0x30000000), surface(color, Color.TRANSPARENT, 13), null);
    }

    private GradientDrawable surface(int fill, int stroke, int radius) {
        GradientDrawable view = new GradientDrawable();
        view.setColor(fill);
        view.setCornerRadius(dp(radius));
        if (stroke != Color.TRANSPARENT) view.setStroke(dp(1), stroke);
        return view;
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

    private TextView heading(String title, int size) {
        TextView heading = label(title, size, INK);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return heading;
    }

    private void addText(String message, int color) {
        TextView text = label(message, 13, color == DARK ? DARK : MUTED);
        text.setPadding(dp(10), dp(8), dp(10), dp(8));
        text.setBackground(surface(MINT, Color.TRANSPARENT, 11));
        add(conversation, text, 8);
    }

    private void addDivider(LinearLayout parent) {
        View line = new View(this);
        line.setBackgroundColor(LINE);
        parent.addView(line, new LinearLayout.LayoutParams(-1, dp(1)));
    }

    private void add(LinearLayout parent, View child, int topMargin) {
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, -2);
        layout.topMargin = dp(topMargin);
        parent.addView(child, layout);
    }

    private int dp(int size) { return Math.round(size * getResources().getDisplayMetrics().density); }
    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); }

    private static String number(double value) {
        return new DecimalFormat("0.##", DecimalFormatSymbols.getInstance(Locale.TAIWAN)).format(value);
    }
}
