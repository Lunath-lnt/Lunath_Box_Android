package com.lunath.mobile.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

public class SparklineView extends View {
    private static final int MAX_POINTS = 42;
    private final Theme theme;
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<Float> target = new ArrayList<>();
    private final List<Float> display = new ArrayList<>();
    private ValueAnimator morphAnim;
    private float maxScale = 100f;

    public SparklineView(Context context, Theme theme) {
        super(context);
        this.theme = theme;
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(Views.dp(context, 2.2f));
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        linePaint.setStrokeJoin(Paint.Join.ROUND);
        linePaint.setColor(theme.accent);
        fillPaint.setStyle(Paint.Style.FILL);
        dotPaint.setStyle(Paint.Style.FILL);
        dotPaint.setColor(theme.accent);
    }

    public void addSample(float value) {
        if (Float.isNaN(value) || Float.isInfinite(value)) {
            return;
        }
        float clamped = Math.max(0f, Math.min(120f, value));
        target.add(clamped);
        while (target.size() > MAX_POINTS) {
            target.remove(0);
        }
        if (display.size() > target.size()) {
            while (display.size() > target.size()) {
                display.remove(0);
            }
        } else {
            while (display.size() < target.size()) {
                display.add(target.get(target.size() - 1));
            }
        }
        maxScale = Math.max(60f, computeP95(target) * 1.25f);

        final List<Float> from = new ArrayList<>(display);
        final List<Float> to = new ArrayList<>(target);
        if (morphAnim != null) {
            morphAnim.cancel();
        }
        morphAnim = ValueAnimator.ofFloat(0f, 1f);
        morphAnim.setDuration(420);
        morphAnim.setInterpolator(new android.view.animation.PathInterpolator(0.2f, 0.8f, 0.2f, 1f));
        morphAnim.addUpdateListener(a -> {
            float f = a.getAnimatedFraction();
            int n = to.size();
            for (int i = 0; i < n; i++) {
                float fv = i < from.size() ? from.get(i) : to.get(i);
                display.set(i, fv + (to.get(i) - fv) * f);
            }
            invalidate();
        });
        morphAnim.start();
    }

    private static float computeP95(List<Float> list) {
        float m = 0f;
        for (float f : list) {
            if (f > m) {
                m = f;
            }
        }
        return m;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int h = Views.dp(getContext(), 48);
        setMeasuredDimension(resolveSize(Views.dp(getContext(), 120), widthMeasureSpec), resolveSize(h, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int n = display.size();
        if (n < 2) {
            // Idle baseline shimmer line
            linePaint.setAlpha(70);
            canvas.drawLine(0, getHeight() * 0.65f, getWidth(), getHeight() * 0.65f, linePaint);
            linePaint.setAlpha(255);
            return;
        }
        float w = getWidth();
        float h = getHeight();
        float padV = Views.dp(getContext(), 5);
        float usableH = Math.max(1f, h - padV * 2f);
        Path line = new Path();
        float[] xs = new float[n];
        float[] ys = new float[n];
        for (int i = 0; i < n; i++) {
            xs[i] = n == 1 ? w / 2f : (w * i) / (n - 1f);
            ys[i] = h - padV - (display.get(i) / maxScale) * usableH;
        }
        line.moveTo(xs[0], ys[0]);
        for (int i = 1; i < n; i++) {
            float mx = (xs[i - 1] + xs[i]) / 2f;
            float my = (ys[i - 1] + ys[i]) / 2f;
            line.quadTo(xs[i - 1], ys[i - 1], mx, my);
        }
        line.lineTo(xs[n - 1], ys[n - 1]);

        Path fill = new Path(line);
        fill.lineTo(xs[n - 1], h);
        fill.lineTo(xs[0], h);
        fill.close();
        fillPaint.setShader(new LinearGradient(0, 0, 0, h,
                theme.accentSoft(theme.dark ? 78 : 62), theme.accentSoft(0), Shader.TileMode.CLAMP));
        canvas.drawPath(fill, fillPaint);
        canvas.drawPath(line, linePaint);

        dotPaint.setColor(theme.accentSoft(50));
        canvas.drawCircle(xs[n - 1], ys[n - 1], Views.dp(getContext(), 6), dotPaint);
        dotPaint.setColor(theme.accent);
        canvas.drawCircle(xs[n - 1], ys[n - 1], Views.dp(getContext(), 3), dotPaint);
    }
}
