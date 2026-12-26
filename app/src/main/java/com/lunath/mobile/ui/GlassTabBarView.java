package com.lunath.mobile.ui;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Custom floating Liquid Glass bottom tab bar (pure native Java ViewGroup, not a third-party shell).
 *
 * Design & motion aligned with public iOS 26 / liquid_glass_widgets GlassTabBar.bottom behavior:
 * - Real-time frosted backdrop blur behind the bar (renders ambient background + scrolling cards underneath)
 * - Translucent glass tint + specular top highlight rim + soft ambient drop shadow (outside bounds-safe pad)
 * - Rounded filled Material Rounded icons (24dp) with generous 4.5dp icon-label breathing room
 * - Draggable liquid pill: finger drag tracks 1:1 with rubber-band edge resistance and jelly stretch,
 *   release springs onto nearest/velocity-projected tab and commits page switch once (no rapid flicker).
 * - Tap on any slot still switches immediately on release; press magnifies the glass droplet (~1.09x).
 */
public class GlassTabBarView extends ViewGroup {
    public interface OnTabListener {
        void onTabSelected(int index);
    }

    private final Theme theme;
    private final String[] titles;
    private final int[] iconResIds;

    private final LinearLayout track;
    private final LinearLayout[] itemBoxes;
    private final ImageView[] icons;
    private final TextView[] labels;
    private final int[] iconColors;
    private final int[] labelColors;

    private int selectedIndex = 0;
    private int previewIndex = -1;
    private boolean laidOutOnce = false;

    // Pill position state
    private double pillAlign;
    private float jellyScaleX = 1f;
    private float jellyScaleY = 1f;
    private float pressMagnify = 1f;

    private ValueAnimator capsuleAnimator;
    private ValueAnimator jellyAnimator;
    private ValueAnimator pressAnimator;

    private OnTabListener listener;

    // Touch gesture state
    private final int touchSlop;
    private float downX, downY, lastMoveX;
    private long lastMoveTimeMs;
    private float smoothedVelXPxPerSec;
    private boolean isDragging = false;
    private boolean gestureCancelled = false;
    private boolean pointerDown = false;

    // Real-time blur backdrop
    private View[] blurSources;
    private Bitmap blurBitmap;
    private int[] blurPixels;
    private int[] blurTmp;
    private boolean blurDirty = true;
    private boolean forceImmediateBlur = true;
    private long lastBlurMs = 0L;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final Runnable deferredBlurRunnable = new Runnable() {
        @Override public void run() {
            if (blurDirty && !isDragging) {
                performBlurCapture();
                invalidate();
            }
        }
    };

    // Paints
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint blurPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clipPath = new Path();
    private final RectF barRect = new RectF();
    private final RectF pillRect = new RectF();

    public GlassTabBarView(Context context, Theme theme, String[] titles, int[] iconResIds) {
        this(context, theme, titles, iconResIds, null);
    }

