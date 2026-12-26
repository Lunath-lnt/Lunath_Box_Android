package com.lunath.mobile.ui.page;

import android.animation.ValueAnimator;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Build;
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

import com.lunath.mobile.MainActivity;
import com.lunath.mobile.R;
import com.lunath.mobile.core.HardwareMonitor;
import com.lunath.mobile.core.ShizukuController;
import com.lunath.mobile.service.FpsOverlayService;
import com.lunath.mobile.ui.BottomSheet;
import com.lunath.mobile.ui.ProgressLineView;
import com.lunath.mobile.ui.RingGaugeView;
import com.lunath.mobile.ui.SegmentedControl;
import com.lunath.mobile.ui.SparklineView;
import com.lunath.mobile.ui.Theme;
import com.lunath.mobile.ui.Views;

import java.io.BufferedReader;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class HardwarePage extends BasePage {
    private final LinearLayout outerRoot;
    private final SegmentedControl segmented;
    private final View[] segments = new View[3];
    private final RingGaugeView ringGauge;
    private final TextView fpsVal, fpsMsVal;
    private final SparklineView sparkline;

    private TextView memLegendUsed, memLegendAvail, stoLegendUsed, stoLegendAvail;
    private StackedBarView memStack, stoStack;

    private final List<TextView> coreValues = new ArrayList<>();
    private final List<ProgressLineView> coreBars = new ArrayList<>();

    private TextView battLevelVal, battTempVal, battVoltVal, battHealthVal, battStatusVal;
    private TextView shizukuStatusTv;
    private ImageView shizukuIcon;
    private View shizukuIconBg;
    private LinearLayout shizukuGrantBtn;

    private final HardwareMonitor monitor = new HardwareMonitor(activity);
    private final HardwareMonitor coreMonitor = new HardwareMonitor(activity);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int currentSeg = 0;
    private boolean permissionListenerAdded = false;
    private final rikka.shizuku.Shizuku.OnRequestPermissionResultListener permListener =
            (requestCode, grantResult) -> activity.runOnUiThread(this::refreshShizukuBanner);

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (!active) {
                return;
            }
            if (currentSeg == 0) {
                tickOverview();
            } else if (currentSeg == 1) {
                tickCores();
            } else if (currentSeg == 2) {
                refreshShizukuBanner();
            }
            handler.postDelayed(this, currentSeg == 0 ? 550L : 1400L);
        }
    };

    public HardwarePage(MainActivity activity, Theme theme) {
        super(activity, theme);
        RingGaugeView rg = new RingGaugeView(activity, theme, s(R.string.cpu_usage));
        ringGauge = rg;
        // Build overview card refs via helper holder
        TextView[] fpsRefs = new TextView[2];
        SparklineView[] sparkHolder = new SparklineView[1];

        outerRoot = Views.vbox(activity);
        outerRoot.setBackgroundColor(theme.bgPage);

        String[] titles = { s(R.string.seg_overview), s(R.string.seg_cores), s(R.string.seg_optimize) };
        segmented = new SegmentedControl(activity, theme, titles);
        int screenWdp = Math.round(activity.getResources().getDisplayMetrics().widthPixels
                / activity.getResources().getDisplayMetrics().density);
        int hPad = Math.max(16, Math.min(72, Math.round((screenWdp - 960) / 2f)));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.setMargins(Views.dp(activity, hPad), Views.dp(activity, 8), Views.dp(activity, hPad), Views.dp(activity, 4));
        outerRoot.addView(segmented, slp);
        outerRoot.addView(scrollView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Build segments into content once; toggle visibility on switch
        View overview = buildOverview(rg, fpsRefs, sparkHolder);
        View cores = buildCores();
        View optimize = buildOptimize();
        segments[0] = overview;
        segments[1] = cores;
        segments[2] = optimize;
        content.addView(overview);
        content.addView(cores);
        content.addView(optimize);
        fpsVal = fpsRefs[0];
        fpsMsVal = fpsRefs[1];
        sparkline = sparkHolder[0];

        cores.setVisibility(View.GONE);
        optimize.setVisibility(View.GONE);

        segmented.setOnSegmentListener(this::selectSegment);
        selectSegment(0);
        openInitialOpt = false;
    }

    private boolean openInitialOpt = false;

    public void openOptimizeSegment() {
        segmented.select(2, false, true);
        selectSegment(2);
    }

    private void selectSegment(int index) {
        currentSeg = index;
        for (int i = 0; i < segments.length; i++) {
            View v = segments[i];
            boolean show = i == index;
            if (show && v.getVisibility() != View.VISIBLE) {
                v.setVisibility(View.VISIBLE);
                v.setAlpha(0f);
                v.setTranslationY(Views.dp(activity, 14));
                v.animate().alpha(1f).translationY(0f).setDuration(260)
                        .setInterpolator(new android.view.animation.PathInterpolator(0.2f, 0.8f, 0.2f, 1f)).start();
                Views.animateCardsIn((ViewGroup) v);
            } else if (!show) {
                v.setVisibility(View.GONE);
            }
        }
        scrollView.scrollTo(0, 0);
        if (active) {
            handler.removeCallbacks(ticker);
            if (index == 0) tickOverview();
            if (index == 1) tickCores();
            handler.postDelayed(ticker, 200L);
        }
    }

    private View buildOverview(RingGaugeView rg, TextView[] fpsRefs, SparklineView[] sparkHolder) {
        LinearLayout col = Views.vbox(activity);

        // Row: CPU ring + App FPS curve
        LinearLayout topRow = Views.hbox(activity);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout cpuCard = (LinearLayout) Views.card(activity, theme);
        cpuCard.setGravity(Gravity.CENTER_HORIZONTAL);
        cpuCard.setPadding(Views.dp(activity, 12), Views.dp(activity, 14), Views.dp(activity, 12), Views.dp(activity, 14));
        LinearLayout cpuHead = Views.hbox(activity);
        cpuHead.setGravity(Gravity.CENTER_VERTICAL);
        cpuHead.setPadding(Views.dp(activity, 2), 0, 0, 0);
        cpuHead.addView(Views.icon(activity, R.drawable.ic_cpu, Color.rgb(255, 106, 94), 16), new LinearLayout.LayoutParams(Views.dp(activity, 16), Views.dp(activity, 16)));
        TextView cLbl = Views.text(activity, s(R.string.cpu_usage), 12.5f, theme.textPrimary, true);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMargins(Views.dp(activity, 6), 0, 0, 0);
        cpuHead.addView(cLbl, clp);
        cpuCard.addView(cpuHead);

        LinearLayout.LayoutParams rglp = new LinearLayout.LayoutParams(Views.dp(activity, 116), Views.dp(activity, 116));
        rglp.topMargin = Views.dp(activity, 10);
        cpuCard.addView(rg, rglp);

        LinearLayout fpsCard = (LinearLayout) Views.card(activity, theme);
        fpsCard.setPadding(Views.dp(activity, 14), Views.dp(activity, 14), Views.dp(activity, 14), Views.dp(activity, 14));
        LinearLayout fpsHead = Views.hbox(activity);
        fpsHead.addView(Views.iconBadgeSized(activity, theme, R.drawable.ic_activity, Views.BADGE_MINT, 28, 16),
                iconMargin(6));
        TextView fTitle = Views.text(activity, s(R.string.app_fps_title), 12.5f, theme.textPrimary, true);
        fTitle.setMaxLines(2);
        fpsHead.addView(fTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        fpsCard.addView(fpsHead);

        TextView fv = Views.numText(activity, "--", 30, theme.textPrimary, true);
        LinearLayout.LayoutParams fvlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fvlp.topMargin = Views.dp(activity, 14);
        fpsCard.addView(fv, fvlp);
        TextView fms = Views.text(activity, s(R.string.frame_ms) + " --", 11.5f, theme.textSecondary, false);
        LinearLayout.LayoutParams fmslp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fmslp.topMargin = Views.dp(activity, 2);
        fpsCard.addView(fms, fmslp);

        SparklineView sp = new SparklineView(activity, theme);
        LinearLayout.LayoutParams splp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Views.dp(activity, 48));
        splp.topMargin = Views.dp(activity, 8);
        fpsCard.addView(sp, splp);

        topRow.addView(cpuCard, weightLp(0));
        topRow.addView(fpsCard, weightLp(10));
        addTo(col, topRow, 6);

        // FPS Shizuku note
        LinearLayout note = (LinearLayout) Views.card(activity, theme);
        note.setPadding(Views.dp(activity, 14), Views.dp(activity, 11), Views.dp(activity, 14), Views.dp(activity, 11));
        LinearLayout nRow = Views.hbox(activity);
        nRow.setGravity(Gravity.TOP);
        ImageView infoIc = Views.icon(activity, R.drawable.ic_info, theme.textSecondary, 16);
        nRow.addView(infoIc, iconMargin(8));
        TextView noteTv = Views.text(activity, s(R.string.fps_note_shizuku), 12, theme.textSecondary, false);
        noteTv.setLineSpacing(Views.dp(activity, 3), 1.1f);
        nRow.addView(noteTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        note.addView(nRow);
        addTo(col, note, 10);

        // Memory & storage stacked bars
        LinearLayout msCard = (LinearLayout) Views.card(activity, theme);
        msCard.addView(sectionTitle(R.drawable.ic_memory_stick, s(R.string.mem_storage_title), Views.BADGE_BLUE));

        msCard.addView(subLabel(s(R.string.memory)), labelParams(14));
        memStack = new StackedBarView(activity, theme);
        msCard.addView(memStack, barParams(8));
        memLegendUsed = makeLegendRow(msCard, s(R.string.used), theme.accent);
        memLegendAvail = makeLegendRow(msCard, s(R.string.available), theme.trackBg);

        msCard.addView(subLabel(s(R.string.storage)), labelParams(18));
        stoStack = new StackedBarView(activity, theme);
        msCard.addView(stoStack, barParams(8));
        stoLegendUsed = makeLegendRow(msCard, s(R.string.used), Color.rgb(31, 169, 122));
        stoLegendAvail = makeLegendRow(msCard, s(R.string.available), theme.trackBg);
        addTo(col, msCard, 12);

        // Device specs card
        LinearLayout specCard = (LinearLayout) Views.card(activity, theme);
        specCard.addView(sectionTitle(R.drawable.ic_smartphone, s(R.string.device_specs), Views.BADGE_PURPLE));
        String[][] specData = {
            { s(R.string.cpu_abi), String.join(", ", Build.SUPPORTED_ABIS) },
            { s(R.string.cpu_cores), s(R.string.cores_count_fmt, HardwareMonitor.availableCoreCount()) },
            { s(R.string.hardware_model), HardwareMonitor.detectHardwareBoard() + " · " + Build.BOARD },
            { s(R.string.screen_res), HardwareMonitor.screenResolution(activity) },
            { s(R.string.refresh_rate), HardwareMonitor.screenRefreshRate(activity) },
            { s(R.string.kernel_ver), String.valueOf(System.getProperty("os.version", "--")) },
            { s(R.string.uptime), HardwareMonitor.formatUptime() },
        };
        int[] icons = { R.drawable.ic_cpu, R.drawable.ic_layers, R.drawable.ic_smartphone, R.drawable.ic_maximize_2,
                R.drawable.ic_monitor, R.drawable.ic_square_terminal, R.drawable.ic_clock };
        int[] pals = { Views.BADGE_CORAL, Views.BADGE_BLUE, Views.BADGE_MINT, Views.BADGE_AMBER, Views.BADGE_PURPLE, Views.BADGE_CYAN, Views.BADGE_PINK };
        for (int i = 0; i < specData.length; i++) {
            View row = Views.specRow(activity, theme, icons[i], pals[i], specData[i][0], specData[i][1], null);
            addTo(specCard, row, i == 0 ? 8 : 4);
        }
        addTo(col, specCard, 12);

        fpsRefs[0] = fv;
        fpsRefs[1] = fms;
        sparkHolder[0] = sp;
        return col;
    }

    private View buildCores() {
        LinearLayout col = Views.vbox(activity);
        LinearLayout card = (LinearLayout) Views.card(activity, theme);
        card.addView(sectionTitle(R.drawable.ic_cpu, s(R.string.cores_title), Views.BADGE_CORAL));

        int coreCount = HardwareMonitor.availableCoreCount();
        LinearLayout grid = Views.vbox(activity);
        for (int i = 0; i < coreCount; i += 2) {
            LinearLayout row = Views.hbox(activity);
            row.addView(coreCell(i), weightLp(i == 0 ? 0 : 0));
            if (i + 1 < coreCount) {
                row.addView(coreCell(i + 1), weightLp(10));
            } else {
                View sp = new View(activity);
                row.addView(sp, weightLp(10));
            }
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = Views.dp(activity, 10);
            grid.addView(row, rlp);
        }
        addTo(card, grid, 2);
        addTo(col, card, 6);

        LinearLayout battCard = (LinearLayout) Views.card(activity, theme);
        battCard.addView(sectionTitle(R.drawable.ic_battery_charging, s(R.string.battery_sensors), Views.BADGE_AMBER));
        TextView[] refs = new TextView[5];
        String[] labels = { s(R.string.battery_level), s(R.string.battery_temp), s(R.string.battery_voltage), s(R.string.battery_health), s(R.string.battery_status) };
        int[] icons = { R.drawable.ic_battery_full, R.drawable.ic_thermometer, R.drawable.ic_zap, R.drawable.ic_shield_check, R.drawable.ic_battery_charging };
        for (int i = 0; i < labels.length; i++) {
            View row = Views.specRow(activity, theme, icons[i], i % 4, labels[i], "--", refs);
            addTo(battCard, row, 6);
            if (i == 0) battLevelVal = refs[0];
            if (i == 1) battTempVal = refs[0];
            if (i == 2) battVoltVal = refs[0];
            if (i == 3) battHealthVal = refs[0];
            if (i == 4) battStatusVal = refs[0];
        }
        addTo(col, battCard, 12);
        return col;
    }

    private View coreCell(int idx) {
        LinearLayout box = Views.vbox(activity);
        box.setPadding(Views.dp(activity, 12), Views.dp(activity, 10), Views.dp(activity, 12), Views.dp(activity, 10));
        box.setBackground(Views.shape(activity, 11, theme.chipBg, 0, 0));
        LinearLayout top = Views.hbox(activity);
        TextView lbl = Views.text(activity, "CPU" + idx, 12, theme.textSecondary, true);
        top.addView(lbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView val = Views.numText(activity, "--", 14, theme.textPrimary, true);
        top.addView(val);
        box.addView(top);
        ProgressLineView bar = new ProgressLineView(activity, theme, 3.5f);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Views.dp(activity, 8);
        box.addView(bar, blp);
        coreValues.add(val);
        coreBars.add(bar);
        return box;
    }

    private View buildOptimize() {
        LinearLayout col = Views.vbox(activity);

        // Shizuku status banner
        LinearLayout banner = (LinearLayout) Views.card(activity, theme);
        LinearLayout bTop = Views.hbox(activity);
        FrameLayout badge = Views.iconBadgeSized(activity, theme, R.drawable.ic_lock, Views.BADGE_AMBER, 40, 20);
        shizukuIcon = (ImageView) badge.getChildAt(0);
        shizukuIconBg = badge;
        bTop.addView(badge, iconMargin(12));

        shizukuStatusTv = Views.text(activity, s(R.string.shizuku_disconnected), 13.5f, theme.textPrimary, true);
        shizukuStatusTv.setMaxLines(3);
        bTop.addView(shizukuStatusTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        banner.addView(bTop);

        shizukuGrantBtn = Views.iconButtonRow(activity, theme, R.drawable.ic_shield_check, s(R.string.shizuku_grant_btn), true);
        shizukuGrantBtn.setOnClickListener(v -> requestShizukuFlow());
        addTo(banner, shizukuGrantBtn, 14);
        addTo(col, banner, 6);

        addOptCard(col, "standby", R.drawable.ic_clock, s(R.string.opt_standby_title), s(R.string.opt_standby_desc),
                s(R.string.risk_low), 0, false);
        addOptCard(col, "battery", R.drawable.ic_battery_charging, s(R.string.opt_battery_title), s(R.string.opt_battery_desc),
                s(R.string.risk_low), 1, false);
        addOptCard(col, "process", R.drawable.ic_layers, s(R.string.opt_bg_title), s(R.string.opt_bg_desc),
                s(R.string.risk_medium), 2, false);

        // Non-Shizuku battery settings card
        addOptCard(col, "system", R.drawable.ic_sliders_horizontal, s(R.string.opt_system_title), s(R.string.opt_system_desc),
                s(R.string.risk_low), 3, true);
        refreshShizukuBanner();
        return col;
    }

    private void addOptCard(LinearLayout col, String key, int iconRes, String title, String desc, String riskLabel, int paletteIdx, boolean noShizuku) {
        LinearLayout card = (LinearLayout) Views.card(activity, theme);
        LinearLayout top = Views.hbox(activity);
        top.addView(Views.iconBadgeSized(activity, theme, iconRes, paletteIdx, 38, 20), iconMargin(10));
        TextView t = Views.text(activity, title, 15, theme.textPrimary, true);
        t.setMaxLines(2);
        top.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(top);

        com.lunath.mobile.ui.FlowLayout chips = new com.lunath.mobile.ui.FlowLayout(activity);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = Views.dp(activity, 10);
        chips.addView(Views.pillTag(activity, noShizuku ? s(R.string.perm_free) : s(R.string.perm_required),
                noShizuku ? Color.argb(theme.dark ? 40 : 24, 31, 169, 122) : Color.argb(theme.dark ? 44 : 28, 229, 148, 18),
                noShizuku ? Color.rgb(31, 169, 122) : Color.rgb(214, 132, 12)));
        chips.addView(Views.pillTag(activity, riskLabel,
                paletteIdx == 2 ? Color.argb(theme.dark ? 40 : 24, 229, 148, 18) : Color.argb(theme.dark ? 36 : 20, 74, 158, 255),
                paletteIdx == 2 ? Color.rgb(214, 132, 12) : Color.rgb(74, 158, 255)));
        chips.addView(Views.pillTag(activity, s(R.string.support_ready), theme.chipBg, theme.textSecondary));
        card.addView(chips, flp);

        TextView d = Views.text(activity, desc, 12.5f, theme.textSecondary, false);
        addTo(card, d, 10);

        if (noShizuku) {
            TextView runBtn = Views.primaryButton(activity, theme, s(R.string.opt_system_title));
            runBtn.setOnClickListener(v -> openSystemBatterySettings());
            addTo(card, runBtn, 12);
        } else {
            LinearLayout btns = Views.hbox(activity);
            TextView runBtn = Views.primaryButton(activity, theme, s(R.string.execute));
            runBtn.setOnClickListener(v -> runShizukuAction(key, false));
            btns.addView(runBtn, weightLp(0));
            
            LinearLayout ghostWrap = Views.hbox(activity);
            ghostWrap.setGravity(Gravity.CENTER);
            ghostWrap.addView(Views.text(activity, s(R.string.restore), 13, theme.textPrimary, true));
            ghostWrap.setMinimumHeight(Views.dp(activity, 44));
            ghostWrap.setBackground(Views.shape(activity, 12, theme.chipBg, 1, theme.divider));
            Views.pressScale(ghostWrap, 0.975f);
            ghostWrap.setOnClickListener(v -> runShizukuAction(key, true));
            btns.addView(ghostWrap, weightLp(10));
            addTo(card, btns, 14);
        }
        addTo(col, card, 12);
    }

    private void openSystemBatterySettings() {
        try {
            Intent i = new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
            activity.startActivity(i);
        } catch (ActivityNotFoundException e) {
            try {
                activity.startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (Exception ignored) {
            }
        }
    }

    private void requestShizukuFlow() {
        if (ShizukuController.isGranted()) {
            refreshShizukuBanner();
            return;
        }
        if (ShizukuController.isAvailable()) {
            ShizukuController.requestPermission(1001);
        } else {
            showShizukuGuide();
        }
    }

    private void showShizukuGuide() {
        BottomSheet bs = new BottomSheet(activity, theme);
        LinearLayout box = Views.vbox(activity);
        box.addView(bs.createHeader(s(R.string.shizuku_dialog_title)));
        TextView body = Views.text(activity, s(R.string.shizuku_dialog_body), 14, theme.textSecondary, false);
        body.setLineSpacing(Views.dp(activity, 4), 1.15f);
        addTo(box, body, 14);
        TextView btn = Views.primaryButton(activity, theme, s(R.string.shizuku_grant_btn));
        btn.setOnClickListener(v -> {
            bs.dismiss();
            if (ShizukuController.isAvailable()) {
                ShizukuController.requestPermission(1001);
            }
        });
        addTo(box, btn, 18);
        bs.setContent(box, true);
        bs.show();
    }

    private void runShizukuAction(String key, boolean restore) {
        if (!ShizukuController.isGranted()) {
            if (!ShizukuController.isAvailable()) {
                showShizukuGuide();
            } else {
                ShizukuController.requestPermission(1001);
                showShizukuGuide();
            }
            return;
        }
        activity.showMsg(s(R.string.state_on));
        Thread t = new Thread(() -> {
            String cmd;
            String selfPkg = activity.getPackageName();
            if (key.equals("standby")) {
                cmd = restore ? ("am set-standby-bucket " + selfPkg + " active") : ("am set-standby-bucket " + selfPkg + " restricted");
            } else if (key.equals("battery")) {
                cmd = restore ? ("dumpsys deviceidle whitelist -" + selfPkg) : ("dumpsys deviceidle whitelist +" + selfPkg);
            } else {
                cmd = restore ? "dumpsys deviceidle unforce" : "dumpsys deviceidle force-inactive";
            }
            final ShizukuController.ExecResult r = ShizukuController.execShell("sh", "-c", cmd + " ; dumpsys deviceidle get light 2>/dev/null | head -n 1");
            activity.runOnUiThread(() -> {
                BottomSheet bs = new BottomSheet(activity, theme);
                LinearLayout box = Views.vbox(activity);
                box.addView(bs.createHeader(s(r.exitCode == 0 ? R.string.exec_done : R.string.exec_failed)));
                TextView cmdTv = Views.text(activity, "$ " + cmd, 12, theme.textSecondary, false);
                cmdTv.setTypeface(android.graphics.Typeface.MONOSPACE);
                addTo(box, cmdTv, 12);
                String out = "exitCode=" + r.exitCode + "\n" + (r.stdout.isEmpty() ? r.stderr : r.stdout);
                TextView outTv = Views.text(activity, out, 12.5f, theme.textPrimary, false);
                outTv.setTypeface(android.graphics.Typeface.MONOSPACE);
                outTv.setTextIsSelectable(true);
                addTo(box, outTv, 10);
                TextView ok = Views.primaryButton(activity, theme, s(R.string.confirm));
                ok.setOnClickListener(v -> bs.dismiss());
                addTo(box, ok, 16);
                bs.setContent(box, true);
                bs.show();
            });
        }, "shizuku-exec");
        t.start();
    }

    private void refreshShizukuBanner() {
        if (shizukuStatusTv == null) {
            return;
        }
        boolean granted = ShizukuController.isGranted();
        boolean avail = ShizukuController.isAvailable();
        if (granted) {
            shizukuStatusTv.setText(s(R.string.shizuku_connected));
            shizukuIconBg.setBackground(Views.shape(activity, 11, Color.argb(theme.dark ? 44 : 26, 31, 169, 122), 0, 0));
            shizukuIcon.setImageResource(R.drawable.ic_shield_check);
            shizukuIcon.setImageTintList(android.content.res.ColorStateList.valueOf(Color.rgb(31, 169, 122)));
            shizukuGrantBtn.setVisibility(View.GONE);
        } else {
            shizukuStatusTv.setText(s(R.string.shizuku_disconnected));
            shizukuIconBg.setBackground(Views.shape(activity, 11, Color.argb(theme.dark ? 44 : 26, 229, 148, 18), 0, 0));
            shizukuIcon.setImageResource(avail ? R.drawable.ic_shield : R.drawable.ic_lock);
            shizukuIcon.setImageTintList(android.content.res.ColorStateList.valueOf(Color.rgb(229, 148, 18)));
            shizukuGrantBtn.setVisibility(View.VISIBLE);
        }
    }

    private void tickOverview() {
        HardwareMonitor.Sample sm = monitor.sample();
        ringGauge.setValue(sm.cpuPercent, true);
        float fps = FpsOverlayService.lastAppFps;
        if (!Float.isNaN(fps) && fps > 0f) {
            fpsVal.setText(String.format(Locale.US, "%.0f", fps));
            float ms = 1000f / fps;
            fpsMsVal.setText(s(R.string.frame_ms) + "  " + String.format(Locale.US, "%.1f ms", ms));
            sparkline.addSample(fps);
        }
        if (sm.memTotalBytes > 0) {
            float pct = sm.memUsedBytes * 100f / sm.memTotalBytes;
            memStack.setRatio(pct / 100f, theme.accent);
            memLegendUsed.setText(s(R.string.used) + "   " + Theme.formatBytes(sm.memUsedBytes) + " (" + Math.round(pct) + "%)");
            memLegendAvail.setText(s(R.string.available) + "   " + Theme.formatBytes(sm.memTotalBytes - sm.memUsedBytes));
        }
        if (sm.storageTotalBytes > 0) {
            long used = sm.storageTotalBytes - sm.storageAvailBytes;
            float pct = used * 100f / sm.storageTotalBytes;
            stoStack.setRatio(pct / 100f, Color.rgb(31, 169, 122));
            stoLegendUsed.setText(s(R.string.used) + "   " + Theme.formatBytes(used) + " (" + Math.round(pct) + "%)");
            stoLegendAvail.setText(s(R.string.available) + "   " + Theme.formatBytes(sm.storageAvailBytes));
        }
    }

    private void tickCores() {
        float[] cores = coreMonitor.samplePerCore();
        for (int i = 0; i < coreValues.size(); i++) {
            TextView tv = coreValues.get(i);
            ProgressLineView bar = coreBars.get(i);
            if (i < cores.length && !Float.isNaN(cores[i])) {
                tv.setText(String.format(Locale.US, "%d%%", Math.round(cores[i])));
                bar.setProgress(cores[i], true);
            }
        }
        HardwareMonitor.Sample sm = monitor.sample();
        if (battLevelVal != null) battLevelVal.setText(Float.isNaN(sm.batteryPercent) ? "--" : String.format(Locale.US, "%d%%", Math.round(sm.batteryPercent)));
        if (battTempVal != null) battTempVal.setText(Float.isNaN(sm.batteryTempC) ? "--" : String.format(Locale.US, "%.1f°C", sm.batteryTempC));
        if (battVoltVal != null) battVoltVal.setText(sm.batteryVoltageMv > 0 ? String.format(Locale.US, "%.2f V", sm.batteryVoltageMv / 1000.0) : "--");
        if (battHealthVal != null) battHealthVal.setText(sm.batteryHealth == 2 ? s(R.string.batt_ok) : "--");
        String status;
        switch (sm.batteryStatus) {
            case 2: status = s(R.string.batt_charging); break;
            case 5: status = s(R.string.batt_full); break;
            case 3: status = s(R.string.batt_discharging); break;
            default: status = "--";
        }
        if (battStatusVal != null) battStatusVal.setText(status);
    }

    private LinearLayout.LayoutParams weightLp(int leftMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(Views.dp(activity, leftMarginDp), 0, 0, 0);
        return lp;
    }

    private LinearLayout.LayoutParams iconMargin(int rightMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, Views.dp(activity, rightMarginDp), 0);
        return lp;
    }

    private void addTo(LinearLayout parent, View child, int topMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, Views.dp(activity, topMarginDp), 0, 0);
        parent.addView(child, lp);
    }

    private View sectionTitle(int iconRes, String title, int palette) {
        LinearLayout row = Views.hbox(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(Views.iconBadgeSized(activity, theme, iconRes, palette, 32, 18), iconMargin(10));
        row.addView(Views.text(activity, title, 15, theme.textPrimary, true));
        return row;
    }

    private TextView subLabel(String text) {
        return Views.text(activity, text, 13, theme.textPrimary, true);
    }

    private LinearLayout.LayoutParams labelParams(int topMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Views.dp(activity, topMarginDp);
        return lp;
    }

    private LinearLayout.LayoutParams barParams(int topMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Views.dp(activity, topMarginDp);
        return lp;
    }

    private TextView makeLegendRow(LinearLayout parent, String label, int dotColor) {
        LinearLayout row = Views.hbox(activity);
        View dot = new View(activity);
        dot.setBackground(Views.shape(activity, 4, dotColor == theme.trackBg ? (theme.dark ? 0x33FFFFFF : 0x22000000) : dotColor, 0, 0));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Views.dp(activity, 8), Views.dp(activity, 8));
        dlp.setMargins(0, 0, Views.dp(activity, 8), 0);
        row.addView(dot, dlp);
        TextView tv = Views.text(activity, label, 12, theme.textSecondary, false);
        row.addView(tv);
        addTo(parent, row, 8);
        return tv;
    }

    @Override
    public View getView() {
        return outerRoot;
    }

    @Override
    public void onShow() {
        super.onShow();
        refreshShizukuBanner();
        if (!permissionListenerAdded) {
            ShizukuController.addPermissionListener(permListener);
            permissionListenerAdded = true;
        }
        handler.removeCallbacks(ticker);
        if (currentSeg == 0) tickOverview();
        if (currentSeg == 1) tickCores();
        handler.postDelayed(ticker, 600L);
    }

    @Override
    public void onHide() {
        super.onHide();
        handler.removeCallbacks(ticker);
        if (permissionListenerAdded) {
            ShizukuController.removePermissionListener(permListener);
            permissionListenerAdded = false;
        }
    }

    private static class StackedBarView extends View {
        private final Theme theme;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float ratio = 0.3f;
        private float displayRatio = 0.3f;
        private int color;
        private ValueAnimator animator;

        StackedBarView(android.content.Context context, Theme theme) {
            super(context);
            this.theme = theme;
            this.color = theme.accent;
        }

        void setRatio(float r, int color) {
            this.ratio = Math.max(0.01f, Math.min(1f, r));
            this.color = color;
            if (animator != null) animator.cancel();
            float start = displayRatio;
            animator = ValueAnimator.ofFloat(0f, 1f);
            animator.setDuration(480);
            animator.addUpdateListener(a -> {
                displayRatio = start + (ratio - start) * a.getAnimatedFraction();
                invalidate();
            });
            animator.start();
        }

        @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), Views.dp(getContext(), 12));
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            float r = h / 2f;
            paint.setColor(theme.dark ? 0x22FFFFFF : 0x15000000);
            canvas.drawRoundRect(0, 0, w, h, r, r, paint);
            paint.setColor(color);
            canvas.drawRoundRect(0, 0, w * displayRatio, h, r, r, paint);
        }
    }
}
