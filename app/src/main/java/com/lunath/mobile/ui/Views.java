package com.lunath.mobile.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.LinearGradient;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lunath.mobile.core.PerfTierController;

public final class Views {
    public static final int BADGE_CORAL = 0;
    public static final int BADGE_BLUE = 1;
    public static final int BADGE_MINT = 2;
    public static final int BADGE_AMBER = 3;
    public static final int BADGE_PURPLE = 4;
    public static final int BADGE_PINK = 5;
    public static final int BADGE_CYAN = 6;

    private Views() {
    }

    public static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    public static LinearLayout vbox(Context context) {
        LinearLayout ll = new LinearLayout(context);
        ll.setOrientation(LinearLayout.VERTICAL);
        return ll;
    }

    public static LinearLayout hbox(Context context) {
        LinearLayout ll = new LinearLayout(context);
        ll.setOrientation(LinearLayout.HORIZONTAL);
        ll.setGravity(Gravity.CENTER_VERTICAL);
        return ll;
    }

    public static LinearLayout.LayoutParams lp(ViewGroup.MarginLayoutParams lp, int width, int height) {
        return new LinearLayout.LayoutParams(width, height);
    }

    public static LinearLayout.LayoutParams lpw(Theme t, int widthDp, int heightDp, int left, int top, int right, int bottom, Context c) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                widthDp == -1 ? ViewGroup.LayoutParams.MATCH_PARENT
                        : widthDp == -2 ? ViewGroup.LayoutParams.WRAP_CONTENT : dp(c, widthDp),
                heightDp == -1 ? ViewGroup.LayoutParams.MATCH_PARENT
                        : heightDp == -2 ? ViewGroup.LayoutParams.WRAP_CONTENT : dp(c, heightDp));
        lp.setMargins(dp(c, left), dp(c, top), dp(c, right), dp(c, bottom));
        return lp;
    }

    public static LinearLayout.LayoutParams lpwF(float weight, int topDp, Context c, Theme t) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight);
        lp.setMargins(dp(c, 6), dp(c, topDp), dp(c, 6), 0);
        return lp;
    }

    public static GradientDrawable shape(Context c, float radiusDp, int fill, int strokeWidthDp, int strokeColor) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setCornerRadius(dp(c, radiusDp));
        gd.setColor(fill);
        if (strokeWidthDp > 0) {
            gd.setStroke(dp(c, strokeWidthDp), strokeColor);
        }
        return gd;
    }

    public static View card(Context c, Theme t) {
        LinearLayout ll = vbox(c);
        ll.setPadding(dp(c, 18), dp(c, 18), dp(c, 18), dp(c, 18));
        applyCardBg(ll, c, t);
        return ll;
    }

    public static View card(Context c, Theme t, boolean clickable) {
        View v = card(c, t);
        if (clickable) {
            pressScale(v, 0.975f);
            v.setForeground(ripple(c, 20, t.rippleColor));
        }
        return v;
    }

    public static void applyCardBg(View v, Context c, Theme t) {
        v.setBackground(new SoftCardDrawable(c, t));
        v.setElevation(dp(c, t.dark ? 0.5f : 3.5f));
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            int sc = t.dark ? android.graphics.Color.argb(56, 0, 0, 0) : android.graphics.Color.argb(26, 34, 52, 110);
            v.setOutlineAmbientShadowColor(sc);
            v.setOutlineSpotShadowColor(sc);
        }
    }

    public static RippleDrawable ripple(Context c, float radiusDp, int rippleColor) {
        GradientDrawable mask = shape(c, radiusDp, Color.WHITE, 0, 0);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), null, mask);
    }

    public static TextView text(Context c, CharSequence value, float sp, int color, boolean bold) {
        TextView tv = new TextView(c);
        tv.setText(value);
        tv.setTextSize(sp);
        tv.setTextColor(color);
        tv.setTypeface(bold ? Typeface.create("sans-serif-medium", Typeface.BOLD) : Typeface.create("sans-serif", Typeface.NORMAL));
        tv.setLineSpacing(dp(c, 2), 1.05f);
        return tv;
    }

    public static TextView numText(Context c, CharSequence value, float sp, int color, boolean bold) {
        TextView tv = text(c, value, sp, color, bold);
        tv.setFontFeatureSettings("tnum");
        tv.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.create("sans-serif", Typeface.NORMAL));
        return tv;
    }

    public static ImageView icon(Context c, int resId, int tintColor, int sizeDp) {
        ImageView iv = new ImageView(c);
        iv.setImageResource(resId);
        iv.setImageTintList(ColorStateList.valueOf(tintColor));
        iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int pad = Math.max(0, Math.round(sizeDp * 0.06f));
        iv.setPadding(pad, pad, pad, pad);
        return iv;
    }

    public static FrameLayout iconBadge(Context c, Theme t, int iconRes, int palette) {
        float alpha = t.dark ? 0.17f : 0.10f;
        int fg;
        switch (palette) {
            case BADGE_BLUE: fg = Color.rgb(74, 158, 255); break;
            case BADGE_MINT: fg = Color.rgb(31, 169, 122); break;
            case BADGE_AMBER: fg = Color.rgb(229, 148, 18); break;
            case BADGE_PURPLE: fg = Color.rgb(139, 92, 246); break;
            case BADGE_PINK: fg = Color.rgb(236, 72, 153); break;
            case BADGE_CYAN: fg = Color.rgb(14, 165, 183); break;
            case BADGE_CORAL:
            default:
                fg = palette == BADGE_CORAL ? Color.rgb(255, 106, 94) : t.accent;
                break;
        }
        int bg = Color.argb(Math.round(alpha * 255), Color.red(fg), Color.green(fg), Color.blue(fg));
        FrameLayout box = new FrameLayout(c);
        int size = dp(c, 40);
        box.setBackground(shape(c, 11, bg, 0, 0));
        ImageView iv = icon(c, iconRes, fg, 22);
        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(dp(c, 22), dp(c, 22), Gravity.CENTER);
        box.addView(iv, flp);
        box.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        return box;
    }

    public static FrameLayout iconBadgeSized(Context c, Theme t, int iconRes, int palette, int boxDp, int iconDp) {
        FrameLayout box = iconBadge(c, t, iconRes, palette);
        box.getLayoutParams().width = dp(c, boxDp);
        box.getLayoutParams().height = dp(c, boxDp);
        ((FrameLayout.LayoutParams) box.getChildAt(0).getLayoutParams()).width = dp(c, iconDp);
        ((FrameLayout.LayoutParams) box.getChildAt(0).getLayoutParams()).height = dp(c, iconDp);
        box.setBackground(shape(c, boxDp * 0.28f, bgColorForPalette(palette, t), 0, 0));
        return box;
    }

    private static int bgColorForPalette(int palette, Theme t) {
        float alpha = t.dark ? 0.17f : 0.11f;
        int fg;
        switch (palette) {
            case BADGE_BLUE: fg = Color.rgb(74, 158, 255); break;
            case BADGE_MINT: fg = Color.rgb(31, 169, 122); break;
            case BADGE_AMBER: fg = Color.rgb(229, 148, 18); break;
            case BADGE_PURPLE: fg = Color.rgb(139, 92, 246); break;
            case BADGE_PINK: fg = Color.rgb(236, 72, 153); break;
            case BADGE_CYAN: fg = Color.rgb(14, 165, 183); break;
            default: fg = Color.rgb(255, 106, 94);
        }
        return Color.argb(Math.round(alpha * 255), Color.red(fg), Color.green(fg), Color.blue(fg));
    }

    public static View divider(Context c, Theme t, int leftMarginDp) {
        View v = new View(c);
        v.setBackgroundColor(t.divider);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(c, 0.6f)));
        lp.setMargins(dp(c, leftMarginDp), dp(c, 12), 0, dp(c, 12));
        v.setLayoutParams(lp);
        return v;
    }

    public static TextView primaryButton(Context c, Theme t, String label) {
        TextView tv = text(c, label, 14, Color.WHITE, true);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(shape(c, 12, t.accent, 0, 0));
        tv.setMinHeight(dp(c, 44));
        tv.setPadding(dp(c, 16), dp(c, 11), dp(c, 16), dp(c, 11));
        pressScale(tv, 0.975f);
        tv.setForeground(ripple(c, 12, Color.argb(36, 255, 255, 255)));
        return tv;
    }

    public static LinearLayout iconButtonRow(Context c, Theme t, int iconRes, String label, boolean solid) {
        LinearLayout row = hbox(c);
        row.setGravity(Gravity.CENTER);
        row.setPadding(dp(c, 14), 0, dp(c, 14), 0);
        int fg = solid ? Color.WHITE : t.accent;
        ImageView iv = icon(c, iconRes, fg, 16);
        LinearLayout.LayoutParams ivlp = new LinearLayout.LayoutParams(dp(c, 16), dp(c, 16));
        ivlp.setMargins(0, 0, dp(c, 6), 0);
        row.addView(iv, ivlp);
        TextView tv = text(c, label, 13.5f, fg, true);
        row.addView(tv);
        row.setMinimumHeight(dp(c, 42));
        if (solid) {
            row.setBackground(shape(c, 12, t.accent, 0, 0));
        } else {
            row.setBackground(shape(c, 12, t.accentSoft(t.dark ? 34 : 24), 1, t.accentSoft(48)));
        }
        pressScale(row, 0.975f);
        row.setForeground(ripple(c, 12, solid ? Color.argb(36, 255, 255, 255) : t.rippleColor));
        return row;
    }

    public static TextView ghostButton(Context c, Theme t, String label) {
        TextView tv = text(c, label, 13, t.textPrimary, true);
        tv.setGravity(Gravity.CENTER);
        tv.setMinHeight(dp(c, 42));
        tv.setPadding(dp(c, 14), dp(c, 6), dp(c, 14), dp(c, 6));
        tv.setBackground(shape(c, 11, t.chipBg, 1, t.divider));
        pressScale(tv, 0.975f);
        tv.setForeground(ripple(c, 11, t.rippleColor));
        return tv;
    }

    public static TextView pillTag(Context c, String label, int bgColor, int fgColor) {
        TextView tv = text(c, label, 10.5f, fgColor, true);
        tv.setBackground(shape(c, 6, bgColor, 0, 0));
        tv.setPadding(dp(c, 6), dp(c, 2), dp(c, 6), dp(c, 2));
        tv.setGravity(Gravity.CENTER);
        return tv;
    }

    public static void pressScale(View v, float downScale) {
        final int touchSlop = ViewConfiguration.get(v.getContext()).getScaledTouchSlop();
        v.setOnTouchListener(new View.OnTouchListener() {
            float downX, downY;
            boolean moved;
            @Override
            public boolean onTouch(View view, MotionEvent ev) {
                switch (ev.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = ev.getRawX();
                        downY = ev.getRawY();
                        moved = false;
                        view.animate().cancel();
                        view.animate().scaleX(downScale).scaleY(downScale).setDuration(120).start();
                        break;
                    case MotionEvent.ACTION_MOVE:
                        if (Math.abs(ev.getRawX() - downX) > touchSlop || Math.abs(ev.getRawY() - downY) > touchSlop) {
                            moved = true;
                            view.animate().cancel();
                            view.animate().scaleX(1f).scaleY(1f).setDuration(160).start();
                        }
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        view.animate().cancel();
                        view.animate().scaleX(1f).scaleY(1f).setInterpolator(new SpringInterpolator(0.72, 12f)).setDuration(340).start();
                        break;
                    default:
                        break;
                }
                return false;
            }
        });
    }

    public static void animateCardsIn(ViewGroup container) {
        animateCardsIn(container, null);
    }

    public static void animateCardsIn(ViewGroup container, Theme theme) {
        if (theme != null && theme.perfTier == PerfTierController.Tier.POWER_SAVE) {
            for (int i = 0; i < container.getChildCount(); i++) {
                View child = container.getChildAt(i);
                if (child == null) continue;
                child.animate().cancel();
                child.setAlpha(0.25f);
                child.setTranslationY(0f);
                child.setScaleX(1f);
                child.setScaleY(1f);
                child.animate().alpha(1f).setDuration(180).start();
            }
            return;
        }
        boolean balanced = theme != null && theme.perfTier == PerfTierController.Tier.BALANCED;
        int maxStagger = balanced ? theme.maxStaggerCards : 10;
        int staggerMs = balanced ? 20 : 32;
        int dy = balanced ? 14 : 22;
        long duration = balanced ? Math.round(380 * theme.animDurationScale) : 380L;
        int count = container.getChildCount();
        int animIndex = 0;
        for (int i = 0; i < count; i++) {
            View child = container.getChildAt(i);
            if (child == null) {
                continue;
            }
            int delay = Math.min(animIndex, maxStagger) * staggerMs;
            animIndex++;
            child.animate().cancel();
            child.setAlpha(0f);
            child.setTranslationY(dp(child.getContext(), dy));
            child.setScaleX(0.985f);
            child.setScaleY(0.985f);
            child.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setStartDelay(delay)
                    .setDuration(duration)
                    .setInterpolator(new SpringInterpolator(0.86, 12f))
                    .start();
        }
    }

    public static LinearLayout specRow(Context c, Theme t, int iconRes, int palette, String label, String value, TextView[] valueOut) {
        LinearLayout row = hbox(c);
        row.setMinimumHeight(dp(c, 42));
        row.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout badge = iconBadgeSized(c, t, iconRes, palette, 30, 17);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(c, 30), dp(c, 30));
        blp.setMargins(0, 0, dp(c, 12), 0);
        row.addView(badge, blp);
        TextView labelTv = text(c, label, 13.5f, t.textSecondary, false);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        row.addView(labelTv, llp);
        TextView valTv = text(c, value, 13.5f, t.textPrimary, true);
        valTv.setGravity(Gravity.END);
        valTv.setMaxLines(2);
        valTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(dp(c, 165), ViewGroup.LayoutParams.WRAP_CONTENT);
        row.addView(valTv, vlp);
        if (valueOut != null && valueOut.length > 0) {
            valueOut[0] = valTv;
        }
        return row;
    }

    public static class SoftCardDrawable extends android.graphics.drawable.Drawable {
        private final GradientDrawable bg;
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glassPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path clipPath = new android.graphics.Path();
        private final android.graphics.RectF r = new android.graphics.RectF();
        private final Theme theme;
        private final float radius;
        private final int strokeColor;

        SoftCardDrawable(Context c, Theme t) {
            theme = t;
            bg = shape(c, 20, t.cardBg, 0, 0);
            radius = dp(c, 20);
            strokeColor = t.dark ? Color.argb(26, 255, 255, 255) : Color.argb(175, 255, 255, 255);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeWidth(Math.max(1f, dp(c, 1)));
            strokePaint.setColor(strokeColor);
            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeWidth(Math.max(1.5f, dp(c, 1.3f)));
        }

        @Override
        public void draw(android.graphics.Canvas canvas) {
            bg.draw(canvas);
            Rect b = getBounds();
            float sw = strokePaint.getStrokeWidth() / 2f;
            r.set(b.left + sw, b.top + sw, b.right - sw, b.bottom - sw);
            if (theme.liquidGlass) {
                float intensity = theme.glassIntensity;
                // Liquid glass enhancement layer (only when enabled): diagonal sheen + specular rim.
                clipPath.reset();
                clipPath.addRoundRect(r, radius, radius, android.graphics.Path.Direction.CW);
                canvas.save();
                canvas.clipPath(clipPath);
                int a0 = Math.min(255, Math.round(34 * intensity));
                int a1 = Math.min(255, Math.round(12 * intensity));
                LinearGradient sheen = new LinearGradient(r.left, r.top, r.left + r.width() * 0.65f, r.top + r.height() * 0.7f,
                        new int[]{Color.argb(a0, 255, 255, 255), Color.argb(a1, 255, 255, 255), Color.TRANSPARENT},
                        new float[]{0f, 0.45f, 1f}, android.graphics.Shader.TileMode.CLAMP);
                glassPaint.setShader(sheen);
                glassPaint.setStyle(Paint.Style.FILL);
                canvas.drawRect(r, glassPaint);
                glassPaint.setShader(null);
                canvas.restore();

                int b0 = Math.min(255, Math.round(205 * intensity));
                int b1 = Math.min(255, Math.round(62 * intensity));
                int b2 = Math.min(255, Math.round(120 * intensity));
                LinearGradient spec = new LinearGradient(r.left, r.top, r.right, r.bottom,
                        new int[]{Color.argb(b0, 255, 255, 255), Color.argb(b1, 255, 255, 255), Color.argb(b2, 255, 255, 255)},
                        new float[]{0f, 0.52f, 1f}, android.graphics.Shader.TileMode.CLAMP);
                rimPaint.setShader(spec);
                canvas.drawRoundRect(r, radius, radius, rimPaint);
                rimPaint.setShader(null);
            }
            canvas.drawRoundRect(r, radius, radius, strokePaint);
        }

        @Override public void setAlpha(int alpha) { bg.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter colorFilter) { bg.setColorFilter(colorFilter); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        @Override protected void onBoundsChange(Rect bounds) { bg.setBounds(bounds); }
        // Liquid glass intensity scales dynamically with PerfTierController tier changes.
        @Override public android.graphics.drawable.Drawable mutate() { return super.mutate(); }
    }
}