    public GlassTabBarView(Context context, Theme theme, String[] titles, int[] iconResIds, AttributeSet attrs) {
        super(context, attrs);
        this.theme = theme;
        this.titles = titles;
        this.iconResIds = iconResIds;
        setWillNotDraw(false);
        setBackground(null);
        setElevation(0f);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        pillAlign = TabBarDragMath.computeAlignment(selectedIndex, titles.length);

        int n = titles.length;
        itemBoxes = new LinearLayout[n];
        icons = new ImageView[n];
        labels = new TextView[n];
        iconColors = new int[n];
        labelColors = new int[n];

        track = new LinearLayout(context);
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setGravity(Gravity.CENTER_VERTICAL);
        track.setBackground(null);

        int iconPx = Views.dp(context, 24);
        for (int i = 0; i < n; i++) {
            LinearLayout box = new LinearLayout(context);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER);
            box.setClickable(false);
            box.setFocusable(false);
            box.setPadding(Views.dp(context, 2), 0, Views.dp(context, 2), 0);
            box.setBackground(null);

            ImageView iv = new ImageView(context);
            iv.setImageResource(iconResIds[i]);
            iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            iv.setPadding(0, 0, 0, 0);
            int initIconColor = (i == selectedIndex) ? selectedIconColor() : unselectedColor();
            iv.setImageTintList(android.content.res.ColorStateList.valueOf(initIconColor));
            iconColors[i] = initIconColor;
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(iconPx, iconPx);
            ilp.bottomMargin = Views.dp(context, 4.5f);
            box.addView(iv, ilp);

            TextView tv = Views.text(context, titles[i], 11f, (i == selectedIndex) ? selectedLabelColor() : unselectedColor(), true);
            tv.setGravity(Gravity.CENTER);
            tv.setSingleLine(true);
            tv.setIncludeFontPadding(false);
            tv.setLineSpacing(0f, 1.0f);
            labelColors[i] = (i == selectedIndex) ? selectedLabelColor() : unselectedColor();
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            box.addView(tv, tlp);

            itemBoxes[i] = box;
            icons[i] = iv;
            labels[i] = tv;
            track.addView(box, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));
        }
        addView(track);
        strokePaint.setStyle(Paint.Style.STROKE);
    }

    public void setOnTabListener(OnTabListener listener) {
        this.listener = listener;
    }

    /** Views drawn behind the bar (excluding the bar itself and toast overlays) for real backdrop blur. */
    public void setBlurSources(View... sources) {
        this.blurSources = sources;
        markBlurDirty(true);
    }

    public void markBlurDirty() {
        markBlurDirty(false);
    }

    public void markBlurDirty(boolean immediate) {
        blurDirty = true;
        forceImmediateBlur = forceImmediateBlur || immediate;
        if (immediate) {
            uiHandler.removeCallbacks(deferredBlurRunnable);
            performBlurCapture();
            invalidate();
        } else {
            uiHandler.removeCallbacks(deferredBlurRunnable);
            uiHandler.postDelayed(deferredBlurRunnable, 45L);
        }
    }

    public void refreshVisualEffects() {
        markBlurDirty(true);
    }

    @Override
    public void invalidate() {
        super.invalidate();
    }

    // ---------- Geometry (visual bar occupies top visualH; bottom shadowPad reserved for soft shadow) ----------

    private int shadowPadBottomPx() {
        return Views.dp(getContext(), 12);
    }

    private float visualBarHeight() {
        return Math.max(Views.dp(getContext(), 48), getHeight() - shadowPadBottomPx());
    }

    private float padXPx() {
        return Views.dp(getContext(), 6);
    }

    private float trackWidthPx() {
        return Math.max(1f, getWidth() - 2f * padXPx());
    }

    private float slotWidthPx() {
        return trackWidthPx() / Math.max(1, itemBoxes.length);
    }

    private float indicatorWidthPx() {
        // Generous side clearance inside each slot so the selected droplet never touches neighbors
        return Math.max(Views.dp(getContext(), 40), slotWidthPx() - Views.dp(getContext(), 10));
    }

    private float indicatorHeightPx() {
        return Math.max(Views.dp(getContext(), 36), visualBarHeight() - Views.dp(getContext(), 11));
    }

    private int selectedIconColor() {
        return theme.accent;
    }

    private int selectedLabelColor() {
        return theme.dark ? Color.WHITE : Color.rgb(22, 32, 51);
    }

    private int unselectedColor() {
        return theme.dark ? Color.rgb(164, 176, 200) : Color.rgb(101, 113, 138);
    }

    // ---------- Measurement & Layout ----------

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int h = MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY
                ? MeasureSpec.getSize(heightMeasureSpec)
                : Views.dp(getContext(), 76);
        int padX = Math.round(padXPx());
        int trackW = Math.max(Views.dp(getContext(), 200), w - 2 * padX);
        int trackH = Math.max(Views.dp(getContext(), 48), h - shadowPadBottomPx());
        // Exact equal pixel slices from current measure spec (never use stale getWidth() here):
        // guarantees icons and labels always receive real width even before first layout.
        int slotW = trackW / Math.max(1, itemBoxes.length);
        int remainder = trackW - slotW * itemBoxes.length;
        for (int i = 0; i < itemBoxes.length; i++) {
            int bw = slotW + (i == itemBoxes.length - 1 ? remainder : 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(bw, ViewGroup.LayoutParams.MATCH_PARENT);
            itemBoxes[i].setLayoutParams(lp);
            itemBoxes[i].measure(
                    MeasureSpec.makeMeasureSpec(bw, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(trackH, MeasureSpec.EXACTLY));
        }
        track.measure(MeasureSpec.makeMeasureSpec(trackW, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(trackH, MeasureSpec.EXACTLY));
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int px = Math.round(padXPx());
        int barH = Math.max(Views.dp(getContext(), 48), b - t - shadowPadBottomPx());
        track.layout(px, 0, (r - l) - px, barH);
        if (!laidOutOnce) {
            laidOutOnce = true;
            pillAlign = TabBarDragMath.computeAlignment(selectedIndex, itemBoxes.length);
            forceImmediateBlur = true;
            blurDirty = true;
        }
        markBlurDirty(false);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        releaseBlurBitmap();
        ensureBlurBuffers();
        forceImmediateBlur = true;
        blurDirty = true;
    }

    private void ensureBlurBuffers() {
        int w = getWidth();
        if (w <= 0 || visualBarHeight() <= 0) return;
        // Downsample by ~7x: enough resolution to carry ambient color blobs while staying super cheap to blur
        float scale = 0.19f;
        int bw = Math.max(16, Math.round(w * scale));
        int bh = Math.max(8, Math.round(visualBarHeight() * scale));
        if (blurBitmap == null || blurBitmap.getWidth() != bw || blurBitmap.getHeight() != bh) {
            releaseBlurBitmap();
            blurBitmap = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            blurPixels = new int[bw * bh];
            blurTmp = new int[bw * bh];
        }
    }

    private void releaseBlurBitmap() {
        if (blurBitmap != null) {
            blurBitmap.recycle();
            blurBitmap = null;
        }
    }

    private void performBlurCapture() {
        if (getWidth() <= 0 || visualBarHeight() <= 0) return;
        ensureBlurBuffers();
        if (blurBitmap == null || blurSources == null) {
            blurDirty = false;
            return;
        }
        // Performance tier scaling: power-save tier uses fewer blur passes but still frosted.
        int iterations = theme.glassIntensity < 0.65f ? 2 : 3;
        try {
            RealtimeGlassBlur.captureAndBlur(blurSources, this, blurBitmap, blurPixels, blurTmp, iterations);
            lastBlurMs = System.currentTimeMillis();
            blurDirty = false;
            forceImmediateBlur = false;
        } catch (Exception ignored) {
            blurDirty = false;
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        markBlurDirty(true);
    }

    @Override
    protected void onDetachedFromWindow() {
        uiHandler.removeCallbacks(deferredBlurRunnable);
        cancelAnimators();
        releaseBlurBitmap();
        super.onDetachedFromWindow();
    }

    // ---------- Drawing ----------

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        if (w <= 0) return;

        if (blurDirty && (forceImmediateBlur || (System.currentTimeMillis() - lastBlurMs >= 40L && !isDragging))) {
            performBlurCapture();
        }

        float visualH = visualBarHeight();
        float topInset = Views.dp(getContext(), 2);
        float bottomInset = topInset + visualH;
        float leftInset = Views.dp(getContext(), 1);
        float rightInset = w - leftInset;
        float radius = visualH / 2f; // Full capsule end-caps
        barRect.set(leftInset, topInset, rightInset, bottomInset);

        // 1. Soft ambient external shadow (drawn inside reserved shadowPad, never clipped by parent bounds)
        int shadowBaseAlpha = theme.dark ? 42 : 22;
        int shadowColorR = theme.dark ? 0 : 28, shadowColorG = theme.dark ? 0 : 42, shadowColorB = theme.dark ? 0 : 92;
        for (int i = 5; i >= 1; i--) {
            float spread = Views.dp(getContext(), i * 2.1f);
            float yOff = Views.dp(getContext(), i * 1.6f);
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.argb(shadowBaseAlpha / (i + 1), shadowColorR, shadowColorG, shadowColorB));
            canvas.drawRoundRect(barRect.left - spread * 0.45f, barRect.top + yOff - spread * 0.2f,
                    barRect.right + spread * 0.45f, barRect.bottom + yOff + spread * 0.55f,
                    radius + spread * 0.4f, radius + spread * 0.4f, paint);
        }

        // 2. Glass bar surface (clipped to capsule)
        clipPath.reset();
        clipPath.addRoundRect(barRect, radius, radius, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(clipPath);

        if (blurBitmap != null) {
            canvas.drawBitmap(blurBitmap, null, barRect, blurPaint);
        } else {
            canvas.drawColor(theme.dark ? Color.rgb(26, 30, 44) : Color.rgb(246, 248, 255));
        }

        // Glass tint on top of real backdrop blur — translucent so blurred colors shine through
        int tintColor = theme.dark
                ? Color.argb(104, 18, 23, 38)
                : Color.argb(106, 255, 255, 255);
        paint.setColor(tintColor);
        canvas.drawRect(barRect, paint);

        // Subtle cool glass infusion (ice blue -> lavender -> soft pink) for signature frosted glass tint
        LinearGradient glassInfusion = theme.dark
                ? new LinearGradient(barRect.left, barRect.top, barRect.right, barRect.bottom,
                        new int[]{Color.argb(26, 86, 128, 255), Color.argb(20, 148, 98, 255), Color.argb(18, 210, 96, 180)},
                        null, Shader.TileMode.CLAMP)
                : new LinearGradient(barRect.left, barRect.top, barRect.right, barRect.bottom,
                        new int[]{Color.argb(22, 96, 136, 255), Color.argb(18, 158, 110, 255), Color.argb(22, 255, 140, 196)},
                        null, Shader.TileMode.CLAMP);
        paint.setShader(glassInfusion);
        canvas.drawRect(barRect, paint);
        paint.setShader(null);

        // Diagonal glass sheen (top-left key light like Apple 135° lighting)
        int sheenA = theme.dark ? 28 : 86;
        LinearGradient sheen = new LinearGradient(barRect.left, barRect.top, barRect.right * 0.62f, barRect.bottom,
                new int[]{Color.argb(sheenA, 255, 255, 255), Color.argb(sheenA / 3, 255, 255, 255), Color.TRANSPARENT},
                new float[]{0f, 0.42f, 1f}, Shader.TileMode.CLAMP);
        paint.setShader(sheen);
        canvas.drawRect(barRect, paint);
        paint.setShader(null);
        canvas.restore();

        // Outer hairline border
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, Views.dp(getContext(), 1f)));
        paint.setColor(theme.dark ? Color.argb(44, 255, 255, 255) : Color.argb(34, 30, 45, 90));
        canvas.drawRoundRect(barRect, radius, radius, paint);

        // Specular rim highlight (iOS glass edge highlight along upper-left/top edge)
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1.5f, Views.dp(getContext(), 1.3f)));
        RectF innerRim = new RectF(barRect.left + 1.5f, barRect.top + 1.5f, barRect.right - 1.5f, barRect.bottom - 1.5f);
        LinearGradient rimGrad = new LinearGradient(barRect.left, barRect.top, barRect.right, barRect.top,
                new int[]{Color.TRANSPARENT,
                        Color.argb(theme.dark ? 165 : 235, 255, 255, 255),
                        Color.argb(theme.dark ? 80 : 135, 255, 255, 255),
                        Color.argb(theme.dark ? 130 : 200, 255, 255, 255),
                        Color.TRANSPARENT},
                new float[]{0f, 0.14f, 0.52f, 0.85f, 1f}, Shader.TileMode.CLAMP);
        paint.setShader(rimGrad);
        canvas.drawRoundRect(innerRim, radius, radius, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);

        // 3. Selected liquid droplet capsule
        float cx = TabBarDragMath.alignToCenterX(pillAlign, padXPx(), trackWidthPx(), itemBoxes.length);
        float cy = topInset + visualH / 2f;
        float pw = indicatorWidthPx() * jellyScaleX * pressMagnify;
        float ph = indicatorHeightPx() * jellyScaleY * pressMagnify;
        pillRect.set(cx - pw / 2f, cy - ph / 2f, cx + pw / 2f, cy + ph / 2f);
        float pr = ph / 2f; // concentric capsule

        // Feather-light ambient contact shadow (single soft halo, never a dirty ring)
        float haloOff = Views.dp(getContext(), 1.8f);
        paint.setColor(theme.dark ? Color.argb(26, 0, 0, 0) : Color.argb(16, 50, 70, 130));
        canvas.drawRoundRect(pillRect.left - haloOff * 0.4f, pillRect.top + haloOff * 0.6f,
                pillRect.right + haloOff * 0.4f, pillRect.bottom + haloOff, pr + haloOff * 0.4f, pr + haloOff * 0.4f, paint);

        // Droplet body: translucent glass lens with subtle accent infusion (not a solid white disc)
        int lensBase = theme.dark ? Color.argb(50, 255, 255, 255) : Color.argb(178, 255, 255, 255);
        paint.setColor(lensBase);
        canvas.drawRoundRect(pillRect, pr, pr, paint);
        paint.setColor(theme.accentSoft(theme.dark ? 20 : 12));
        canvas.drawRoundRect(pillRect, pr, pr, paint);

        // Lens highlight rim
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, Views.dp(getContext(), 1f)));
        paint.setColor(theme.dark ? Color.argb(95, 255, 255, 255) : Color.argb(230, 255, 255, 255));
        canvas.drawRoundRect(pillRect, pr, pr, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    // ---------- Tab switching API (kept compatible with MainActivity) ----------

    public void select(int index, boolean animate, boolean notify) {
        if (index < 0 || index >= itemBoxes.length) return;
        int prev = selectedIndex;
        selectedIndex = index;
        previewIndex = -1;
        applyTabVisuals(animate);
        animateAlignTo(TabBarDragMath.computeAlignment(index, itemBoxes.length), animate);
        if (notify && index != prev && listener != null) {
            listener.onTabSelected(index);
        }
    }

    private void animateAlignTo(double targetAlign, boolean animate) {
        if (capsuleAnimator != null) {
            capsuleAnimator.cancel();
            capsuleAnimator = null;
        }
        if (!animate || !laidOutOnce || !isAttachedToWindowCompat()) {
            pillAlign = targetAlign;
            resetJelly();
            invalidate();
            return;
        }
        double startAlign = pillAlign;
        long dur = Math.max(80L, Math.round(460L * theme.animDurationScale));
        capsuleAnimator = ValueAnimator.ofFloat(0f, 1f);
        capsuleAnimator.setDuration(dur);
        capsuleAnimator.setInterpolator(new SpringInterpolator(0.74f, 11f));
        capsuleAnimator.addUpdateListener(a -> {
            float f = (float) a.getAnimatedValue();
            pillAlign = startAlign + (targetAlign - startAlign) * f;
            invalidate();
        });
        capsuleAnimator.start();
        animateJellyToRest();
    }

    private boolean isAttachedToWindowCompat() {
        return getWindowToken() != null || isAttachedToWindow();
    }

    private void resetJelly() {
        jellyScaleX = 1f;
        jellyScaleY = 1f;
        pressMagnify = 1f;
    }

    private void animateJellyToRest() {
        if (jellyAnimator != null) jellyAnimator.cancel();
        final float fromX = jellyScaleX, fromY = jellyScaleY;
        jellyAnimator = ValueAnimator.ofFloat(0f, 1f);
        jellyAnimator.setDuration(360L);
        jellyAnimator.setInterpolator(new SpringInterpolator(0.62f, 13f));
        jellyAnimator.addUpdateListener(a -> {
            float f = (float) a.getAnimatedValue();
            jellyScaleX = fromX + (1f - fromX) * f;
            jellyScaleY = fromY + (1f - fromY) * f;
            invalidate();
        });
        jellyAnimator.start();
    }

    private void animatePressMagnify(float target) {
        if (pressAnimator != null) pressAnimator.cancel();
        final float from = pressMagnify;
        pressAnimator = ValueAnimator.ofFloat(0f, 1f);
        pressAnimator.setDuration(240L);
        pressAnimator.setInterpolator(new SpringInterpolator(0.65f, 14f));
        pressAnimator.addUpdateListener(a -> {
            pressMagnify = from + (target - from) * (float) a.getAnimatedValue();
            invalidate();
        });
        pressAnimator.start();
    }

    private void cancelAnimators() {
        if (capsuleAnimator != null) { capsuleAnimator.cancel(); capsuleAnimator = null; }
        if (jellyAnimator != null) { jellyAnimator.cancel(); jellyAnimator = null; }
        if (pressAnimator != null) { pressAnimator.cancel(); pressAnimator = null; }
    }

    private void applyTabVisuals(boolean animate) {
        ArgbEvaluator evaluator = new ArgbEvaluator();
        for (int i = 0; i < itemBoxes.length; i++) {
            int highlightIdx = (isDragging && previewIndex >= 0) ? previewIndex : selectedIndex;
            boolean sel = (i == highlightIdx);
            int targetIcon = sel ? selectedIconColor() : unselectedColor();
            int targetLabel = sel ? selectedLabelColor() : unselectedColor();
            if (animate) {
                final int icFrom = iconColors[i], lbFrom = labelColors[i];
                final int idx = i;
                ValueAnimator va = ValueAnimator.ofFloat(0f, 1f);
                va.setDuration(210L);
                va.setInterpolator(new DecelerateInterpolator());
                va.addUpdateListener(a -> {
                    float f = (float) a.getAnimatedValue();
                    int ic = (Integer) evaluator.evaluate(f, icFrom, targetIcon);
                    int lb = (Integer) evaluator.evaluate(f, lbFrom, targetLabel);
                    iconColors[idx] = ic;
                    labelColors[idx] = lb;
                    icons[idx].setImageTintList(android.content.res.ColorStateList.valueOf(ic));
                    labels[idx].setTextColor(lb);
                });
                va.start();
                iconColors[i] = targetIcon;
                labelColors[i] = targetLabel;
            } else {
                iconColors[i] = targetIcon;
                labelColors[i] = targetLabel;
                icons[i].setImageTintList(android.content.res.ColorStateList.valueOf(targetIcon));
                labels[i].setTextColor(targetLabel);
            }
        }
    }

    // ---------- Unified touch handling: tap + horizontal drag-to-select ----------

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        return true; // Intercept everything on the bar so child labels/icons never steal the gesture stream
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        float x = ev.getX();
        float y = ev.getY();
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                cancelAnimators();
                downX = x;
                downY = y;
                lastMoveX = x;
                lastMoveTimeMs = ev.getEventTime();
                smoothedVelXPxPerSec = 0f;
                isDragging = false;
                gestureCancelled = false;
                pointerDown = true;
                previewIndex = -1;
                animatePressMagnify(1.09f); // Magnify on grab (droplet grows instead of squashing down)
                return true;

            case MotionEvent.ACTION_MOVE: {
                if (!pointerDown) return true;
                float dxTotal = x - downX;
                float dyTotal = y - downY;
                if (!isDragging) {
                    if (Math.abs(dyTotal) > touchSlop * 1.2f && Math.abs(dyTotal) > Math.abs(dxTotal) * 1.15f) {
                        gestureCancelled = true;
                        animatePressMagnify(1f);
                        return true;
                    }
                    if (!gestureCancelled && Math.abs(dxTotal) > touchSlop) {
                        isDragging = true;
                        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                        // Anchor pill to current finger position without jump
                        double startAlign = TabBarDragMath.alignmentFromPosition(downX, padXPx(), trackWidthPx(), itemBoxes.length);
                        double nowAlign = TabBarDragMath.alignmentFromPosition(x, padXPx(), trackWidthPx(), itemBoxes.length);
                        // Blend from previous pillAlign toward finger alignment smoothly on the first drag frame
                        pillAlign = startAlign + (nowAlign - startAlign) * 0.65;
                        previewIndex = TabBarDragMath.resolveDropIndex(pillAlign, 0, trackWidthPx(), itemBoxes.length);
                        applyTabVisuals(true);
                    }
                }
                if (isDragging) {
                    long nowMs = ev.getEventTime();
                    long dt = Math.max(1L, nowMs - lastMoveTimeMs);
                    float delta = x - lastMoveX;
                    float instantVel = (delta / (float) dt) * 1000f;
                    smoothedVelXPxPerSec = smoothedVelXPxPerSec * 0.55f + instantVel * 0.45f;

                    pillAlign = TabBarDragMath.alignmentFromPosition(x, padXPx(), trackWidthPx(), itemBoxes.length);

                    // Organic jelly stretch proportional to horizontal frame delta (no overshoot explosion)
                    float targetSX = TabBarDragMath.jellyScaleX(Math.abs(delta), slotWidthPx());
                    jellyScaleX = jellyScaleX * 0.45f + targetSX * 0.55f;
                    jellyScaleY = TabBarDragMath.jellyScaleY(jellyScaleX);

                    int newPreview = TabBarDragMath.resolveDropIndex(pillAlign, 0, trackWidthPx(), itemBoxes.length);
                    if (newPreview != previewIndex) {
                        previewIndex = newPreview;
                        applyTabVisuals(true);
                    }
                    invalidate();
                }
                lastMoveX = x;
                lastMoveTimeMs = ev.getEventTime();
                return true;
            }

            case MotionEvent.ACTION_UP: {
                if (!pointerDown) return true;
                pointerDown = false;
                animatePressMagnify(1f);
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                if (gestureCancelled) {
                    gestureCancelled = false;
                    isDragging = false;
                    previewIndex = -1;
                    applyTabVisuals(true);
                    animateAlignTo(TabBarDragMath.computeAlignment(selectedIndex, itemBoxes.length), true);
                    return true;
                }
                if (isDragging) {
                    isDragging = false;
                    // Stop-and-release precision: if finger paused >=90ms before lifting, drop fling momentum
                    // so the pill settles on the exact slot under the finger without an unwanted extra hop.
                    long idleMs = Math.max(0L, ev.getEventTime() - lastMoveTimeMs);
                    float effectiveVel = (idleMs >= 90L) ? 0f : smoothedVelXPxPerSec * (1f - (float) idleMs / 90f);
                    int target = TabBarDragMath.resolveDropIndex(pillAlign, effectiveVel, trackWidthPx(), itemBoxes.length);
                    previewIndex = -1;
                    int prevSelected = selectedIndex;
                    selectedIndex = target;
                    applyTabVisuals(true);
                    animateAlignTo(TabBarDragMath.computeAlignment(target, itemBoxes.length), true);
                    if (target != prevSelected && listener != null) {
                        listener.onTabSelected(target);
                    }
                } else {
                    int idx = TabBarDragMath.indexForTap(x, padXPx(), trackWidthPx(), itemBoxes.length);
                    select(idx, true, true);
                }
                return true;
            }

            case MotionEvent.ACTION_CANCEL: {
                pointerDown = false;
                isDragging = false;
                gestureCancelled = false;
                previewIndex = -1;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                animatePressMagnify(1f);
                applyTabVisuals(true);
                animateAlignTo(TabBarDragMath.computeAlignment(selectedIndex, itemBoxes.length), true);
                return true;
            }
            default:
                return super.onTouchEvent(ev);
        }
    }
}
