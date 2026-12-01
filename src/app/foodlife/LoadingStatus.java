package app.foodlife;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

final class LoadingStatus extends LinearLayout {
    LoadingStatus(Context context, String message, int color) {
        super(context);
        setGravity(Gravity.CENTER_VERTICAL);
        setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);

        float density = getResources().getDisplayMetrics().density;
        int diameter = Math.round(22 * density);
        ProgressBar spinner = new ProgressBar(context, null, android.R.attr.progressBarStyleSmall);
        spinner.setIndeterminate(true);
        spinner.setIndeterminateTintList(ColorStateList.valueOf(color));
        spinner.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(spinner, new LayoutParams(diameter, diameter));

        TextView label = new TextView(context);
        label.setText(message);
        label.setTextSize(14);
        label.setTextColor(color);
        LayoutParams textLayout = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1);
        textLayout.setMarginStart(Math.round(9 * density));
        addView(label, textLayout);
    }
}
