package com.lunath.mobile.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

public class SkeletonView extends View {
    private final Theme theme;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float heightFraction;
    private ValueAnimator animator;

    public SkeletonView(Context context, Theme theme, float heightFraction) {
        super(context);
        this.theme = theme;
        this.heightFraction = heightFraction;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        startAnim();
    }

    private void startAnim() {
        if (animator != null) {
            return;
        }
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(950);
        animator.setRepeatMode(ValueAnimator.REVERSE);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.addUpdateListener(a -> invalidate());
        animator.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float wave = (float) Math.sin(Math.PI * (animator != null ? animator.getAnimatedFraction() : 0.5f));
        int alpha = (theme.dark ? 30 : 20) + Math.round(wave * 20);
        paint.setColor(android.graphics.Color.argb(alpha,
                android.graphics.Color.red(theme.textSecondary),
                android.graphics.Color.green(theme.textSecondary),
                android.graphics.Color.blue(theme.textSecondary)));
        float h = getHeight() * heightFraction;
        float top = (getHeight() - h) / 2f;
        canvas.drawRoundRect(new RectF(0, top, getWidth(), top + h), h / 2f, h / 2f, paint);
    }
}
