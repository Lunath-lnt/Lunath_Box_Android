package com.lunath.mobile.service;

import android.animation.ValueAnimator;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lunath.mobile.R;
import com.lunath.mobile.core.HardwareMonitor;
import com.lunath.mobile.ui.SpringInterpolator;
import com.lunath.mobile.ui.Theme;
import com.lunath.mobile.ui.Views;

import java.io.BufferedReader;
import java.io.FileReader;
import java.util.Locale;

/**
 * Independent system overlay FPS/CPU capsule (WindowManager + foreground service).
 * Supports styles, opacity, multi-size, drag with spring edge-snap, tap mini-menu,
 * and strictly stops sampling callbacks on hide/destroy.
 */
public class FpsOverlayService extends Service {
    public static final String ACTION_STOP = "com.lunath.mobile.action.STOP_OVERLAY";
    public static final String EXTRA_STYLE = "style";
    public static final String EXTRA_OPACITY = "opacity";
    public static final String EXTRA_SIZE = "size";

    public static volatile long lastAppFrameMs = 0L;
    public static volatile float lastAppFps = Float.NaN;

    private WindowManager wm;
    private LinearLayout rootView;
    private LinearLayout menuBox;
    private CapsuleView capsule;
    private WindowManager.LayoutParams params;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Theme samplingTheme = new Theme(false, Theme.ACCENT_CORAL);
    private boolean sampling = false;
    private long[] prevCpu;
    private float currentCpu = Float.NaN;
    private int style = 0;
    private float opacity = 0.92f;
    private int sizeMode = 1;

    private final Runnable sampleRunnable = new Runnable() {
        @Override
        public void run() {
            if (!sampling) {
                return;
            }
            currentCpu = sampleCpuOnce();
            if (capsule != null) {
                capsule.updateText(currentCpu);
            }
            mainHandler.postDelayed(this, 1000L);
        }
    };

