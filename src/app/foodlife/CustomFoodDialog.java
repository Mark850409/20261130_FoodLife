package app.foodlife;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONException;

import java.util.UUID;

final class CustomFoodDialog {
    interface SaveAction {
        void save(FoodData.Food food) throws JSONException;
    }

    static void show(Activity activity, String initialName, String action, SaveAction saved) {
        show(activity, initialName, action, null, saved);
    }

    static void show(Activity activity, String initialName, String action, MealPhotoAi.MealEstimate estimate,
                     SaveAction saved) {
        LinearLayout form = new LinearLayout(activity);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setFocusableInTouchMode(true);
        int inset = Math.round(22 * activity.getResources().getDisplayMetrics().density);
        form.setPadding(inset, inset / 4, inset, inset / 2);
        TextView help = new TextView(activity);
        help.setText(estimate == null ? "依包裝營養標示、店家資料或食譜，填寫同一份量的營養數值。"
                : "已帶入 AI 估算。請確認是你吃的份量，可依營養標示或食譜調整。");
        form.addView(help);
        EditText name = field(form, "食物名稱", "例如 自製披薩", false, 70);
        name.setText(initialName);
        EditText serving = field(form, "一份的內容", "例如 1 片（120 g）", false, 70);
        String[] labels = {"熱量（大卡）", "蛋白質（g）", "碳水化合物（g）", "脂肪（g）"};
        EditText[] nutrients = new EditText[labels.length];
        for (int i = 0; i < labels.length; i++) {
            nutrients[i] = field(form, labels[i], "輸入每份數值", true, 9);
        }

        if (estimate != null) {
            serving.setText(estimate.serving);
            double[] values = {estimate.nutrients.calories, estimate.nutrients.protein,
                    estimate.nutrients.carbs, estimate.nutrients.fat};
            for (int i = 0; i < values.length; i++) {
                nutrients[i].setText(java.math.BigDecimal.valueOf(values[i]).setScale(2, java.math.RoundingMode.HALF_UP)
                        .stripTrailingZeros().toPlainString());
            }
        }

        ScrollView scroll = new ScrollView(activity);
        scroll.addView(form);
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("新增自訂食物")
                .setView(scroll).setNegativeButton("取消", null).setPositiveButton(action, null).show();
        form.requestFocus();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String foodName = name.getText().toString().trim();
            String portion = serving.getText().toString().trim();
            if (foodName.isEmpty() || portion.isEmpty()) {
                EditText missing = foodName.isEmpty() ? name : serving;
                missing.setError("此欄必填");
                missing.requestFocus();
                return;
            }
            double[] values = new double[nutrients.length];
            for (int i = 0; i < values.length; i++) {
                values[i] = parseAmount(nutrients[i], i == 0 ? 100000 : 10000);
                if (Double.isNaN(values[i])) {
                    nutrients[i].setError("請輸入有效的非負數值");
                    nutrients[i].requestFocus();
                    return;
                }
            }
            FoodData.Nutrients facts = new FoodData.Nutrients(values[0], values[1], values[2], values[3]);
            String source = estimate == null ? FoodData.CUSTOM_SOURCE : FoodData.AI_ESTIMATE_SOURCE;
            FoodData.Food food = new FoodData.Food(UUID.randomUUID().toString(), foodName, portion, 4, facts,
                    FoodData.CUSTOM, "", source, "");
            try {
                saved.save(food);
                dialog.dismiss();
            } catch (JSONException invalid) {
                name.setError("無法讀取已儲存的食物資料，請稍後再試。");
            }
        });
    }

    private static EditText field(LinearLayout form, String title, String hint, boolean decimal, int limit) {
        TextView caption = new TextView(form.getContext());
        caption.setText(title);
        EditText input = new EditText(form.getContext());
        input.setId(View.generateViewId());
        input.setSingleLine(true);
        input.setFilters(new InputFilter[] {new InputFilter.LengthFilter(limit)});
        input.setInputType(decimal ? InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL
                : InputType.TYPE_CLASS_TEXT);
        input.setHint(hint);
        caption.setLabelFor(input.getId());
        int margin = Math.round(7 * form.getResources().getDisplayMetrics().density);
        LinearLayout.LayoutParams spacing = new LinearLayout.LayoutParams(-1, -2);
        spacing.topMargin = margin;
        form.addView(caption, spacing);
        form.addView(input);
        return input;
    }

    private static double parseAmount(EditText input, double max) {
        try {
            double value = Double.parseDouble(input.getText().toString().trim().replace(',', '.'));
            return Double.isFinite(value) && value >= 0 && value <= max ? value : Double.NaN;
        } catch (NumberFormatException invalid) {
            return Double.NaN;
        }
    }

    private CustomFoodDialog() {}
}
