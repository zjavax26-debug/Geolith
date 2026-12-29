package com.geolith.app.touch;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

/**
 * Translucent in-game menu: tabs on the left, the options of the selected tab
 * on the right. The host fills each tab with rows.
 */
public final class InGameMenu extends FrameLayout {
    public enum Tab { CONTROLS, DISPLAY, MOVE_LIST, SYSTEM }

    public interface Host {
        void fill(InGameMenu menu, Tab tab);
        void onMinimize();
        void onExit();
        void onDismiss();
    }

    public interface Toggle {
        void set(boolean value);
    }

    private static final int ACCENT = 0xffff5252;

    private final Host host;
    private final LinearLayout rows;
    private final ScrollView scroll;
    private final TextView[] tabs = new TextView[Tab.values().length];
    private Tab tab = Tab.CONTROLS;

    public InGameMenu(Context context, Host host) {
        super(context);
        this.host = host;
        setClickable(true);
        setOnClickListener(view -> host.onDismiss());

        LinearLayout panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.HORIZONTAL);
        panel.setBackground(box(0xe6101010, 14, 0xff444444));
        panel.setPadding(dp(8), dp(8), dp(8), dp(8));
        panel.setClickable(true);

        // Only the tabs scroll; Minimizar and Salir stay at the bottom.
        LinearLayout side = new LinearLayout(context);
        side.setOrientation(LinearLayout.VERTICAL);
        ScrollView tabScroll = new ScrollView(context);
        LinearLayout tabList = new LinearLayout(context);
        tabList.setOrientation(LinearLayout.VERTICAL);
        tabScroll.addView(tabList);
        side.addView(tabScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        String[] names = {"Controles", "Display", "Move List", "System"};
        for (Tab value : Tab.values()) {
            TextView button = sideButton(names[value.ordinal()], 0xff2a2a2a);
            MenuIcon icon = new MenuIcon(value, dp(20));
            button.setCompoundDrawables(icon, null, null, null);
            button.setCompoundDrawablePadding(dp(10));
            button.setGravity(Gravity.CENTER_VERTICAL);
            button.setPadding(dp(14), 0, dp(6), 0);
            button.setOnClickListener(view -> show(value));
            tabs[value.ordinal()] = button;
            tabList.addView(button, sideParams());
        }
        View separator = new View(context);
        separator.setBackgroundColor(0xff444444);
        LinearLayout.LayoutParams separatorParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        separatorParams.setMargins(0, dp(2), 0, dp(8));
        side.addView(separator, separatorParams);
        TextView minimize = sideButton("Minimizar", 0xff0b2a35);
        minimize.setOnClickListener(view -> host.onMinimize());
        side.addView(minimize, sideParams());
        TextView exit = sideButton("Salir", 0xff0b2a35);
        exit.setOnClickListener(view -> host.onExit());
        side.addView(exit, sideParams());
        panel.addView(side, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        View divider = new View(context);
        divider.setBackgroundColor(0xff444444);
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(
                dp(1), ViewGroup.LayoutParams.MATCH_PARENT);
        dividerParams.setMargins(dp(8), 0, dp(8), 0);
        panel.addView(divider, dividerParams);

        scroll = new ScrollView(context);
        rows = new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(rows);
        panel.addView(scroll, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 2.4f));

        addView(panel);
        // Same proportions as the reference: about 77% of the width, 83% of the height.
        addOnLayoutChangeListener((view, l, t, r, b, ol, ot, or, ob) -> {
            int width = Math.round((r - l) * 0.77f);
            int height = Math.round((b - t) * 0.86f);
            LayoutParams params = (LayoutParams) panel.getLayoutParams();
            if (params.width != width || params.height != height) {
                params.width = width;
                params.height = height;
                params.gravity = Gravity.CENTER;
                post(() -> panel.setLayoutParams(params));
            }
        });
    }

    public void show(Tab value) {
        boolean sameTab = value == tab;
        tab = value;
        int position = sameTab ? scroll.getScrollY() : 0;
        for (Tab each : Tab.values()) {
            tabs[each.ordinal()].setBackground(
                    box(each == tab ? ACCENT : 0xff2a2a2a, 8, 0));
        }
        rows.removeAllViews();
        host.fill(this, tab);
        scroll.post(() -> scroll.scrollTo(0, position));
    }

    /** Rebuilds the current tab after a value changed. */
    public void refresh() {
        show(tab);
    }

    public void header(String title) {
        TextView view = label(title, 11, 0xff999999);
        view.setLetterSpacing(0.1f);
        view.setPadding(dp(12), dp(12), dp(12), dp(4));
        rows.addView(view);
    }

    public void action(String title, String value, Runnable onClick) {
        LinearLayout row = row();
        row.addView(label(title, 15, 0xffffffff), new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (value != null) row.addView(label(value, 14, 0xffaaaaaa));
        row.setOnClickListener(view -> onClick.run());
        rows.addView(row);
    }

    public void toggle(String title, boolean checked, Toggle listener) {
        LinearLayout row = row();
        row.addView(label(title, 15, 0xffffffff), new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch control = new Switch(getContext());
        control.setChecked(checked);
        int[][] states = {{android.R.attr.state_checked}, {}};
        control.setThumbTintList(new ColorStateList(states, new int[]{ACCENT, 0xffdddddd}));
        control.setTrackTintList(new ColorStateList(states, new int[]{0x88ff5252, 0x66ffffff}));
        control.setClickable(false);
        row.addView(control);
        row.setOnClickListener(view -> {
            boolean value = !control.isChecked();
            control.setChecked(value);
            listener.set(value);
        });
        rows.addView(row);
    }

    public void paragraph(String text) {
        TextView view = label(text, 14, 0xffdddddd);
        view.setPadding(dp(12), dp(8), dp(12), dp(8));
        rows.addView(view);
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(46));
        row.setPadding(dp(12), dp(6), dp(12), dp(6));
        row.setClickable(true);
        return row;
    }

    private TextView label(String text, int size, int color) {
        TextView view = new TextView(getContext());
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private TextView sideButton(String text, int color) {
        TextView view = label(text, 15, 0xffffffff);
        view.setGravity(Gravity.CENTER);
        view.setTypeface(view.getTypeface(), android.graphics.Typeface.BOLD);
        view.setBackground(box(color, 8, 0));
        view.setClickable(true);
        return view;
    }

    private LinearLayout.LayoutParams sideParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        params.setMargins(0, 0, 0, dp(6));
        return params;
    }

    private GradientDrawable box(int color, int radius, int stroke) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        if (stroke != 0) drawable.setStroke(dp(1), stroke);
        return drawable;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