    private final Choreographer.FrameCallback frameCallback = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            if (!sampling) {
                return;
            }
            // Only draw low-rate UI updates; sampling loop handles CPU cadence.
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    public static boolean isSamplingRunning;
    public static volatile boolean serviceActive = false;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        serviceActive = true;
        wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        createNotificationChannel();
        startForeground(1001, buildNotification());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopOverlay();
            return START_NOT_STICKY;
        }
        SharedPreferences sp = getSharedPreferences("lunath_prefs", Context.MODE_PRIVATE);
        style = intent != null && intent.hasExtra(EXTRA_STYLE) ? intent.getIntExtra(EXTRA_STYLE, 0) : sp.getInt("overlay_style", 0);
        opacity = intent != null && intent.hasExtra(EXTRA_OPACITY) ? intent.getFloatExtra(EXTRA_OPACITY, 0.92f) : sp.getFloat("overlay_opacity", 0.92f);
        sizeMode = intent != null && intent.hasExtra(EXTRA_SIZE) ? intent.getIntExtra(EXTRA_SIZE, 1) : sp.getInt("overlay_size", 1);
        sp.edit().putInt("overlay_style", style).putFloat("overlay_opacity", opacity).putInt("overlay_size", sizeMode).apply();
        if (capsule != null) {
            applyVisuals();
            applyWindowPosition();
            startSampling();
            return START_STICKY;
        }
        buildOverlayWindow();
        startSampling();
        return START_STICKY;
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel("fps_overlay", getString(R.string.fps_overlay), NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.createNotificationChannel(ch);
            }
        }
    }

    private Notification buildNotification() {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, "fps_overlay")
                : new Notification.Builder(this);
        b.setContentTitle(getString(R.string.fps_overlay))
                .setContentText(getString(R.string.live_monitor))
                .setSmallIcon(R.mipmap.ic_launcher)
                .setOngoing(true);
        return b.build();
    }

    private void buildOverlayWindow() {
        rootView = Views.vbox(this);
        rootView.setGravity(Gravity.CENTER_HORIZONTAL);

        menuBox = Views.hbox(this);
        menuBox.setPadding(Views.dp(this, 6), Views.dp(this, 5), Views.dp(this, 6), Views.dp(this, 5));
        menuBox.setBackground(Views.shape(this, 12, 0xE81E2026, 1, 0x33FFFFFF));
        menuBox.setElevation(Views.dp(this, 8));

        TextView btnStyle = makeMenuBtn(getString(R.string.switch_style));
        btnStyle.setOnClickListener(v -> cycleStyle());
        menuBox.addView(btnStyle);

        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.setMargins(Views.dp(this, 6), 0, 0, 0);
        TextView btnClose = makeMenuBtn(getString(R.string.close));
        btnClose.setOnClickListener(v -> stopOverlay());
        menuBox.addView(btnClose, blp);
        menuBox.setVisibility(View.GONE);
        rootView.addView(menuBox, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        capsule = new CapsuleView(this);
        LinearLayout.LayoutParams capLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        capLp.topMargin = Views.dp(this, 6);
        rootView.addView(capsule, capLp);

        applyVisuals();

        params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                android.graphics.PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = Views.dp(this, 12);
        params.y = Views.dp(this, 120);

        attachTouch(capsule);
        try {
            wm.addView(rootView, params);
        } catch (Exception e) {
            stopSelf();
        }
    }

    private TextView makeMenuBtn(String text) {
        TextView tv = Views.text(this, text, 12, Color.WHITE, true);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(Views.dp(this, 12), Views.dp(this, 6), Views.dp(this, 12), Views.dp(this, 6));
        return tv;
    }

    private void applyVisuals() {
        if (capsule == null) {
            return;
        }
        capsule.setStyleConfig(style, opacity, sizeMode);
        if (rootView != null) {
            rootView.requestLayout();
        }
        applyWindowPosition();
    }

    private void applyWindowPosition() {
        if (params == null || wm == null || rootView == null) {
            return;
        }
        try {
            rootView.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            wm.updateViewLayout(rootView, params);
        } catch (Exception ignored) {
        }
    }

    private void cycleStyle() {
        style = (style + 1) % 3;
        getSharedPreferences("lunath_prefs", Context.MODE_PRIVATE).edit().putInt("overlay_style", style).apply();
        applyVisuals();
        capsule.updateText(currentCpu);
    }

    private void attachTouch(View view) {
        final int touchSlop = ViewConfiguration.get(this).getScaledTouchSlop();
        view.setOnTouchListener(new View.OnTouchListener() {
            float downRawX, downRawY;
            int startX, startY;
            boolean dragged;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downRawX = e.getRawX();
                        downRawY = e.getRawY();
                        startX = params.x;
                        startY = params.y;
                        dragged = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = e.getRawX() - downRawX;
                        float dy = e.getRawY() - downRawY;
                        if (!dragged && Math.hypot(dx, dy) > touchSlop) {
                            dragged = true;
                        }
                        if (dragged) {
                            params.x = startX + Math.round(dx);
                            params.y = startY + Math.round(dy);
                            clampY();
                            try {
                                wm.updateViewLayout(rootView, params);
                            } catch (Exception ignored) {
                            }
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (dragged) {
                            snapToEdge();
                        } else {
                            toggleMenu();
                        }
                        return true;
                    default:
                        return false;
                }
            }
        });
    }

    private void toggleMenu() {
        boolean show = menuBox.getVisibility() != View.VISIBLE;
        menuBox.setVisibility(show ? View.VISIBLE : View.GONE);
        applyWindowPosition();
        if (show) {
            menuBox.setAlpha(0f);
            menuBox.animate().alpha(1f).setDuration(180).start();
        }
    }

    private void clampY() {
        int statusH = statusBarHeight();
        int minY = statusH + Views.dp(this, 16);
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        int maxY = dm.heightPixels - Views.dp(this, 72) - rootView.getMeasuredHeight();
        if (params.y < minY) {
            params.y = minY;
        }
        if (maxY > minY && params.y > maxY) {
            params.y = maxY;
        }
    }

    private int statusBarHeight() {
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : Views.dp(this, 24);
    }

    private void snapToEdge() {
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        rootView.measure(View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.AT_MOST));
        int w = rootView.getMeasuredWidth();
        int edgeMargin = Views.dp(this, 12);
        final int startX = params.x;
        final int startY = params.y;
        final int targetX = params.x < (dm.widthPixels - w) / 2 ? edgeMargin : dm.widthPixels - w - edgeMargin;
        clampY();
        final int targetY = params.y;
        ValueAnimator anim = new ValueAnimator();
        anim.setFloatValues(0f, 1f);
        anim.setDuration(420);
        anim.setInterpolator(new SpringInterpolator(0.78, 11f));
        anim.addUpdateListener(a -> {
            float f = (float) a.getAnimatedValue();
            params.x = Math.round(startX + (targetX - startX) * f);
            params.y = Math.round(startY + (targetY - startY) * f);
            try {
                wm.updateViewLayout(rootView, params);
            } catch (Exception ignored) {
            }
        });
        anim.start();
    }

    private void startSampling() {
        stopSampling();
        sampling = true;
        isSamplingRunning = true;
        prevCpu = null;
        mainHandler.post(sampleRunnable);
        Choreographer.getInstance().postFrameCallback(frameCallback);
        Log.i("FpsOverlayService", "sampling_started");
    }

    public void stopSampling() {
        sampling = false;
        isSamplingRunning = false;
        mainHandler.removeCallbacks(sampleRunnable);
        try {
            Choreographer.getInstance().removeFrameCallback(frameCallback);
        } catch (Exception ignored) {
        }
        Log.i("FpsOverlayService", "sampling_stopped");
    }

    private float sampleCpuOnce() {
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/stat"))) {
            String line = br.readLine();
            if (line == null || !line.startsWith("cpu ")) {
                return Float.NaN;
            }
            String[] parts = line.trim().split("\\s+");
            long[] vals = new long[Math.min(8, parts.length - 1)];
            long total = 0;
            for (int i = 0; i < vals.length; i++) {
                vals[i] = Long.parseLong(parts[i + 1]);
                total += vals[i];
            }
            float result = Float.NaN;
            if (prevCpu != null && prevCpu.length == vals.length) {
                long pTot = 0, cTot = total;
                for (long v : prevCpu) pTot += v;
                long idlePrev = prevCpu[3] + prevCpu[4];
                long idleCur = vals[3] + vals[4];
                long dTot = cTot - pTot;
                if (dTot > 0) {
                    result = Math.max(0f, Math.min(100f, (dTot - (idleCur - idlePrev)) * 100f / dTot));
                }
            }
            prevCpu = vals;
            return result;
        } catch (Exception e) {
            return Float.NaN;
        }
    }

    private void stopOverlay() {
        stopSampling();
        if (rootView != null && wm != null) {
            try {
                wm.removeView(rootView);
            } catch (Exception ignored) {
            }
            rootView = null;
        }
        if (Build.VERSION.SDK_INT >= 24) {
            stopForeground(STOP_FOREGROUND_REMOVE);
        } else {
            stopForeground(true);
        }
        stopSelf();
    }

    @Override
    public void onDestroy() {
        serviceActive = false;
        stopOverlay();
        super.onDestroy();
    }

    private class CapsuleView extends View {
        private int mStyle = 0;
        private float mOpacity = 0.92f;
        private int mSize = 1;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private String primary = "--";
        private String secondary = "FPS";
        private float textColorAccent;

        CapsuleView(Context context) {
            super(context);
            textColorAccent = Theme.ACCENT_CORAL;
        }

        void setStyleConfig(int s, float op, int size) {
            mStyle = s;
            mOpacity = op;
            mSize = size;
            invalidate();
        }

        void updateText(float cpu) {
            long now = System.currentTimeMillis();
            boolean freshAppFps = lastAppFrameMs > 0 && (now - lastAppFrameMs < 1500L) && !Float.isNaN(lastAppFps);
            if (freshAppFps) {
                primary = String.format(Locale.US, "%.0f", lastAppFps);
                secondary = mStyle == 2 ? "FPS" : String.format(Locale.US, "FPS · CPU %d%%",
                        Float.isNaN(cpu) ? 0 : Math.round(cpu));
            } else {
                primary = Float.isNaN(cpu) ? "--" : String.format(Locale.US, "%d", Math.round(cpu));
                secondary = mStyle == 2 ? "CPU" : getString(R.string.cpu_usage);
            }
            invalidate();
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            float padX = mStyle == 2 ? (mSize == 0 ? 10 : mSize == 1 ? 14 : 18) : (mSize == 0 ? 12 : mSize == 1 ? 16 : 20);
            float w = mStyle == 2 ? dp(54 + mSize * 12) : dp(104 + mSize * 14);
            float h = mSize == 0 ? dp(38) : mSize == 1 ? dp(48) : dp(58);
            setMeasuredDimension(Math.round(w + padX * 0.2f), Math.round(h));
        }

        private float dp(float v) {
            return Views.dp(getContext(), v);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            float radius = mStyle == 2 ? dp(11) : dp(h / getResources().getDisplayMetrics().density * 0.36f);
            int alpha = Math.round(255 * mOpacity);

            if (mStyle == 0) {
                // Coral light glass
                int c1 = Color.argb(alpha, 255, 106, 94);
                int c2 = Color.argb(alpha, 242, 84, 76);
                paint.setShader(new LinearGradient(0, 0, 0, h, c1, c2, Shader.TileMode.CLAMP));
                paint.setStyle(Paint.Style.FILL);
                canvas.drawRoundRect(0, 0, w, h, radius, radius, paint);
                paint.setShader(null);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(1));
                paint.setColor(Color.argb(Math.round(alpha * 0.4f), 255, 255, 255));
                canvas.drawRoundRect(dp(0.5f), dp(0.5f), w - dp(0.5f), h - dp(0.5f), radius, radius, paint);
            } else if (mStyle == 1) {
                // Dark frosted glass
                paint.setShader(null);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Color.argb(alpha, 28, 30, 36));
                canvas.drawRoundRect(0, 0, w, h, radius, radius, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(1));
                paint.setColor(0x38FFFFFF);
                canvas.drawRoundRect(1, 1, w - 1, h - 1, radius, radius, paint);
            } else {
                // Minimal clean white/dark card
                paint.setShader(null);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Color.argb(alpha, 255, 255, 255));
                canvas.drawRoundRect(0, 0, w, h, radius, radius, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1f);
                paint.setColor(0x1F000000);
                canvas.drawRoundRect(1, 1, w - 1, h - 1, radius, radius, paint);
            }

            int mainColor = mStyle == 2 ? 0xFF17181A : Color.WHITE;
            int subColor = mStyle == 2 ? 0xFF7C818B : Color.argb(225, 255, 255, 255);
            float cy = h / 2f;
            Paint.FontMetrics fm;
            if (mStyle == 2) {
                paint.setStyle(Paint.Style.FILL);
                paint.setTextAlign(Paint.Align.CENTER);
                paint.setTypeface(Typeface.DEFAULT_BOLD);
                paint.setColor(mainColor);
                paint.setTextSize(dp(mSize == 0 ? 15 : mSize == 1 ? 18 : 22));
                fm = paint.getFontMetrics();
                canvas.drawText(primary, w / 2f, cy - (fm.ascent + fm.descent) / 2f - dp(5), paint);
                paint.setTextSize(dp(9.5f));
                paint.setColor(subColor);
                paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                fm = paint.getFontMetrics();
                canvas.drawText(secondary, w / 2f, cy + dp(11) - (fm.ascent + fm.descent) / 2f, paint);
            } else {
                paint.setStyle(Paint.Style.FILL);
                paint.setTextAlign(Paint.Align.LEFT);
                paint.setTypeface(Typeface.DEFAULT_BOLD);
                paint.setColor(mainColor);
                paint.setTextSize(dp(mSize == 0 ? 16 : mSize == 1 ? 20 : 24));
                fm = paint.getFontMetrics();
                canvas.drawText(primary, dp(14), cy - (fm.ascent + fm.descent) / 2f - dp(6), paint);
                paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                paint.setTextSize(dp(10));
                paint.setColor(subColor);
                fm = paint.getFontMetrics();
                canvas.drawText(secondary, dp(14), cy + dp(12) - (fm.ascent + fm.descent) / 2f, paint);

                // Status dot
                paint.setColor(mStyle == 0 ? Color.WHITE : Theme.ACCENT_CORAL);
                canvas.drawCircle(w - dp(13), dp(13), dp(3.5f), paint);
            }
        }
    }
}
