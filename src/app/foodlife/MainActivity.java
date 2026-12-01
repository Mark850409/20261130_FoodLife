package app.foodlife;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.content.ActivityNotFoundException;
import android.net.Uri;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.Locale;
import java.util.UUID;

public final class MainActivity extends Activity {
    private static final int PAPER = 0xfff4f7f1;
    private static final int WHITE = 0xfffdfdf9;
    private static final int INK = 0xff182a24;
    private static final int MUTED = 0xff50635b;
    private static final int FOREST = 0xff175c49;
    private static final int DARK = 0xff143f33;
    private static final int MINT = 0xffe4eee6;
    private static final int CITRUS = 0xffeaf4c7;
    private static final int LINE = 0xffd8e4da;
    private static final int RUST = 0xff9c392e;
    private static final int AMBER = 0xffffedc2;
    private static final int AMBER_INK = 0xff704a0a;
    private static final String[] TABS = {"日記", "找食物", "體重", "設定", "報表"};
    private static final int[] TAB_ORDER = {0, 1, 4, 2, 3};
    private static final String[] REPORT_PRESETS = {"本週", "本月", "近 7 天", "近 30 天"};
    private static final DateTimeFormatter REPORT_DATE = DateTimeFormatter.ofPattern("yyyy/M/d", Locale.TAIWAN);
    private static final int FOOD_PAGE_SIZE = 20;
    private static final int FAMILY_HEALTH_BOXES = -2;
    private static final int PHOTO_MEAL_REQUEST = 410;
    private static final int EXPORT_REPORT_REQUEST = 411;
    private static final int[] FOOD_CHANNEL_ORDER = {0, 1, 2, 3, 4, 7, 8, 5, 6};
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("M/d（EEE）", Locale.TAIWAN);
    private static final DateTimeFormatter FULL_DATE = DateTimeFormatter.ofPattern("yyyy/M/d（EEE）", Locale.TAIWAN);

    private FoodData data;
    private List<FoodData.Food> foods;
    private int tab;
    private int defaultMeal;
    private int foodChannel = FoodData.ALL;
    private int foodGroup = -1;
    private String foodBrand = "";
    private int visibleFoodCount = FOOD_PAGE_SIZE;
    private final Button[] channelButtons = new Button[FoodData.CHANNELS.length];
    private LinearLayout foodFacets;
    private LocalDate journalDate;
    private LocalDate lastToday;
    private int reportPreset = Report.SEVEN;
    private Report.Range reportRange;
    private Report.Range pendingExport;
    private static final class ExportStatus {
        boolean running;
        String message = "";
        Runnable changed;
    }

