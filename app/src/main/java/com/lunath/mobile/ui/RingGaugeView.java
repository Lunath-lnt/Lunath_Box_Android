package com.lunath.mobile.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.view.View;

import java.util.Locale;

public class RingGaugeView extends View {
    private final Theme theme;
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valuePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private float progress = 0f; // 0..1
    private float animatedPercent = 0f;
    private boolean hasValue = false;
    private String label = "";
    private int accentColor;
    private ValueAnimator animator;

    public RingGaugeView(Context context, Theme theme, String label) {
        super(context);
        this.theme = theme;
        this.label = label;
        this.accentColor = theme.accent;
        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeCap(Paint.Cap.ROUND);
        trackPaint.setColor(theme.trackBg);
        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        valuePaint.setColor(theme.textPrimary);
        valuePaint.setTypeface(Typeface.DEFAULT_BOLD);
        valuePaint.setTextAlign(Paint.Align.CENTER);
        valuePaint.setFontFeatureSettings("tnum");
        labelPaint.setColor(theme.textSecondary);
        labelPaint.setTextAlign(Paint.Align.CENTER);
    }

    public void setValue(float percent, boolean animate) {
        hasValue = !Float.isNaN(percent);
        float target = hasValue ? Math.max(0f, Math.min(100f, percent)) : 0f;
        if (animator != null) {
            animator.cancel();
        }
        final float startP = progress;
        final float targetP = target / 100f;
        final float startVal = animatedPercent;
        if (!animate) {
            progress = targetP;
            animatedPercent = target;
            invalidate();
            return;
        }
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(560);
        animator.setInterpolator(new android.view.animation.PathInterpolator(0.2f, 0.8f, 0.2f, 1f));
        animator.addUpdateListener(a -> {
            float f = a.getAnimatedFraction();
            progress = startP + (targetP - startP) * f;
            animatedPercent = startVal + (target - startVal) * f;
            invalidate();
        });
        animator.start();
    }

    public void setAccent(int color) {
        this.accentColor = color;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int s = Views.dp(getContext(), 116);
        setMeasuredDimension(resolveSize(s, widthMeasureSpec), resolveSize(s, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float stroke = Views.dp(getContext(), 10);
        trackPaint.setStrokeWidth(stroke);
        arcPaint.setStrokeWidth(stroke);
        arcPaint.setColor(accentColor);

        float pad = stroke / 2f + Views.dp(getContext(), 3);
        rect.set(pad, pad, w - pad, h - pad);
        canvas.drawArc(rect, 0, 360, false, trackPaint);
        if (progress > 0.001f) {
            arcPaint.setShader(new SweepGradient(w / 2f, h / 2f,
                    new int[]{Theme.blendColors(accentColor, android.graphics.Color.WHITE, 0.2f), accentColor, accentColor},
                    new float[]{0f, 0.6f, 1f}));
            canvas.drawArc(rect, -90f, progress * 360f, false, arcPaint);
            arcPaint.setShader(null);
        }

        String big = hasValue ? String.format(Locale.US, "%d%%", Math.round(animatedPercent)) : "--";
        valuePaint.setTextSize(Views.dp(getContext(), 26));
        float cx = w / 2f;
        float cy = h / 2f - Views.dp(getContext(), 4);
        Paint.FontMetrics fm = valuePaint.getFontMetrics();
        canvas.drawText(big, cx, cy - (fm.ascent + fm.descent) / 2f, valuePaint);

        labelPaint.setTextSize(Views.dp(getContext(), 11));
        Paint.FontMetrics lfm = labelPaint.getFontMetrics();
        canvas.drawText(label, cx, cy + Views.dp(getContext(), 22) - (lfm.ascent + lfm.descent) / 2f, labelPaint);
    }
}
