package com.lunath.mobile.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

public class SegmentedControl extends ViewGroup {
    public interface OnSegmentListener {
        void onSelected(int index);
    }

    private final Theme theme;
    private final View indicator;
    private final TextView[] labels;
    private int selectedIndex = 0;
    private boolean laidOutOnce = false;
    private OnSegmentListener listener;
    private ValueAnimator indicatorAnimator;

    public SegmentedControl(Context context, Theme theme, String[] titles) {
        super(context);
        this.theme = theme;
        int pad = Views.dp(context, 4);
        setPadding(pad, pad, pad, pad);
        setBackground(Views.shape(context, 12, theme.trackBg, 0, 0));
        setClipChildren(false);

        indicator = new View(context);
        GradientDrawable gd = Views.shape(context, 10, theme.dark ? 0xFF2B2E37 : Color.WHITE, 1, theme.tabPillStroke);
        indicator.setBackground(gd);
        indicator.setElevation(0f);
        indicator.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), Views.dp(getContext(), 10));
            }
        });
        super.addView(indicator, new LayoutParams(0, 0));

        labels = new TextView[titles.length];
        for (int i = 0; i < titles.length; i++) {
            final int idx = i;
            TextView tv = Views.text(context, titles[i], 13, i == 0 ? theme.accent : theme.textSecondary, true);
            tv.setElevation(Views.dp(context, 4));
            tv.setGravity(Gravity.CENTER);
            tv.setMaxLines(1);
            tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
            tv.setPadding(Views.dp(context, 4), 0, Views.dp(context, 4), 0);
            tv.setClickable(true);
            tv.setOnClickListener(v -> select(idx, true, true));
            labels[i] = tv;
            super.addView(tv, new LayoutParams(0, 0));
        }
        setMinimumHeight(Views.dp(context, 44));
    }

    public void setOnSegmentListener(OnSegmentListener l) {
        this.listener = l;
    }

    public int getSelectedIndex() {
        return selectedIndex;
    }

    public void select(int index, boolean animate, boolean notify) {
        if (index < 0 || index >= labels.length) {
            return;
        }
        final int prev = this.selectedIndex;
        this.selectedIndex = index;
        for (int i = 0; i < labels.length; i++) {
            animateLabelColor(labels[i], i == index ? theme.accent : theme.textSecondary, animate);
        }
        if (animate) {
            labels[index].animate().cancel();
            labels[index].setScaleX(1.05f);
            labels[index].setScaleY(1.05f);
            labels[index].animate().scaleX(1f).scaleY(1f).setDuration(300).setInterpolator(new SpringInterpolator(0.7, 13f)).start();
        }
        updateIndicator(prev, index, animate);
        if (notify && listener != null) {
            listener.onSelected(index);
        }
    }

    private void animateLabelColor(TextView tv, int targetColor, boolean animate) {
        int startColor = tv.getCurrentTextColor();
        if (!animate) {
            tv.setTextColor(targetColor);
            return;
        }
        ValueAnimator va = ValueAnimator.ofObject(new android.animation.ArgbEvaluator(), startColor, targetColor);
        va.setDuration(220);
        va.addUpdateListener(a -> tv.setTextColor((int) a.getAnimatedValue()));
        va.start();
    }

    private void updateIndicator(int prevIndex, int newIndex, boolean animate) {
        if (getWidth() == 0) {
            return;
        }
        int pad = Views.dp(getContext(), 4);
        int slotW = (getWidth() - pad * 2) / labels.length;
        indicator.layout(pad, pad, pad + slotW, getHeight() - pad);
        indicator.setPivotX(slotW / 2f);
        indicator.setPivotY((getHeight() - 2 * pad) / 2f);
        indicator.setVisibility(VISIBLE);

        float target = newIndex * (float) slotW;
        float start = prevIndex * (float) slotW;
        if (indicatorAnimator != null) {
            indicatorAnimator.cancel();
            indicatorAnimator = null;
        }
        if (!animate || !laidOutOnce) {
            indicator.setTranslationX(target);
            indicator.setScaleX(1f);
            laidOutOnce = true;
            return;
        }
        indicator.setTranslationX(start);
        indicatorAnimator = ValueAnimator.ofFloat(0f, 1f);
        indicatorAnimator.setDuration(440);
        indicatorAnimator.setInterpolator(new SpringInterpolator(0.78, 11f));
        indicatorAnimator.addUpdateListener(a -> {
            float f = (float) a.getAnimatedValue();
            indicator.setTranslationX(start + (target - start) * f);
            float t = a.getAnimatedFraction();
            float stretch = (float) Math.sin(Math.PI * t) * 0.055f;
            indicator.setScaleX(1f + stretch);
        });
        indicatorAnimator.start();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int h = Views.dp(getContext(), 44);
        setMeasuredDimension(w, h);
        int pad = Views.dp(getContext(), 4);
        int childW = Math.max(1, (w - pad * 2) / labels.length);
        indicator.measure(MeasureSpec.makeMeasureSpec(childW, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h - pad * 2, MeasureSpec.EXACTLY));
        for (TextView tv : labels) {
            tv.measure(MeasureSpec.makeMeasureSpec(childW, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(h - pad * 2, MeasureSpec.EXACTLY));
        }
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int pad = Views.dp(getContext(), 4);
        int slotW = (r - l - pad * 2) / labels.length;
        for (int i = 0; i < labels.length; i++) {
            int left = pad + i * slotW;
            labels[i].layout(left, pad, left + slotW, (b - t) - pad);
        }
        updateIndicator(selectedIndex, selectedIndex, false);
    }
}
