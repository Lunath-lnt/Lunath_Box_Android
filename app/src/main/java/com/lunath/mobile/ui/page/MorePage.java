package com.lunath.mobile.ui.page;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;

import com.lunath.mobile.MainActivity;
import com.lunath.mobile.R;
import com.lunath.mobile.core.PerfTierController;
import com.lunath.mobile.core.UpdatePolicy;
import com.lunath.mobile.core.UpdateChecker;
import com.lunath.mobile.service.FpsOverlayService;
import com.lunath.mobile.ui.BottomSheet;
import com.lunath.mobile.ui.ProgressLineView;
import com.lunath.mobile.ui.SpringSwitch;
import com.lunath.mobile.ui.Theme;
import com.lunath.mobile.ui.Views;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MorePage extends BasePage {
    private static final String[] LOCALE_TAGS = { "zh", "zh-TW", "en", "ja", "de", "fr" };
    private static final int[] ACCENTS = { Theme.ACCENT_CORAL, Theme.ACCENT_BLUE, Theme.ACCENT_MINT, Theme.ACCENT_VIOLET };

    private final SharedPreferences prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private TextView stylePillTv;
    private final TextView[] styleCards = new TextView[3];
    private final LinearLayout[] styleBoxes = new LinearLayout[3];
    private final TextView[] sizeChips = new TextView[3];
    private TextView overlayToggleBtn;
    private TextView updateStatusTv, versionPillTv;
    private ProgressLineView updateProgress;
    private EditText urlInput;
    private TextView langValueTv;
    private final TextView[] perfChips = new TextView[4];
    private final TextView[] orientationChips = new TextView[3];
    private TextView perfCurrentPill, perfStatsTv;
    private final Runnable perfTicker = new Runnable() {
        @Override public void run() {
            updatePerfLabels();
            handler.postDelayed(this, 1000L);
        }
    };

    public MorePage(MainActivity activity, Theme theme) {
        super(activity, theme);
        prefs = activity.getSharedPreferences("lunath_prefs", Context.MODE_PRIVATE);

        addBlock(buildAppearanceCard(), 6);
        addBlock(buildPerfCard(), 12);
        addBlock(buildOverlayCard(), 12);
        addBlock(buildUpdateCard(), 12);
        addBlock(buildLanguageCard(), 12);
        addBlock(buildAboutCard(), 12);
    }

    private View buildAppearanceCard() {
        LinearLayout card = (LinearLayout) Views.card(activity, theme);
        LinearLayout head = Views.hbox(activity);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Views.iconBadgeSized(activity, theme, R.drawable.ic_palette, Views.BADGE_CORAL, 34, 19), rightMarginLp(10));
        head.addView(Views.text(activity, s(R.string.appearance_title), 15.5f, theme.textPrimary, true));
        card.addView(head);

        LinearLayout darkRow = Views.hbox(activity);
        darkRow.setGravity(Gravity.CENTER_VERTICAL);
        darkRow.addView(Views.text(activity, s(R.string.dark_mode), 14, theme.textPrimary, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        darkRow.addView(new SpringSwitch(activity, theme, theme.dark, on -> activity.switchTheme(on, theme.accent)));
        card.addView(darkRow, marginTopLp(14));

        LinearLayout accRow = Views.hbox(activity);
        accRow.setGravity(Gravity.CENTER_VERTICAL);
        accRow.addView(Views.text(activity, s(R.string.accent_color), 14, theme.textPrimary, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        for (int i = 0; i < ACCENTS.length; i++) {
            final int color = ACCENTS[i];
            FrameLayout dotWrap = new FrameLayout(activity);
            int sz = Views.dp(activity, 28);
            dotWrap.setBackground(Views.shape(activity, 14, color, 0, 0));
            if (color == theme.accent) {
                ImageView chk = Views.icon(activity, R.drawable.ic_check, Color.WHITE, 16);
                dotWrap.addView(chk, new FrameLayout.LayoutParams(Views.dp(activity, 16), Views.dp(activity, 16), Gravity.CENTER));
            }
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(sz, sz);
            dlp.setMargins(Views.dp(activity, 12), 0, 0, 0);
            dotWrap.setOnClickListener(v -> activity.switchTheme(theme.dark, color));
            Views.pressScale(dotWrap, 0.9f);
            accRow.addView(dotWrap, dlp);
        }
        card.addView(accRow, marginTopLp(16));

        android.view.View dividerLine = new android.view.View(activity);
        dividerLine.setBackgroundColor(theme.divider);
        LinearLayout.LayoutParams dllp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Views.dp(activity, 1));
        dllp.topMargin = Views.dp(activity, 16);
        card.addView(dividerLine, dllp);

        LinearLayout lgRow = Views.hbox(activity);
        lgRow.setGravity(Gravity.CENTER_VERTICAL);
        lgRow.addView(Views.iconBadgeSized(activity, theme, R.drawable.ic_layers, Views.BADGE_PURPLE, 34, 19), rightMarginLp(10));
        LinearLayout lgTexts = Views.vbox(activity);
        lgTexts.addView(Views.text(activity, s(R.string.liquid_glass_title), 14, theme.textPrimary, true));
        TextView lgSub = Views.text(activity, s(R.string.liquid_glass_subtitle), 11.5f, theme.textSecondary, false);
        lgSub.setLineSpacing(Views.dp(activity, 3), 1.12f);
        lgTexts.addView(lgSub, marginTopLp(3));
        LinearLayout.LayoutParams lgTp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lgTp.setMargins(0, 0, Views.dp(activity, 10), 0);
        lgRow.addView(lgTexts, lgTp);
        boolean lgOn = prefs.getBoolean("liquid_glass", false);
        lgRow.addView(new SpringSwitch(activity, theme, lgOn, on -> {
            prefs.edit().putBoolean("liquid_glass", on).apply();
            activity.switchTheme(theme.dark, theme.accent);
        }));
        card.addView(lgRow, marginTopLp(16));

        View dividerOrient = new View(activity);
        dividerOrient.setBackgroundColor(theme.divider);
        LinearLayout.LayoutParams dlpO = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Views.dp(activity, 1));
        dlpO.topMargin = Views.dp(activity, 16);
        card.addView(dividerOrient, dlpO);

        LinearLayout orientRow = Views.hbox(activity);
        orientRow.setGravity(Gravity.CENTER_VERTICAL);
        orientRow.addView(Views.iconBadgeSized(activity, theme, R.drawable.ic_layers, Views.BADGE_BLUE, 34, 19), rightMarginLp(10));
        LinearLayout orientTexts = Views.vbox(activity);
        orientTexts.addView(Views.text(activity, s(R.string.screen_mode_title), 14, theme.textPrimary, true));
        TextView orientSub = Views.text(activity, s(R.string.screen_mode_sub), 11.5f, theme.textSecondary, false);
        orientSub.setLineSpacing(Views.dp(activity, 2), 1.12f);
        orientTexts.addView(orientSub, marginTopLp(2));
        orientRow.addView(orientTexts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(orientRow, marginTopLp(14));

        LinearLayout orientChipsRow = Views.hbox(activity);
        String[] oLabels = { s(R.string.screen_mode_auto), s(R.string.screen_mode_portrait), s(R.string.screen_mode_landscape) };
        final String[] oModes = { "auto", "portrait", "landscape" };
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView chip = Views.text(activity, oLabels[i], 12, theme.textSecondary, true);
            chip.setGravity(Gravity.CENTER);
            chip.setMaxLines(1);
            chip.setSingleLine(true);
            chip.setPadding(Views.dp(activity, 4), Views.dp(activity, 10), Views.dp(activity, 4), Views.dp(activity, 10));
            orientationChips[i] = chip;
            chip.setOnClickListener(v -> {
                activity.setScreenOrientationMode(oModes[idx]);
                refreshOrientationChips();
            });
            Views.pressScale(chip, 0.95f);
            orientChipsRow.addView(chip, weightLp(i == 0 ? 0 : 8));
        }
        card.addView(orientChipsRow, marginTopLp(14));
        refreshOrientationChips();
        return card;
    }

    private void refreshOrientationChips() {
        String cur = prefs.getString("screen_orientation_mode", "auto");
        String[] modes = { "auto", "portrait", "landscape" };
        for (int i = 0; i < orientationChips.length; i++) {
            if (orientationChips[i] == null) continue;
            boolean sel = modes[i].equals(cur);
            orientationChips[i].setBackground(Views.shape(activity, 10,
                    sel ? theme.accentSoft(theme.dark ? 44 : 28) : theme.chipBg, sel ? 1 : 0, theme.accentSoft(100)));
            orientationChips[i].setTextColor(sel ? theme.accent : theme.textSecondary);
        }
    }

    private View buildPerfCard() {
        LinearLayout card = (LinearLayout) Views.card(activity, theme);
        LinearLayout head = Views.hbox(activity);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Views.iconBadgeSized(activity, theme, R.drawable.ic_sliders_horizontal, Views.BADGE_AMBER, 34, 19), rightMarginLp(10));
        head.addView(Views.text(activity, s(R.string.perf_profile_title), 15, theme.textPrimary, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        perfCurrentPill = Views.pillTag(activity, "", theme.accentSoft(theme.dark ? 40 : 24), theme.accent);
        perfCurrentPill.setSingleLine(true);
        head.addView(perfCurrentPill);
        card.addView(head);

        LinearLayout row = Views.hbox(activity);
        String[] labels = { s(R.string.perf_mode_auto), s(R.string.perf_mode_high), s(R.string.perf_mode_balanced), s(R.string.perf_mode_power_save) };
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            TextView chip = Views.text(activity, labels[i], 12, theme.textSecondary, true);
            chip.setGravity(Gravity.CENTER);
            chip.setMaxLines(1);
            chip.setSingleLine(true);
            chip.setPadding(Views.dp(activity, 4), Views.dp(activity, 10), Views.dp(activity, 4), Views.dp(activity, 10));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            clp.setMargins(Views.dp(activity, i == 0 ? 0 : 5), 0, 0, 0);
            perfChips[i] = chip;
            chip.setOnClickListener(v -> selectPerfMode(idx));
            Views.pressScale(chip, 0.94f);
            row.addView(chip, clp);
        }
        card.addView(row, marginTopLp(14));

        perfStatsTv = Views.text(activity, "", 12, theme.textSecondary, false);
        card.addView(perfStatsTv, marginTopLp(12));
        TextView hint = Views.text(activity, s(R.string.perf_profile_hint), 11, theme.textMuted, false);
        hint.setLineSpacing(Views.dp(activity, 3), 1.15f);
        card.addView(hint, marginTopLp(8));

        refreshPerfChips();
        updatePerfLabels();
        return card;
    }

    private void selectPerfMode(int idx) {
        String[] modes = { PerfTierController.MODE_AUTO, PerfTierController.MODE_HIGH, PerfTierController.MODE_BALANCED, PerfTierController.MODE_POWER_SAVE };
        if (idx < 0 || idx >= modes.length) return;
        activity.setPerfOverride(modes[idx]);
        refreshPerfChips();
        updatePerfLabels();
    }

    private void refreshPerfChips() {
        String cur = prefs.getString("perf_profile_override", PerfTierController.MODE_AUTO);
        String[] modes = { PerfTierController.MODE_AUTO, PerfTierController.MODE_HIGH, PerfTierController.MODE_BALANCED, PerfTierController.MODE_POWER_SAVE };
        int curIdx = 0;
        for (int i = 0; i < modes.length; i++) if (modes[i].equals(cur)) curIdx = i;
        for (int i = 0; i < perfChips.length; i++) {
            if (perfChips[i] == null) continue;
            boolean sel = i == curIdx;
            perfChips[i].setBackground(Views.shape(activity, 10,
                    sel ? theme.accentSoft(theme.dark ? 42 : 26) : theme.chipBg, sel ? 1 : 0, theme.accentSoft(110)));
            perfChips[i].setTextColor(sel ? theme.accent : theme.textSecondary);
        }
    }

    private void updatePerfLabels() {
        if (perfCurrentPill == null || perfStatsTv == null) return;
        PerfTierController pc = activity.getPerfController();
        PerfTierController.Tier t = pc.getEffectiveTier();
        String tierLabel = s(t == PerfTierController.Tier.HIGH ? R.string.perf_mode_high
                : (t == PerfTierController.Tier.BALANCED ? R.string.perf_mode_balanced : R.string.perf_mode_power_save));
        perfCurrentPill.setText(s(R.string.perf_current_tier_fmt, tierLabel));
        double avg = pc.getLastAvgFrameMs();
        double jank = pc.getLastJankRatio();
        String avgStr = Double.isNaN(avg) ? "--" : String.format(Locale.US, "%.1f", avg);
        String jankStr = Double.isNaN(jank) ? "--" : String.format(Locale.US, "%.1f", jank * 100.0);
        perfStatsTv.setText(s(R.string.perf_live_stats_fmt, avgStr, jankStr));
    }

    @Override public void onShow() {
        super.onShow();
        handler.removeCallbacks(perfTicker);
        updatePerfLabels();
        handler.postDelayed(perfTicker, 800L);
    }

    @Override public void onHide() {
        super.onHide();
        handler.removeCallbacks(perfTicker);
    }

    @Override public void onDestroy() {
        handler.removeCallbacks(perfTicker);
        super.onDestroy();
    }

    private View buildOverlayCard() {
        LinearLayout card = (LinearLayout) Views.card(activity, theme);
        LinearLayout head = Views.hbox(activity);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Views.iconBadgeSized(activity, theme, R.drawable.ic_gauge, Views.BADGE_AMBER, 34, 19), rightMarginLp(10));
        head.addView(Views.text(activity, s(R.string.overlay_style_title), 15, theme.textPrimary, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(head);

        LinearLayout row = Views.hbox(activity);
        String[] titles = { s(R.string.style_coral), s(R.string.style_dark), s(R.string.style_minimal) };
        for (int i = 0; i < 3; i++) {
            final int styleIdx = i;
            LinearLayout box = Views.vbox(activity);
            box.setGravity(Gravity.CENTER_HORIZONTAL);
            box.setPadding(Views.dp(activity, 8), Views.dp(activity, 12), Views.dp(activity, 8), Views.dp(activity, 10));

            // Miniature capsule preview drawing real preview colors (illustrative style swatch, no fake FPS label)
            TextView swatch = new TextView(activity);
            swatch.setText("CPU");
            swatch.setTextSize(12);
            swatch.setGravity(Gravity.CENTER);
            swatch.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            GradientDrawable sbg = new GradientDrawable();
            sbg.setCornerRadius(Views.dp(activity, 14));
            if (i == 0) {
                sbg.setColor(Color.argb(232, 255, 106, 94));
                swatch.setTextColor(Color.WHITE);
            } else if (i == 1) {
                sbg.setColor(Color.argb(235, 30, 32, 38));
                swatch.setTextColor(Color.WHITE);
            } else {
                sbg.setColor(Color.WHITE);
                sbg.setStroke(Views.dp(activity, 1), 0x22000000);
                swatch.setTextColor(Color.rgb(23, 24, 26));
            }
            swatch.setBackground(sbg);
            box.addView(swatch, new LinearLayout.LayoutParams(Views.dp(activity, 64), Views.dp(activity, 30)));

            TextView label = Views.text(activity, titles[i], 11.5f, theme.textPrimary, true);
            label.setGravity(Gravity.CENTER);
            label.setMaxLines(1);
            box.addView(label, marginTopLp(8));

            updateStyleBoxBorder(box, prefs.getInt("overlay_style", 0) == i);
            styleBoxes[i] = box;
            styleCards[i] = label;
            box.setOnClickListener(v -> {
                int prev = prefs.getInt("overlay_style", 0);
                prefs.edit().putInt("overlay_style", styleIdx).apply();
                for (int k = 0; k < 3; k++) updateStyleBoxBorder(styleBoxes[k], k == styleIdx);
                if (FpsOverlayService.serviceActive && prev != styleIdx) pushOverlayParams();
            });
            Views.pressScale(box, 0.96f);
            row.addView(box, weightLp(i == 0 ? 0 : 8));
        }
        card.addView(row, marginTopLp(12));

        // Opacity seekbar 30%..100%
        LinearLayout opRow = Views.hbox(activity);
        opRow.setGravity(Gravity.CENTER_VERTICAL);
        opRow.addView(Views.text(activity, s(R.string.overlay_opacity), 13, theme.textPrimary, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        int opacityInt = Math.round(prefs.getFloat("overlay_opacity", 0.92f) * 100);
        TextView opValTv = Views.numText(activity, opacityInt + "%", 13, theme.accent, true);
        opRow.addView(opValTv);
        card.addView(opRow, marginTopLp(14));

        SeekBar seekBar = new SeekBar(activity);
        seekBar.setMax(70); // 30..100
        seekBar.setProgress(Math.max(0, Math.min(70, opacityInt - 30)));
        if (Build.VERSION.SDK_INT >= 21) {
            seekBar.setProgressTintList(android.content.res.ColorStateList.valueOf(theme.accent));
            seekBar.setThumbTintList(android.content.res.ColorStateList.valueOf(theme.accent));
        }
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                int pct = 30 + p;
                opValTv.setText(pct + "%");
                float op = pct / 100f;
                prefs.edit().putFloat("overlay_opacity", op).apply();
                if (fromUser && FpsOverlayService.serviceActive) pushOverlayParams();
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        card.addView(seekBar, marginTopLp(4));

        // Size chips
        LinearLayout sizeRow = Views.hbox(activity);
        sizeRow.setGravity(Gravity.CENTER_VERTICAL);
        sizeRow.addView(Views.text(activity, s(R.string.overlay_size), 13, theme.textPrimary, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        String[] sizeLabels = { s(R.string.size_small), s(R.string.size_medium), s(R.string.size_large) };
        for (int i = 0; i < 3; i++) {
            final int sIdx = i;
            TextView chip = Views.pillTag(activity, sizeLabels[i], theme.chipBg, theme.textSecondary);
            chip.setTextSize(12);
            chip.setPadding(Views.dp(activity, 14), Views.dp(activity, 7), Views.dp(activity, 14), Views.dp(activity, 7));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.setMargins(Views.dp(activity, 6), 0, 0, 0);
            sizeChips[i] = chip;
            chip.setOnClickListener(v -> {
                prefs.edit().putInt("overlay_size", sIdx).apply();
                refreshSizeChips();
                if (FpsOverlayService.serviceActive) pushOverlayParams();
            });
            sizeRow.addView(chip, clp);
        }
        refreshSizeChips();
        card.addView(sizeRow, marginTopLp(12));

        overlayToggleBtn = Views.primaryButton(activity, theme,
                s(FpsOverlayService.serviceActive ? R.string.overlay_disable : R.string.overlay_enable));
        overlayToggleBtn.setOnClickListener(v -> toggleOverlay());
        card.addView(overlayToggleBtn, marginTopLp(14));

        TextView hint = Views.text(activity, s(R.string.overlay_permission_hint), 11, theme.textSecondary, false);
        hint.setLineSpacing(Views.dp(activity, 3), 1.1f);
        card.addView(hint, marginTopLp(10));
        return card;
    }

    private void refreshSizeChips() {
        int cur = prefs.getInt("overlay_size", 1);
        for (int i = 0; i < 3; i++) {
            boolean sel = i == cur;
            sizeChips[i].setBackground(Views.shape(activity, 8, sel ? theme.accentSoft(theme.dark ? 46 : 30) : theme.chipBg, 0, 0));
            sizeChips[i].setTextColor(sel ? theme.accent : theme.textSecondary);
        }
    }

    private void updateStyleBoxBorder(LinearLayout box, boolean selected) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(Views.dp(activity, 12));
        gd.setColor(theme.chipBg);
        gd.setStroke(Views.dp(activity, selected ? 2 : 1), selected ? theme.accent : theme.divider);
        box.setBackground(gd);
    }

    private void pushOverlayParams() {
        Intent intent = new Intent(activity, FpsOverlayService.class);
        intent.putExtra(FpsOverlayService.EXTRA_STYLE, prefs.getInt("overlay_style", 0));
        intent.putExtra(FpsOverlayService.EXTRA_OPACITY, prefs.getFloat("overlay_opacity", 0.92f));
        intent.putExtra(FpsOverlayService.EXTRA_SIZE, prefs.getInt("overlay_size", 1));
        ContextCompat.startForegroundService(activity, intent);
    }

    private void toggleOverlay() {
        Intent intent = new Intent(activity, FpsOverlayService.class);
        if (FpsOverlayService.serviceActive) {
            intent.setAction(FpsOverlayService.ACTION_STOP);
            activity.startService(intent);
            overlayToggleBtn.setText(s(R.string.overlay_enable));
        } else {
            if (!Settings.canDrawOverlays(activity)) {
                try {
                    activity.startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + activity.getPackageName())));
                } catch (Exception ignored) {
                }
                activity.showMsg(s(R.string.toast_overlay_permission));
                return;
            }
            pushOverlayParams();
            overlayToggleBtn.setText(s(R.string.overlay_disable));
        }
    }

    private View buildUpdateCard() {
        LinearLayout card = (LinearLayout) Views.card(activity, theme);
        LinearLayout head = Views.hbox(activity);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Views.iconBadgeSized(activity, theme, R.drawable.ic_download, Views.BADGE_BLUE, 34, 19), rightMarginLp(10));
        head.addView(Views.text(activity, s(R.string.cloud_update_title), 15, theme.textPrimary, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        versionPillTv = Views.pillTag(activity, "v1.0.0", theme.accentSoft(theme.dark ? 40 : 24), theme.accent);
        head.addView(versionPillTv);
        card.addView(head);

        card.addView(Views.text(activity, s(R.string.server_url_label), 12.5f, theme.textSecondary, false), marginTopLp(12));
        String savedUrl = prefs.getString("update_base_url", "https://box.lunath.cn");
        urlInput = new EditText(activity);
        urlInput.setText(savedUrl);
        urlInput.setTextSize(13);
        urlInput.setSingleLine(true);
        urlInput.setTextColor(theme.textPrimary);
        urlInput.setBackground(Views.shape(activity, 11, theme.inputBg, 1, theme.inputStroke));
        urlInput.setPadding(Views.dp(activity, 12), 0, Views.dp(activity, 12), 0);
        urlInput.setMinimumHeight(Views.dp(activity, 44));
        card.addView(urlInput, marginTopLp(6));

        card.addView(Views.text(activity, s(R.string.server_url_hint), 11, theme.textMuted, false), marginTopLp(6));

        TextView checkBtn = Views.primaryButton(activity, theme, s(R.string.check_update));
        checkBtn.setOnClickListener(v -> checkUpdates(checkBtn));
        card.addView(checkBtn, marginTopLp(12));

        updateProgress = new ProgressLineView(activity, theme, 5f);
        updateProgress.setProgress(0, false);
        card.addView(updateProgress, marginTopLp(10));
        updateStatusTv = Views.text(activity, "", 12, theme.textSecondary, false);
        updateStatusTv.setVisibility(View.GONE);
        card.addView(updateStatusTv, marginTopLp(8));
        return card;
    }

    private long currentVersionCode() {
        try {
            android.content.pm.PackageInfo pi = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
        } catch (Exception e) {
            return 1L;
        }
    }

    private String currentVersionName() {
        try {
            android.content.pm.PackageInfo pi = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0);
            return pi.versionName != null ? pi.versionName : "1.0.0";
        } catch (Exception e) {
            return "1.0.0";
        }
    }

    private String resolveDeviceId() {
        String id = Settings.Secure.getString(activity.getContentResolver(), Settings.Secure.ANDROID_ID);
        if (id == null || id.trim().isEmpty()) {
            String fallback = prefs.getString("stable_device_id", "");
            if (fallback.isEmpty()) {
                fallback = java.util.UUID.randomUUID().toString();
                prefs.edit().putString("stable_device_id", fallback).apply();
            }
            return fallback;
        }
        return id;
    }

    private void checkUpdates(TextView checkBtn) {
        String base = urlInput.getText().toString().trim();
        if (base.isEmpty()) base = "https://box.lunath.cn";
        final String baseUrl = base;
        prefs.edit().putString("update_base_url", baseUrl).apply();
        checkBtn.setText(s(R.string.checking_update));
        checkBtn.setEnabled(false);

        final long curVc = currentVersionCode();
        final String curVn = currentVersionName();
        final String deviceId = resolveDeviceId();

        Thread t = new Thread(() -> {
            UpdateChecker.Release found = null;
            UpdatePolicy.Decision foundDecision = null;
            for (String endpoint : UpdateChecker.endpoints(baseUrl)) {
                try {
                    String json = UpdateChecker.fetchText(endpoint, 7000);
                    UpdateChecker.Evaluation ev = UpdateChecker.evaluateFeed(json, curVc, curVn, deviceId);
                    if (ev != null && ev.hasPrompt()) {
                        found = ev.release;
                        foundDecision = ev.decision;
                        break;
                    }
                } catch (Exception ignored) {
                    // Endpoint unavailable or 404 -> try fallback endpoint
                }
            }
            final UpdateChecker.Release rel = found;
            final UpdatePolicy.Decision dec = foundDecision;
            handler.post(() -> {
                checkBtn.setText(s(R.string.check_update));
                checkBtn.setEnabled(true);
                if (rel == null || dec == null || !dec.prompt) {
                    showSimpleInfoSheet(s(R.string.cloud_update_title), s(R.string.up_to_date_msg, curVn));
                } else {
                    showUpdateSheet(rel, dec, curVn);
                }
            });
        }, "check-update");
        t.start();
    }

    private void showSimpleInfoSheet(String title, String msg) {
        BottomSheet bs = new BottomSheet(activity, theme);
        LinearLayout box = Views.vbox(activity);
        box.addView(bs.createHeader(title));
        TextView tv = Views.text(activity, msg, 14, theme.textPrimary, false);
        tv.setLineSpacing(Views.dp(activity, 4), 1.15f);
        addBlockTo(box, tv, 12);
        TextView ok = Views.primaryButton(activity, theme, s(R.string.confirm));
        ok.setOnClickListener(v -> bs.dismiss());
        addBlockTo(box, ok, 16);
        bs.setContent(box, true);
        bs.show();
    }

    private void showUpdateSheet(UpdateChecker.Release rel, UpdatePolicy.Decision dec, String curVn) {
        boolean force = rel.forceUpdate || dec.forceUpdate;
        boolean cancelable = dec.cancelableDialog && !force;
        BottomSheet bs = new BottomSheet(activity, theme);
        bs.setCancelable(cancelable);
        LinearLayout box = Views.vbox(activity);
        int titleRes = rel.isRollback || dec.rollback ? R.string.rollback_found_title
                : (force ? R.string.force_update_title : R.string.update_found_title);
        box.addView(bs.createHeader(s(titleRes), cancelable));
        box.addView(Views.text(activity, "v" + rel.version, 26, theme.accent, true), marginTopLp(12));

        if (rel.isRollback || dec.rollback) {
            TextView rbNotice = Views.text(activity, s(R.string.rollback_notice_fmt, curVn, rel.version), 13, theme.textPrimary, true);
            rbNotice.setLineSpacing(Views.dp(activity, 4), 1.15f);
            rbNotice.setPadding(Views.dp(activity, 12), Views.dp(activity, 10), Views.dp(activity, 12), Views.dp(activity, 10));
            rbNotice.setBackground(Views.shape(activity, 11, theme.accentSoft(theme.dark ? 40 : 24), 0, 0));
            box.addView(rbNotice, marginTopLp(10));
        }
        if (force) {
            TextView forceNotice = Views.text(activity, s(R.string.force_update_notice), 12.5f, theme.accent, true);
            forceNotice.setLineSpacing(Views.dp(activity, 4), 1.15f);
            forceNotice.setPadding(Views.dp(activity, 12), Views.dp(activity, 10), Views.dp(activity, 12), Views.dp(activity, 10));
            forceNotice.setBackground(Views.shape(activity, 11, theme.accentSoft(theme.dark ? 40 : 24), 1, theme.accentSoft(80)));
            box.addView(forceNotice, marginTopLp(10));
        }

        if (!TextUtils.isEmpty(rel.title)) box.addView(Views.text(activity, rel.title, 14, theme.textPrimary, true), marginTopLp(10));
        if (!TextUtils.isEmpty(rel.notes)) {
            TextView notesTv = Views.text(activity, rel.notes, 13.5f, theme.textPrimary, false);
            notesTv.setLineSpacing(Views.dp(activity, 4), 1.18f);
            box.addView(notesTv, marginTopLp(8));
        }
        String sizeStr = rel.size > 0 ? Theme.formatBytes(rel.size) : "--";
        box.addView(Views.text(activity, "SHA-256: " + (TextUtils.isEmpty(rel.sha256) ? "--" : rel.sha256.substring(0, 12) + "...") + "  ·  " + sizeStr,
                11.5f, theme.textSecondary, false), marginTopLp(10));

        TextView dlBtn = Views.primaryButton(activity, theme, s(R.string.download_now));
        dlBtn.setOnClickListener(v -> {
            bs.dismiss();
            startDownloadApk(rel);
        });
        addBlockTo(box, dlBtn, 16);
        bs.setContent(box, true);
        bs.show();
    }

    private void startDownloadApk(UpdateChecker.Release rel) {
        if (Build.VERSION.SDK_INT >= 26 && !activity.getPackageManager().canRequestPackageInstalls()) {
            BottomSheet bs = new BottomSheet(activity, theme);
            LinearLayout box = Views.vbox(activity);
            box.addView(bs.createHeader(s(R.string.download_now)));
            TextView tv = Views.text(activity, s(R.string.unknown_sources_guide), 13.5f, theme.textPrimary, false);
            addBlockTo(box, tv, 12);
            TextView openBtn = Views.primaryButton(activity, theme, s(R.string.confirm));
            openBtn.setOnClickListener(v -> {
                bs.dismiss();
                try {
                    activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:" + activity.getPackageName())));
                } catch (Exception ignored) {
                }
            });
            addBlockTo(box, openBtn, 16);
            bs.setContent(box, true);
            bs.show();
            return;
        }
        Thread t = new Thread(() -> {
            try {
                File dir = new File(activity.getExternalFilesDir(null), "updates");
                dir.mkdirs();
                File target = new File(dir, "LunathBox_Android_" + rel.version + ".apk");
                handler.post(() -> {
                    updateStatusTv.setVisibility(View.VISIBLE);
                    updateStatusTv.setText(s(R.string.downloading, "0%"));
                    updateProgress.setProgress(1f, false);
                });
                File out = UpdateChecker.downloadVerified(rel, target, 60000, (done, total) -> {
                    if (total <= 0) return;
                    int pct = (int) Math.min(100, done * 100L / total);
                    handler.post(() -> {
                        updateProgress.setProgress(pct, false);
                        updateStatusTv.setText(s(R.string.downloading,
                                pct + "% · " + String.format(Locale.US, "%.1f", done / (1024.0 * 1024.0)) + " MB"));
                    });
                });
                handler.post(() -> {
                    updateProgress.setProgress(100, true);
                    updateStatusTv.setText(s(R.string.status_done));
                    launchInstaller(out);
                });
            } catch (Exception e) {
                handler.post(() -> {
                    updateProgress.setProgress(0, false);
                    updateStatusTv.setVisibility(View.VISIBLE);
                    updateStatusTv.setText(s(R.string.verify_hash_fail));
                });
            }
        }, "download-apk");
        t.start();
    }

    private void launchInstaller(File apkFile) {
        try {
            Uri uri = FileProvider.getUriForFile(activity, activity.getPackageName() + ".fileprovider", apkFile);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(intent);
        } catch (Exception e) {
            updateStatusTv.setVisibility(View.VISIBLE);
            updateStatusTv.setText(s(R.string.verify_hash_fail));
        }
    }

    private View buildLanguageCard() {
        LinearLayout card = (LinearLayout) Views.card(activity, theme);
        card.setClickable(true);
        card.setForeground(Views.ripple(activity, 14, theme.rippleColor));
        Views.pressScale(card, 0.985f);
        LinearLayout row = Views.hbox(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(Views.iconBadgeSized(activity, theme, R.drawable.ic_languages, Views.BADGE_MINT, 34, 19), rightMarginLp(12));
        row.addView(Views.text(activity, s(R.string.lang_title), 15, theme.textPrimary, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        String[] names = activity.getResources().getStringArray(R.array.language_names);
        String curTag = prefs.getString("locale_tag", "zh");
        int idx = 0;
        for (int i = 0; i < LOCALE_TAGS.length; i++) if (LOCALE_TAGS[i].equals(curTag)) idx = i;
        langValueTv = Views.text(activity, names.length > idx ? names[idx] : names[0], 13, theme.textSecondary, true);
        row.addView(langValueTv);
        ImageView chev = Views.icon(activity, R.drawable.ic_chevron_right, theme.textSecondary, 18);
        row.addView(chev);
        card.addView(row);
        card.setOnClickListener(v -> showLanguageSheet());
        return card;
    }

    private void showLanguageSheet() {
        BottomSheet bs = new BottomSheet(activity, theme);
        LinearLayout box = Views.vbox(activity);
        box.addView(bs.createHeader(s(R.string.lang_title)));
        String[] names = activity.getResources().getStringArray(R.array.language_names);
        String curTag = prefs.getString("locale_tag", "zh");
        for (int i = 0; i < names.length && i < LOCALE_TAGS.length; i++) {
            final String tag = LOCALE_TAGS[i];
            LinearLayout row = Views.hbox(activity);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Views.dp(activity, 14), Views.dp(activity, 12), Views.dp(activity, 14), Views.dp(activity, 12));
            boolean sel = tag.equals(curTag);
            row.setBackground(Views.shape(activity, 11, sel ? theme.accentSoft(theme.dark ? 40 : 22) : theme.chipBg, 0, 0));
            TextView tv = Views.text(activity, names[i], 14, sel ? theme.accent : theme.textPrimary, true);
            row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (sel) {
                row.addView(Views.icon(activity, R.drawable.ic_check, theme.accent, 18),
                        new LinearLayout.LayoutParams(Views.dp(activity, 18), Views.dp(activity, 18)));
            }
            row.setOnClickListener(v -> {
                prefs.edit().putString("locale_tag", tag).apply();
                bs.dismiss();
                activity.recreate();
            });
            addBlockTo(box, row, 8);
        }
        bs.setContent(box, true);
        bs.show();
    }

    private View buildAboutCard() {
        LinearLayout card = (LinearLayout) Views.card(activity, theme);
        LinearLayout row = Views.hbox(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout logoFrame = new FrameLayout(activity);
        logoFrame.setBackground(Views.shape(activity, 14, Color.WHITE, 1, 0x14000000));
        ImageView logo = new ImageView(activity);
        logo.setImageResource(R.mipmap.ic_launcher_foreground);
        int p = Views.dp(activity, 7);
        logo.setPadding(p, p, p, p);
        logoFrame.addView(logo, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        row.addView(logoFrame, new LinearLayout.LayoutParams(Views.dp(activity, 50), Views.dp(activity, 50)));

        LinearLayout col = Views.vbox(activity);
        col.addView(Views.text(activity, "Lunath Box Mobile 1.0.0", 15.5f, theme.textPrimary, true));
        col.addView(Views.text(activity, "com.lunath.mobile", 12, theme.textSecondary, false), marginTopLp(3));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.setMargins(Views.dp(activity, 14), 0, 0, 0);
        row.addView(col, clp);
        card.addView(row);

        TextView sdk = Views.text(activity, "minSdk 24  ·  targetSdk 34  ·  Android 14", 11.5f, theme.textSecondary, false);
        card.addView(sdk, marginTopLp(12));
        TextView lic = Views.text(activity, s(R.string.about_licenses), 11, theme.textMuted, false);
        lic.setLineSpacing(Views.dp(activity, 3), 1.15f);
        card.addView(lic, marginTopLp(8));
        return card;
    }

    private LinearLayout.LayoutParams weightLp(int leftMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(Views.dp(activity, leftMarginDp), 0, 0, 0);
        return lp;
    }

    private LinearLayout.LayoutParams rightMarginLp(int marginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, Views.dp(activity, marginDp), 0);
        return lp;
    }

    private LinearLayout.LayoutParams marginTopLp(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Views.dp(activity, topDp);
        return lp;
    }

    private void addBlockTo(LinearLayout parent, View child, int topMarginDp) {
        parent.addView(child, marginTopLp(topMarginDp));
    }
}

