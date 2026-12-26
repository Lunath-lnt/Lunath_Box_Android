package com.lunath.mobile.ui;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.lunath.mobile.R;

public class BottomSheet {
    private final Activity activity;
    private final Theme theme;
    private final Dialog dialog;
    private final LinearLayout sheetCard;
    private final FrameLayout sheetBody;
    private final LinearLayout rootBox;
    private boolean dismissing = false;
    private boolean cancelable = true;
    private boolean countedForceBlocker = false;
    private Runnable onDismissRunnable;

    private static int activeForceBlockers = 0;

    public static int activeForceBlockers() {
        synchronized (BottomSheet.class) {
            return activeForceBlockers;
        }
    }

    private void acquireForceBlocker() {
        synchronized (BottomSheet.class) {
            if (!countedForceBlocker) {
                activeForceBlockers++;
                countedForceBlocker = true;
            }
        }
    }

    private void releaseForceBlocker() {
        synchronized (BottomSheet.class) {
            if (countedForceBlocker) {
                activeForceBlockers = Math.max(0, activeForceBlockers - 1);
                countedForceBlocker = false;
            }
        }
    }

    private static class MaxHeightScrollView extends ScrollView {
        private final int maxHeight;
        MaxHeightScrollView(Activity activity, int maxHeight) {
            super(activity);
            this.maxHeight = maxHeight;
        }
        @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST));
        }
    }

    public BottomSheet(Activity activity, Theme theme) {
        this.activity = activity;
        this.theme = theme;
        this.dialog = new Dialog(activity, android.R.style.Theme_Translucent_NoTitleBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        rootBox = Views.vbox(activity);
        rootBox.setGravity(Gravity.CENTER_HORIZONTAL);

        sheetCard = Views.vbox(activity);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setColor(theme.cardSolidBg);
        bg.setCornerRadii(new float[]{
                Views.dp(activity, 24), Views.dp(activity, 24),
                Views.dp(activity, 24), Views.dp(activity, 24),
                0, 0, 0, 0});
        bg.setStroke(1, theme.cardHighlight);
        sheetCard.setBackground(bg);
        sheetCard.setPadding(Views.dp(activity, 20), Views.dp(activity, 10), Views.dp(activity, 20), Views.dp(activity, 24));

        View handle = new View(activity);
        handle.setBackground(Views.shape(activity, 3, theme.dark ? 0x2EFFFFFF : 0x1A000000, 0, 0));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(Views.dp(activity, 36), Views.dp(activity, 4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = Views.dp(activity, 14);
        sheetCard.addView(handle, hlp);

        sheetBody = new FrameLayout(activity);
        sheetCard.addView(sheetBody, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        rootBox.addView(sheetCard, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        dialog.setOnDismissListener(d -> {
            releaseForceBlocker();
            if (onDismissRunnable != null) {
                onDismissRunnable.run();
            }
        });
    }

    public void setCancelable(boolean cancelable) {
        this.cancelable = cancelable;
        dialog.setCancelable(cancelable);
    }

    public boolean isCancelableSheet() {
        return cancelable;
    }

    public LinearLayout createHeader(String title) {
        return createHeader(title, true);
    }

    public LinearLayout createHeader(String title, boolean showClose) {
        LinearLayout header = Views.hbox(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView tv = Views.text(activity, title, 18, theme.textPrimary, true);
        tv.setMaxLines(2);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.setMargins(0, 0, Views.dp(activity, showClose ? 12 : 0), 0);
        header.addView(tv, tlp);

        if (showClose) {
            android.widget.FrameLayout closeBtn = new android.widget.FrameLayout(activity);
            closeBtn.setBackground(Views.shape(activity, 15, theme.chipBg, 0, 0));
            android.widget.ImageView x = Views.icon(activity, R.drawable.ic_x, theme.textSecondary, 16);
            android.widget.FrameLayout.LayoutParams xlp = new android.widget.FrameLayout.LayoutParams(
                    Views.dp(activity, 16), Views.dp(activity, 16), Gravity.CENTER);
            closeBtn.addView(x, xlp);
            closeBtn.setOnClickListener(v -> dismiss());
            Views.pressScale(closeBtn, 0.9f);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(Views.dp(activity, 32), Views.dp(activity, 32));
            header.addView(closeBtn, clp);
        }
        return header;
    }

    public void setContent(View content, boolean wrapInScroll) {
        sheetBody.removeAllViews();
        int screenH = activity.getResources().getDisplayMetrics().heightPixels;
        int maxH = Math.round(screenH * 0.74f);
        if (wrapInScroll) {
            MaxHeightScrollView sv = new MaxHeightScrollView(activity, maxH);
            sv.setVerticalScrollBarEnabled(false);
            sv.addView(content, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            sheetBody.addView(sv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            sheetBody.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    public void show() {
        dialog.setCancelable(cancelable);
        dialog.setCanceledOnTouchOutside(cancelable);
        dialog.setOnCancelListener(d -> {
            if (cancelable) {
                playDismissThenFinish();
            }
        });
        dialog.setOnKeyListener((d, keyCode, event) -> !cancelable && keyCode == KeyEvent.KEYCODE_BACK);
        if (!cancelable) {
            acquireForceBlocker();
        }

        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams attrs = w.getAttributes();
            attrs.dimAmount = theme.dark ? 0.58f : 0.42f;
            attrs.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            attrs.width = WindowManager.LayoutParams.MATCH_PARENT;
            attrs.height = WindowManager.LayoutParams.WRAP_CONTENT;
            w.setAttributes(attrs);
        }
        dialog.setContentView(rootBox);
        dialog.show();

        Window win = dialog.getWindow();
        if (win != null) {
            android.view.Display display = activity.getWindowManager().getDefaultDisplay();
            android.graphics.Point size = new android.graphics.Point();
            display.getRealSize(size);
            int width = size.x;
            android.view.WindowManager.LayoutParams attrs = win.getAttributes();
            attrs.width = width;
            win.setLayout(attrs.width, ViewGroup.LayoutParams.WRAP_CONTENT);
            win.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        }

        rootBox.setAlpha(0f);
        rootBox.setTranslationY(Views.dp(activity, 60));
        rootBox.animate().cancel();
        rootBox.animate().alpha(1f).translationY(0f).setDuration(360)
                .setInterpolator(new PathInterpolator(0.2f, 0.8f, 0.2f, 1f)).start();
    }

    public void dismiss() {
        if (dismissing) {
            return;
        }
        dismissing = true;
        playDismissThenFinish();
    }

    private void playDismissThenFinish() {
        rootBox.animate().cancel();
        rootBox.animate().alpha(0f).translationY(Views.dp(activity, 50)).setDuration(180)
                .setInterpolator(new PathInterpolator(0.4f, 0f, 1f, 1f))
                .withEndAction(() -> {
                    try {
                        releaseForceBlocker();
                        dialog.dismiss();
                    } catch (Exception ignored) {
                    }
                }).start();
    }

    public void setOnDismissListener(Runnable onDismiss) {
        this.onDismissRunnable = onDismiss;
    }
}
