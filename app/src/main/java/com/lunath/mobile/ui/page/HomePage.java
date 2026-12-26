package com.lunath.mobile.ui.page;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Paint;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.lunath.mobile.MainActivity;
import com.lunath.mobile.R;
import com.lunath.mobile.core.HardwareMonitor;
import com.lunath.mobile.core.NoticeParser;
import com.lunath.mobile.core.NoticeRepository;
import com.lunath.mobile.service.FpsOverlayService;
import com.lunath.mobile.ui.BottomSheet;
import com.lunath.mobile.ui.SkeletonView;
import com.lunath.mobile.ui.SpringSwitch;
import com.lunath.mobile.ui.Theme;
import com.lunath.mobile.ui.Views;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class HomePage extends BasePage {
    private final HardwareMonitor monitor;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView cpuVal, cpuSub, memVal, memSub, stoVal, stoSub, batVal, batSub;
    private com.lunath.mobile.ui.ProgressLineView cpuBar, memBar, stoBar, batBar;
    private LinearLayout noticeContainer;
    private TextView cacheBadge;
    private List<NoticeParser.Notice> currentNotices = new ArrayList<>();
    private float displayedCpu = Float.NaN;
    private float displayedMem = -1f;
    private float displayedSto = -1f;
    private float displayedBat = -1f;
    private SpringSwitch overlaySwitch;
    private final Runnable sampler = new Runnable() {
        @Override
        public void run() {
            if (!active) {
                if (isBgRefreshEnabled()) {
                    handler.postDelayed(this, 3000L);
                }
                return;
            }
            pollHardware();
            handler.postDelayed(this, 1500L);
        }
    };

    public HomePage(MainActivity activity, Theme theme) {
        super(activity, theme);
        this.monitor = new HardwareMonitor(activity);

        addBlock(buildHero(), 6);
        addBlock(buildTelemetryGrid(), 12);
        addBlock(buildNoticeCard(), 12);
        addBlock(buildQuickTools(), 12);

        loadNotices();
    }

    private View buildHero() {
        LinearLayout card = (LinearLayout) Views.card(activity, theme);
        LinearLayout top = Views.hbox(activity);

        FrameLayout logoWrap = new FrameLayout(activity);
        logoWrap.setBackground(Views.shape(activity, 12, Color.WHITE, 1, theme.dark ? 0x26FFFFFF : 0x14000000));
        logoWrap.setClipToOutline(true);
        logoWrap.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), Views.dp(activity, 12f));
            }
        });
        ImageView logo = new ImageView(activity);
        logo.setImageResource(R.mipmap.ic_launcher_foreground);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int pad = Views.dp(activity, 6);
        logo.setPadding(pad, pad, pad, pad);
        logoWrap.addView(logo, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(Views.dp(activity, 46), Views.dp(activity, 46));
        llp.setMargins(0, 0, Views.dp(activity, 12), 0);
        top.addView(logoWrap, llp);

        LinearLayout info = Views.vbox(activity);
        TextView modelTv = Views.text(activity, Build.MODEL, 18, theme.textPrimary, true);
        modelTv.setMaxLines(1);
        modelTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        info.addView(modelTv);
        TextView verTv = Views.text(activity, "Android " + Build.VERSION.RELEASE + " · SDK " + Build.VERSION.SDK_INT,
                12.5f, theme.textSecondary, false);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.topMargin = Views.dp(activity, 3);
        info.addView(verTv, vlp);
        top.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout pill = Views.hbox(activity);
        pill.setGravity(Gravity.CENTER);
        pill.setPadding(Views.dp(activity, 10), Views.dp(activity, 6), Views.dp(activity, 10), Views.dp(activity, 6));
        pill.setBackground(Views.shape(activity, 9, Color.argb(theme.dark ? 38 : 26, 31, 169, 122), 0, 0));
        View dot = new PulseDot(activity, Color.rgb(31, 169, 122));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Views.dp(activity, 7), Views.dp(activity, 7));
        dlp.setMargins(0, 0, Views.dp(activity, 6), 0);
        pill.addView(dot, dlp);
        pill.addView(Views.text(activity, s(R.string.live_monitor), 11.5f, Color.rgb(31, 169, 122), true));
        top.addView(pill);
        card.addView(top);

        // Quick toggle row: vertical portrait 3-grid vs landscape compact horizontal capsules
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Views.dp(activity, activity.isLandscapeLayout() ? 12 : 16);
        if (activity.isLandscapeLayout()) {
            card.addView(buildLandscapeToggleRow(), rlp);
        } else {
            LinearLayout row = Views.hbox(activity);
            row.addView(makeToggleTile(R.drawable.ic_gauge, s(R.string.fps_overlay),
                    FpsOverlayService.serviceActive, true, 0), weightParams(0));
            row.addView(makeToggleTile(R.drawable.ic_gamepad_2, s(R.string.game_mode),
                    prefs().getBoolean("game_mode", false), false, 1), weightParams(8));
            row.addView(makeToggleTile(R.drawable.ic_refresh_ccw, s(R.string.bg_refresh),
                    isBgRefreshEnabled(), false, 2), weightParams(8));
            card.addView(row, rlp);
        }
        return card;
    }

    private android.widget.HorizontalScrollView buildLandscapeToggleRow() {
        android.widget.HorizontalScrollView hsv = new android.widget.HorizontalScrollView(activity);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        LinearLayout row = Views.hbox(activity);
        row.addView(makeLandscapeToggleCapsule(R.drawable.ic_gauge, s(R.string.fps_overlay),
                FpsOverlayService.serviceActive, true, 0), capsuleMarginLp(0));
        row.addView(makeLandscapeToggleCapsule(R.drawable.ic_gamepad_2, s(R.string.game_mode),
                prefs().getBoolean("game_mode", false), false, 1), capsuleMarginLp(10));
        row.addView(makeLandscapeToggleCapsule(R.drawable.ic_refresh_ccw, s(R.string.bg_refresh),
                isBgRefreshEnabled(), false, 2), capsuleMarginLp(10));
        hsv.addView(row, new android.widget.HorizontalScrollView.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return hsv;
    }

    private LinearLayout.LayoutParams capsuleMarginLp(int leftDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Views.dp(activity, 44));
        lp.setMargins(Views.dp(activity, leftDp), 0, 0, 0);
        return lp;
    }

    private View makeLandscapeToggleCapsule(int iconRes, String label, boolean checked, boolean isOverlay, int kind) {
        LinearLayout box = Views.hbox(activity);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(Views.dp(activity, 13), 0, Views.dp(activity, 11), 0);
        box.setBackground(Views.shape(activity, 22, theme.chipBg, 1, theme.divider));
        box.addView(Views.icon(activity, iconRes, theme.accent, 17), new LinearLayout.LayoutParams(Views.dp(activity, 17), Views.dp(activity, 17)));
        TextView title = Views.text(activity, label, 12.5f, theme.textPrimary, true);
        title.setSingleLine(true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.setMargins(Views.dp(activity, 7), 0, Views.dp(activity, 10), 0);
        box.addView(title, tlp);
        box.addView(createToggleSwitch(checked, isOverlay, kind), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return box;
    }

    private SharedPreferences prefs() {
        return activity.getSharedPreferences("lunath_prefs", Context.MODE_PRIVATE);
    }

    private boolean isBgRefreshEnabled() {
        return prefs().getBoolean("bg_refresh", true);
    }

    private SpringSwitch createToggleSwitch(boolean checked, boolean isOverlay, int kind) {
        return new SpringSwitch(activity, theme, checked, on -> {
            if (isOverlay) {
                handleOverlaySwitch(on);
            } else if (kind == 1) {
                prefs().edit().putBoolean("game_mode", on).apply();
                activity.showMsg(s(on ? R.string.toast_game_on : R.string.toast_game_off));
            } else {
                prefs().edit().putBoolean("bg_refresh", on).apply();
            }
        });
    }

    private LinearLayout.LayoutParams weightParams(int leftMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(Views.dp(activity, leftMarginDp), 0, 0, 0);
        return lp;
    }

    private View makeToggleTile(int iconRes, String label, boolean checked, boolean isOverlay, int kind) {
        LinearLayout box = Views.vbox(activity);
        box.setPadding(Views.dp(activity, 11), Views.dp(activity, 11), Views.dp(activity, 11), Views.dp(activity, 11));
        box.setBackground(Views.shape(activity, 12, theme.chipBg, 1, theme.divider));

        LinearLayout topRow = Views.hbox(activity);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        topRow.addView(Views.icon(activity, iconRes, theme.accent, 16), new LinearLayout.LayoutParams(Views.dp(activity, 16), Views.dp(activity, 16)));
        View spacer = new View(activity);
        topRow.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        SpringSwitch sw = createToggleSwitch(checked, isOverlay, kind);
        topRow.addView(sw);
        box.addView(topRow);

        TextView title = Views.text(activity, label, 11.5f, theme.textPrimary, true);
        title.setMaxLines(2);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Views.dp(activity, 10);
        box.addView(title, tlp);
        return box;
    }

    private void handleOverlaySwitch(boolean on) {
        Intent intent = new Intent(activity, FpsOverlayService.class);
        if (on) {
            if (!Settings.canDrawOverlays(activity)) {
                try {
                    Intent p = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + activity.getPackageName()));
                    activity.startActivity(p);
                } catch (Exception ignored) {
                }
                activity.showMsg(s(R.string.toast_overlay_permission));
                if (overlaySwitch != null) {
                    overlaySwitch.setChecked(false, true);
                }
                return;
            }
            intent.putExtra(FpsOverlayService.EXTRA_STYLE, prefs().getInt("overlay_style", 0));
            intent.putExtra(FpsOverlayService.EXTRA_OPACITY, prefs().getFloat("overlay_opacity", 0.92f));
            intent.putExtra(FpsOverlayService.EXTRA_SIZE, prefs().getInt("overlay_size", 1));
            ContextCompat.startForegroundService(activity, intent);
            activity.showMsg(s(R.string.state_on));
        } else {
            intent.setAction(FpsOverlayService.ACTION_STOP);
            activity.startService(intent);
            activity.showMsg(s(R.string.overlay_disable));
        }
        handler.postDelayed(() -> {
            if (overlaySwitch != null) {
                overlaySwitch.setChecked(FpsOverlayService.serviceActive, true);
            }
        }, 600L);
    }

    private View buildTelemetryGrid() {
        LinearLayout wrapper = Views.vbox(activity);
        if (isWide()) {
            LinearLayout row = Views.hbox(activity);
            row.addView(buildMetricCard(0), weightParams(0));
            row.addView(buildMetricCard(1), weightParams(10));
            row.addView(buildMetricCard(2), weightParams(10));
            row.addView(buildMetricCard(3), weightParams(10));
            wrapper.addView(row);
        } else {
            LinearLayout r1 = Views.hbox(activity);
            r1.addView(buildMetricCard(0), weightParams(0));
            r1.addView(buildMetricCard(1), weightParams(10));
            LinearLayout r2 = Views.hbox(activity);
            LinearLayout.LayoutParams r2lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            r2lp.topMargin = Views.dp(activity, 10);
            r2.addView(buildMetricCard(2), weightParams(0));
            r2.addView(buildMetricCard(3), weightParams(10));
            wrapper.addView(r1);
            wrapper.addView(r2, r2lp);
        }
        return wrapper;
    }

    private View buildMetricCard(int kind) {
        LinearLayout card = (LinearLayout) Views.card(activity, theme);
        card.setPadding(Views.dp(activity, 14), Views.dp(activity, 14), Views.dp(activity, 14), Views.dp(activity, 14));

        LinearLayout top = Views.hbox(activity);
        top.setGravity(Gravity.CENTER_VERTICAL);
        int iconRes;
        int pal;
        String title;
        switch (kind) {
            case 0: iconRes = R.drawable.ic_cpu; pal = Views.BADGE_CORAL; title = s(R.string.cpu_usage); break;
            case 1: iconRes = R.drawable.ic_memory_stick; pal = Views.BADGE_BLUE; title = s(R.string.memory); break;
            case 2: iconRes = R.drawable.ic_hard_drive; pal = Views.BADGE_MINT; title = s(R.string.storage); break;
            default: iconRes = R.drawable.ic_battery_charging; pal = Views.BADGE_AMBER; title = s(R.string.battery_temp); break;
        }
        FrameLayout badge = Views.iconBadgeSized(activity, theme, iconRes, pal, 32, 18);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(Views.dp(activity, 32), Views.dp(activity, 32));
        blp.setMargins(0, 0, Views.dp(activity, 8), 0);
        top.addView(badge, blp);
        TextView label = Views.text(activity, title, 12, theme.textSecondary, true);
        label.setMaxLines(1);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        top.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(top);

        TextView val = Views.numText(activity, "--", 25, theme.textPrimary, true);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.topMargin = Views.dp(activity, 12);
        card.addView(val, vlp);

        TextView sub = Views.text(activity, s(R.string.cpu_usage).contains("--") ? "--" : "", 11, theme.textSecondary, false);
        sub.setText("--");
        sub.setMaxLines(1);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Views.dp(activity, 3);
        card.addView(sub, slp);

        com.lunath.mobile.ui.ProgressLineView bar = new com.lunath.mobile.ui.ProgressLineView(activity, theme, 4f);
        LinearLayout.LayoutParams bpl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bpl.topMargin = Views.dp(activity, 12);
        card.addView(bar, bpl);

        if (kind == 0) { cpuVal = val; cpuSub = sub; cpuBar = bar; }
        if (kind == 1) { memVal = val; memSub = sub; memBar = bar; }
        if (kind == 2) { stoVal = val; stoSub = sub; stoBar = bar; }
        if (kind == 3) { batVal = val; batSub = sub; batBar = bar; }
        return card;
    }

    private void pollHardware() {
        HardwareMonitor.Sample sm = monitor.sample();
        if (!Float.isNaN(sm.cpuPercent)) {
            float target = sm.cpuPercent;
            float from = Float.isNaN(displayedCpu) ? target : displayedCpu;
            animatePercent(from, target, v -> {
                cpuVal.setText(String.format(Locale.US, "%d%%", Math.round(v)));
            });
            displayedCpu = target;
            cpuBar.setProgress(target, true);
            cpuSub.setText(s(R.string.cores_count_fmt, HardwareMonitor.availableCoreCount()));
        } else {
            cpuVal.setText("--");
        }

        if (sm.memTotalBytes > 0) {
            float pct = sm.memUsedBytes * 100f / sm.memTotalBytes;
            String detail = s(R.string.used_of_fmt, Theme.formatBytes(sm.memUsedBytes), Theme.formatBytes(sm.memTotalBytes));
            memVal.setText(String.format(Locale.US, "%d%%", Math.round(pct)));
            memSub.setText(detail);
            memBar.setProgress(pct, true);
            displayedMem = pct;
        }

        if (sm.storageTotalBytes > 0) {
            long used = sm.storageTotalBytes - sm.storageAvailBytes;
            float pct = used * 100f / sm.storageTotalBytes;
            stoVal.setText(String.format(Locale.US, "%d%%", Math.round(pct)));
            stoSub.setText(s(R.string.avail_of_fmt, Theme.formatBytes(sm.storageAvailBytes), Theme.formatBytes(sm.storageTotalBytes)));
            stoBar.setProgress(pct, true);
            stoBar.setColor(Color.rgb(31, 169, 122));
            displayedSto = pct;
        }

        if (!Float.isNaN(sm.batteryPercent)) {
            batVal.setText(String.format(Locale.US, "%d%%", Math.round(sm.batteryPercent)));
            String temp = !Float.isNaN(sm.batteryTempC) ? String.format(Locale.US, "%.1f°C", sm.batteryTempC) : "--";
            batSub.setText(temp);
            batBar.setProgress(sm.batteryPercent, true);
            batBar.setColor(Color.rgb(229, 148, 18));
        }
    }

    private interface FloatSetter { void set(float v); }
    private void animatePercent(float from, float to, FloatSetter setter) {
        ValueAnimator va = ValueAnimator.ofFloat(from, to);
        va.setDuration(520);
        va.setInterpolator(new android.view.animation.PathInterpolator(0.2f, 0.8f, 0.2f, 1f));
        va.addUpdateListener(a -> setter.set((float) a.getAnimatedValue()));
        va.start();
    }

    private View buildNoticeCard() {
        LinearLayout card = (LinearLayout) Views.card(activity, theme);
        LinearLayout header = Views.hbox(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(Views.iconBadgeSized(activity, theme, R.drawable.ic_bell, Views.BADGE_CORAL, 32, 18),
                iconLp(8));
        LinearLayout titles = Views.hbox(activity);
        titles.setGravity(Gravity.CENTER_VERTICAL);
        titles.addView(Views.text(activity, s(R.string.notice_center), 15.5f, theme.textPrimary, true));
        cacheBadge = Views.pillTag(activity, s(R.string.cache_tag), theme.chipBg, theme.textSecondary);
        LinearLayout.LayoutParams cblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cblp.setMargins(Views.dp(activity, 8), 0, 0, 0);
        cacheBadge.setLayoutParams(cblp);
        cacheBadge.setVisibility(View.GONE);
        titles.addView(cacheBadge);
        header.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout more = Views.hbox(activity);
        more.setGravity(Gravity.CENTER_VERTICAL);
        more.setPadding(Views.dp(activity, 11), Views.dp(activity, 6), Views.dp(activity, 9), Views.dp(activity, 6));
        more.setBackground(Views.shape(activity, 999, theme.accentSoft(theme.dark ? 34 : 22), 0, 0));
        more.addView(Views.text(activity, s(R.string.view_all), 12f, theme.accent, true));
        ImageView chev = Views.icon(activity, R.drawable.ic_chevron_right, theme.accent, 13);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(Views.dp(activity, 13), Views.dp(activity, 13));
        clp.setMargins(Views.dp(activity, 2), 0, 0, 0);
        more.addView(chev, clp);
        more.setOnClickListener(v -> showNoticeListSheet(activity, theme, currentNotices));
        Views.pressScale(more, 0.96f);
        header.addView(more);
        card.addView(header);

        noticeContainer = Views.vbox(activity);
        LinearLayout.LayoutParams nclp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nclp.topMargin = Views.dp(activity, 10);
        card.addView(noticeContainer, nclp);
        showNoticeSkeleton();
        return card;
    }

    private LinearLayout.LayoutParams iconLp(int rightMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Views.dp(activity, 32), Views.dp(activity, 32));
        lp.setMargins(0, 0, Views.dp(activity, rightMargin), 0);
        return lp;
    }

    private void showNoticeSkeleton() {
        noticeContainer.removeAllViews();
        for (int i = 0; i < 2; i++) {
            SkeletonView s1 = new SkeletonView(activity, theme, 0.65f);
            LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Views.dp(activity, 34));
            lp1.setMargins(0, Views.dp(activity, i == 0 ? 4 : 12), 0, 0);
            noticeContainer.addView(s1, lp1);
        }
    }

    private void loadNotices() {
        NoticeRepository.loadAsync(activity, new NoticeRepository.Callback() {
            @Override
            public void onLoaded(List<NoticeParser.Notice> items, boolean fromCache) {
                currentNotices = items;
                cacheBadge.setVisibility(fromCache ? View.VISIBLE : View.GONE);
                renderNoticeItems(items);
            }

            @Override
            public void onEmpty(boolean fromCache) {
                noticeContainer.removeAllViews();
                LinearLayout emptyRow = Views.hbox(activity);
                emptyRow.setGravity(Gravity.CENTER_VERTICAL);
                TextView empty = Views.text(activity, s(R.string.notice_empty), 12.5f, theme.textSecondary, false);
                emptyRow.addView(empty, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                TextView retryBtn = Views.text(activity, s(R.string.retry), 12, theme.textPrimary, true);
                retryBtn.setGravity(Gravity.CENTER);
                retryBtn.setPadding(Views.dp(activity, 14), 0, Views.dp(activity, 14), 0);
                retryBtn.setBackground(Views.shape(activity, 16, theme.chipBg, 1, theme.divider));
                Views.pressScale(retryBtn, 0.96f);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Views.dp(activity, 32));
                emptyRow.addView(retryBtn, rlp);
                LinearLayout.LayoutParams erlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                erlp.topMargin = Views.dp(activity, 14);
                noticeContainer.addView(emptyRow, erlp);
                retryBtn.setOnClickListener(v -> {
                    showNoticeSkeleton();
                    loadNotices();
                });
            }
        });
    }

    private void renderNoticeItems(List<NoticeParser.Notice> items) {
        noticeContainer.removeAllViews();
        int n = Math.min(2, items.size());
        for (int i = 0; i < n; i++) {
            NoticeParser.Notice item = items.get(i);
            View row = buildNoticeRow(item);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Views.dp(activity, i == 0 ? 2 : 10);
            noticeContainer.addView(row, lp);
        }
    }

    static View buildNoticeRow(Theme theme, Activity activity, NoticeParser.Notice item, Runnable onClick) {
        LinearLayout row = Views.vbox(activity);
        row.setPadding(Views.dp(activity, 12), Views.dp(activity, 11), Views.dp(activity, 12), Views.dp(activity, 11));
        row.setBackground(Views.shape(activity, 11, theme.chipBg, 0, 0));

        LinearLayout top = Views.hbox(activity);
        top.setGravity(Gravity.CENTER_VERTICAL);
        if (item.important) {
            TextView tag = Views.pillTag(activity, activity.getString(R.string.important),
                    Color.argb(theme.dark ? 44 : 26, 255, 106, 94), Color.rgb(255, 106, 94));
            LinearLayout.LayoutParams taglp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            taglp.setMargins(0, 0, Views.dp(activity, 8), 0);
            top.addView(tag, taglp);
        }
        TextView title = Views.text(activity, item.title, 13.5f, theme.textPrimary, true);
        title.setMaxLines(1);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView time = Views.text(activity, item.createTime, 11, theme.textMuted, false);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.setMargins(Views.dp(activity, 8), 0, 0, 0);
        top.addView(time, tlp);
        row.addView(top);

        TextView body = Views.text(activity, item.content, 12, theme.textSecondary, false);
        body.setMaxLines(2);
        body.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Views.dp(activity, 5);
        row.addView(body, blp);

        if (onClick != null) {
            row.setClickable(true);
            row.setOnClickListener(v -> onClick.run());
            row.setForeground(Views.ripple(activity, 11, theme.rippleColor));
            Views.pressScale(row, 0.985f);
        }
        return row;
    }

    private View buildNoticeRow(NoticeParser.Notice item) {
        return buildNoticeRow(theme, activity, item, () -> showNoticeDetail(activity, theme, item));
    }

    public static void showNoticeDetail(Activity activity, Theme theme, NoticeParser.Notice item) {
        BottomSheet bs = new BottomSheet(activity, theme);
        LinearLayout box = Views.vbox(activity);
        box.addView(bs.createHeader(item.title));

        LinearLayout meta = Views.hbox(activity);
        meta.setGravity(Gravity.CENTER_VERTICAL);
        if (item.important) {
            meta.addView(Views.pillTag(activity, activity.getString(R.string.important),
                    Color.argb(theme.dark ? 44 : 26, 255, 106, 94), Color.rgb(255, 106, 94)));
            View sp = new View(activity);
            meta.addView(sp, new LinearLayout.LayoutParams(Views.dp(activity, 8), 1));
        }
        meta.addView(Views.text(activity, item.createTime, 12, theme.textSecondary, false));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = Views.dp(activity, 10);
        box.addView(meta, mlp);

        TextView content = Views.text(activity, item.content, 14, theme.textPrimary, false);
        content.setLineSpacing(Views.dp(activity, 6), 1.2f);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = Views.dp(activity, 16);
        box.addView(content, clp);

        TextView closeBtn = Views.primaryButton(activity, theme, activity.getString(R.string.close));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Views.dp(activity, 22);
        box.addView(closeBtn, blp);
        closeBtn.setOnClickListener(v -> bs.dismiss());
        bs.setContent(box, true);
        bs.show();
    }

    public static void showNoticeListSheet(Activity activity, Theme theme, List<NoticeParser.Notice> initial) {
        BottomSheet bs = new BottomSheet(activity, theme);
        LinearLayout box = Views.vbox(activity);
        box.addView(bs.createHeader(activity.getString(R.string.notice_center)));
        LinearLayout list = Views.vbox(activity);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = Views.dp(activity, 12);
        box.addView(list, llp);
        bs.setContent(box, true);
        bs.show();

        NoticeRepository.loadAsync(activity, new NoticeRepository.Callback() {
            @Override
            public void onLoaded(List<NoticeParser.Notice> items, boolean fromCache) {
                list.removeAllViews();
                for (int i = 0; i < items.size(); i++) {
                    NoticeParser.Notice n = items.get(i);
                    View row = buildNoticeRow(theme, activity, n, () -> showNoticeDetail(activity, theme, n));
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    lp.topMargin = Views.dp(activity, i == 0 ? 0 : 10);
                    list.addView(row, lp);
                }
            }
            @Override
            public void onEmpty(boolean fromCache) {
                list.removeAllViews();
                list.addView(Views.text(activity, activity.getString(R.string.notice_empty), 14, theme.textSecondary, false));
            }
        });
    }

    private View buildQuickTools() {
        LinearLayout card = (LinearLayout) Views.card(activity, theme);
        card.addView(Views.text(activity, s(R.string.quick_tools), 15.5f, theme.textPrimary, true));

        LinearLayout row = Views.hbox(activity);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Views.dp(activity, 12);
        String[] titles = { s(R.string.tool_clean), s(R.string.tool_transfer), s(R.string.tool_overlay), s(R.string.tool_optimize) };
        int[] icons = { R.drawable.ic_paintbrush, R.drawable.ic_arrow_left_right, R.drawable.ic_gauge, R.drawable.ic_zap };
        int[] pals = { Views.BADGE_MINT, Views.BADGE_BLUE, Views.BADGE_AMBER, Views.BADGE_PURPLE };
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            LinearLayout item = Views.vbox(activity);
            item.setGravity(Gravity.CENTER_HORIZONTAL);
            item.setPadding(Views.dp(activity, 2), Views.dp(activity, 6), Views.dp(activity, 2), Views.dp(activity, 4));
            FrameLayout badge = Views.iconBadgeSized(activity, theme, icons[i], pals[i], 46, 23);
            item.addView(badge, new LinearLayout.LayoutParams(Views.dp(activity, 46), Views.dp(activity, 46)));
            TextView tv = Views.text(activity, titles[i], 11.5f, theme.textPrimary, true);
            tv.setGravity(Gravity.CENTER);
            tv.setMaxLines(2);
            LinearLayout.LayoutParams tvlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tvlp.topMargin = Views.dp(activity, 8);
            item.addView(tv, tvlp);
            item.setClickable(true);
            item.setForeground(Views.ripple(activity, 12, theme.rippleColor));
            Views.pressScale(item, 0.94f);
            item.setOnClickListener(v -> {
                if (idx == 0) activity.switchTab(2);
                else if (idx == 1) activity.switchTab(3);
                else if (idx == 2) {
                    handleOverlaySwitch(true);
                } else {
                    activity.switchTab(1);
                    activity.openHardwareOptimizeTab();
                }
            });
            row.addView(item, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        card.addView(row, rlp);
        return card;
    }

    @Override
    public void onShow() {
        super.onShow();
        handler.removeCallbacks(sampler);
        pollHardware(); // first sample populates mem/storage/battery; CPU needs delta 1.5s later
        handler.postDelayed(sampler, 1200L);
    }

    @Override
    public void onHide() {
        super.onHide();
        handler.removeCallbacks(sampler);
        if (isBgRefreshEnabled()) {
            handler.postDelayed(sampler, 3000L);
        }
    }

    private static class PulseDot extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int color;
        private ValueAnimator anim;
        PulseDot(Context c, int color) {
            super(c);
            this.color = color;
        }
        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            anim = ValueAnimator.ofFloat(0.45f, 1f);
            anim.setDuration(1100);
            anim.setRepeatMode(ValueAnimator.REVERSE);
            anim.setRepeatCount(ValueAnimator.INFINITE);
            anim.addUpdateListener(a -> invalidate());
            anim.start();
        }
        @Override protected void onDetachedFromWindow() {
            if (anim != null) { anim.cancel(); anim = null; }
            super.onDetachedFromWindow();
        }
        @Override protected void onDraw(android.graphics.Canvas canvas) {
            float r = Math.min(getWidth(), getHeight()) / 2f;
            float a = anim != null ? (float) anim.getAnimatedValue() : 1f;
            paint.setColor(Color.argb(Math.round(80 * a), Color.red(color), Color.green(color), Color.blue(color)));
            canvas.drawCircle(getWidth() / 2f, getHeight() / 2f, r * 1.5f, paint);
            paint.setColor(color);
            canvas.drawCircle(getWidth() / 2f, getHeight() / 2f, r * 0.8f, paint);
        }
    }
}
