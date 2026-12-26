package com.lunath.mobile.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

public class CheckBoxView extends View {
    private boolean checked;
    private float progress;
    private final Theme theme;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private android.animation.ValueAnimator animator;

    public CheckBoxView(Context context, Theme theme, boolean initial) {
        super(context);
        this.theme = theme;
        this.checked = initial;
        this.progress = initial ? 1f : 0f;
        setClickable(true);
        setOnClickListener(v -> toggle());
    }

    public boolean isChecked() {
        return checked;
    }

    public void setCheckedSilently(boolean value) {
        this.checked = value;
        this.progress = value ? 1f : 0f;
        if (animator != null) animator.cancel();
        invalidate();
    }

    public void toggle() {
        checked = !checked;
        if (animator != null) animator.cancel();
        float start = progress;
        float end = checked ? 1f : 0f;
        animator = android.animation.ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(280);
        animator.setInterpolator(new SpringInterpolator(0.7, 12f));
        animator.addUpdateListener(a -> {
            progress = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int s = Views.dp(getContext(), 22);
        setMeasuredDimension(s, s);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        RectF r = new RectF(1, 1, w - 1, h - 1);
        float radius = Views.dp(getContext(), 7);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(checked ? Theme.blendColors(theme.trackBg, theme.accent, Math.min(1f, progress))
                : theme.inputBg);
        canvas.drawRoundRect(r, radius, radius, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Views.dp(getContext(), 1.5f));
        paint.setColor(checked ? theme.accent : theme.textMuted);
        canvas.drawRoundRect(r, radius, radius, paint);

        if (progress > 0.05f) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Views.dp(getContext(), 2.2f));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(Color.WHITE);
            Path path = new Path();
            float p = Math.min(1f, progress);
            float x1 = w * 0.28f, y1 = h * 0.52f;
            float x2 = w * 0.44f, y2 = h * 0.68f;
            float x3 = w * 0.74f, y3 = h * 0.34f;
            path.moveTo(x1, y1);
            float seg1 = Math.min(1f, p / 0.45f);
            path.lineTo(x1 + (x2 - x1) * seg1, y1 + (y2 - y1) * seg1);
            if (p > 0.45f) {
                float seg2 = (p - 0.45f) / 0.55f;
                path.lineTo(x2 + (x3 - x2) * seg2, y2 + (y3 - y2) * seg2);
            }
            canvas.drawPath(path, paint);
        }
    }
}
