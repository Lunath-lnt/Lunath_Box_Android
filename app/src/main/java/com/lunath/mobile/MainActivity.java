package com.lunath.mobile;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lunath.mobile.core.PerfTierController;
import com.lunath.mobile.service.FpsOverlayService;
import com.lunath.mobile.ui.BottomSheet;
import com.lunath.mobile.ui.AmbientBackgroundView;
import com.lunath.mobile.ui.GlassTabBarView;
import com.lunath.mobile.ui.PerfSampler;
import com.lunath.mobile.ui.ScreenOrientationPolicy;
import com.lunath.mobile.ui.Theme;
import com.lunath.mobile.ui.Views;
import com.lunath.mobile.ui.page.BasePage;
import com.lunath.mobile.ui.page.CleanPage;
import com.lunath.mobile.ui.page.HardwarePage;
import com.lunath.mobile.ui.page.HomePage;
import com.lunath.mobile.ui.page.MorePage;
import com.lunath.mobile.ui.page.TransferPage;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {
    public Theme theme;
    private FrameLayout rootFrame;
    private LinearLayout topBar;
    private FrameLayout pageHost;
    private GlassTabBarView tabBar;
    private ImageView themeToggleIcon;
    private TextView msgToastView;
    private AmbientBackgroundView ambientView;
    private PerfTierController perfController;
    private PerfSampler perfSampler;

    private BasePage[] pages;
    private HomePage homePage;
    private HardwarePage hardwarePage;
    private CleanPage cleanPage;
    private TransferPage transferPage;
    private MorePage morePage;

    private int currentTab = -1;
    private int statusBarH;
    private int navBarH;
    private boolean resumed = false;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());

    private float lastFrameNs = Float.NaN;
    private final List<Float> frameDeltasMs = new ArrayList<>();
    private final Choreographer.FrameCallback fpsFrameCallback = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            if (!resumed) {
                return;
            }
            if (!Float.isNaN(lastFrameNs)) {
                float deltaMs = (frameTimeNanos - lastFrameNs) / 1_000_000f;
                if (deltaMs > 2f && deltaMs < 200f) {
                    frameDeltasMs.add(deltaMs);
                    if (frameDeltasMs.size() > 20) frameDeltasMs.remove(0);
                    if (frameDeltasMs.size() >= 4) {
                        float sum = 0;
                        for (Float f : frameDeltasMs) sum += f;
                        float avg = sum / frameDeltasMs.size();
                        float fps = 1000f / Math.max(1f, avg);
                        FpsOverlayService.lastAppFps = fps;
                        FpsOverlayService.lastAppFrameMs = System.currentTimeMillis();
                    }
                }
            }
            lastFrameNs = frameTimeNanos;
            if (themeToggleIcon != null) {
                themeToggleIcon.invalidate();
            }
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    @Override
    protected void attachBaseContext(Context newBase) {
        String tag = newBase.getSharedPreferences("lunath_prefs", Context.MODE_PRIVATE).getString("locale_tag", "zh");
        Locale locale;
        switch (tag) {
            case "zh-TW": locale = Locale.TRADITIONAL_CHINESE; break;
            case "en": locale = Locale.ENGLISH; break;
            case "ja": locale = Locale.JAPANESE; break;
            case "de": locale = Locale.GERMAN; break;
            case "fr": locale = Locale.FRENCH; break;
            default: locale = Locale.SIMPLIFIED_CHINESE; break;
        }
        Configuration cfg = new Configuration(newBase.getResources().getConfiguration());
        cfg.setLocale(locale);
        Context wrapped = newBase.createConfigurationContext(cfg);
        super.attachBaseContext(wrapped);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        SharedPreferences lprefs = getSharedPreferences("lunath_prefs", Context.MODE_PRIVATE);
        String initOverride = lprefs.getString("perf_profile_override", PerfTierController.MODE_AUTO);
        String savedAutoTier = lprefs.getString("perf_effective_tier", "HIGH");
        perfController = new PerfTierController(PerfTierController.resolveInitialTier(initOverride, savedAutoTier));
        perfController.setOverride(initOverride);
        perfSampler = new PerfSampler(perfController, this::applyPerfTierNow);
        theme = Theme.load(this);
        applyScreenOrientationMode();
        getWindow().getDecorView().setBackgroundColor(theme.bgPage);
        applySystemBarStyle();

        statusBarH = getResourceDimen("status_bar_height", 24);
        navBarH = getResourceDimen("navigation_bar_height", 0);

        rootFrame = new FrameLayout(this);
        rootFrame.setBackgroundColor(theme.bgPage);

        ambientView = new AmbientBackgroundView(this, theme);
        rootFrame.addView(ambientView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout mainColumn = Views.vbox(this);
        buildTopBar(mainColumn);

        pageHost = new FrameLayout(this);
        mainColumn.addView(pageHost, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        rootFrame.addView(mainColumn, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        homePage = new HomePage(this, theme);
        hardwarePage = new HardwarePage(this, theme);
        cleanPage = new CleanPage(this, theme);
        transferPage = new TransferPage(this, theme);
        morePage = new MorePage(this, theme);
        pages = new BasePage[]{ homePage, hardwarePage, cleanPage, transferPage, morePage };

        for (int i = 0; i < pages.length; i++) {
            View pv = pages[i].getView();
            FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            pageHost.addView(pv, flp);
            pv.setVisibility(View.GONE);
        }

        String[] tabTitles = { getString(R.string.tab_home), getString(R.string.tab_hardware), getString(R.string.tab_clean),
                getString(R.string.tab_transfer), getString(R.string.tab_more) };
        int[] tabIcons = { R.drawable.ic_house, R.drawable.ic_cpu, R.drawable.ic_clean,
                R.drawable.ic_arrow_left_right, R.drawable.ic_layout_grid };
        tabBar = new GlassTabBarView(this, theme, tabTitles, tabIcons);
        tabBar.setElevation(0f);
        tabBar.setOnTabListener(index -> switchTabInternal(index, true));
        FrameLayout.LayoutParams tblp = new FrameLayout.LayoutParams(computeTabBarWidth(), computeTabBarLayoutHeight(),
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        tblp.bottomMargin = Views.dp(this, 10);
        rootFrame.addView(tabBar, tblp);

        msgToastView = Views.text(this, "", 13, Color.WHITE, true);
        msgToastView.setBackground(Views.shape(this, 12, 0xE624262C, 0, 0));
        msgToastView.setPadding(Views.dp(this, 16), Views.dp(this, 10), Views.dp(this, 16), Views.dp(this, 10));
        msgToastView.setElevation(Views.dp(this, 24));
        msgToastView.setAlpha(0f);
        msgToastView.setVisibility(View.GONE);
        FrameLayout.LayoutParams mtlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        mtlp.bottomMargin = Views.dp(this, 104);
        rootFrame.addView(msgToastView, mtlp);

        applyInsetsAndSizing();
        tabBar.setBlurSources(ambientView, pageHost);
        rootFrame.setOnApplyWindowInsetsListener((v, insets) -> {
            statusBarH = Math.max(statusBarH, insets.getSystemWindowInsetTop());
            navBarH = insets.getSystemWindowInsetBottom();
            applyInsetsAndSizing();
            return insets;
        });

        setContentView(rootFrame);

        // Restore saved tab and scroll (survives theme/locale recreate)
        SharedPreferences st = getSharedPreferences("lunath_ui_state", Context.MODE_PRIVATE);
        int initialTab = st.getInt("tab", 0);
        int initialScroll = st.getInt("scroll", 0);
        st.edit().remove("tab").remove("scroll").apply();
        if (getIntent() != null && getIntent().hasExtra("open_tab")) {
            initialTab = getIntent().getIntExtra("open_tab", initialTab);
            initialScroll = 0;
        }
        switchTabInternal(initialTab, false);
        if (initialScroll > 0) {
            pages[currentTab].restoreScroll(initialScroll);
        }
        if (getIntent() != null && getIntent().getBooleanExtra("open_optimize", false)) {
            switchTabInternal(1, false);
            hardwarePage.openOptimizeSegment();
        }
        handleAutoExtras(getIntent());
    }

    private void buildTopBar(LinearLayout parent) {
        topBar = Views.hbox(this);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        int screenWdp = Math.round(getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density);
        int hPad = Math.max(16, Math.min(72, Math.round((screenWdp - 960) / 2f)));
        topBar.setPadding(Views.dp(this, hPad), Views.dp(this, statusBarH + 8), Views.dp(this, hPad), Views.dp(this, 6));

        FrameLayout logoFrame = new FrameLayout(this);
        logoFrame.setBackground(glassControlBg(12f));
        logoFrame.setClipToOutline(true);
        logoFrame.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), Views.dp(MainActivity.this, 11f));
            }
        });
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.mipmap.ic_launcher_foreground);
        int p = Views.dp(this, 4);
        logo.setPadding(p, p, p, p);
        logoFrame.addView(logo, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        applySoftShadow(logoFrame, 2.5f);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(Views.dp(this, 38), Views.dp(this, 38));
        llp.setMargins(0, 0, Views.dp(this, 11), 0);
        topBar.addView(logoFrame, llp);

        LinearLayout titles = Views.vbox(this);
        titles.addView(Views.text(this, getString(R.string.app_name), 19f, theme.textPrimary, true));
        titles.addView(Views.text(this, getString(R.string.version_sub), 11.5f, theme.textSecondary, false));
        topBar.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // Notice action pill: rounded bell icon + clear label + tiny status dot (no giant floating red dot)
        LinearLayout noticePill = new LinearLayout(this);
        noticePill.setOrientation(LinearLayout.HORIZONTAL);
        noticePill.setGravity(Gravity.CENTER);
        noticePill.setPadding(Views.dp(this, 11), 0, Views.dp(this, 12), 0);
        noticePill.setBackground(glassControlBg(18f));
        applySoftShadow(noticePill, 2.5f);
        noticePill.setForeground(Views.ripple(this, 18, theme.rippleColor));
        noticePill.setClickable(true);

        int softIconColor = theme.dark ? Color.rgb(230, 236, 250) : Color.rgb(56, 64, 86);
        ImageView bellIcon = Views.icon(this, R.drawable.ic_bell_rounded, softIconColor, 15);
        noticePill.addView(bellIcon, new LinearLayout.LayoutParams(Views.dp(this, 15), Views.dp(this, 15)));
        TextView noticeTv = Views.text(this, getString(R.string.top_notice_short), 12f, theme.textPrimary, true);
        LinearLayout.LayoutParams ntvlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ntvlp.setMargins(Views.dp(this, 5), 0, 0, 0);
        noticePill.addView(noticeTv, ntvlp);

        View statusDot = new View(this);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(theme.accent);
        statusDot.setBackground(dotBg);
        LinearLayout.LayoutParams sdlp = new LinearLayout.LayoutParams(Views.dp(this, 5), Views.dp(this, 5));
        sdlp.setMargins(Views.dp(this, 6), 0, 0, 0);
        noticePill.addView(statusDot, sdlp);

        noticePill.setOnClickListener(v -> HomePage.showNoticeListSheet(this, theme, new ArrayList<>()));
        Views.pressScale(noticePill, 0.96f);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Views.dp(this, 36));
        blp.setMargins(0, 0, Views.dp(this, 8), 0);
        topBar.addView(noticePill, blp);

        // Brightness/dark-mode round glass button matching pill height and material
        FrameLayout themeWrap = buildGlassCircle(theme.dark ? R.drawable.ic_sun : R.drawable.ic_moon);
        themeToggleIcon = (ImageView) themeWrap.getChildAt(0);
        themeWrap.setOnClickListener(v -> {
            themeWrap.animate().cancel();
            themeToggleIcon.animate().cancel();
            themeToggleIcon.setRotation(0f);
            themeToggleIcon.animate().rotation(180f).scaleX(0.85f).scaleY(0.85f).setDuration(230)
                    .withEndAction(() -> switchTheme(!theme.dark, theme.accent)).start();
        });
        Views.pressScale(themeWrap, 0.94f);
        LinearLayout.LayoutParams thlp = new LinearLayout.LayoutParams(Views.dp(this, 36), Views.dp(this, 36));
        topBar.addView(themeWrap, thlp);

        parent.addView(topBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private GradientDrawable glassControlBg(float radiusDp) {
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(Views.dp(this, radiusDp));
        bg.setColor(theme.dark ? Color.argb(54, 255, 255, 255) : Color.argb(156, 255, 255, 255));
        bg.setStroke(Views.dp(this, 1), theme.dark ? Color.argb(46, 255, 255, 255) : Color.argb(205, 255, 255, 255));
        return bg;
    }

    private void applySoftShadow(View v, float elevDp) {
        v.setElevation(Views.dp(this, elevDp));
        if (Build.VERSION.SDK_INT >= 28) {
            int sc = theme.dark ? Color.argb(46, 0, 0, 0) : Color.argb(22, 38, 56, 110);
            v.setOutlineAmbientShadowColor(sc);
            v.setOutlineSpotShadowColor(sc);
        }
    }

    private FrameLayout buildGlassCircle(int iconRes) {
        FrameLayout wrap = new FrameLayout(this);
        wrap.setBackground(glassControlBg(18f));
        applySoftShadow(wrap, 2.5f);
        wrap.setForeground(Views.ripple(this, 18, theme.rippleColor));
        wrap.setClickable(true);
        int softColor = theme.dark ? Color.rgb(230, 236, 250) : Color.rgb(56, 64, 86);
        ImageView icon = Views.icon(this, iconRes, softColor, 16);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(Views.dp(this, 16), Views.dp(this, 16), Gravity.CENTER);
        wrap.addView(icon, ilp);
        return wrap;
    }

    private void applySystemBarStyle() {
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(theme.bgPage);
        View decor = getWindow().getDecorView();
        int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;
        if (!theme.dark) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        decor.setSystemUiVisibility(flags);
    }

    private void applyInsetsAndSizing() {
        boolean landscape = isLandscapeLayout();
        if (topBar != null) {
            int screenWdp = Math.round(getResources().getDisplayMetrics().widthPixels
                    / getResources().getDisplayMetrics().density);
            int hPad = Math.max(landscape ? 20 : 16, Math.min(72, Math.round((screenWdp - 960) / 2f)));
            topBar.setPadding(Views.dp(this, hPad),
                    Views.dp(this, statusBarH + (landscape ? 4 : 8)),
                    Views.dp(this, hPad),
                    Views.dp(this, landscape ? 3 : 6));
            topBar.setLayoutParams(topBar.getLayoutParams());
        }
        if (tabBar != null) {
            FrameLayout.LayoutParams tblp = (FrameLayout.LayoutParams) tabBar.getLayoutParams();
            tblp.width = computeTabBarWidth();
            tblp.height = computeTabBarLayoutHeight();
            tblp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            tblp.bottomMargin = navBarH + Views.dp(this, landscape ? 8 : 10);
            tabBar.setLayoutParams(tblp);
        }
        if (msgToastView != null && msgToastView.getLayoutParams() instanceof FrameLayout.LayoutParams) {
            ((FrameLayout.LayoutParams) msgToastView.getLayoutParams()).bottomMargin = navBarH + computeTabBarLayoutHeight() + Views.dp(this, 20);
        }
    }

    private int computeTabBarWidth() {
        int screenWpx = getResources().getDisplayMetrics().widthPixels;
        int margin = Views.dp(this, 20);
        int maxW = Views.dp(this, isLandscapeLayout() ? 480 : 520);
        return Math.max(Views.dp(this, 280), Math.min(screenWpx - margin * 2, maxW));
    }

    private int computeTabBarLayoutHeight() {
        // Includes 12dp shadow breathing pad below the visual bar inside GlassTabBarView
        return Views.dp(this, isLandscapeLayout() ? 70 : 76);
    }

    public boolean isLandscapeLayout() {
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        return ScreenOrientationPolicy.isWideLandscapeLayout(dm.widthPixels, dm.heightPixels, dm.density);
    }

    private String getScreenOrientationMode() {
        return ScreenOrientationPolicy.normalize(
                getSharedPreferences("lunath_prefs", Context.MODE_PRIVATE).getString(ScreenOrientationPolicy.PREF_KEY, ScreenOrientationPolicy.MODE_AUTO));
    }

    private void applyScreenOrientationMode() {
        String mode = getScreenOrientationMode();
        if (ScreenOrientationPolicy.isPortraitMode(mode)) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT);
        } else if (ScreenOrientationPolicy.isLandscapeMode(mode)) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        } else {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        }
    }

    public void setScreenOrientationMode(String mode) {
        String normalized = ScreenOrientationPolicy.normalize(mode);
        getSharedPreferences("lunath_prefs", Context.MODE_PRIVATE).edit()
                .putString(ScreenOrientationPolicy.PREF_KEY, normalized).apply();
        applyScreenOrientationMode();
        applyInsetsAndSizing();
        if (pages != null) {
            for (BasePage p : pages) if (p != null) p.refreshVisualEffects();
        }
        if (tabBar != null) tabBar.markBlurDirty(true);
    }

    public void notifyContentScrolled() {
        if (tabBar != null) tabBar.markBlurDirty(false);
    }

    private int getResourceDimen(String name, int fallbackDp) {
        int id = getResources().getIdentifier(name, "dimen", "android");
        if (id > 0) {
            return getResources().getDimensionPixelSize(id);
        }
        return Views.dp(this, fallbackDp);
    }


    private void handleAutoExtras(Intent it) {
        if (it == null) return;
        final boolean scan = it.getBooleanExtra("auto_scan", false);
        final boolean prev = it.getBooleanExtra("auto_preview", false);
        if (scan || prev) {
            switchTabInternal(2, true);
            uiHandler.postDelayed(() -> {
                if (prev) cleanPage.scanAndPreview();
                else cleanPage.startScan();
            }, 800);
        }
    }

    public void switchTab(int index) {
        switchTabInternal(index, true);
    }

    public void openHardwareOptimizeTab() {
        switchTabInternal(1, true);
        hardwarePage.openOptimizeSegment();
    }

    private void switchTabInternal(final int index, boolean animate) {
        if (index < 0 || index >= pages.length) return;
        if (tabBar != null) {
            tabBar.markBlurDirty(false);
            uiHandler.postDelayed(() -> {
                if (tabBar != null) tabBar.markBlurDirty(true);
            }, animate ? 340L : 60L);
        }
        if (tabBar != null) {
            tabBar.select(index, animate, false);
        }
        final int prev = currentTab;
        if (prev == index && pages[index].getView().getVisibility() == View.VISIBLE) {
            return;
        }
        currentTab = index;
        final View newView = pages[index].getView();
        final BasePage newPage = pages[index];

        if (prev < 0 || !animate || prev == index) {
            for (int i = 0; i < pages.length; i++) {
                View v = pages[i].getView();
                boolean vis = i == index;
                v.animate().cancel();
                v.setVisibility(vis ? View.VISIBLE : View.GONE);
                v.setAlpha(1f);
                v.setTranslationX(0f);
                if (!vis) pages[i].onHide();
            }
            if (!newPageIsActive()) {
                newPage.onShow();
            }
            newPage.playEntrance();
            return;
        }

        final View oldView = pages[prev].getView();
        final BasePage oldPage = pages[prev];
        final int dir = index > prev ? 1 : -1;

        oldView.animate().cancel();
        newView.animate().cancel();

        oldPage.onHide();
        newPage.onHide();
        newView.setVisibility(View.VISIBLE);
        newView.setAlpha(0f);
        newView.setTranslationX(Views.dp(this, 26 * dir));

        newView.animate().alpha(1f).translationX(0f).setDuration(290)
                .setInterpolator(new PathInterpolator(0.2f, 0.8f, 0.2f, 1f))
                .withEndAction(() -> {
                    if (currentTab == index) newPage.onShow();
                }).start();

        oldView.animate().alpha(0f).translationX(Views.dp(this, -22 * dir)).setDuration(170)
                .setInterpolator(new PathInterpolator(0.3f, 0.7f, 0.4f, 1f))
                .withEndAction(() -> {
                    if (currentTab != prev) {
                        oldView.setVisibility(View.GONE);
                        oldView.setAlpha(1f);
                        oldView.setTranslationX(0f);
                    }
                }).start();

        newPage.playEntrance();
    }

    private boolean newPageIsActive() {
        try {
            java.lang.reflect.Field f = BasePage.class.getDeclaredField("active");
            f.setAccessible(true);
            return f.getBoolean(pages[currentTab]);
        } catch (Exception e) {
            return false;
        }
    }

    public void switchTheme(boolean dark, int accent) {
        Theme.save(this, dark, accent);
        persistCurrentViewState();
        recreate();
    }

    public PerfTierController getPerfController() {
        if (perfController == null) {
            perfController = new PerfTierController();
        }
        return perfController;
    }

    public void setPerfOverride(String mode) {
        getPerfController().setOverride(mode);
        getSharedPreferences("lunath_prefs", Context.MODE_PRIVATE).edit()
                .putString("perf_profile_override", mode).apply();
        applyPerfTierNow();
    }

    public void applyPerfTierNow() {
        if (perfController == null || theme == null) return;
        PerfTierController.Tier t = perfController.getEffectiveTier();
        theme.applyPerfTier(t);
        getSharedPreferences("lunath_prefs", Context.MODE_PRIVATE).edit()
                .putString("perf_effective_tier", t.name()).apply();
        if (tabBar != null) tabBar.refreshVisualEffects();
        if (ambientView != null) ambientView.invalidate();
        if (rootFrame != null) rootFrame.invalidate();
        if (pages != null) {
            for (BasePage p : pages) {
                if (p != null) p.refreshVisualEffects();
            }
        }
    }

    private void persistCurrentViewState() {
        if (currentTab < 0 || pages == null) return;
        getSharedPreferences("lunath_ui_state", Context.MODE_PRIVATE).edit()
                .putInt("tab", currentTab).putInt("scroll", pages[currentTab].getScrollY()).apply();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        lastFrameNs = Float.NaN;
        Choreographer.getInstance().removeFrameCallback(fpsFrameCallback);
        Choreographer.getInstance().postFrameCallback(fpsFrameCallback);
        if (pages != null && currentTab >= 0) {
            pages[currentTab].onShow();
        }
        if (perfSampler != null) perfSampler.start();
    }

    @Override
    protected void onPause() {
        resumed = false;
        Choreographer.getInstance().removeFrameCallback(fpsFrameCallback);
        if (perfSampler != null) perfSampler.stop();
        if (pages != null && currentTab >= 0) {
            pages[currentTab].onHide();
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (perfSampler != null) perfSampler.stop();
        persistCurrentViewState();
        if (pages != null) {
            for (BasePage p : pages) {
                if (p != null) p.onDestroy();
            }
        }
        uiHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null) {
            if (intent.hasExtra("open_tab")) {
                int t = intent.getIntExtra("open_tab", 0);
                if (t >= 0 && t < pages.length) switchTabInternal(t, true);
            }
            if (intent.getBooleanExtra("open_optimize", false)) {
                switchTabInternal(1, true);
                hardwarePage.openOptimizeSegment();
            }
            handleAutoExtras(intent);
        }
    }

    public void showMsg(String msg) {
        uiHandler.post(() -> {
        if (msgToastView == null) return;
        msgToastView.setText(msg);
        msgToastView.setVisibility(View.VISIBLE);
        msgToastView.animate().cancel();
        msgToastView.setAlpha(0f);
        msgToastView.setTranslationY(Views.dp(this, 12));
        msgToastView.animate().alpha(1f).translationY(0f).setDuration(220)
                .setInterpolator(new com.lunath.mobile.ui.SpringInterpolator()).start();
        uiHandler.postDelayed(() -> {
            if (!isFinishing()) {
                msgToastView.animate().alpha(0f).translationY(Views.dp(this, 8)).setDuration(200)
                        .withEndAction(() -> msgToastView.setVisibility(View.GONE)).start();
            }
        }, 2200L);
        });
    }

    @Override
    public void onBackPressed() {
        if (BottomSheet.activeForceBlockers() > 0) {
            return;
        }
        if (currentTab != 0 && pages != null) {
            switchTabInternal(0, true);
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (cleanPage != null) cleanPage.handleActivityResult(requestCode, resultCode, data);
        if (transferPage != null) transferPage.handleActivityResult(requestCode, resultCode, data);
    }
}