    private ExportStatus exportStatus;
    private Button exportButton;
    private LoadingStatus exportProgress;
    private TextView exportFeedback;
    private String search = "";
    private LinearLayout foodResults;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Object retained = getLastNonConfigurationInstance();
        exportStatus = retained instanceof ExportStatus ? (ExportStatus) retained : new ExportStatus();
        exportStatus.changed = this::updateExportUi;
        try {
            data = new FoodData(this);
        } catch (JSONException invalid) {
            setContentView(label("無法讀取手機中的飲食紀錄。", 17, INK, false));
            return;
        }
        foods = data.foods();
        lastToday = LocalDate.now();
        journalDate = lastToday;
        reportRange = Report.Range.current(reportPreset, lastToday);
        if (state != null) {
            tab = state.getInt("tab");
            defaultMeal = state.getInt("meal");
            foodChannel = state.getInt("foodChannel", FoodData.ALL);
            foodGroup = state.getInt("foodGroup", -1);
            foodBrand = state.getString("foodBrand", "");
            search = state.getString("search", "");
            journalDate = LocalDate.parse(state.getString("date", journalDate.toString()));
            if (state.containsKey("reportStart")) {
                reportPreset = state.getInt("reportPreset", Report.SEVEN);
                reportRange = new Report.Range(LocalDate.parse(state.getString("reportStart")),
                        LocalDate.parse(state.getString("reportEnd")));
            }
            if (state.containsKey("exportStart")) {
                pendingExport = new Report.Range(LocalDate.parse(state.getString("exportStart")),
                        LocalDate.parse(state.getString("exportEnd")));
            }
        }
        show();
    }

    @Override protected void onResume() {
        super.onResume();
        LocalDate today = LocalDate.now();
        if (lastToday != null && !lastToday.equals(today)) {
            boolean wasToday = journalDate.equals(lastToday);
            if (reportPreset != Report.CUSTOM) {
                Report.Range previous = Report.Range.current(reportPreset, lastToday);
                if (reportRange.start.equals(previous.start) && reportRange.end.equals(previous.end)) {
                    reportRange = Report.Range.current(reportPreset, today);
                }
            }
            lastToday = today;
            if (wasToday) {
                journalDate = today;
            }
            if (wasToday || tab == 4) {
                show();
            }
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (journalDate != null) {
            state.putInt("tab", tab);
            state.putInt("meal", defaultMeal);
            state.putInt("foodChannel", foodChannel);
            state.putInt("foodGroup", foodGroup);
            state.putString("foodBrand", foodBrand);
            state.putString("search", search);
            state.putString("date", journalDate.toString());
            state.putInt("reportPreset", reportPreset);
            state.putString("reportStart", reportRange.start.toString());
            state.putString("reportEnd", reportRange.end.toString());
            if (pendingExport != null) {
                state.putString("exportStart", pendingExport.start.toString());
                state.putString("exportEnd", pendingExport.end.toString());
            }
        }
    }

    private void open(int next) {
        hideKeyboard();
        tab = next;
        show();
    }

    @Override public Object onRetainNonConfigurationInstance() {
        return exportStatus;
    }

    @Override protected void onDestroy() {
        if (exportStatus != null) exportStatus.changed = null;
        super.onDestroy();
    }

    private void show() {
        exportButton = null;
        exportProgress = null;
        exportFeedback = null;
        LinearLayout root = column();
        root.setBackgroundColor(PAPER);
        root.setFocusableInTouchMode(true);
        LinearLayout header = row();
        header.setPadding(dp(17), dp(13), dp(17), dp(11));
        ImageView icon = new ImageView(this);
        int iconId = getResources().getIdentifier("foodlife", "drawable", getPackageName());
        icon.setImageResource(iconId);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        header.addView(icon, new LinearLayout.LayoutParams(dp(43), dp(43)));
        LinearLayout brand = column();
        brand.setPadding(dp(9), 0, 0, 0);
        brand.addView(label("食刻健康 FoodLife", 20, INK, true));
        header.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(header);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        LinearLayout outer = column();
        outer.setGravity(Gravity.CENTER_HORIZONTAL);
        outer.setPadding(dp(17), dp(2), dp(17), dp(16));
        LinearLayout page = column();
        outer.addView(page, new LinearLayout.LayoutParams(-1, -2));
        outer.addOnLayoutChangeListener((v, left, top, right, bottom, a, b, c, d) -> {
            int width = right - left - dp(34) > dp(620) ? dp(620) : -1;
            if (page.getLayoutParams().width != width) {
                page.getLayoutParams().width = width;
                page.requestLayout();
            }
        });
        scroll.addView(outer);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        View topBorder = new View(this);
        topBorder.setBackgroundColor(LINE);
        root.addView(topBorder, new LinearLayout.LayoutParams(-1, dp(1)));
        LinearLayout nav = row();
        nav.setPadding(dp(8), dp(6), dp(8), dp(6));
        nav.setBackgroundColor(WHITE);
        for (int i : TAB_ORDER) {
            int destination = i;
            Button button = button(TABS[i], i == tab ? MINT : WHITE, i == tab ? FOREST : MUTED);
            button.setSelected(i == tab);
            button.setOnClickListener(view -> open(destination));
            nav.addView(button, new LinearLayout.LayoutParams(0, -2, 1));
        }
        root.addView(nav);
        if (tab == 0) {
            journal(page);
        } else if (tab == 1) {
            findFood(page);
        } else if (tab == 2) {
            weight(page);
        } else if (tab == 4) {
            report(page);
        } else {
            settings(page);
        }
        setContentView(root);
        root.requestFocus();
    }

    private void report(LinearLayout page) {
        LinearLayout headingRow = row();
        headingRow.addView(heading("統計報表", 27), new LinearLayout.LayoutParams(0, -2, 1));
        exportButton = button("匯出 Excel", MINT, FOREST);
        exportButton.setOnClickListener(view -> chooseReportFile());
        headingRow.addView(exportButton);
        add(page, headingRow, 3);
        exportProgress = new LoadingStatus(this, "正在匯出 Excel 報表…", FOREST);
        exportFeedback = label("", 14, MUTED, false);
        exportFeedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(page, exportProgress, 7);
        add(page, exportFeedback, 7);
        updateExportUi();
        LinearLayout shortcuts = row();
        for (int i = 0; i < REPORT_PRESETS.length; i++) {
            int preset = i;
            boolean active = preset == reportPreset;
            Button shortcut = button(REPORT_PRESETS[i], active ? FOREST : WHITE, active ? Color.WHITE : FOREST);
            shortcut.setSelected(active);
            shortcut.setPadding(dp(2), dp(6), dp(2), dp(6));
            shortcut.setOnClickListener(view -> selectReport(preset, Report.Range.current(preset, LocalDate.now())));
            LinearLayout.LayoutParams slot = new LinearLayout.LayoutParams(0, -2, 1);
            if (i > 0) {
                slot.setMarginStart(dp(6));
            }
            shortcuts.addView(shortcut, slot);
        }
        add(page, shortcuts, 10);

        LinearLayout period = row();
        Button before = button("‹", MINT, FOREST);
        before.setTextSize(23);
        before.setContentDescription("上一個週期");
        before.setOnClickListener(view -> selectReport(reportPreset, reportRange.shift(reportPreset, -1)));
        period.addView(before, new LinearLayout.LayoutParams(dp(44), -2));
        Button dates = button(reportRange.start.format(REPORT_DATE) + " ~ " + reportRange.end.format(REPORT_DATE)
                + "\n自訂日期", WHITE, INK);
        dates.setOnClickListener(view -> selectCustomDates());
        period.addView(dates, new LinearLayout.LayoutParams(0, -2, 1));
        Button after = button("›", MINT, FOREST);
        after.setTextSize(23);
        after.setContentDescription("下一個週期");
        after.setOnClickListener(view -> selectReport(reportPreset, reportRange.shift(reportPreset, 1)));
        period.addView(after, new LinearLayout.LayoutParams(dp(44), -2));
        add(page, period, 8);

        Report report = new Report(reportRange, data.entries(), data.caloriesGoal());
        add(page, reportSummary(report), 11);
        if (report.recordedDays == 0) {
            LinearLayout empty = panel(WHITE, LINE);
            empty.addView(heading("此區間尚無飲食紀錄", 19));
            add(empty, label("記錄餐點後，就能查看每日熱量與各餐分佈。", 14, MUTED, false), 6);
            Button record = button("立即記錄", FOREST, Color.WHITE);
            record.setOnClickListener(view -> {
                journalDate = LocalDate.now();
                defaultMeal = 0;
                foodChannel = FoodData.ALL;
                foodGroup = -1;
                foodBrand = "";
                search = "";
                open(1);
            });
            add(empty, record, 13);
            add(page, empty, 11);
            return;
        }
        add(page, reportTrend(report), 13);
        add(page, reportDistribution(report), 13);
    }

    private void updateExportUi() {
        if (exportButton == null) return;
        exportButton.setEnabled(!exportStatus.running && pendingExport == null);
        exportProgress.setVisibility(exportStatus.running ? View.VISIBLE : View.GONE);
        exportFeedback.setText(exportStatus.message);
        exportFeedback.setVisibility(exportStatus.message.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void chooseReportFile() {
        if (exportStatus.running || pendingExport != null) {
            toast("正在處理前一次報表匯出。");
            return;
        }
        Report.Range range = reportRange;
        String filename = "FoodLife_" + range.start + "_" + range.end + ".xlsx";
        Intent picker = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(ReportWorkbook.MIME).putExtra(Intent.EXTRA_TITLE, filename);
        pendingExport = range;
        exportStatus.message = "";
        updateExportUi();
        try {
            startActivityForResult(picker, EXPORT_REPORT_REQUEST);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            pendingExport = null;
            exportStatus.message = "無法開啟檔案儲存工具。";
            updateExportUi();
        }
    }

    private void exportReport(Uri destination, Report.Range range) {
        ExportStatus status = exportStatus;
        status.running = true;
        status.message = "";
        updateExportUi();
        JSONArray entries = new JSONArray();
        JSONArray source = data.entries();
        for (int i = 0; i < source.length(); i++) entries.put(source.opt(i));
        int goal = data.caloriesGoal();
        Context app = getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            File temporary = null;
            boolean success = false;
            try {
                Report snapshot = new Report(range, entries, goal);
                temporary = File.createTempFile("foodlife-report-", ".xlsx", app.getCacheDir());
                ReportWorkbook.write(new FileOutputStream(temporary), snapshot);
                try (FileInputStream input = new FileInputStream(temporary);
                     OutputStream output = app.getContentResolver().openOutputStream(destination, "wt")) {
                    if (output == null) throw new IOException("No output stream for selected document");
                    byte[] buffer = new byte[16384];
                    int size;
                    while ((size = input.read(buffer)) != -1) {
                        output.write(buffer, 0, size);
                    }
                }
                success = true;
            } catch (IOException | RuntimeException failure) {
                android.util.Log.w("FoodLife", "Could not export the meal report", failure);
            } finally {
                if (temporary != null) temporary.delete();
                String message = success ? "Excel 報表已儲存" : "無法儲存 Excel，請重新選擇儲存位置。";
                main.post(() -> {
                    status.running = false;
                    status.message = message;
                    if (status.changed != null) status.changed.run();
                    Toast.makeText(app, message, Toast.LENGTH_SHORT).show();
                });
            }
        }, "foodlife-workbook").start();
    }

    private void selectReport(int preset, Report.Range range) {
        reportPreset = preset;
        reportRange = range;
        show();
    }

    private void selectCustomDates() {
        LinearLayout fields = form();
        LocalDate[] selected = {reportRange.start, reportRange.end};
        Button start = button(selected[0].format(REPORT_DATE), MINT, FOREST);
        Button end = button(selected[1].format(REPORT_DATE), MINT, FOREST);
        appendField(fields, "起始日", start);
        appendField(fields, "結束日", end);
        TextView message = label("每次最多查詢 90 天（含起訖日）。", 14, MUTED, false);
        add(fields, message, 10);
        start.setOnClickListener(view -> chooseDate(selected[0], day -> {
            selected[0] = day;
            start.setText(day.format(REPORT_DATE));
        }));
        end.setOnClickListener(view -> chooseDate(selected[1], day -> {
            selected[1] = day;
            end.setText(day.format(REPORT_DATE));
        }));
        AlertDialog apply = dialog("自訂日期區間", fields, "套用區間");
        apply.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            Report.Range range;
            try {
                range = new Report.Range(selected[0], selected[1]);
            } catch (IllegalArgumentException invalid) {
                message.setTextColor(RUST);
                message.setText(selected[0].isAfter(selected[1])
                        ? "結束日須在起始日當天或之後。" : "日期區間不可超過 90 天。");
                return;
            }
            apply.dismiss();
            selectReport(Report.CUSTOM, range);
        });
    }

    private View reportSummary(Report report) {
        LinearLayout summary = panel(DARK, Color.TRANSPARENT);
        LinearLayout values = row();
        values.setGravity(Gravity.TOP);
        LinearLayout average = column();
        average.addView(label("區間日均熱量", 14, CITRUS, true));
        add(average, label(report.recordedDays > 0 ? number(report.dailyAverage(report.total)) + " 大卡" : "—",
                22, Color.WHITE, true), 4);
        add(average, label("有紀錄 " + report.recordedDays + " / " + report.days.length + " 天", 13, CITRUS, false), 4);
        values.addView(average, new LinearLayout.LayoutParams(0, -2, 1));

        LinearLayout goal = column();
        goal.setPadding(dp(9), 0, 0, 0);
        goal.addView(label("目標達成率", 14, CITRUS, true));
        add(goal, label(report.goal > 0 ? number(100.0 * report.goalDays / report.days.length) + "%" : "尚未設定",
                22, Color.WHITE, true), 4);
        add(goal, label(report.goal > 0 ? report.goalDays + " / " + report.days.length + " 天達標" : "可到設定輸入熱量目標",
                13, CITRUS, false), 4);
        values.addView(goal, new LinearLayout.LayoutParams(0, -2, 1));
        summary.addView(values);
        add(summary, label("日均熱量僅計有紀錄的天數。", 12, CITRUS, false), 9);
        if (report.goal > 0) {
            add(summary, label("有紀錄且不超過目前目標即達標，分母為區間所有天數。", 12, CITRUS, false), 3);
        }
        return summary;
    }

    private View reportTrend(Report report) {
        LinearLayout trend = panel(WHITE, LINE);
        trend.addView(heading("每日熱量趨勢", 19));
        if (report.goal > 0) {
            add(trend, label("虛線為每日目標 " + number(report.goal) + " 大卡。", 13, MUTED, false), 5);
        }
        add(trend, label("點選日期查看各餐熱量。灰點和斷線代表無紀錄。", 13, MUTED, false), 4);
        int initial = report.days.length - 1;
        while (!report.days[initial].recorded && initial > 0) {
            initial--;
        }
        int[] selected = {initial};
        TextView detail = label("", 14, INK, false);
        LinearLayout navigation = row();
        Button previous = button("‹", MINT, FOREST);
        previous.setContentDescription("查看前一日明細");
        TextView date = label("", 15, INK, true);
        date.setGravity(Gravity.CENTER);
        date.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        Button next = button("›", MINT, FOREST);
        next.setContentDescription("查看後一日明細");
        ReportChart chart = new ReportChart(this, report, initial, index -> {
            selected[0] = index;
            updateReportDetail(report, index, date, detail, previous, next);
        });
        LinearLayout.LayoutParams chartSize = new LinearLayout.LayoutParams(-1, dp(210));
        chartSize.topMargin = dp(9);
        trend.addView(chart, chartSize);
        ReportChart.Selection select = index -> {
            selected[0] = index;
            chart.showSelection(index);
            updateReportDetail(report, index, date, detail, previous, next);
        };
        previous.setOnClickListener(view -> select.select(selected[0] - 1));
        next.setOnClickListener(view -> select.select(selected[0] + 1));
        navigation.addView(previous, new LinearLayout.LayoutParams(dp(46), -2));
        navigation.addView(date, new LinearLayout.LayoutParams(0, -2, 1));
        navigation.addView(next, new LinearLayout.LayoutParams(dp(46), -2));
        add(trend, navigation, 3);
        detail.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(trend, detail, 8);
        updateReportDetail(report, initial, date, detail, previous, next);
        return trend;
    }

    private void updateReportDetail(Report report, int index, TextView date, TextView detail, Button previous, Button next) {
        Report.Day day = report.days[index];
        date.setText(day.date.format(REPORT_DATE));
        previous.setEnabled(index > 0);
        next.setEnabled(index < report.days.length - 1);
        previous.setAlpha(previous.isEnabled() ? 1 : 0.45f);
        next.setAlpha(next.isEnabled() ? 1 : 0.45f);
        if (!day.recorded) {
            detail.setText("此日未記錄飲食");
            return;
        }
        detail.setText("合計 " + number(day.total) + " 大卡\n"
                + "早餐 " + number(day.meals[0]) + " · 午餐 " + number(day.meals[1])
                + " · 晚餐 " + number(day.meals[2]) + " · 點心 " + number(day.meals[3]) + " 大卡");
    }

    private View reportDistribution(Report report) {
        LinearLayout distribution = panel(WHITE, LINE);
        distribution.addView(heading("各餐熱量分佈", 19));
        add(distribution, label("以區間總熱量計算佔比，日均以有紀錄的天數計算。", 13, MUTED, false), 5);
        LinearLayout bar = row();
        bar.setBackground(shape(MINT, 8, Color.TRANSPARENT));
        bar.setClipToOutline(true);
        bar.setBaselineAligned(false);
        for (int i = 0; i < report.mealTotals.length; i++) {
            float share = (float) report.share(report.mealTotals[i]);
            if (share > 0) {
                View segment = new View(this);
                segment.setBackgroundColor(ReportChart.MEAL_COLORS[i]);
                bar.addView(segment, new LinearLayout.LayoutParams(0, -1, share));
            }
        }
        LinearLayout.LayoutParams barSize = new LinearLayout.LayoutParams(-1, dp(15));
        barSize.topMargin = dp(12);
        distribution.addView(bar, barSize);
        if (report.total == 0) {
            add(distribution, label("區間總熱量為 0，各餐佔比以 0% 顯示。", 13, MUTED, false), 7);
        }
        for (int i = 0; i < report.mealTotals.length; i++) {
            LinearLayout meal = row();
            View dot = new View(this);
            dot.setBackground(shape(ReportChart.MEAL_COLORS[i], 5, Color.TRANSPARENT));
            meal.addView(dot, new LinearLayout.LayoutParams(dp(10), dp(10)));
            TextView title = label(FoodData.MEALS[i], 14, INK, true);
            title.setPadding(dp(7), 0, dp(4), 0);
            meal.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
            meal.addView(label("日均 " + number(report.dailyAverage(report.mealTotals[i])) + " 大卡", 14, MUTED, false));
            TextView share = label(number(report.share(report.mealTotals[i])) + "%", 14, INK, true);
            share.setPadding(dp(10), 0, 0, 0);
            meal.addView(share);
            add(distribution, meal, 9);
        }
        return distribution;
    }

    private void journal(LinearLayout page) {
        LinearLayout date = row();
        Button previous = button("‹", MINT, FOREST);
        previous.setContentDescription("前一天");
        previous.setTextSize(23);
        previous.setOnClickListener(view -> {
            journalDate = journalDate.minusDays(1);
            show();
        });
        date.addView(previous, new LinearLayout.LayoutParams(dp(45), -2));
        Button dateButton = button(journalDate.equals(LocalDate.now()) ? "今天 · " + journalDate.format(DATE)
                : journalDate.format(FULL_DATE), PAPER, INK);
        dateButton.setOnClickListener(view -> chooseDate(journalDate, selected -> {
            journalDate = selected;
            show();
        }));
        date.addView(dateButton, new LinearLayout.LayoutParams(0, -2, 1));
        Button next = button("›", MINT, FOREST);
        next.setContentDescription("後一天");
        next.setTextSize(23);
        next.setOnClickListener(view -> {
            journalDate = journalDate.plusDays(1);
            show();
        });
        date.addView(next, new LinearLayout.LayoutParams(dp(45), -2));
        add(page, date, 0);

        JSONArray entries = data.entries();
        FoodData.Nutrients total = new FoodData.Nutrients(0, 0, 0, 0);
        String day = journalDate.toString();
        for (int i = 0; i < entries.length(); i++) {
            JSONObject entry = entries.optJSONObject(i);
            if (day.equals(entry.optString("date"))) {
                total = total.plus(FoodData.Nutrients.from(entry));
            }
        }
        add(page, nutritionSummary(total), 13);

        for (int i = 0; i < FoodData.MEALS.length; i++) {
            int meal = i;
            LinearLayout section = panel(WHITE, LINE);
            LinearLayout header = row();
            TextView mealName = heading(FoodData.MEALS[meal], 19);
            header.addView(mealName, new LinearLayout.LayoutParams(0, -2, 1));
            Button addFood = button("＋ 新增", MINT, FOREST);
            addFood.setContentDescription("新增" + FoodData.MEALS[meal]);
            addFood.setOnClickListener(view -> {
                defaultMeal = meal;
                open(1);
            });
            header.addView(addFood);
            section.addView(header);
            int count = 0;
            for (int j = 0; j < entries.length(); j++) {
                JSONObject entry = entries.optJSONObject(j);
                if (day.equals(entry.optString("date")) && entry.optInt("meal") == meal) {
                    add(section, journalRow(entry, j), 8);
                    count++;
                }
            }
            if (count == 0) {
                add(section, label("尚未記錄", 14, MUTED, false), 6);
            }
            add(page, section, 11);
        }
    }

    private View nutritionSummary(FoodData.Nutrients total) {
        LinearLayout summary = panel(DARK, Color.TRANSPARENT);
        summary.addView(label("已攝取熱量", 15, CITRUS, true));
        LinearLayout main = row();
        main.addView(label(number(total.calories) + " 大卡", 32, Color.WHITE, true),
                new LinearLayout.LayoutParams(0, -2, 1));
        int goal = data.caloriesGoal();
        if (goal > 0) {
            double balance = goal - total.calories;
            TextView remaining = label((balance < 0 ? "超出 " : "剩餘 ") + number(Math.abs(balance)) + " 大卡",
                    14, CITRUS, true);
            remaining.setGravity(Gravity.END);
            main.addView(remaining);
        }
        add(summary, main, 3);
        if (goal > 0) {
            ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            bar.setMax(goal);
            bar.setProgress((int) Math.min(Math.round(total.calories), goal));
            bar.setProgressTintList(ColorStateList.valueOf(CITRUS));
            bar.setProgressBackgroundTintList(ColorStateList.valueOf(0xff4c6d60));
            bar.setContentDescription("熱量進度");
            add(summary, bar, 4);
            add(summary, label("每日目標 " + number(goal) + " 大卡", 13, CITRUS, false), 3);
        } else {
            TextView goalButton = label("設定每日熱量目標 ›", 14, CITRUS, true);
            goalButton.setMinHeight(dp(48));
            goalButton.setGravity(Gravity.CENTER_VERTICAL);
            goalButton.setOnClickListener(view -> open(3));
            goalButton.setFocusable(true);
            add(summary, goalButton, 0);
        }
        LinearLayout macros = row();
        addMacro(macros, "蛋白質", total.protein);
        addMacro(macros, "碳水化合物", total.carbs);
        addMacro(macros, "脂肪", total.fat);
        add(summary, macros, 13);
        return summary;
    }

    private void addMacro(LinearLayout parent, String name, double amount) {
        LinearLayout item = column();
        item.setPadding(0, 0, dp(6), 0);
        item.addView(label(name, 13, CITRUS, false));
        add(item, label(number(amount) + " g", 17, Color.WHITE, true), 3);
        parent.addView(item, new LinearLayout.LayoutParams(0, -2, 1));
    }

    private View journalRow(JSONObject entry, int index) {
        LinearLayout row = row();
        LinearLayout details = column();
        String name = entry.optString("name");
        details.addView(label(name, 16, INK, true));
        String brand = entry.optString("brand");
        if (!brand.isEmpty()) {
            add(details, label(brand, 12, FOREST, true), 2);
        }
        String portion = entry.has("grams") ? number(entry.optDouble("grams")) + " g 可食部"
                : number(entry.optDouble("portions", 1)) + " 份 · " + entry.optString("serving");
        add(details, label(portion, 13, MUTED, false), 3);
        FoodData.Nutrients amount = FoodData.Nutrients.from(entry);
        add(details, label(nutritionLine(amount), 13, MUTED, false), 2);
        row.addView(details, new LinearLayout.LayoutParams(0, -2, 1));
        Button remove = button("×", WHITE, RUST);
        remove.setTextSize(21);
        remove.setContentDescription("移除 " + name);
        remove.setOnClickListener(view -> new AlertDialog.Builder(this).setTitle("移除這筆飲食紀錄？")
                .setMessage(name).setNegativeButton("取消", null).setPositiveButton("移除", (dialog, which) -> {
                    data.removeEntry(index);
                    show();
                }).show());
        row.addView(remove, new LinearLayout.LayoutParams(dp(47), -2));
        return row;
    }

    private void findFood(LinearLayout page) {
        LinearLayout header = row();
        header.addView(heading("找食物", 27), new LinearLayout.LayoutParams(0, -2, 1));
        Button custom = button("＋ 自訂食物", FOREST, Color.WHITE);
        custom.setOnClickListener(view -> customFoodDialog());
        header.addView(custom);
        add(page, header, 2);
        Button photo = button("拍照估營養", MINT, FOREST);
        photo.setOnClickListener(view -> {
            hideKeyboard();
            Intent request = new Intent(this, MealPhotoActivity.class);
            request.putExtra("meal", defaultMeal);
            request.putExtra("date", journalDate.toString());
            startActivityForResult(request, PHOTO_MEAL_REQUEST);
        });
        add(page, photo, 6);
        EditText query = input("搜尋餐點或品牌，例如 711 飯糰", search, false, 100);
        query.setContentDescription("搜尋食物");
        add(page, query, 10);

        LinearLayout browse = column();
        LinearLayout options = row();
        for (int i = 0; i < FOOD_CHANNEL_ORDER.length; i++) {
            int channel = FOOD_CHANNEL_ORDER[i];
            Button chip = foodChip(FoodData.CHANNELS[channel], channel == foodChannel, () -> {
                if (foodChannel != channel) {
                    foodChannel = channel;
                    foodGroup = -1;
                    foodBrand = "";
                    visibleFoodCount = FOOD_PAGE_SIZE;
                    renderFoodFilters();
                }
            });
            channelButtons[channel] = chip;
            LinearLayout.LayoutParams slot = new LinearLayout.LayoutParams(0, -2, 1);
            slot.setMarginEnd(dp(4));
            options.addView(chip, slot);
            if ((i + 1) % 3 == 0 || i + 1 == FOOD_CHANNEL_ORDER.length) {
                add(browse, options, 4);
                options = row();
            }
        }
        add(page, browse, 7);
        foodFacets = column();
        add(page, foodFacets, 5);
        foodResults = column();
        add(page, foodResults, 7);
        visibleFoodCount = FOOD_PAGE_SIZE;
        renderFoodFilters();
        watch(query, () -> {
            search = query.getText().toString();
            visibleFoodCount = FOOD_PAGE_SIZE;
            renderFoods();
        });
    }

    private Button foodChip(String title, boolean active, Runnable action) {
        Button chip = button(title, WHITE, FOREST);
        chip.setTextSize(13);
        chip.setPadding(dp(6), dp(4), dp(6), dp(4));
        styleFoodChip(chip, active);
        chip.setOnClickListener(view -> action.run());
        return chip;
    }

    private void styleFoodChip(Button chip, boolean active) {
        chip.setSelected(active);
        chip.setTextColor(active ? Color.WHITE : FOREST);
        chip.setBackground(touch(active ? FOREST : WHITE, 12));
    }

    @Override protected void onActivityResult(int request, int result, Intent intent) {
        super.onActivityResult(request, result, intent);
        if (request == EXPORT_REPORT_REQUEST) {
            Report.Range range = pendingExport;
            pendingExport = null;
            if (result == RESULT_OK && intent != null && intent.getData() != null && range != null && data != null) {
                exportReport(intent.getData(), range);
            } else {
                updateExportUi();
            }
            return;
        }
        if (request != PHOTO_MEAL_REQUEST || result != RESULT_OK || intent == null || data == null) {
            return;
        }
        int meal = intent.getIntExtra("meal", -1);
        if (meal < 0 || meal >= FoodData.MEALS.length) return;
        LocalDate recordedDate;
        try {
            recordedDate = LocalDate.parse(intent.getStringExtra("date"));
        } catch (java.time.DateTimeException | NullPointerException invalid) {
            return;
        }
        String wholeMealId = intent.getStringExtra("wholeMealId");
        if (wholeMealId != null) {
            double count = intent.getDoubleExtra("wholeMealCount", 0);
            if (!Double.isFinite(count) || count < 0.01 || count > 100) return;
            FoodData.Food wholeMeal = null;
            for (FoodData.Food food : foods) {
                if (food.channel != FoodData.INGREDIENTS && food.id.equals(wholeMealId)) {
                    wholeMeal = food;
                    break;
                }
            }
            if (wholeMeal == null) return;
            data.addEntry(recordedDate.toString(), meal, wholeMeal, count);
        } else {
            ArrayList<String> codes = intent.getStringArrayListExtra("codes");
            double[] grams = intent.getDoubleArrayExtra("grams");
            if (codes == null || grams == null || codes.isEmpty() || codes.size() != grams.length) return;
            List<FoodData.Food> ingredients = new ArrayList<>();
            java.util.Map<String, Ingredients.Item> reference = Ingredients.load(this);
            for (int i = 0; i < grams.length; i++) {
                Ingredients.Item item = reference.get(codes.get(i));
                if (item == null || !Double.isFinite(grams[i]) || grams[i] <= 0 || grams[i] > 10000) return;
                ingredients.add(item.food);
            }
            data.addPhotoEntries(recordedDate.toString(), meal, ingredients, grams);
        }
        journalDate = recordedDate;
        defaultMeal = meal;
        open(0);
        toast("已加入" + FoodData.MEALS[meal]);
    }

    private void renderFoodFilters() {
        for (int i = 0; i < channelButtons.length; i++) {
            styleFoodChip(channelButtons[i], i == foodChannel);
        }
        foodFacets.removeAllViews();
        if (foodChannel != FoodData.ALL && foodChannel != FoodData.FAVORITES && foodChannel != FoodData.CUSTOM) {
            Set<String> brands = new LinkedHashSet<>();
            Set<Integer> groups = new TreeSet<>();
            for (FoodData.Food food : foods) {
                if (food.channel == foodChannel) {
                    if (!food.brand.isEmpty()) {
                        brands.add(food.brand);
                    }
                    if (foodBrand.isEmpty() || food.brand.equals(foodBrand)) {
                        groups.add(food.group);
                    }
                }
            }
            if (brands.size() > 1) {
                LinearLayout brandRow = row();
                addFilterChip(brandRow, "所有品牌", foodBrand.isEmpty(), () -> selectFoodBrand(""));
                for (String brand : brands) {
                    addFilterChip(brandRow, brand, foodBrand.equals(brand), () -> selectFoodBrand(brand));
                }
                addFoodFacet(brandRow);
            }
            if (groups.size() > 1) {
                List<Integer> choices = new ArrayList<>(groups);
                if (foodChannel == FoodData.CONVENIENCE) {
                    choices.sort((first, second) -> Integer.compare(
                            first >= 6 ? first - 6 : first + 10, second >= 6 ? second - 6 : second + 10));
                }
                choices.add(0, -1);
                if (foodBrand.equals("全家")) {
                    choices.add(1, FAMILY_HEALTH_BOXES);
                }
                LinearLayout groupRow = row();
                for (int i = 0; i < choices.size(); i++) {
                    int group = choices.get(i);
                    String title = group == -1 ? "所有類型"
                            : group == FAMILY_HEALTH_BOXES ? "健康志向" : FoodData.GROUPS[group];
                    Button chip = foodChip(title, foodGroup == group, () -> selectFoodGroup(group));
                    LinearLayout.LayoutParams slot = new LinearLayout.LayoutParams(0, -2, 1);
                    slot.setMarginEnd(dp(4));
                    groupRow.addView(chip, slot);
                    if ((i + 1) % 4 == 0 || i + 1 == choices.size()) {
                        add(foodFacets, groupRow, 3);
                        groupRow = row();
                    }
                }
            }
        }
        renderFoods();
    }

    private void addFilterChip(LinearLayout row, String title, boolean active, Runnable action) {
        LinearLayout.LayoutParams slot = new LinearLayout.LayoutParams(-2, -2);
        slot.setMarginEnd(dp(5));
        Button chip = foodChip(title, active, action);
        chip.setPadding(dp(11), dp(4), dp(11), dp(4));
        row.addView(chip, slot);
    }

    private void addFoodFacet(LinearLayout choices) {
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(choices);
        add(foodFacets, scroll, 3);
        scroll.post(() -> {
            for (int i = 0; i < choices.getChildCount(); i++) {
                View choice = choices.getChildAt(i);
                if (choice.isSelected()) {
                    scroll.scrollTo(Math.max(0, choice.getRight() - scroll.getWidth()), 0);
                    break;
                }
            }
        });
    }

    private void selectFoodBrand(String brand) {
        foodBrand = brand;
        foodGroup = -1;
        visibleFoodCount = FOOD_PAGE_SIZE;
        renderFoodFilters();
    }

    private void selectFoodGroup(int group) {
        foodGroup = group;
        visibleFoodCount = FOOD_PAGE_SIZE;
        renderFoodFilters();
    }

    private void renderFoods() {
        foodResults.removeAllViews();
        String query = search.trim();
        String[] terms = FoodData.Food.searchTerms(query);
        List<FoodData.Food> matches = new ArrayList<>();
        for (FoodData.Food food : foods) {
            boolean channelMatches = foodChannel == FoodData.ALL || foodChannel == food.channel
                    || (foodChannel == FoodData.FAVORITES && data.favorite(food));
            boolean groupMatches = foodGroup == -1 || (foodGroup == FAMILY_HEALTH_BOXES
                    ? food.familyHealthBox : food.group == foodGroup);
            if (channelMatches && (foodBrand.isEmpty() || food.brand.equals(foodBrand))
                    && groupMatches && food.matches(terms)) {
                matches.add(food);
            }
        }
        if (matches.isEmpty()) {
            String message = foodChannel == FoodData.FAVORITES && query.isEmpty() ? "尚未收藏食物。點食物旁的星號即可加入。"
                    : "找不到符合的食物。可以換個關鍵字，或加入自訂食物。";
            add(foodResults, label(message, 15, MUTED, false), 13);
            return;
        }

        int shown = Math.min(visibleFoodCount, matches.size());
        add(foodResults, label("共 " + matches.size() + " 項", 13, MUTED, false), 2);
        for (int i = 0; i < shown; i++) {
            add(foodResults, foodRow(matches.get(i)), 8);
        }
        addMoreFoods(matches, shown);
    }

    private void addMoreFoods(List<FoodData.Food> matches, int shown) {
        if (shown >= matches.size()) {
            return;
        }
        Button more = button("顯示更多（已列出 " + shown + " 項）", MINT, FOREST);
        more.setOnClickListener(view -> {
            visibleFoodCount += FOOD_PAGE_SIZE;
            foodResults.removeView(more);
            int next = Math.min(visibleFoodCount, matches.size());
            for (int i = shown; i < next; i++) {
                add(foodResults, foodRow(matches.get(i)), 8);
            }
            addMoreFoods(matches, next);
        });
        add(foodResults, more, 10);
    }

    private View foodRow(FoodData.Food food) {
        LinearLayout card = row();
        card.setBackground(shape(WHITE, 16, LINE));
        card.setPadding(dp(10), dp(7), dp(8), dp(7));
        LinearLayout details = column();
        details.setPadding(dp(4), dp(5), dp(5), dp(5));
        details.setBackground(touch(Color.TRANSPARENT, 10));
        details.addView(label(food.name, 17, INK, true));
        add(details, label(food.serving + " · " + number(food.nutrients.calories) + " 大卡", 14, MUTED, false), 3);
        add(details, label((food.brand.isEmpty() ? "" : food.brand + " · ") + food.sourceNote, 12, FOREST, false), 3);
        details.setOnClickListener(view -> portionDialog(food));
        details.setFocusable(true);
        card.addView(details, new LinearLayout.LayoutParams(0, -2, 1));

        Button star = button("", MINT, FOREST);
        star.setTextSize(22);
        star.setPadding(0, 0, 0, 0);
        styleStar(star, food);
        star.setOnClickListener(view -> {
            data.toggleFavorite(food);
            star.announceForAccessibility(data.favorite(food) ? "已收藏" : "已取消收藏");
            if (foodChannel == FoodData.FAVORITES) {
                renderFoods();
            } else {
                styleStar(star, food);
            }
        });
        card.addView(star, new LinearLayout.LayoutParams(dp(48), dp(48)));
        return card;
    }

    private void styleStar(Button star, FoodData.Food food) {
        boolean saved = data.favorite(food);
        star.setText(saved ? "★" : "☆");
        star.setTextColor(saved ? AMBER_INK : FOREST);
        star.setBackground(touch(saved ? AMBER : MINT, 14));
        star.setContentDescription((saved ? "取消收藏 " : "收藏 ") + food.name);
    }

    private void portionDialog(FoodData.Food food) {
        hideKeyboard();
        LinearLayout form = form();
        form.addView(label("記錄至 " + journalDate.format(FULL_DATE), 15, MUTED, false));
        Spinner meal = spinner(FoodData.MEALS);
        meal.setSelection(defaultMeal);
        appendField(form, "餐別", meal);
        EditText amount = input("例如 0.5", "1", true, 8);
        appendField(form, "食用份數｜1 份 = " + food.serving, amount);
        TextView preview = label(nutritionLine(food.nutrients), 15, FOREST, true);
        add(form, preview, 14);
        add(form, label(food.sourceNote, 13, MUTED, false), 9);
        if (!food.sourceUrl.isEmpty()) {
            Button source = button("查看資料來源", MINT, FOREST);
            source.setOnClickListener(view -> {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(food.sourceUrl)));
                } catch (ActivityNotFoundException missingBrowser) {
                    toast("這台裝置無法開啟來源網址");
                }
            });
            add(form, source, 5);
        }
        watch(amount, () -> {
            Double value = readNumber(amount, 0.01, 100, false);
            preview.setText(value == null ? "請輸入 0.01 到 100 份" : nutritionLine(food.nutrients.times(value)));
        });
        AlertDialog dialog = dialog(food.name, form, "加入日記");
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            Double count = readNumber(amount, 0.01, 100, false);
            if (count == null) {
                amount.setError("請輸入 0.01 到 100 份");
                return;
            }
            int selected = meal.getSelectedItemPosition();
            data.addEntry(journalDate.toString(), selected, food, count);
            defaultMeal = selected;
            dialog.dismiss();
            open(0);
            toast("已加入" + FoodData.MEALS[selected]);
        });
    }

    private void customFoodDialog() {
        hideKeyboard();
        LinearLayout form = form();
        EditText name = input("例如 我的豆漿", "", false, 70);
        EditText serving = input("例如 1 杯（300 mL）", "", false, 70);
        appendField(form, "食物名稱", name);
        appendField(form, "一份的內容", serving);
        String[] labels = {"熱量（大卡）", "蛋白質（g）", "碳水化合物（g）", "脂肪（g）"};
        EditText[] amounts = new EditText[labels.length];
        for (int i = 0; i < labels.length; i++) {
            amounts[i] = input("依營養標示輸入每份數值", "", true, 9);
            appendField(form, labels[i], amounts[i]);
        }

        AlertDialog dialog = dialog("新增自訂食物", form, "儲存食物");
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            if (!required(name) || !required(serving)) {
                return;
            }
            double[] values = new double[amounts.length];
            for (int i = 0; i < values.length; i++) {
                Double value = readNumber(amounts[i], 0, i == 0 ? 100000 : 10000, false);
                if (value == null) {
                    amounts[i].setError("請輸入有效的非負數值");
                    amounts[i].requestFocus();
                    return;
                }
                values[i] = value;
            }
            FoodData.Nutrients nutrients = new FoodData.Nutrients(values[0], values[1], values[2], values[3]);
            FoodData.Food food = new FoodData.Food(UUID.randomUUID().toString(), value(name),
                    value(serving), 4, nutrients);
            data.saveCustomFood(food);
            foods = data.foods();
            foodChannel = FoodData.CUSTOM;
            foodGroup = -1;
            foodBrand = "";
            search = "";
            dialog.dismiss();
            open(1);
            toast("已儲存自訂食物");
        });
    }

    private void weight(LinearLayout page) {
        LinearLayout title = row();
        title.addView(heading("體重紀錄", 27), new LinearLayout.LayoutParams(0, -2, 1));
        Button enter = button("＋ 記體重", FOREST, Color.WHITE);
        enter.setOnClickListener(view -> weightDialog(LocalDate.now()));
        title.addView(enter);
        add(page, title, 3);

        JSONObject weights = data.weights();
        List<String> dates = new ArrayList<>();
        weights.keys().forEachRemaining(dates::add);
        Collections.sort(dates, Collections.reverseOrder());
        if (dates.isEmpty()) {
            LinearLayout empty = panel(WHITE, LINE);
            empty.addView(label("還沒有體重紀錄", 18, INK, true));
            add(empty, label("新增第一筆後，即可查看之後的體重變化。", 14, MUTED, false), 6);
            add(page, empty, 14);
            return;
        }
        double latest = weights.optDouble(dates.get(0));
        double start = weights.optDouble(dates.get(dates.size() - 1));
        double target = data.weightGoal();
        LinearLayout summary = panel(DARK, Color.TRANSPARENT);
        summary.addView(label("最新體重 · " + LocalDate.parse(dates.get(0)).format(FULL_DATE), 15, CITRUS, true));
        add(summary, label(number(latest) + " kg", 34, Color.WHITE, true), 4);
        add(summary, label("較首次紀錄 " + signed(latest - start) + " kg", 15, CITRUS, false), 6);
        if (target > 0) {
            String distance = latest <= target ? "已達體重目標 " + number(target) + " kg"
                    : "距離目標 " + number(latest - target) + " kg（目標 " + number(target) + " kg）";
            add(summary, label(distance, 15, CITRUS, false), 5);
        }
        add(page, summary, 14);

        add(page, heading("量測紀錄", 19), 15);
        for (String date : dates) {
            LinearLayout item = row();
            item.setPadding(dp(13), dp(5), dp(5), dp(5));
            item.setBackground(shape(WHITE, 14, LINE));
            item.addView(label(LocalDate.parse(date).format(FULL_DATE), 15, INK, false),
                    new LinearLayout.LayoutParams(0, -2, 1));
            item.addView(label(number(weights.optDouble(date)) + " kg", 16, FOREST, true));
            Button edit = button("編輯", WHITE, FOREST);
            edit.setOnClickListener(view -> weightDialog(LocalDate.parse(date)));
            item.addView(edit);
            add(page, item, 7);
        }
    }

    private void weightDialog(LocalDate inputDate) {
        LinearLayout form = form();
        LocalDate[] selected = {inputDate};
        Button date = button(inputDate.format(FULL_DATE), MINT, FOREST);
        appendField(form, "量測日期", date);
        EditText kg = input("例如 68.5", weightValue(inputDate), true, 8);
        appendField(form, "體重（kg）", kg);
        date.setOnClickListener(view -> chooseDate(selected[0], changed -> {
            selected[0] = changed;
            date.setText(changed.format(FULL_DATE));
            kg.setText(weightValue(changed));
        }));

        AlertDialog dialog = dialog("記錄體重", form, "儲存體重");
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            Double weight = readNumber(kg, 1, 1000, false);
            if (weight == null) {
                kg.setError("請輸入 1 到 1000 kg");
                return;
            }
            data.saveWeight(selected[0].toString(), weight);
            dialog.dismiss();
            show();
            toast("已儲存體重");
        });
        if (data.weights().has(inputDate.toString())) {
            Button remove = button("刪除此筆體重", WHITE, RUST);
            remove.setOnClickListener(view -> new AlertDialog.Builder(this).setTitle("刪除這筆體重紀錄？")
                    .setMessage(inputDate.format(FULL_DATE)).setNegativeButton("取消", null)
                    .setPositiveButton("刪除", (confirmation, which) -> {
                        data.removeWeight(inputDate.toString());
                        dialog.dismiss();
                        show();
                    }).show());
            add(form, remove, 7);
        }
    }

    private String weightValue(LocalDate date) {
        double weight = data.weights().optDouble(date.toString(), 0);
        return weight > 0 ? number(weight, false) : "";
    }

    private void settings(LinearLayout page) {
        add(page, heading("設定", 27), 3);
        LinearLayout goals = panel(WHITE, LINE);
        goals.addView(heading("目標", 19));
        add(goals, label("目標可留空，之後也能更改。", 14, MUTED, false), 5);
        EditText calories = input("未設定", data.caloriesGoal() > 0 ? String.valueOf(data.caloriesGoal()) : "", true, 6);
        calories.setInputType(InputType.TYPE_CLASS_NUMBER);
        double weightGoal = data.weightGoal();
        EditText kg = input("未設定", weightGoal > 0 ? number(weightGoal, false) : "", true, 8);
        appendField(goals, "每日熱量目標（大卡）", calories);
        Button calculator = button("每日熱量計算器", MINT, FOREST);
        calculator.setOnClickListener(view -> calorieCalculator(calories));
        add(goals, calculator, 8);
        appendField(goals, "體重目標（kg）", kg);
        Button save = button("儲存目標", FOREST, Color.WHITE);
        save.setOnClickListener(view -> {
            Double kcal = readNumber(calories, 1, 100000, true);
            if (kcal == null || Math.floor(kcal) != kcal) {
                calories.setError("請填正整數或留空");
                return;
            }
            Double weight = readNumber(kg, 1, 1000, true);
            if (weight == null) {
                kg.setError("請填 1 到 1000 kg 或留空");
                return;
            }
            data.saveGoals(kcal.intValue(), weight);
            hideKeyboard();
            save.requestFocus();
            toast("已儲存目標");
        });
        add(goals, save, 16);
        add(page, goals, 13);
        LinearLayout photoAi = panel(WHITE, LINE);
        photoAi.addView(heading("拍照 AI", 19));
        TextView status = label(photoAiStatus(), 14, MUTED, false);
        add(photoAi, status, 5);
        Button configure = button("設定辨識服務", MINT, FOREST);
        configure.setOnClickListener(view -> PhotoAiSettings.edit(this, () -> status.setText(photoAiStatus())));
        add(photoAi, configure, 10);
        add(page, photoAi, 13);
        add(page, label("飲食、收藏與體重紀錄只儲存在這支手機。解除安裝會移除紀錄。", 14, MUTED, false), 15);
    }

    private void calorieCalculator(EditText caloriesGoal) {
        hideKeyboard();
        LinearLayout content = form();
        add(content, label("輸入身體資料，即可估算成人每日熱量消耗。", 14, MUTED, false), 3);

        Spinner sex = spinner(new String[]{"請選擇", "男性", "女性"});
        appendField(content, "公式使用的性別", sex);
        String recordedWeight = latestWeightForCalculator();
        EditText weight = input("例如 82.3", recordedWeight, true, 8);
        appendField(content, "體重（kg）", weight);
        if (!recordedWeight.isEmpty()) {
            add(content, label("已帶入最新體重紀錄，可直接修改。", 13, MUTED, false), 4);
        }
        EditText height = input("例如 171", "", true, 7);
        appendField(content, "身高（cm）", height);
        EditText age = input("18 歲以上", "", true, 3);
        age.setInputType(InputType.TYPE_CLASS_NUMBER);
        appendField(content, "年齡（歲）", age);

        Spinner method = spinner(new String[]{"活動係數", "分項加總"});
        appendField(content, "每日總消耗的估算方式", method);

        LinearLayout activityFields = column();
        Spinner activity = spinner(new String[]{"久坐（1.2）", "輕度活動（1.375）", "中度活動（1.55）",
                "高度活動（1.725）", "極高度活動（1.9）"});
        appendField(activityFields, "活動程度", activity);
        String[] descriptions = {"多數時間坐著，幾乎不運動。", "每週運動約 1–3 天。", "每週運動約 3–5 天。",
                "每週高強度運動約 6–7 天。", "體力勞動或大量運動訓練。"};
        TextView activityDescription = label("", 13, MUTED, false);
        add(activityFields, activityDescription, 4);
        add(content, activityFields, 0);

        LinearLayout componentFields = column();
        EditText neat = input("例如 300", "", true, 7);
        EditText eat = input("例如 200", "", true, 7);
        EditText tef = input("例如 200", "", true, 7);
        appendField(componentFields, "NEAT · 日常活動（kcal／天）", neat);
        appendField(componentFields, "EAT · 運動（kcal／天）", eat);
        appendField(componentFields, "TEF · 食物消化與吸收（kcal／天）", tef);
        add(content, componentFields, 0);

        TextView deficitLabel = label("", 15, INK, true);
        add(content, deficitLabel, 16);
        SeekBar deficit = new SeekBar(this);
        deficit.setId(View.generateViewId());
        deficitLabel.setLabelFor(deficit.getId());
        deficit.setMax(750);
        add(content, deficit, 4);
        add(content, label("範圍 0–750 kcal／天", 13, MUTED, false), 0);

        TextView hint = label("", 14, MUTED, false);
        add(content, hint, 12);
        LinearLayout results = panel(MINT, LINE);
        results.addView(heading("每日熱量估算", 18));
        TextView tdeeValue = label("", 15, INK, true);
        ProgressBar tdeeBar = calorieBar(0xff4c7594);
        TextView targetValue = label("", 18, FOREST, true);
        ProgressBar targetBar = calorieBar(FOREST);
        TextView bmrValue = label("", 15, INK, true);
        ProgressBar bmrBar = calorieBar(MUTED);
        add(results, tdeeValue, 10);
        add(results, tdeeBar, 4);
        add(results, targetValue, 10);
        add(results, targetBar, 4);
        add(results, bmrValue, 10);
        add(results, bmrBar, 4);
        add(content, results, 12);

        Button formulas = button("查看計算公式", MINT, FOREST);
        add(content, formulas, 12);
        TextView formulaText = label(
                "Mifflin–St Jeor 靜息代謝估算\n"
                        + "BMR = 10 × 體重（kg）＋ 6.25 × 身高（cm）－ 5 × 年齡\n"
                        + "男性再加 5，女性再減 161。\n\n"
                        + "活動係數法：TDEE = BMR × 活動係數\n"
                        + "分項加總法：TDEE = BMR ＋ NEAT ＋ EAT ＋ TEF\n\n"
                        + "每日目標攝取量 = TDEE － 熱量赤字",
                14, MUTED, false);
        formulaText.setVisibility(View.GONE);
        add(content, formulaText, 6);
        formulas.setOnClickListener(view -> {
            boolean expanded = formulaText.getVisibility() == View.VISIBLE;
            formulaText.setVisibility(expanded ? View.GONE : View.VISIBLE);
            formulas.setText(expanded ? "查看計算公式" : "收合計算公式");
        });

        AlertDialog calculator = dialog("每日熱量計算器", content, "帶入熱量目標");
        Button apply = calculator.getButton(AlertDialog.BUTTON_POSITIVE);
        Runnable update = () -> {
            boolean byComponents = method.getSelectedItemPosition() == 1;
            activityFields.setVisibility(byComponents ? View.GONE : View.VISIBLE);
            componentFields.setVisibility(byComponents ? View.VISIBLE : View.GONE);
            int activityIndex = Math.max(0, activity.getSelectedItemPosition());
            activityDescription.setText(descriptions[activityIndex]);
            int kcalDeficit = deficit.getProgress();
            deficitLabel.setText("每日熱量赤字 · " + number(kcalDeficit) + " kcal");

            Double kg = readNumber(weight, 1, 1000, false);
            Double cm = readNumber(height, 1, 300, false);
            Double years = readNumber(age, 18, 120, false);
            int formulaSex = sex.getSelectedItemPosition();
            Double daily = byComponents ? readNumber(neat, 0, 100000, false) : Double.valueOf(0);
            Double exercise = byComponents ? readNumber(eat, 0, 100000, false) : Double.valueOf(0);
            Double digestion = byComponents ? readNumber(tef, 0, 100000, false) : Double.valueOf(0);

            EnergyEstimate estimate = null;
            String message = "";
            if (formulaSex < 1 || kg == null || cm == null || years == null || years != Math.floor(years)) {
                message = "請選擇性別並輸入體重、身高與年齡（18–120 歲）。";
            } else if (daily == null || exercise == null || digestion == null) {
                message = "請填寫三項每日消耗估計值。若某項沒有消耗，請填 0。";
            } else {
                double bmr = EnergyEstimate.bmr(kg, cm, years.intValue(), formulaSex == 1);
                if (bmr > 0) {
                    estimate = byComponents
                            ? EnergyEstimate.byComponents(bmr, daily, exercise, digestion, kcalDeficit)
                            : EnergyEstimate.byActivity(bmr, activityIndex, kcalDeficit);
                    if (estimate.target <= 0 || estimate.target > 100000) {
                        message = "目前的估算值超出熱量目標可儲存的範圍，請調整輸入。";
                    }
                } else {
                    message = "請確認身體資料，以算出有效的基礎代謝率。";
                }
            }

            hint.setText(message);
            hint.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
            results.setVisibility(estimate == null ? View.GONE : View.VISIBLE);
            apply.setEnabled(estimate != null && message.isEmpty());
            apply.setOnClickListener(null);
            if (estimate != null) {
                tdeeValue.setText("每日總消耗 TDEE · " + number(estimate.tdee) + " kcal");
                targetValue.setText("每日目標攝取量 · " + number(estimate.target) + " kcal");
                bmrValue.setText("基礎代謝率 BMR · " + number(estimate.bmr) + " kcal");
                tdeeBar.setProgress(1000);
                targetBar.setProgress(calorieBarProgress(estimate.target, estimate.tdee));
                bmrBar.setProgress(calorieBarProgress(estimate.bmr, estimate.tdee));
                int target = estimate.target;
                if (message.isEmpty()) {
                    apply.setOnClickListener(view -> {
                        caloriesGoal.setText(String.valueOf(target));
                        calculator.dismiss();
                        toast("已帶入熱量，請按「儲存目標」");
                    });
                }
            }
        };
        watch(weight, update);
        watch(height, update);
        watch(age, update);
        watch(neat, update);
        watch(eat, update);
        watch(tef, update);
        AdapterView.OnItemSelectedListener selection = new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                update.run();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        };
        sex.setOnItemSelectedListener(selection);
        method.setOnItemSelectedListener(selection);
        activity.setOnItemSelectedListener(selection);
        deficit.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                update.run();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        update.run();
    }

    private String latestWeightForCalculator() {
        JSONObject weights = data.weights();
        String latest = "";
        for (Iterator<String> dates = weights.keys(); dates.hasNext();) {
            String date = dates.next();
            if (date.compareTo(latest) > 0 && weights.optDouble(date, 0) > 0) {
                latest = date;
            }
        }
        return latest.isEmpty() ? "" : number(weights.optDouble(latest), false);
    }

    private ProgressBar calorieBar(int color) {
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setProgressTintList(ColorStateList.valueOf(color));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(LINE));
        bar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return bar;
    }

    private static int calorieBarProgress(int value, int tdee) {
        return tdee > 0 ? Math.max(0, (int) Math.round(1000.0 * value / tdee)) : 0;
    }

    private String photoAiStatus() {
        return PhotoAiSettings.isConfigured(this) ? "辨識服務已設定，可用照片辨識食材。"
                : "離線辨識可直接使用。設定辨識服務後，可辨識整張餐點照片。";
    }

    private interface DateAction {
        void selected(LocalDate date);
    }

    private void chooseDate(LocalDate day, DateAction action) {
        new DatePickerDialog(this, (picker, year, month, date) ->
                action.selected(LocalDate.of(year, month + 1, date)),
                day.getYear(), day.getMonthValue() - 1, day.getDayOfMonth()).show();
    }

    private AlertDialog dialog(String title, LinearLayout form, String submit) {
        ScrollView scroll = new ScrollView(this);
        scroll.addView(form);
        return new AlertDialog.Builder(this).setTitle(title).setView(scroll)
                .setNegativeButton("取消", null).setPositiveButton(submit, null).show();
    }

    private LinearLayout form() {
        LinearLayout form = column();
        form.setPadding(dp(22), dp(7), dp(22), dp(9));
        form.setFocusableInTouchMode(true);
        form.requestFocus();
        return form;
    }

    private Spinner spinner(String[] values) {
        Spinner spinner = new Spinner(this, Spinner.MODE_DROPDOWN);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, values);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setMinimumHeight(dp(48));
        spinner.setPadding(dp(10), 0, dp(10), 0);
        return spinner;
    }

    private void appendField(LinearLayout parent, String title, View input) {
        input.setId(View.generateViewId());
        TextView caption = label(title, 14, INK, true);
        caption.setLabelFor(input.getId());
        add(parent, caption, 10);
        add(parent, input, 4);
    }

    private EditText input(String hint, String initial, boolean decimal, int size) {
        EditText field = new EditText(this);
        field.setSingleLine();
        field.setInputType(decimal ? InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL : InputType.TYPE_CLASS_TEXT);
        field.setFilters(new InputFilter[] {new InputFilter.LengthFilter(size)});
        field.setTextSize(16);
        field.setTextColor(INK);
        field.setHintTextColor(MUTED);
        field.setHint(hint);
        field.setText(initial);
        field.setPadding(dp(12), dp(8), dp(12), dp(8));
        field.setMinimumHeight(dp(48));
        field.setBackground(shape(WHITE, 13, LINE));
        return field;
    }

    private void watch(EditText field, Runnable updated) {
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                updated.run();
            }
            @Override public void afterTextChanged(Editable text) {}
        });
    }

    private static String value(EditText field) {
        return field.getText().toString().trim();
    }

    private static boolean required(EditText field) {
        if (value(field).isEmpty()) {
            field.setError("此欄必填");
            field.requestFocus();
            return false;
        }
        return true;
    }

    private static Double readNumber(EditText input, double minimum, double maximum, boolean optional) {
        String text = value(input);
        if (optional && text.isEmpty()) {
            return 0.0;
        }
        try {
            double parsed = Double.parseDouble(text.replace(',', '.'));
            return Double.isFinite(parsed) && parsed >= minimum && parsed <= maximum ? parsed : null;
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    private static String number(double value) {
        return number(value, true);
    }

    private static String number(double value, boolean grouping) {
        DecimalFormat format = new DecimalFormat(grouping ? "#,##0.##" : "0.##",
                DecimalFormatSymbols.getInstance(Locale.TAIWAN));
        return format.format(Math.abs(value) < 0.005 ? 0 : value);
    }

    private static String signed(double value) {
        return (value >= 0.005 ? "+" : "") + number(value);
    }

    private static String nutritionLine(FoodData.Nutrients amount) {
        return number(amount.calories) + " 大卡 · 蛋白質 " + number(amount.protein)
                + " g · 碳水 " + number(amount.carbs) + " g · 脂肪 " + number(amount.fat) + " g";
    }

    private LinearLayout panel(int color, int border) {
        LinearLayout panel = column();
        panel.setBackground(shape(color, 20, border));
        panel.setPadding(dp(14), dp(13), dp(14), dp(13));
        return panel;
    }

    private TextView heading(String text, int size) {
        TextView heading = label(text, size, INK, true);
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            heading.setAccessibilityHeading(true);
        }
        return heading;
    }

    private TextView label(String value, int size, int color, boolean bold) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color);
        if (bold) {
            text.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        }
        return text;
    }

    private Button button(String value, int background, int foreground) {
        Button button = new Button(this);
        button.setText(value);
        button.setAllCaps(false);
        button.setTextColor(foreground);
        button.setTextSize(14);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinimumHeight(dp(48));
        button.setPadding(dp(9), dp(6), dp(9), dp(6));
        button.setStateListAnimator(null);
        button.setBackground(touch(background, 14));
        return button;
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBaselineAligned(false);
        return row;
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private void add(LinearLayout parent, View child, int margin) {
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, -2);
        layout.topMargin = dp(margin);
        parent.addView(child, layout);
    }

    private GradientDrawable shape(int color, int radius, int border) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        if (border != Color.TRANSPARENT) {
            drawable.setStroke(dp(1), border);
        }
        return drawable;
    }

    private RippleDrawable touch(int color, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x334d876d), shape(color, radius, Color.TRANSPARENT),
                shape(Color.WHITE, radius, Color.TRANSPARENT));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void hideKeyboard() {
        View focus = getCurrentFocus();
        if (focus != null) {
            InputMethodManager keyboard = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            keyboard.hideSoftInputFromWindow(focus.getWindowToken(), 0);
        }
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }
}
