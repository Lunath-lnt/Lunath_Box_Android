package com.lunath.mobile.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

public class ProgressLineView extends View {
    private final Theme theme;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float progress = 0f;
    private int customColor = 0;
    private ValueAnimator animator;
    private final float thicknessDp;

    public ProgressLineView(Context context, Theme theme) {
        this(context, theme, 4f);
    }

    public ProgressLineView(Context context, Theme theme, float thicknessDp) {
        super(context);
        this.theme = theme;
        this.thicknessDp = thicknessDp;
    }

    public void setColor(int color) {
        this.customColor = color;
        invalidate();
    }

    public void setProgress(float pct0to100, boolean animate) {
        float target = Math.max(0f, Math.min(100f, pct0to100)) / 100f;
        if (animator != null) {
            animator.cancel();
        }
        if (!animate) {
            progress = target;
            invalidate();
            return;
        }
        float start = progress;
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(460);
        animator.setInterpolator(new SpringInterpolator(0.88, 11f));
        animator.addUpdateListener(a -> {
            progress = start + (target - start) * a.getAnimatedFraction();
            invalidate();
        });
        animator.start();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int h = Views.dp(getContext(), thicknessDp);
        setMeasuredDimension(resolveSize(Views.dp(getContext(), 100), widthMeasureSpec), h);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float r = h / 2f;
        paint.setColor(theme.trackBg);
        canvas.drawRoundRect(0, 0, w, h, r, r, paint);
        float fillW = Math.max(progress > 0f ? h : 0f, w * progress);
        if (fillW > 0) {
            paint.setColor(customColor != 0 ? customColor : theme.accent);
            canvas.drawRoundRect(0, 0, fillW, h, r, r, paint);
        }
    }
}
