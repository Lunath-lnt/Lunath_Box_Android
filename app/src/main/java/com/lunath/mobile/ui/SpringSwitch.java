package com.lunath.mobile.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

public class SpringSwitch extends View {
    public interface OnToggleListener {
        void onToggle(boolean checked);
    }

    private boolean checked;
    private float thumbProgress;
    private float colorProgress; // 0..1 blend
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Theme theme;
    private OnToggleListener listener;
    private ValueAnimator animator;

    public SpringSwitch(Context context, Theme theme, boolean initiallyChecked, OnToggleListener listener) {
        super(context);
        this.theme = theme;
        this.checked = initiallyChecked;
        this.thumbProgress = initiallyChecked ? 1f : 0f;
        this.colorProgress = initiallyChecked ? 1f : 0f;
        this.listener = listener;
        setClickable(true);
        setFocusable(true);
        setOnClickListener(v -> setChecked(!this.checked, true));
        Views.pressScale(this, 0.94f);
    }

    public boolean isChecked() {
        return checked;
    }

    public void setChecked(boolean value, boolean animate) {
        if (this.checked == value && !animate) {
            thumbProgress = value ? 1f : 0f;
            colorProgress = thumbProgress;
            invalidate();
            return;
        }
        this.checked = value;
        if (animator != null) {
            animator.cancel();
        }
        if (animate) {
            float start = thumbProgress;
            float target = value ? 1f : 0f;
            animator = ValueAnimator.ofFloat(0f, 1f);
            animator.setDuration(360);
            animator.setInterpolator(new SpringInterpolator(value ? 0.76 : 0.82, 12f));
            animator.addUpdateListener(a -> {
                float f = (float) a.getAnimatedValue();
                thumbProgress = start + (target - start) * f;
                colorProgress = Math.max(0f, Math.min(1f, start + (target - start) * Math.min(1f, f)));
                invalidate();
            });
            animator.start();
        } else {
            thumbProgress = value ? 1f : 0f;
            colorProgress = thumbProgress;
            invalidate();
        }
        if (listener != null) {
            listener.onToggle(value);
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = Views.dp(getContext(), 44);
        int h = Views.dp(getContext(), 26);
        setMeasuredDimension(resolveSize(w, widthMeasureSpec), resolveSize(h, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float radius = h / 2f;
        int offColor = theme.dark ? 0x2BFFFFFF : 0x21000000;
        paint.setColor(Theme.blendColors(offColor, theme.accent, Math.max(0f, Math.min(1f, colorProgress))));
        canvas.drawRoundRect(new RectF(0, 0, w, h), radius, radius, paint);

        float margin = Views.dp(getContext(), 3);
        float thumbR = radius - margin;
        float leftPos = margin + thumbR;
        float rightPos = w - margin - thumbR;
        float cx = leftPos + (rightPos - leftPos) * thumbProgress;
        // Squash/stretch while moving
        float stretch = (float) Math.sin(Math.PI * Math.max(0f, Math.min(1f, thumbProgress))) * Views.dp(getContext(), 2.5f);
        paint.setColor(android.graphics.Color.WHITE);
        paint.setShadowLayer(Views.dp(getContext(), 2), 0, Views.dp(getContext(), 1), 0x26000000);
        canvas.drawRoundRect(new RectF(cx - thumbR - stretch, margin, cx + thumbR + stretch, h - margin),
                thumbR, thumbR, paint);
        paint.setShadowLayer(0, 0, 0, 0);
    }
}
