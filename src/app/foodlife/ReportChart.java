package app.foodlife;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

final class ReportChart extends View {
    static final int BAR = 0xff22725b;
    static final int DARK_BAR = 0xff143f33;
    static final int GOAL = 0xff925712;
    static final int MISSING = 0xffbccbc1;
    static final int[] MEAL_COLORS = {0xff23745c, 0xff287a96, 0xff98511d, 0xff79528d, 0xff8a691d};

    interface Selection {
        void select(int index);
    }

    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("M/d", Locale.TAIWAN);
    private final Report report;
    private final Selection selection;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int selected;
    private float touchX;
    private float touchY;

    ReportChart(Context context, Report report, int selected, Selection selection) {
        super(context);
        this.report = report;
        this.selected = selected;
        this.selection = selection;
        setClickable(true);
        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void showSelection(int index) {
        selected = index;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float left = dp(46), right = getWidth() - dp(6);
        float top = dp(22), bottom = getHeight() - dp(31);
        if (right <= left || bottom <= top) {
            return;
        }
        float width = right - left;
        float height = bottom - top;
        double peak = Math.max(Math.max(report.max, report.goal), 100);
        double rawStep = peak / 4;
        double power = Math.pow(10, Math.floor(Math.log10(rawStep)));
        double normalized = rawStep / power;
        double step = (normalized <= 1 ? 1 : normalized <= 2 ? 2 : normalized <= 5 ? 5 : 10) * power;
        double ceiling = step * 4;

        paint.setTextSize(dp(10));
        paint.setColor(0xff50635b);
        paint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText("kcal", 0, dp(13), paint);
        for (int i = 0; i <= 4; i++) {
            float y = bottom - i * height / 4;
            paint.setColor(0xffd8e4da);
            paint.setStrokeWidth(dp(1));
            canvas.drawLine(left, y, right, y, paint);
            paint.setColor(0xff50635b);
            paint.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(compact(step * i), left - dp(5), y + dp(3), paint);
        }

        float slot = width / report.days.length;
        if (selected >= 0) {
            float x = left + selected * slot;
            paint.setColor(0xffe4eee6);
            canvas.drawRect(x, top, x + slot, bottom + dp(3), paint);
        }
        float lastX = 0;
        float lastY = 0;
        boolean previousRecorded = false;
        for (int i = 0; i < report.days.length; i++) {
            Report.Day day = report.days[i];
            float x = left + (i + 0.5f) * slot;
            float y = day.recorded ? (float) (bottom - day.total / ceiling * height) : bottom;
            if (day.recorded && previousRecorded) {
                paint.setColor(BAR);
                paint.setStrokeWidth(dp(2));
                canvas.drawLine(lastX, lastY, x, y, paint);
            }
            paint.setColor(day.recorded ? (i == selected ? DARK_BAR : BAR) : MISSING);
            float radius = i == selected ? dp(4) : Math.min(dp(3), slot * 0.32f);
            canvas.drawCircle(x, y, radius, paint);
            previousRecorded = day.recorded;
            lastX = x;
            lastY = y;
        }

        if (report.goal > 0) {
            float y = (float) (bottom - report.goal / ceiling * height);
            paint.setColor(GOAL);
            paint.setStrokeWidth(dp(1));
            for (float x = left; x < right; x += dp(9)) {
                canvas.drawLine(x, y, Math.min(right, x + dp(5)), y, paint);
            }
        }

        int count = Math.min(report.days.length, Math.max(2, (int) (width / dp(54))));
        paint.setColor(0xff50635b);
        for (int i = 0; i < count; i++) {
            int index = count == 1 ? 0 : Math.round((float) i * (report.days.length - 1) / (count - 1));
            float x = left + (index + 0.5f) * slot;
            if (count > 1 && i == 0) {
                x = left;
                paint.setTextAlign(Paint.Align.LEFT);
            } else if (count > 1 && i == count - 1) {
                x = right;
                paint.setTextAlign(Paint.Align.RIGHT);
            } else {
                paint.setTextAlign(Paint.Align.CENTER);
            }
            canvas.drawText(report.days[index].date.format(SHORT_DATE), x, bottom + dp(17), paint);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            touchX = event.getX();
            touchY = event.getY();
            return true;
        }
        if (event.getActionMasked() == MotionEvent.ACTION_UP) {
            if (Math.abs(event.getY() - touchY) <= dp(18) && Math.abs(event.getX() - touchX) <= dp(18)
                    && event.getX() >= dp(46) && event.getX() <= getWidth() - dp(6)) {
                float fraction = (event.getX() - dp(46)) / (getWidth() - dp(52));
                int index = Math.min(report.days.length - 1, Math.max(0, (int) (fraction * report.days.length)));
                showSelection(index);
                selection.select(index);
                performClick();
            }
            return true;
        }
        return true;
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }

    private static String compact(double amount) {
        if (amount >= 1000) {
            return new DecimalFormat("0.#", DecimalFormatSymbols.getInstance(Locale.TAIWAN)).format(amount / 1000) + "k";
        }
        return String.valueOf((long) amount);
    }

    private float dp(float dp) {
        return dp * getResources().getDisplayMetrics().density;
    }
}
