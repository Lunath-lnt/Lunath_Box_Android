package com.lunath.mobile.ui.page;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.documentfile.provider.DocumentFile;

import com.lunath.mobile.MainActivity;
import com.lunath.mobile.R;
import com.lunath.mobile.core.PathSafetyGuard;
import com.lunath.mobile.core.QuarantineEngine;
import com.lunath.mobile.ui.BottomSheet;
import com.lunath.mobile.ui.CheckBoxView;
import com.lunath.mobile.ui.FlowLayout;
import com.lunath.mobile.ui.ProgressLineView;
import com.lunath.mobile.ui.Theme;
import com.lunath.mobile.ui.Views;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class CleanPage extends BasePage {
    public static final int REQ_PICK_SAF = 4002;
    public static final int REQ_PICK_SAF_DIRECT = 4003;

    private static final class Category {
        int titleRes, descRes, iconRes, palette;
        boolean checkedByDefault;
        Category(int t, int d, int ic, int pal, boolean chk) {
            titleRes = t; descRes = d; iconRes = ic; palette = pal; checkedByDefault = chk;
        }
    }

    private final Category[] cats = new Category[] {
        new Category(R.string.cat_app_cache, R.string.cat_app_cache_desc, R.drawable.ic_archive_restore, Views.BADGE_CORAL, true),
        new Category(R.string.cat_temp, R.string.cat_temp_desc, R.drawable.ic_trash_2, Views.BADGE_BLUE, true),
        new Category(R.string.cat_apk, R.string.cat_apk_desc, R.drawable.ic_file_archive, Views.BADGE_PURPLE, true),
        new Category(R.string.cat_saf, R.string.cat_saf_desc, R.drawable.ic_folder_open, Views.BADGE_MINT, true),
        new Category(R.string.cat_mediastore, R.string.cat_mediastore_desc, R.drawable.ic_layers, Views.BADGE_AMBER, false),
    };

    private final List<File>[] foundFiles = new List[5];
    private final List<DocumentFile>[] foundSaf = new List[5];
    private final long[] catBytes = new long[5];
    private final CheckBoxView[] checkBoxes = new CheckBoxView[5];
    private final TextView[] sizeLabels = new TextView[5];
    private final TextView[] subLabels = new TextView[5];
    private TextView safPathHint;
    private TextView overviewSizeTv, storageSubTv, statusTv;
    private CleanRingView ringView;
    private TextView scanBtn, previewBtn, previewBtnInline;
    private Uri safTreeUri;
    private volatile boolean scanning = false;
    private volatile boolean scannedOnce = false;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private List<File> lastBatchDirs = new ArrayList<>();

    @SuppressWarnings("unchecked")
    public CleanPage(MainActivity activity, Theme theme) {
        super(activity, theme);
        for (int i = 0; i < 5; i++) {
            foundFiles[i] = new ArrayList<>();
            foundSaf[i] = new ArrayList<>();
        }
        String savedSaf = activity.getSharedPreferences("lunath_prefs", Context.MODE_PRIVATE).getString("saf_tree_uri", "");
        if (!TextUtils.isEmpty(savedSaf)) {
            safTreeUri = Uri.parse(savedSaf);
        }

        addBlock(buildOverviewCard(), 6);
        addBlock(buildWhitelistCard(), 12);
        addBlock(buildCategoryCard(), 12);

        previewBtn = Views.primaryButton(activity, theme, s(R.string.clean_preview_btn, "0 MB"));
        previewBtn.setOnClickListener(v -> openPreviewSheet());
        addBlock(previewBtn, 14);

        TextView dangerBtn = Views.ghostButton(activity, theme, s(R.string.empty_trash));
        dangerBtn.setOnClickListener(v -> confirmEmptyTrash());
        addBlock(dangerBtn, 10);
    }

    private View buildOverviewCard() {
        LinearLayout card = (LinearLayout) Views.card(activity, theme);
        LinearLayout top = Views.hbox(activity);
        top.setGravity(Gravity.CENTER_VERTICAL);

        ringView = new CleanRingView(activity, theme);
        top.addView(ringView, new LinearLayout.LayoutParams(Views.dp(activity, 98), Views.dp(activity, 98)));

        LinearLayout right = Views.vbox(activity);
        right.addView(Views.text(activity, s(R.string.clean_overview_title), 13, theme.textSecondary, true));
        overviewSizeTv = Views.numText(activity, "0.0 MB", 29, theme.textPrimary, true);
        LinearLayout.LayoutParams ovlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ovlp.topMargin = Views.dp(activity, 4);
        right.addView(overviewSizeTv, ovlp);

        ProgressLineView storageBar = new ProgressLineView(activity, theme, 5f);
        storageBar.setColor(theme.accent);
        LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sblp.topMargin = Views.dp(activity, 10);
        right.addView(storageBar, sblp);

        long[] sto = getStorageInfo();
        float pct = sto[0] > 0 ? (sto[0] - sto[1]) * 100f / sto[0] : 0f;
        storageBar.setProgress(pct, true);
        storageSubTv = Views.text(activity, s(R.string.avail_of_fmt, Theme.formatBytes(sto[1]), Theme.formatBytes(sto[0])), 11.5f, theme.textSecondary, false);
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stlp.topMargin = Views.dp(activity, 6);
        right.addView(storageSubTv, stlp);

        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rlp.setMargins(Views.dp(activity, 16), 0, 0, 0);
        top.addView(right, rlp);
        card.addView(top);

        statusTv = Views.text(activity, "", 12, theme.textSecondary, false);
        LinearLayout.LayoutParams sttlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sttlp.topMargin = Views.dp(activity, 12);
        card.addView(statusTv, sttlp);

        scanBtn = Views.primaryButton(activity, theme, s(R.string.clean_start_scan));
        scanBtn.setOnClickListener(v -> startScan());
        addBlockTo(card, scanBtn, 12);

        previewBtnInline = Views.primaryButton(activity, theme, s(R.string.clean_preview_btn, "0.0 MB"));
        previewBtnInline.setVisibility(View.VISIBLE);
        previewBtnInline.setOnClickListener(v -> openPreviewSheet());
        // keep single primary button clean: inline preview replaced by scan; update bottom button text
        previewBtnInline.setVisibility(View.GONE);
        return card;
    }

    private void addBlockTo(LinearLayout parent, View child, int topMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Views.dp(activity, topMarginDp);
        parent.addView(child, lp);
    }

    private View buildWhitelistCard() {
        LinearLayout card = (LinearLayout) Views.card(activity, theme);
        LinearLayout head = Views.hbox(activity);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Views.iconBadgeSized(activity, theme, R.drawable.ic_shield_check, Views.BADGE_MINT, 34, 19),
                iconLp(10));
        head.addView(Views.text(activity, s(R.string.whitelist_title), 14.5f, theme.textPrimary, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(head);

        FlowLayout chips = new FlowLayout(activity);
        int[] chipRes = { R.string.wl_android_data, R.string.wl_dcim, R.string.wl_7days, R.string.wl_symlink, R.string.wl_root, R.string.wl_private };
        for (int i = 0; i < chipRes.length; i++) {
            chips.addView(Views.pillTag(activity, s(chipRes[i]), theme.chipBg, theme.textSecondary));
        }
        addBlockTo(card, chips, 12);
        return card;
    }

    private View buildCategoryCard() {
        LinearLayout card = (LinearLayout) Views.card(activity, theme);
        LinearLayout head = Views.hbox(activity);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Views.text(activity, s(R.string.preview_title), 15, theme.textPrimary, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(head);

        for (int i = 0; i < cats.length; i++) {
            final int idx = i;
            Category c = cats[i];
            LinearLayout row = Views.hbox(activity);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Views.dp(activity, 4), Views.dp(activity, 12), Views.dp(activity, 4), Views.dp(activity, 12));
            row.setBackground(Views.shape(activity, 12, theme.chipBg, 0, 0));

            CheckBoxView cb = new CheckBoxView(activity, theme, c.checkedByDefault);
            cb.setOnClickListener(v -> {
                cb.toggle();
                updateSelectionSummary();
            });
            LinearLayout.LayoutParams cblp = new LinearLayout.LayoutParams(Views.dp(activity, 26), Views.dp(activity, 26));
            cblp.setMargins(Views.dp(activity, 6), 0, Views.dp(activity, 10), 0);
            row.addView(cb, cblp);
            checkBoxes[i] = cb;

            row.addView(Views.iconBadgeSized(activity, theme, c.iconRes, c.palette, 36, 19), iconLp(10));

            LinearLayout texts = Views.vbox(activity);
            TextView title = Views.text(activity, s(c.titleRes), 13.5f, theme.textPrimary, true);
            title.setMaxLines(1);
            title.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(title);
            TextView sub = Views.text(activity, s(c.descRes), 11, theme.textSecondary, false);
            sub.setMaxLines(2);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams sublp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sublp.topMargin = Views.dp(activity, 3);
            texts.addView(sub, sublp);
            subLabels[i] = sub;

            if (i == 3) {
                safPathHint = Views.text(activity, safTreeUri != null ? s(R.string.cat_saf_picked) : s(R.string.saf_not_picked),
                        10.5f, theme.accent, true);
                safPathHint.setMaxLines(1);
                safPathHint.setEllipsize(TextUtils.TruncateAt.END);
                safPathHint.setOnClickListener(v -> launchSafPicker());
                LinearLayout.LayoutParams slp2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                slp2.topMargin = Views.dp(activity, 4);
                texts.addView(safPathHint, slp2);
            }

            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tlp.setMargins(0, 0, Views.dp(activity, 8), 0);
            row.addView(texts, tlp);

            TextView sizeTv = Views.numText(activity, s(R.string.cat_pending), 13.5f, theme.textPrimary, true);
            sizeTv.setMaxLines(2);
            sizeTv.setGravity(Gravity.END);
            LinearLayout.LayoutParams szlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sizeTv.setMaxWidth(Views.dp(activity, 82));
            row.addView(sizeTv, szlp);
            sizeLabels[i] = sizeTv;

            if (i == 3) {
                LinearLayout wrap = Views.vbox(activity);
                wrap.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                TextView safBtn = Views.ghostButton(activity, theme, s(R.string.cat_saf_pick));
                safBtn.setOnClickListener(v -> launchSafPicker());
                LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                glp.topMargin = Views.dp(activity, 6);
                wrap.addView(safBtn, glp);
                addBlockTo(card, wrap, 10);
            } else {
                row.setOnClickListener(v -> {
                    cb.toggle();
                    updateSelectionSummary();
                });
                Views.pressScale(row, 0.985f);
                addBlockTo(card, row, i == 0 ? 8 : 10);
            }
        }
        return card;
    }

    private LinearLayout.LayoutParams iconLp(int rightMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Views.dp(activity, 36), Views.dp(activity, 36));
        lp.setMargins(0, 0, Views.dp(activity, rightMarginDp), 0);
        return lp;
    }

    public void launchSafPicker() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
            activity.startActivityForResult(i, REQ_PICK_SAF);
        } catch (Exception e) {
            activity.showMsg(s(R.string.cat_saf_picked));
        }
    }

    public void handleActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_PICK_SAF && resultCode == Activity.RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            try {
                activity.getContentResolver().takePersistableUriPermission(uri,
                        data.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION));
            } catch (Exception ignored) {
            }
            safTreeUri = uri;
            activity.getSharedPreferences("lunath_prefs", Context.MODE_PRIVATE).edit()
                    .putString("saf_tree_uri", uri.toString()).apply();
            if (safPathHint != null) {
                safPathHint.setText(s(R.string.cat_saf_picked));
            }
            startScan();
        }
    }

    private long[] getStorageInfo() {
        android.os.StatFs sf = new android.os.StatFs(android.os.Environment.getDataDirectory().getPath());
        long total = sf.getBlockCountLong() * sf.getBlockSizeLong();
        long avail = sf.getAvailableBlocksLong() * sf.getBlockSizeLong();
        return new long[]{ total, avail };
    }

    public void startScan() { startScan(null); }

        public void scanAndPreview() { startScan(() -> openPreviewSheet()); }

        private void startScan(final Runnable afterScan) {
        if (scanning) {
            if (afterScan != null) handler.postDelayed(afterScan, 800);
            return;
        }
        scanning = true;
        scanBtn.setText(s(R.string.clean_scanning));
        statusTv.setText(s(R.string.clean_scanning));
        for (int i = 0; i < 5; i++) {
            sizeLabels[i].setText("--");
            sizeLabels[i].setTextColor(theme.textSecondary);
        }

        Thread t = new Thread(() -> {
            PathSafetyGuard guard = new PathSafetyGuard();
            String ownPkg = activity.getPackageName();
            long now = System.currentTimeMillis();

            // Root groups per category (disjoint & strictly allowed roots)
            List<File> roots0 = new ArrayList<>();
            if (activity.getCacheDir() != null) roots0.add(activity.getCacheDir());
            if (activity.getExternalCacheDir() != null) roots0.add(activity.getExternalCacheDir());
            List<File> roots1 = new ArrayList<>();
            if (activity.getExternalFilesDir(null) != null) roots1.add(new File(activity.getExternalFilesDir(null), "test_junk"));
            roots1.add(new File(activity.getFilesDir(), "test_junk"));
            List<File> roots2 = new ArrayList<>();
            if (activity.getExternalFilesDir(null) != null) roots2.add(new File(activity.getExternalFilesDir(null), "test_apk"));
            roots2.add(new File(activity.getFilesDir(), "apk_test"));

            List<File> c0 = scanRoots(roots0, guard, ownPkg, now, 0);
            List<File> c1 = scanRoots(roots1, guard, ownPkg, now, 1);
            List<File> c2 = scanRoots(roots2, guard, ownPkg, now, 2);
            List<File> c4 = scanMediaStore(now);

            long[] sums = new long[5];
            int[] counts = new int[5];
            List<DocumentFile> safDocs = new ArrayList<>();
            long safSum = 0;
            if (safTreeUri != null) {
                DocumentFile tree = DocumentFile.fromTreeUri(activity, safTreeUri);
                if (tree != null) {
                    collectSaf(tree, guard, now, safDocs);
                }
                for (DocumentFile d : safDocs) safSum += Math.max(0, d.length());
            }

            sums[0] = sumLengths(c0); counts[0] = c0.size();
            sums[1] = sumLengths(c1); counts[1] = c1.size();
            sums[2] = sumLengths(c2); counts[2] = c2.size();
            sums[3] = safSum; counts[3] = safDocs.size();
            sums[4] = mediaStoreStats[1]; counts[4] = (int) mediaStoreStats[0];

            final List<File>[] finals = new List[]{ c0, c1, c2, new ArrayList<File>(), c4 };
            handler.post(() -> {
                scanning = false;
                scannedOnce = true;
                for (int i = 0; i < 5; i++) {
                    foundFiles[i] = finals[i];
                    foundSaf[i] = i == 3 ? safDocs : new ArrayList<>();
                    catBytes[i] = sums[i];
                    sizeLabels[i].setText(sums[i] > 0 ? formatMb(sums[i]) : "0 B");
                    sizeLabels[i].setTextColor(sums[i] > 0 ? theme.textPrimary : theme.textSecondary);
                    subLabels[i].setText(s(R.string.files_count_fmt, counts[i]) + " · " + s(cats[i].descRes));
                }
                statusTv.setText(s(R.string.scan_done_fmt, formatMb(totalScanned())));
                scanBtn.setText(s(R.string.clean_rescan));
                updateSelectionSummary();
                if (afterScan != null) afterScan.run();
            });
        }, "clean-scan");
        t.start();
    }

    private List<File> scanRoots(List<File> roots, PathSafetyGuard guard, String ownPkg, long now, int catIdx) {
        List<File> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (File root : roots) {
            if (root == null || !root.exists() || !root.isDirectory()) continue;
            walk(root, root, guard, ownPkg, now, catIdx, out, seen, 0);
        }
        return out;
    }

    private void walk(File dir, File allowedRoot, PathSafetyGuard guard, String ownPkg, long now,
                      int catIdx, List<File> out, Set<String> seen, int depth) {
        if (depth > 6) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f == null || guard.isSymlink(f)) continue;
            if (f.isDirectory()) {
                walk(f, allowedRoot, guard, ownPkg, now, catIdx, out, seen, depth + 1);
            } else if (f.isFile()) {
                String name = f.getName().toLowerCase(Locale.US);
                boolean nameMatch;
                if (catIdx == 2) {
                    nameMatch = PathSafetyGuard.matchesApkName(name);
                } else if (catIdx == 1) {
                    nameMatch = PathSafetyGuard.matchesTempName(name) || allowedRoot.getName().equals("test_junk");
                } else {
                    nameMatch = true;
                }
                                if (nameMatch && guard.checkFile(f, allowedRoot, ownPkg, now) == PathSafetyGuard.DenyReason.OK) {
                    if (seen.add(f.getAbsolutePath())) {
                        out.add(f);
                    }
                }
            }
        }
    }

    private long[] mediaStoreStats = new long[2]; // {count, bytes}

    private List<File> scanMediaStore(long now) {
        List<File> out = new ArrayList<>();
        long count = 0, bytes = 0;
        try {
            Uri uri = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            String sel = MediaStore.MediaColumns.DATE_MODIFIED + " < ?";
            String[] args = { String.valueOf((now - PathSafetyGuard.MIN_AGE_MS) / 1000L) };
            String[] proj = { MediaStore.MediaColumns._ID, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DISPLAY_NAME };
            try (Cursor c = activity.getContentResolver().query(uri, proj, sel, args, null)) {
                if (c != null) {
                    while (c.moveToNext()) {
                        String name = c.getString(2);
                        if (PathSafetyGuard.matchesApkName(name) || PathSafetyGuard.matchesTempName(name)) {
                            count++;
                            bytes += Math.max(0L, c.getLong(1));
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
        mediaStoreStats = new long[]{ count, bytes };
        return out;
    }

    private void collectSaf(DocumentFile dir, PathSafetyGuard guard, long now, List<DocumentFile> out) {
        collectSafDepth(dir, now, out, 0);
    }

    private void collectSafDepth(DocumentFile dir, long now, List<DocumentFile> out, int depth) {
        if (depth > 6 || !dir.canRead()) return;
        DocumentFile[] kids;
        try { kids = dir.listFiles(); } catch (Exception e) { return; }
        for (DocumentFile d : kids) {
            if (d.isDirectory()) {
                collectSafDepth(d, now, out, depth + 1);
            } else if (d.isFile()) {
                String name = d.getName() != null ? d.getName() : "";
                long mod = d.lastModified();
                boolean oldEnough = mod <= 0 || now - mod >= PathSafetyGuard.MIN_AGE_MS;
                if (oldEnough && (PathSafetyGuard.matchesTempName(name) || PathSafetyGuard.matchesApkName(name))) {
                    out.add(d);
                }
            }
        }
    }

    private long sumLengths(List<File> list) {
        long s = 0;
        for (File f : list) s += f.length();
        return s;
    }

    private long totalScanned() {
        long t = 0;
        for (long b : catBytes) t += b;
        return t;
    }

    private long totalSelectedBytes() {
        long t = 0;
        for (int i = 0; i < 5; i++) {
            if (checkBoxes[i].isChecked()) t += catBytes[i];
        }
        return t;
    }

    private void updateSelectionSummary() {
        long sel = totalSelectedBytes();
        overviewSizeTv.setText(formatMb(sel));
        previewBtn.setText(s(R.string.clean_preview_btn, formatMb(sel)));
        long total = totalScanned();
        float pct = total > 0 ? (sel * 100f / total) : 0f;
        ringView.setPercent(pct);
    }

    private String formatMb(long bytes) {
        if (bytes <= 0) return "0.0 MB";
        if (bytes >= 1024L * 1024L * 1024L) {
            return String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0));
        }
        return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    public void openPreviewSheet() {
        List<List<File>> selected = new ArrayList<>();
        List<List<DocumentFile>> selectedSaf = new ArrayList<>();
        long est = 0;
        for (int i = 0; i < 5; i++) {
            if (checkBoxes[i].isChecked()) {
                selected.add(foundFiles[i]);
                selectedSaf.add(foundSaf[i]);
                est += catBytes[i];
            }
        }
        if (est <= 0 && selected.stream().allMatch(List::isEmpty)) {
            // Nothing scanned or nothing matched: inform cleanly with a dedicated bottom sheet
            BottomSheet empty = new BottomSheet(activity, theme);
            LinearLayout b = Views.vbox(activity);
            b.addView(empty.createHeader(s(R.string.clean_preview_btn, formatMb(est))));
            TextView msg = Views.text(activity, s(scannedOnce ? R.string.clean_nothing : R.string.clean_start_scan),
                    14, theme.textSecondary, false);
            addBlockTo(b, msg, 14);
            TextView runScan = Views.primaryButton(activity, theme, s(R.string.clean_start_scan));
            runScan.setOnClickListener(v -> { empty.dismiss(); startScan(); });
            addBlockTo(b, runScan, 16);
            empty.setContent(b, true);
            empty.show();
            return;
        }

        final long estBytes = est;
        final List<List<File>> selFiles = selected;
        final List<List<DocumentFile>> selSaf = selectedSaf;
        BottomSheet bs = new BottomSheet(activity, theme);
        LinearLayout box = Views.vbox(activity);
        box.addView(bs.createHeader(s(R.string.preview_title)));

        LinearLayout sumCard = Views.vbox(activity);
        sumCard.setPadding(Views.dp(activity, 14), Views.dp(activity, 12), Views.dp(activity, 14), Views.dp(activity, 12));
        sumCard.setBackground(Views.shape(activity, 12, theme.chipBg, 0, 0));
        sumCard.addView(Views.text(activity, s(R.string.clean_overview_title), 12, theme.textSecondary, false));
        TextView bigEst = Views.numText(activity, formatMb(estBytes), 28, theme.accent, true);
        LinearLayout.LayoutParams belp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        belp.topMargin = Views.dp(activity, 4);
        sumCard.addView(bigEst, belp);
        addBlockTo(box, sumCard, 12);

        for (int i = 0; i < 5; i++) {
            if (checkBoxes[i].isChecked()) {
                long b = catBytes[i];
                String rowText = s(cats[i].titleRes) + "   ·   " + formatMb(b);
                TextView r = Views.text(activity, rowText, 13, theme.textPrimary, false);
                addBlockTo(box, r, 8);
            }
        }

        LinearLayout protectBox = Views.hbox(activity);
        protectBox.setPadding(Views.dp(activity, 12), Views.dp(activity, 10), Views.dp(activity, 12), Views.dp(activity, 10));
        protectBox.setBackground(Views.shape(activity, 11, Color.argb(theme.dark ? 32 : 20, 31, 169, 122), 0, 0));
        protectBox.addView(Views.icon(activity, R.drawable.ic_shield_check, Color.rgb(31, 169, 122), 18), iconLp(8));
        TextView pNote = Views.text(activity, s(R.string.preview_protect_note), 12, theme.textSecondary, false);
        pNote.setLineSpacing(Views.dp(activity, 3), 1.1f);
        protectBox.addView(pNote, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        addBlockTo(box, protectBox, 14);

        TextView moveBtn = Views.primaryButton(activity, theme, s(R.string.preview_move_btn));
        moveBtn.setOnClickListener(v -> {
            bs.dismiss();
            executeClean(selFiles, selSaf, estBytes);
        });
        addBlockTo(box, moveBtn, 16);
        bs.setContent(box, true);
        bs.show();
    }

    private void executeClean(List<List<File>> selFiles, List<List<DocumentFile>> selSaf, long estBytes) {
        activity.showMsg(s(R.string.clean_scanning));
        Thread t = new Thread(() -> {
            PathSafetyGuard guard = new PathSafetyGuard();
            String ownPkg = activity.getPackageName();
            File qRoot = new File(activity.getFilesDir(), "quarantine");
            String baseId = "batch_" + System.currentTimeMillis();
            long now = System.currentTimeMillis();
            List<File> batchDirs = new ArrayList<>();
            List<File> allLocal = new ArrayList<>();
            List<File> localRoots = new ArrayList<>();
            for (List<File> l : selFiles) {
                for (File f : l) {
                    if (!f.getAbsolutePath().startsWith("/content/")) {
                        allLocal.add(f);
                    }
                }
            }
            // Group local candidates by distinct immediate roots so QuarantineEngine allowedRoot check passes cleanly
            java.util.Map<String, List<File>> grouped = new java.util.LinkedHashMap<>();
            for (File f : allLocal) {
                String abs = f.getAbsolutePath();
                String key;
                if (abs.startsWith(activity.getCacheDir().getAbsolutePath())) key = "cache:" + activity.getCacheDir().getAbsolutePath();
                else if (activity.getExternalCacheDir() != null && abs.startsWith(activity.getExternalCacheDir().getAbsolutePath()))
                    key = "ecache:" + activity.getExternalCacheDir().getAbsolutePath();
                else if (activity.getExternalFilesDir(null) != null && abs.startsWith(activity.getExternalFilesDir(null).getAbsolutePath()))
                    key = "extfiles:" + activity.getExternalFilesDir(null).getAbsolutePath();
                else key = "files:" + activity.getFilesDir().getAbsolutePath();
                grouped.computeIfAbsent(key, k -> new ArrayList<>()).add(f);
            }
            long estTotal = 0, actualTotal = 0;
            int skippedTotal = 0, failedTotal = 0, selectedTotal = 0;
            for (java.util.Map.Entry<String, List<File>> en : grouped.entrySet()) {
                String key = en.getKey();
                File allowed;
                if (key.startsWith("cache:")) allowed = activity.getCacheDir();
                else if (key.startsWith("ecache:")) allowed = activity.getExternalCacheDir();
                else if (key.startsWith("extfiles:")) allowed = activity.getExternalFilesDir(null);
                else allowed = activity.getFilesDir();
                String subId = baseId + "_" + (batchDirs.size());
                QuarantineEngine.Result r = new QuarantineEngine().isolate(en.getValue(), allowed, ownPkg, qRoot, subId, guard, now);
                batchDirs.add(new File(r.batchDirPath));
                estTotal += r.estimatedBytes;
                actualTotal += r.actualFreedBytes;
                skippedTotal += r.skippedCount;
                failedTotal += r.failedCount;
                selectedTotal += r.selectedCount;
            }

            // Handle SAF items for selected category index 3 (each DocumentFile belongs to safTreeUri)
            List<DocumentFile> safToMove = new ArrayList<>();
            for (List<DocumentFile> l : selSaf) safToMove.addAll(l);
            if (!safToMove.isEmpty() && safTreeUri != null) {
                String safBatchId = baseId + "_saf";
                File safBatchDir = new File(qRoot, safBatchId);
                QuarantineEngine.Manifest mf = new QuarantineEngine.Manifest();
                mf.batchId = safBatchId;
                mf.createdAt = now;
                for (int i = 0; i < safToMove.size(); i++) {
                    DocumentFile doc = safToMove.get(i);
                    long size = doc.length();
                    estTotal += size;
                    selectedTotal++;
                    try {
                        String name = doc.getName() != null ? doc.getName() : ("saf_" + i);
                        File dst = new File(safBatchDir, "saf_" + i + "_" + name);
                        if (!safBatchDir.exists() && !safBatchDir.mkdirs()) throw new IOException("mkdir");
                        try (InputStream in = activity.getContentResolver().openInputStream(doc.getUri());
                             OutputStream out = new FileOutputStream(dst)) {
                            if (in == null) throw new IOException("null stream");
                            byte[] buf = new byte[65536];
                            int r;
                            long copied = 0;
                            while ((r = in.read(buf)) != -1) {
                                out.write(buf, 0, r);
                                copied += r;
                            }
                            out.flush();
                            if (copied != size && size > 0) throw new IOException("size mismatch");
                        }
                        boolean deleted = doc.delete();
                        if (!deleted) {
                            // Keep quarantined copy consistent: remove dst if source wasn't deleted
                            dst.delete();
                            failedTotal++;
                            continue;
                        }
                        mf.items.add(new QuarantineEngine.Item("saf:" + safTreeUri.toString() + "|" + name,
                                dst.getAbsolutePath(), name, size, System.currentTimeMillis()));
                        mf.estimatedBytes += size;
                        actualTotal += size;
                    } catch (Exception e) {
                        failedTotal++;
                    }
                }
                mf.estimatedBytes = mf.items.stream().mapToLong(it -> it.size).sum();
                try {
                    QuarantineEngine.writeManifest(safBatchDir, mf);
                    batchDirs.add(safBatchDir);
                } catch (Exception ignored) {
                }
            }

            // MediaStore candidates are protected by default; if user explicitly selected them,
            // count them transparently as skipped (never silently deleted without MANAGE_EXTERNAL_STORAGE).
            if (checkBoxes[4].isChecked() && mediaStoreStats[0] > 0) {
                skippedTotal += (int) mediaStoreStats[0];
            }
            final long fEst = estTotal;
            final long fActual = actualTotal;
            final int fSkip = skippedTotal, fFail = failedTotal;
            lastBatchDirs = batchDirs;
            handler.post(() -> showReconcileResult(fEst, fActual, fSkip, fFail, estBytes));
        }, "clean-quarantine");
        t.start();
    }

    private void showReconcileResult(long est, long actual, int skip, int fail, long previewEst) {
        // Refresh scan stats after isolation in background so numbers match reality
        BottomSheet bs = new BottomSheet(activity, theme);
        LinearLayout box = Views.vbox(activity);
        box.addView(bs.createHeader(s(R.string.quarantine_done_title)));

        String[][] rows = {
            { s(R.string.reconcile_est), Theme.formatBytes(est) },
            { s(R.string.reconcile_actual), Theme.formatBytes(actual) },
            { s(R.string.reconcile_skipped), s(R.string.count_items_fmt, skip) },
            { s(R.string.reconcile_failed), s(R.string.count_items_fmt, fail) },
        };
        LinearLayout grid = Views.vbox(activity);
        for (int i = 0; i < rows.length; i++) {
            View r = Views.specRow(activity, theme, i == 1 ? R.drawable.ic_circle_check : R.drawable.ic_layers,
                    i % 4, rows[i][0], rows[i][1], null);
            addBlockTo(grid, r, i == 0 ? 4 : 2);
        }
        addBlockTo(box, grid, 10);

        TextView undoBtn = Views.primaryButton(activity, theme, s(R.string.undo_now));
        undoBtn.setOnClickListener(v -> {
            bs.dismiss();
            undoLastBatches();
        });
        addBlockTo(box, undoBtn, 18);
        bs.setContent(box, true);
        bs.show();
        // Refresh underlying category stats
        startScan();
    }

    private void undoLastBatches() {
        List<File> batches = lastBatchDirs;
        Thread t = new Thread(() -> {
            int okFiles = 0;
            boolean allOk = true;
            for (File bd : batches) {
                if (!bd.exists()) continue;
                try {
                    QuarantineEngine.Manifest mf = QuarantineEngine.readManifest(bd);
                    boolean hasSaf = false;
                    for (QuarantineEngine.Item it : mf.items) {
                        if (it.originalPath != null && it.originalPath.startsWith("saf:")) {
                            hasSaf = true;
                            break;
                        }
                    }
                    if (!hasSaf) {
                        QuarantineEngine.Result ur = new QuarantineEngine().undoBatch(bd);
                        if (!ur.restoredOk) allOk = false;
                        else okFiles += ur.movedCount;
                    } else {
                        for (QuarantineEngine.Item it : mf.items) {
                            try {
                                String[] parts = it.originalPath.substring(4).split("\\|", 2);
                                Uri treeUri = Uri.parse(parts[0]);
                                String name = parts.length > 1 ? parts[1] : it.name;
                                DocumentFile tree = DocumentFile.fromTreeUri(activity, treeUri);
                                if (tree == null) { allOk = false; continue; }
                                DocumentFile target = tree.findFile(name);
                                if (target == null) target = tree.createFile("application/octet-stream", name);
                                if (target == null) { allOk = false; continue; }
                                try (InputStream in = new FileInputStream(new File(it.storedPath));
                                     OutputStream out = activity.getContentResolver().openOutputStream(target.getUri(), "w")) {
                                    if (out == null) { allOk = false; continue; }
                                    byte[] buf = new byte[65536];
                                    int r;
                                    while ((r = in.read(buf)) != -1) out.write(buf, 0, r);
                                    out.flush();
                                }
                                new File(it.storedPath).delete();
                                okFiles++;
                            } catch (Exception e) {
                                allOk = false;
                            }
                        }
                    }
                } catch (Exception e) {
                    allOk = false;
                }
            }
            final boolean ok = allOk;
            handler.post(() -> {
                activity.showMsg(s(ok ? R.string.undo_done : R.string.exec_failed));
                startScan();
            });
        }, "clean-undo");
        t.start();
    }

    private void confirmEmptyTrash() {
        BottomSheet bs = new BottomSheet(activity, theme);
        LinearLayout box = Views.vbox(activity);
        box.addView(bs.createHeader(s(R.string.empty_trash)));
        TextView msg = Views.text(activity, s(R.string.empty_trash_confirm), 14, theme.textSecondary, false);
        msg.setLineSpacing(Views.dp(activity, 4), 1.15f);
        addBlockTo(box, msg, 14);
        TextView confirm = Views.primaryButton(activity, theme, s(R.string.confirm_action));
        confirm.setOnClickListener(v -> {
            bs.dismiss();
            Thread t = new Thread(() -> {
                try {
                    QuarantineEngine.emptyBin(new File(activity.getFilesDir(), "quarantine"));
                    lastBatchDirs = new ArrayList<>();
                } catch (Exception ignored) {
                }
                handler.post(() -> activity.showMsg(s(R.string.trash_cleared)));
            });
            t.start();
        });
        addBlockTo(box, confirm, 16);
        bs.setContent(box, true);
        bs.show();
    }

    private static class CleanRingView extends View {
        private final Theme theme;
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float pct = 0f, shown = 0f;

        CleanRingView(Context c, Theme theme) {
            super(c);
            this.theme = theme;
            track.setStyle(Paint.Style.STROKE);
            track.setStrokeWidth(Views.dp(c, 8));
            track.setStrokeCap(Paint.Cap.ROUND);
            track.setColor(theme.dark ? 0x22FFFFFF : 0x14000000);
            arc.setStyle(Paint.Style.STROKE);
            arc.setStrokeWidth(Views.dp(c, 8));
            arc.setStrokeCap(Paint.Cap.ROUND);
            arc.setColor(theme.accent);
        }

        void setPercent(float p) {
            pct = Math.max(0f, Math.min(100f, p));
            animate().cancel();
            android.animation.ValueAnimator va = android.animation.ValueAnimator.ofFloat(shown, pct);
            va.setDuration(600);
            va.setInterpolator(new com.lunath.mobile.ui.SpringInterpolator());
            va.addUpdateListener(a -> { shown = (float) a.getAnimatedValue(); invalidate(); });
            va.start();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth(), h = getHeight();
            android.graphics.RectF rect = new android.graphics.RectF(Views.dp(getContext(), 10), Views.dp(getContext(), 10),
                    w - Views.dp(getContext(), 10), h - Views.dp(getContext(), 10));
            canvas.drawArc(rect, -90, 360, false, track);
            canvas.drawArc(rect, -90, shown * 3.6f, false, arc);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setTextAlign(Paint.Align.CENTER);
            p.setColor(theme.textPrimary);
            p.setTypeface(android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD));
            p.setTextSize(Views.dp(getContext(), 17));
            canvas.drawText(Math.round(shown) + "%", w / 2f, h / 2f + Views.dp(getContext(), 2), p);
            p.setTextSize(Views.dp(getContext(), 9.5f));
            p.setColor(theme.textSecondary);
            p.setTypeface(android.graphics.Typeface.DEFAULT);
            canvas.drawText(getContext().getString(R.string.clean_overview_title), w / 2f, h / 2f + Views.dp(getContext(), 19), p);
        }
    }
}
