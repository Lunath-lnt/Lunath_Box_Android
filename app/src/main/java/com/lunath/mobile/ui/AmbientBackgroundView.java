package com.lunath.mobile.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

/**
 * Clean frosted wallpaper canvas with soft pastel radial light blobs (blue / violet / pink in light mode,
 * deep indigo / violet in dark mode). Tuned so real-time backdrop blur behind the floating glass bar
 * and translucent cards produces genuine luminous color instead of dull grey.
 */
public class AmbientBackgroundView extends View {
    private final Theme theme;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public AmbientBackgroundView(Context context, Theme theme) {
        super(context);
        this.theme = theme;
        setLayerType(LAYER_TYPE_SOFTWARE, null);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w == 0 || h == 0) {
            canvas.drawColor(theme.bgPage);
            return;
        }
        LinearGradient baseGrad = theme.dark
                ? new LinearGradient(0, 0, w * 0.65f, h, new int[]{Color.rgb(8, 12, 26), Color.rgb(11, 18, 36), Color.rgb(17, 22, 44)},
                        null, Shader.TileMode.CLAMP)
                : new LinearGradient(0, 0, w * 0.7f, h, new int[]{Color.rgb(241, 245, 255), Color.rgb(234, 240, 255), Color.rgb(248, 241, 255)},
                        null, Shader.TileMode.CLAMP);
        paint.setShader(baseGrad);
        canvas.drawRect(0, 0, w, h, paint);
        paint.setShader(null);

        float boost = theme.liquidGlass ? (1.0f + 0.28f * theme.glassIntensity) : 1.0f;
        float m = Math.max(w, h);
        if (!theme.dark) {
            drawHalo(canvas, w * 0.10f, h * 0.03f, m * 0.60f, scaleAlpha(Color.argb(64, 91, 124, 255), boost));
            drawHalo(canvas, w * 0.95f, h * 0.18f, m * 0.56f, scaleAlpha(Color.argb(56, 176, 107, 255), boost));
            drawHalo(canvas, w * 0.48f, h * 0.95f, m * 0.62f, scaleAlpha(Color.argb(52, 255, 141, 197), boost));
            drawHalo(canvas, w * 0.76f, h * 0.64f, m * 0.44f, scaleAlpha(Color.argb(34, 98, 196, 255), boost));
        } else {
            drawHalo(canvas, w * 0.08f, h * 0.04f, m * 0.62f, scaleAlpha(Color.argb(104, 74, 99, 255), boost));
            drawHalo(canvas, w * 0.92f, h * 0.20f, m * 0.58f, scaleAlpha(Color.argb(84, 122, 62, 200), boost));
            drawHalo(canvas, w * 0.45f, h * 0.92f, m * 0.62f, scaleAlpha(Color.argb(66, 126, 48, 142), boost));
        }
    }

    private int scaleAlpha(int color, float factor) {
        int a = Math.min(255, Math.round(Color.alpha(color) * factor));
        return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color));
    }

    private void drawHalo(Canvas canvas, float cx, float cy, float radius, int centerColor) {
        int midColor = Color.argb(Math.round(Color.alpha(centerColor) * 0.48f), Color.red(centerColor), Color.green(centerColor), Color.blue(centerColor));
        paint.setShader(new RadialGradient(cx, cy, radius,
                new int[]{centerColor, midColor, Color.TRANSPARENT},
                new float[]{0f, 0.46f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, radius, paint);
        paint.setShader(null);
    }
}

