package com.stepx.swipeclean;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** An app-styled sheet. Platform permission and trash confirmations remain native. */
final class GlassSheet extends Dialog {
    private final Activity owner;
    private final LinearLayout actions;

    GlassSheet(Activity owner, String title, View body) {
        super(owner);
        this.owner = owner;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setCanceledOnTouchOutside(true);
        LinearLayout panel = new LinearLayout(owner);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(15), dp(13), dp(15), dp(12));
        panel.setBackground(Glass.panel(density(), 27, true));

        TextView heading = new TextView(owner);
        heading.setText(title);
        heading.setTextColor(0xFFF2FAFF);
        heading.setTextSize(19);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        heading.setMaxLines(2);
        heading.setEllipsize(android.text.TextUtils.TruncateAt.END);
        heading.setPadding(dp(3), dp(2), dp(3), dp(11));
        if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        panel.addView(heading, new LinearLayout.LayoutParams(-1, -2));

        int max = Math.max(dp(112), owner.getResources().getDisplayMetrics().heightPixels - dp(220));
        FrameLayout bounded = new FrameLayout(owner) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int size = View.MeasureSpec.getSize(heightSpec);
                int limit = size > 0 ? Math.min(size, max) : max;
                super.onMeasure(widthSpec, View.MeasureSpec.makeMeasureSpec(limit, View.MeasureSpec.AT_MOST));
            }
        };
        bounded.addView(body, new FrameLayout.LayoutParams(-1, -2));
        panel.addView(bounded, new LinearLayout.LayoutParams(-1, -2));

        actions = new LinearLayout(owner);
        actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        actions.setPadding(0, dp(9), 0, 0);
        actions.setVisibility(View.GONE);
        panel.addView(actions, new LinearLayout.LayoutParams(-1, -2));
        setContentView(panel);
    }

    TextView action(String label, boolean prominent, Runnable run) {
        TextView view = button(owner, label, prominent, run);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = dp(6);
        actions.addView(view, lp);
        actions.setVisibility(View.VISIBLE);
        return view;
    }

    static TextView button(Activity owner, String label, boolean prominent, Runnable run) {
        float d = owner.getResources().getDisplayMetrics().density;
        TextView view = new TextView(owner);
        view.setText(label);
        view.setTextSize(13);
        view.setTextColor(prominent ? 0xFFE0FCF3 : 0xFFE1ECFA);
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(Math.round(48 * d));
        view.setPadding(Math.round(12 * d), 0, Math.round(12 * d), 0);
        view.setFocusable(true);
        view.setBackground(prominent ? Glass.button(d, 17) : Glass.touch(d, 17));
        view.setOnClickListener(v -> run.run());
        return view;
    }

    @Override public void show() {
        Window win = getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            win.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        super.show();
        if (win != null) {
            int screen = owner.getResources().getDisplayMetrics().widthPixels;
            win.setLayout(Math.min(screen - dp(26), dp(480)), -2);
        }
    }

    private float density() { return owner.getResources().getDisplayMetrics().density; }
    private int dp(int value) { return Math.round(value * density()); }
}
