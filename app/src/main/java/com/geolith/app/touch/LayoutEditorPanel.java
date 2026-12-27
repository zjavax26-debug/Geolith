package com.geolith.app.touch;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/** Floating, draggable window of the layout editor. */
public final class LayoutEditorPanel extends LinearLayout {
    public interface Host {
        void onGridChanged(int grid);
        void onDone();
    }

    private static final int[] GRIDS = {0, 10, 20, 30, 40, 60};
    private static final int ACCENT = 0xff03dac5;

    private final TouchControlsView controls;
    private final Host host;
    private final TextView modeButton;
    private final TextView gridButton;
    private final TextView undoButton;
    private final SeekBar slider;
    private boolean opacityMode;
    private int grid = 30;
    private float downX;
    private float downY;

    public LayoutEditorPanel(Context context, TouchControlsView controls, Host host) {
        super(context);
        this.controls = controls;
        this.host = host;
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        setPadding(dp(6), dp(4), dp(6), dp(8));
        setBackground(box(0xe6000000, 14, 0xff444444));
        setClickable(true);

        View handle = new View(context);
        handle.setBackground(box(0xff666666, 3, 0));
        android.widget.FrameLayout handleArea = new android.widget.FrameLayout(context);
        handleArea.addView(handle, new android.widget.FrameLayout.LayoutParams(
                dp(44), dp(12), Gravity.CENTER));
        handleArea.setOnTouchListener((view, event) -> drag(event));
        addView(handleArea, new LayoutParams(LayoutParams.MATCH_PARENT, dp(28)));

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(HORIZONTAL);
        modeButton = button(row, "Size");
        gridButton = button(row, "Grid 30");
        undoButton = button(row, "Undo");
        TextView reset = button(row, "Reset");
        TextView done = button(row, "Done");
        addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, dp(38)));

        slider = new SeekBar(context);
        slider.setProgressTintList(ColorStateList.valueOf(ACCENT));
        slider.setThumbTintList(ColorStateList.valueOf(ACCENT));
        LayoutParams sliderParams = new LayoutParams(LayoutParams.MATCH_PARENT, dp(36));
        sliderParams.topMargin = dp(4);
        addView(slider, sliderParams);

        modeButton.setOnClickListener(view -> {
            opacityMode = !opacityMode;
            sync();
        });
        gridButton.setOnClickListener(view -> {
            int next = 0;
            for (int i = 0; i < GRIDS.length; i++) {
                if (GRIDS[i] == grid) next = (i + 1) % GRIDS.length;
            }
            setGrid(GRIDS[next]);
            host.onGridChanged(grid);
        });
        undoButton.setOnClickListener(view -> controls.undo());
        reset.setOnClickListener(view -> controls.resetLayout());
        done.setOnClickListener(view -> host.onDone());
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (!fromUser) return;
                if (opacityMode) {
                    controls.setSelectedAlpha(ControlLayout.MIN_ALPHA
                            + progress / 100f * (1f - ControlLayout.MIN_ALPHA));
                } else {
                    controls.setSelectedScale(ControlLayout.MIN_SCALE + progress / 100f
                            * (ControlLayout.MAX_SCALE - ControlLayout.MIN_SCALE));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
                controls.saveUndoPoint();
                sync();
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                sync();
            }
        });
        sync();
    }

    public void setGrid(int value) {
        grid = value;
        controls.setGrid(value);
        gridButton.setText(value == 0 ? "Grid off" : "Grid " + value);
    }

    /** Updates the buttons and slider from the editor state. */
    public void sync() {
        modeButton.setText(opacityMode ? "Opacity" : "Size");
        String selected = controls.getSelected();
        slider.setEnabled(selected != null);
        undoButton.setEnabled(controls.canUndo());
        undoButton.setAlpha(controls.canUndo() ? 1f : 0.4f);
        if (slider.isPressed()) return;
        if (selected == null) {
            slider.setProgress(50);
            return;
        }
        ControlLayout.Placement placement = controls.getControlLayout().get(selected);
        float fraction = opacityMode
                ? (placement.alpha - ControlLayout.MIN_ALPHA) / (1f - ControlLayout.MIN_ALPHA)
                : (placement.scale - ControlLayout.MIN_SCALE)
                        / (ControlLayout.MAX_SCALE - ControlLayout.MIN_SCALE);
        slider.setProgress(Math.round(fraction * 100f));
    }

    private boolean drag(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            downX = event.getRawX() - getTranslationX();
            downY = event.getRawY() - getTranslationY();
        } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
            View parent = (View) getParent();
            float x = event.getRawX() - downX;
            float y = event.getRawY() - downY;
            setTranslationX(ControlLayout.clamp(x, -getLeft(),
                    parent.getWidth() - getRight()));
            setTranslationY(ControlLayout.clamp(y, -getTop(),
                    parent.getHeight() - getBottom()));
        }
        return true;
    }

    private TextView button(LinearLayout row, String text) {
        TextView view = new TextView(getContext());
        view.setText(text);
        view.setTextColor(0xffffffff);
        view.setTextSize(13);
        view.setGravity(Gravity.CENTER);
        view.setTypeface(view.getTypeface(), android.graphics.Typeface.BOLD);
        view.setBackground(box(0xff0b2a35, 6, 0));
        view.setClickable(true);
        LayoutParams params = new LayoutParams(0, LayoutParams.MATCH_PARENT, 1f);
        params.setMargins(dp(3), 0, dp(3), 0);
        row.addView(view, params);
        return view;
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
