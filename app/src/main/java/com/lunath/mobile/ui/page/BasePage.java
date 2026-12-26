package com.lunath.mobile.ui.page;

import android.content.Context;
import android.content.res.Configuration;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import com.lunath.mobile.MainActivity;
import com.lunath.mobile.ui.Theme;
import com.lunath.mobile.ui.Views;

public abstract class BasePage {
    protected final MainActivity activity;
    protected Theme theme;
    public final ScrollView scrollView;
    protected final LinearLayout content;
    protected boolean active = false;

    public BasePage(MainActivity activity, Theme theme) {
        this.activity = activity;
        this.theme = theme;
        scrollView = new ScrollView(activity);
        scrollView.setBackground(null);
        scrollView.setVerticalScrollBarEnabled(false);
        scrollView.setClipToPadding(false);
        scrollView.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);

        content = Views.vbox(activity);
        int screenWdp = Math.round(activity.getResources().getDisplayMetrics().widthPixels
                / activity.getResources().getDisplayMetrics().density);
        int hPad = Math.max(16, Math.min(72, Math.round((screenWdp - 960) / 2f)));
        int bottomPad = Views.dp(activity, activity.isLandscapeLayout() ? 96 : 104);
        int sidePad = activity.isLandscapeLayout() ? Math.max(hPad, 20) : hPad;
        content.setPadding(Views.dp(activity, sidePad), Views.dp(activity, 4), Views.dp(activity, sidePad), bottomPad);
        scrollView.addView(content, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        scrollView.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) -> activity.notifyContentScrolled());
    }

    public View getView() {
        return scrollView;
    }

    protected boolean isWide() {
        int wdp = Math.round(activity.getResources().getDisplayMetrics().widthPixels
                / activity.getResources().getDisplayMetrics().density);
        return wdp >= 680;
    }

    protected void addBlock(View v, int topMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, Views.dp(activity, topMarginDp), 0, 0);
        content.addView(v, lp);
    }

    public void playEntrance() {
        Views.animateCardsIn(content, theme);
    }

    public void refreshVisualEffects() {
        for (int i = 0; i < content.getChildCount(); i++) {
            View child = content.getChildAt(i);
            if (child != null) child.invalidate();
        }
    }

    public int getScrollY() {
        return scrollView.getScrollY();
    }

    public void restoreScroll(int y) {
        if (y > 0) {
            scrollView.post(() -> scrollView.scrollTo(0, y));
        }
    }

    public void onShow() {
        active = true;
    }

    public void onHide() {
        active = false;
    }

    public void onDestroy() {
        onHide();
    }

    protected String s(int resId) {
        return activity.getString(resId);
    }

    protected String s(int resId, Object... args) {
        return activity.getString(resId, args);
    }
}
