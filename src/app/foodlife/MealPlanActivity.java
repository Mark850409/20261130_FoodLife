package app.foodlife;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MealPlanActivity extends Activity {
    static final String EXTRA_DATE = "date";
    static final String EXTRA_GOAL = "goal";
    static final String EXTRA_FROM_TAB = "from_menu_tab";
    static final String EXTRA_DESTINATION = "destination";
    static final String STORAGE = "meal_plan_reports";
    private static final int PAPER = 0xfff4f7f1, WHITE = 0xfffcfcf8, FOREST = 0xff175c49;
    private static final int INK = 0xff183229, MUTED = 0xff4d6259, MINT = 0xffe4eee6;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M/d（E）", Locale.TAIWAN);
    private static final int MAX_PREFERENCES = 250;

    private static final MealPlanCatalog.Style[] STYLES = MealPlanCatalog.Style.values();
    private final Spinner[] styles = new Spinner[MealPlanAi.MEAL_KEYS.length];
    private final EditText[] keywords = new EditText[MealPlanAi.MEAL_KEYS.length];
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private LocalDate date;
    private SharedPreferences reports;
    private ScrollView scroll;
    private LinearLayout page;
    private LinearLayout result;
    private EditText goalInput;
    private EditText preferencesInput;
    private Button generate;
    private LoadingStatus progress;
    private TextView status;
    private MealPlanAi.Plan currentPlan;

    @Override protected void onCreate(Bundle savedState) {
        super.onCreate(savedState);
        String requestedDate = getIntent().getStringExtra(EXTRA_DATE);
        date = requestedDate == null ? LocalDate.now() : LocalDate.parse(requestedDate);
        reports = getSharedPreferences(STORAGE, MODE_PRIVATE);
        int currentGoal = getIntent().getIntExtra(EXTRA_GOAL, 0);

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(PAPER);
        page = column();
        page.setPadding(dp(16), dp(10), dp(16), dp(20));
        page.setFocusableInTouchMode(true);
        scroll.addView(page);
        LinearLayout root = column();
        root.setBackgroundColor(PAPER);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        boolean fromTab = getIntent().getBooleanExtra(EXTRA_FROM_TAB, false);
        if (fromTab) addNavigation(root);
        setContentView(root);

        Button back = button("‹ 返回", false);
        back.setOnClickListener(view -> finish());
        if (!fromTab) page.addView(back, new LinearLayout.LayoutParams(-2, -2));
        add(page, label("AI 菜單規劃", 25, INK, true), 5);
        add(page, label(date.format(DAY), 15, MUTED, false), 2);

        result = column();
        result.setVisibility(View.GONE);
        add(page, result, 8);
        LinearLayout form = card(WHITE);
        add(page, form, 10);
        add(form, label("每日熱量目標（大卡）", 16, INK, true), 0);
        goalInput = new EditText(this);
        goalInput.setSingleLine(true);
        goalInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        goalInput.setFilters(new InputFilter[] {new InputFilter.LengthFilter(6)});
        goalInput.setContentDescription("每日熱量目標（大卡）");
        goalInput.setHint("輸入你的每日熱量目標");
        goalInput.setText(currentGoal > 0 ? String.valueOf(currentGoal) : "");
        form.addView(goalInput);
        if (currentGoal > 0) add(form, label("已帶入設定的目標，可為這份菜單調整。", 13, MUTED, false), 2);

        add(form, label("三餐想怎麼吃？", 17, INK, true), 12);
        add(form, label("從 FoodLife 食物庫挑選，含你儲存的自訂食物。", 13, MUTED, false), 3);
        for (int meal = 0; meal < styles.length; meal++) addMealOptions(form, meal);

        add(form, label("飲食偏好或避吃食材（選填）", 16, INK, true), 10);
        preferencesInput = new EditText(this);
        preferencesInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        preferencesInput.setMaxLines(3);
        preferencesInput.setFilters(new InputFilter[] {new InputFilter.LengthFilter(MAX_PREFERENCES)});
        preferencesInput.setContentDescription("飲食偏好或避吃食材");
        preferencesInput.setHint("例如 不吃牛、口味清淡");
        form.addView(preferencesInput);
        generate = button("產生三餐菜單", true);
        generate.setOnClickListener(view -> generate());
        add(form, generate, 10);
        progress = new LoadingStatus(this, "正在規劃三餐菜單…", FOREST);
        add(form, progress, 8);
        status = label("", 14, MUTED, false);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(form, status, 4);

        setBusy(false);
        setStatus("");
        restoreReport();
        if (savedState != null) {
            goalInput.setText(savedState.getString("goal", goalInput.getText().toString()));
            preferencesInput.setText(savedState.getString("preferences", ""));
            for (int meal = 0; meal < styles.length; meal++) {
                styles[meal].setSelection(savedState.getInt("style" + meal, 0));
                keywords[meal].setText(savedState.getString("keyword" + meal, ""));
            }
            setStatus(savedState.getBoolean("generating") ? "規劃已中斷，可再次產生菜單。" : savedState.getString("status", ""));
        }
        page.requestFocus();
    }

    private void addNavigation(LinearLayout root) {
        View border = new View(this);
        border.setBackgroundColor(0xffd8e4da);
        root.addView(border, new LinearLayout.LayoutParams(-1, dp(1)));
        LinearLayout tabs = new LinearLayout(this);
        tabs.setPadding(dp(8), dp(6), dp(8), dp(6));
        tabs.setBackgroundColor(WHITE);
        for (int destination : MainActivity.TAB_ORDER) {
            boolean current = destination == MainActivity.MENU_TAB;
            Button tab = button(MainActivity.TABS[destination], current);
            tab.setSelected(current);
            tab.setTextSize(13);
            tab.setPadding(0, 0, 0, 0);
            if (!current) tab.setBackgroundTintList(ColorStateList.valueOf(WHITE));
            tab.setOnClickListener(view -> {
                if (current) return;
                setResult(RESULT_OK, new Intent().putExtra(EXTRA_DESTINATION, destination));
                finish();
            });
            tabs.addView(tab, new LinearLayout.LayoutParams(0, dp(48), 1));
        }
        root.addView(tabs);
    }

    private void addMealOptions(LinearLayout form, int meal) {
        String name = FoodData.MEALS[meal];
        LinearLayout row = new LinearLayout(this);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.addView(label(name, 15, INK, true), new LinearLayout.LayoutParams(dp(58), -2));
        Spinner style = new Spinner(this);
        String[] labels = new String[STYLES.length];
        for (int i = 0; i < STYLES.length; i++) labels[i] = STYLES[i].label;
        ArrayAdapter<String> options = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, labels);
        options.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        style.setAdapter(options);
        style.setContentDescription(name + "用餐方式");
        style.setSelection(styleIndex(reports.getInt("lastStyle" + meal, 0)));
        style.setMinimumHeight(dp(44));
        row.addView(style, new LinearLayout.LayoutParams(0, -2, 1));
        styles[meal] = style;
        add(form, row, 8);

        EditText keyword = new EditText(this);
        keyword.setSingleLine(true);
        keyword.setTextSize(14);
        keyword.setHint(meal == 0 ? "優先找，例如 飯糰（選填）"
                : meal == 1 ? "優先找，例如 便當、超商（選填）" : "優先找，例如 白飯、豆腐（選填）");
        keyword.setContentDescription(name + "優先找的食物或店家");
        keyword.setFilters(new InputFilter[]{new InputFilter.LengthFilter(70)});
        keywords[meal] = keyword;
        form.addView(keyword, new LinearLayout.LayoutParams(-1, -2));
    }

    private static int styleIndex(int index) {
        return index >= 0 && index < STYLES.length ? index : 0;
    }

    private void restoreReport() {
        String saved = reports.getString(date.toString(), null);
        if (saved == null) return;
        try {
            JSONObject snapshot = new JSONObject(saved);
            int goal = snapshot.getInt("goal");
            if (goal < 1 || goal > MealPlanAi.MAX_GOAL) return;
            JSONObject catalog = snapshot.optJSONObject("catalogMenu");
            if (catalog != null) {
                showReport(goal, MealPlanAi.parse(catalog));
                JSONArray options = snapshot.getJSONArray("options");
                for (int meal = 0; meal < styles.length; meal++) {
                    JSONObject selection = options.getJSONObject(meal);
                    styles[meal].setSelection(styleIndex(selection.optInt("style")));
                    keywords[meal].setText(selection.optString("query"));
                }
                goalInput.setText(String.valueOf(goal));
                preferencesInput.setText(snapshot.optString("preferences"));
            } else {
                MealPlanAi.Plan legacy = MealPlanAi.parse(new JSONObject(snapshot.getString("menu")));
                showReport(goal, MealPlanAi.restoreLegacyPortions(legacy, goal));
            }
        } catch (JSONException invalid) {
            setStatus("無法讀取這一天的菜單，可以重新產生。");
        }
    }

    private void generate() {
        if (!generate.isEnabled()) return;
        int goal;
        try {
            goal = Integer.parseInt(goalInput.getText().toString().trim());
        } catch (NumberFormatException invalid) {
            goal = 0;
        }
        if (goal < 1 || goal > MealPlanAi.MAX_GOAL) {
            goalInput.setError("請輸入 1 到 100,000 大卡的整數");
            goalInput.requestFocus();
            return;
        }
        if (!PhotoAiSettings.isConfigured(this)) {
            PhotoAiSettings.edit(this, "AI 服務設定", "菜單規劃會將熱量目標、飲食偏好與各餐候選食物交給你設定的 AI 服務。",
                    () -> setStatus("設定已更新，可再點「產生三餐菜單」。"));
            return;
        }
        final int target = goal;
        final String preferences = preferencesInput.getText().toString().trim();
        MealPlanCatalog.Style[] selectedStyles = new MealPlanCatalog.Style[styles.length];
        String[] queries = new String[keywords.length];
        for (int meal = 0; meal < styles.length; meal++) {
            selectedStyles[meal] = STYLES[styles[meal].getSelectedItemPosition()];
            queries[meal] = keywords[meal].getText().toString().trim();
            if (queries[meal].matches("[,，、\\s]*")) queries[meal] = "";
        }
        MealPlanAi.Plan previous = currentPlan;
        ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                .hideSoftInputFromWindow(goalInput.getWindowToken(), 0);
        page.requestFocus();
        setStatus("");
        setBusy(true);
        worker.execute(() -> {
            try {
                FoodData foodData = new FoodData(this);
                List<List<MealPlanCatalog.Choice>> choices = new ArrayList<>();
                Random random = new Random();
                JSONArray options = new JSONArray();
                for (int meal = 0; meal < styles.length; meal++) {
                    List<MealPlanCatalog.Choice> candidates = MealPlanCatalog.shortlist(foodData, meal,
                            selectedStyles[meal], queries[meal], MealPlanSelection.previousIds(previous, meal), random);
                    if (candidates.isEmpty()) {
                        String message = queries[meal].isEmpty()
                                ? "找不到可用食物。請新增自訂食物或換個用餐方式。"
                                : "找不到符合關鍵字的食物。請改用食品名稱、店家，或清空關鍵字。";
                        fail(FoodData.MEALS[meal] + "：" + message);
                        return;
                    }
                    choices.add(candidates);
                    options.put(new JSONObject().put("style", selectedStyles[meal].ordinal()).put("query", queries[meal]));
                }
                PhotoAiSettings.Config config = PhotoAiSettings.read(this);
                if (config == null) throw new IOException("Missing configuration");
                MealPlanAi.Plan plan = MealPlanSelection.generate(config, target, preferences, selectedStyles,
                        choices, previous);
                String snapshot = new JSONObject().put("goal", target).put("catalogMenu", MealPlanAi.snapshot(plan))
                        .put("options", options).put("preferences", preferences).toString();
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    SharedPreferences.Editor editor = reports.edit().putString(date.toString(), snapshot);
                    for (int meal = 0; meal < styles.length; meal++) {
                        editor.putInt("lastStyle" + meal, selectedStyles[meal].ordinal());
                    }
                    editor.apply();
                    showReport(target, plan);
                    setBusy(false);
                    scroll.post(() -> scroll.smoothScrollTo(0, 0));
                });
            } catch (MealPhotoAi.ServiceError error) {
                fail(error.displayMenuMessage());
            } catch (IOException | JSONException | GeneralSecurityException | RuntimeException error) {
                fail("暫時無法取得完整的三餐菜單。輸入內容已保留，可再試一次。");
            }
        });
    }

    private void showReport(int goal, MealPlanAi.Plan plan) {
        currentPlan = plan;
        result.removeAllViews();
        result.setVisibility(View.VISIBLE);
        LinearLayout summary = card(FOREST);
        add(summary, label("三餐菜單報告", 17, Color.WHITE, true), 0);
        add(summary, label("約 " + number(plan.calories) + " 大卡", 25, Color.WHITE, true), 3);
        String comparison = comparison(goal, plan.calories);
        add(summary, label(comparison, 14, MINT, false), 3);
        add(result, summary, 0);

        for (MealPlanAi.Meal meal : plan.meals) {
            LinearLayout mealCard = card(WHITE);
            add(mealCard, label(mealHeading(meal), 16, INK, true), 0);
            for (MealPlanAi.Food item : meal.foods) {
                add(mealCard, label(foodLine(item), 14, INK, false), 3);
            }
            add(result, mealCard, 6);
        }
        add(result, label(reportNote(plan), 13, MUTED, false), 6);
        Button share = button("分享菜單報告", false);
        share.setOnClickListener(view -> shareReport(comparison, plan));
        add(result, share, 5);
        generate.setText("重新產生菜單");
    }

    private void shareReport(String comparison, MealPlanAi.Plan plan) {
        StringBuilder text = new StringBuilder(date.format(DAY)).append(" 三餐菜單報告\n")
                .append("全日約 ").append(number(plan.calories)).append(" 大卡\n").append(comparison);
        for (MealPlanAi.Meal meal : plan.meals) {
            text.append("\n\n").append(mealHeading(meal));
            for (MealPlanAi.Food item : meal.foods) text.append('\n').append(foodLine(item));
        }
        text.append("\n\n").append(reportNote(plan));
        Intent share = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text.toString());
        startActivity(Intent.createChooser(share, "分享菜單報告"));
    }

    private static String comparison(int goal, int calories) {
        int delta = calories - goal;
        String difference = delta == 0 ? "符合目標"
                : (delta > 0 ? "高於目標 " : "低於目標 ") + number(Math.abs(delta)) + " 大卡";
        return "目標 " + number(goal) + " 大卡　·　" + difference;
    }

    private static String mealHeading(MealPlanAi.Meal meal) {
        String style = meal.style.isEmpty() ? "" : " · " + meal.style;
        return meal.name + style + "　約 " + number(meal.calories) + " 大卡";
    }

    private static String foodLine(MealPlanAi.Food item) {
        String source = item.source.isEmpty() ? "" : " · " + item.source;
        return item.name + source + "　" + item.portion + " · " + number(item.kcal) + " 大卡";
    }

    private static String reportNote(MealPlanAi.Plan plan) {
        return plan.meals.get(0).style.isEmpty() ? "份量與熱量為 AI 估算，實際數值會隨食材與做法改變。"
                : "依 FoodLife 資料庫的份量換算熱量。自煮食材請依資料標示秤重。";
    }

    private void fail(String message) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            setBusy(false);
            setStatus(message);
        });
    }

    private void setBusy(boolean busy) {
        generate.setEnabled(!busy);
        goalInput.setEnabled(!busy);
        preferencesInput.setEnabled(!busy);
        for (int meal = 0; meal < styles.length; meal++) {
            styles[meal].setEnabled(!busy);
            keywords[meal].setEnabled(!busy);
        }
        progress.setVisibility(busy ? View.VISIBLE : View.GONE);
    }

    private void setStatus(String message) {
        status.setText(message);
        status.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("goal", goalInput.getText().toString());
        out.putString("preferences", preferencesInput.getText().toString());
        out.putString("status", status.getText().toString());
        out.putBoolean("generating", !generate.isEnabled());
        for (int meal = 0; meal < styles.length; meal++) {
            out.putInt("style" + meal, styles[meal].getSelectedItemPosition());
            out.putString("keyword" + meal, keywords[meal].getText().toString());
        }
    }

    @Override protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout card(int color) {
        LinearLayout card = column();
        card.setPadding(dp(12), dp(9), dp(12), dp(9));
        GradientDrawable surface = new GradientDrawable();
        surface.setColor(color);
        surface.setCornerRadius(dp(16));
        card.setBackground(surface);
        return card;
    }

    private TextView label(String text, int size, int color, boolean bold) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(size);
        label.setTextColor(color);
        if (bold) label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return label;
    }

    private Button button(String text, boolean primary) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextColor(primary ? Color.WHITE : FOREST);
        button.setBackgroundTintList(ColorStateList.valueOf(primary ? FOREST : MINT));
        return button;
    }

    private void add(LinearLayout parent, View child, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        parent.addView(child, params);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static String number(int value) {
        return NumberFormat.getIntegerInstance(Locale.TAIWAN).format(value);
    }
}
