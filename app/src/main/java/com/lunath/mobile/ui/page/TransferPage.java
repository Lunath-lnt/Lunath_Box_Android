package com.lunath.mobile.ui.page;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.database.Cursor;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.qrcode.QRCodeWriter;
import com.lunath.mobile.MainActivity;
import com.lunath.mobile.R;
import com.lunath.mobile.core.AppServices;
import com.lunath.mobile.core.LanClient;
import com.lunath.mobile.core.LanProtocol;
import com.lunath.mobile.core.LanTransferServer;
import com.lunath.mobile.ui.BottomSheet;
import com.lunath.mobile.ui.ProgressLineView;
import com.lunath.mobile.ui.Theme;
import com.lunath.mobile.ui.Views;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class TransferPage extends BasePage {
    public static final int REQ_PICK_FILE = 4001;

    private final AppServices services;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SharedPreferences prefs;

    private TextView serverStatusTv, portTv, codeBigTv, lanIpTv;
    private ImageView qrImage;
    private LinearLayout lastTransferBox;
    private EditText addrInput, codeInput;
    private LinearLayout peerResultContainer, diagContainer, queueContainer, historyContainer;
    private TextView discoverBtn, diagBtn;

    private static class QueueRow {
        View root;
        TextView nameTv, pctTv, statusTv;
        ProgressLineView bar;
    }

    public TransferPage(MainActivity activity, Theme theme) {
        super(activity, theme);
        services = AppServices.get(activity);
        prefs = activity.getSharedPreferences("lunath_prefs", Context.MODE_PRIVATE);

        addBlock(buildServerCard(), 6);
        addBlock(buildPeerCard(), 12);
        addBlock(buildSendCard(), 12);
        addBlock(buildQueueCard(), 12);
        addBlock(buildHistoryCard(), 12);

        services.addListener(servicesListener);
        refreshServerInfo();
        refreshHistory();
    }

    private final Runnable servicesListener = () -> handler.post(() -> {
        if (active) {
            refreshServerInfo();
            refreshHistory();
        }
    });

    private View buildServerCard() {
        LinearLayout card = (LinearLayout) Views.card(activity, theme);

        LinearLayout top = Views.hbox(activity);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(Views.iconBadgeSized(activity, theme, R.drawable.ic_server, Views.BADGE_BLUE, 34, 19), iconLp(34));
        serverStatusTv = Views.text(activity, s(R.string.transfer_server_off), 14, theme.textPrimary, true);
        top.addView(serverStatusTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        portTv = Views.pillTag(activity, s(R.string.transfer_port) + " --", theme.chipBg, theme.textSecondary);
        top.addView(portTv);
        card.addView(top);

        LinearLayout middle = Views.hbox(activity);
        middle.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout codeCol = Views.vbox(activity);
        codeCol.addView(Views.text(activity, s(R.string.pair_code), 12.5f, theme.textSecondary, false));
        codeBigTv = Views.numText(activity, "----- -----", 23, theme.textPrimary, true);
        codeBigTv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        codeBigTv.setLetterSpacing(0.06f);
        LinearLayout.LayoutParams cblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cblp.topMargin = Views.dp(activity, 6);
        codeCol.addView(codeBigTv, cblp);

        lanIpTv = Views.text(activity, s(R.string.lan_ip) + " --", 12, theme.textSecondary, false);
        LinearLayout.LayoutParams lipLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lipLp.topMargin = Views.dp(activity, 6);
        codeCol.addView(lanIpTv, lipLp);

        LinearLayout btnRow = Views.hbox(activity);
        TextView copyBtn = Views.ghostButton(activity, theme, s(R.string.copy_code));
        copyBtn.setOnClickListener(v -> copyCode());
        btnRow.addView(copyBtn, weightLp(0));
        TextView refreshBtn = Views.ghostButton(activity, theme, s(R.string.refresh_code));
        refreshBtn.setOnClickListener(v -> {
            services.regenerateCode();
            services.server.setCode(services.getPairCode());
            refreshServerInfo();
            activity.showMsg(s(R.string.refresh_code) + " OK");
        });
        btnRow.addView(refreshBtn, weightLp(8));
        LinearLayout.LayoutParams brlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brlp.topMargin = Views.dp(activity, 10);
        codeCol.addView(btnRow, brlp);

        LinearLayout.LayoutParams ccLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f);
        ccLp.setMargins(0, 0, Views.dp(activity, 14), 0);
        middle.addView(codeCol, ccLp);

        // QR code white rounded card
        LinearLayout qrWrap = Views.vbox(activity);
        qrWrap.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout qrFrame = new FrameLayout(activity);
        qrFrame.setPadding(Views.dp(activity, 8), Views.dp(activity, 8), Views.dp(activity, 8), Views.dp(activity, 8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(Views.dp(activity, 12));
        bg.setStroke(Views.dp(activity, 1), 0x14000000);
        qrFrame.setBackground(bg);
        qrImage = new ImageView(activity);
        qrImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        qrImage.setImageTintList(null);
        qrFrame.addView(qrImage, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        int qrBox = Views.dp(activity, 118);
        middle.addView(qrFrame, new LinearLayout.LayoutParams(qrBox, qrBox));
        card.addView(middle, marginTop(14));

        lastTransferBox = Views.hbox(activity);
        lastTransferBox.setGravity(Gravity.CENTER_VERTICAL);
        lastTransferBox.setVisibility(View.GONE);
        card.addView(lastTransferBox, marginTop(12));

        TextView qrHint = Views.text(activity, s(R.string.qr_hint), 11.5f, theme.textSecondary, false);
        qrHint.setGravity(Gravity.CENTER_HORIZONTAL);
        card.addView(qrHint, marginTop(10));
        return card;
    }

    private void refreshServerInfo() {
        LanTransferServer server = services.server;
        if (server.isRunning()) {
            serverStatusTv.setText(s(R.string.transfer_server_on));
            serverStatusTv.setTextColor(theme.textPrimary);
            portTv.setText(s(R.string.transfer_port) + " " + server.getPort());
            portTv.setBackground(Views.shape(activity, 8, Color.argb(theme.dark ? 42 : 24, 31, 169, 122), 0, 0));
            portTv.setTextColor(Color.rgb(31, 169, 122));
        } else {
            serverStatusTv.setText(s(R.string.transfer_server_off));
            portTv.setText(s(R.string.transfer_port) + " --");
        }
        String code = services.getPairCode();
        if (code.length() >= 8) {
            int mid = code.length() / 2;
            codeBigTv.setText(code.substring(0, mid) + " " + code.substring(mid));
        } else {
            codeBigTv.setText(code);
        }
        String ip = LanTransferServer.detectLanIp();
        lanIpTv.setText(s(R.string.lan_ip) + "  " + ip);

        String uri = LanProtocol.buildPairUri(code, ip, server.isRunning() ? server.getPort() : LanProtocol.DEFAULT_PORT,
                server.getDeviceName());
        renderQr(uri);
    }

    private void renderQr(String content) {
        try {
            int size = 420;
            com.google.zxing.common.BitMatrix matrix = new QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size);
            Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565);
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    bmp.setPixel(x, y, matrix.get(x, y) ? Color.BLACK : Color.WHITE);
                }
            }
            qrImage.setImageBitmap(bmp);
        } catch (Exception ignored) {
        }
    }

    private void copyCode() {
        ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("code", services.getPairCode()));
            activity.showMsg(s(R.string.copied));
        }
    }

    private EditText makeInput(String hint, String initial, int inputType) {
        EditText et = new EditText(activity);
        et.setTextSize(13.5f);
        et.setSingleLine(true);
        et.setTextColor(theme.textPrimary);
        et.setHintTextColor(theme.textMuted);
        et.setHint(hint);
        et.setBackground(Views.shape(activity, 11, theme.inputBg, 1, theme.inputStroke));
        int p = Views.dp(activity, 13);
        et.setPadding(p, 0, p, 0);
        et.setMinimumHeight(Views.dp(activity, 46));
        et.setInputType(inputType);
        if (initial != null && !initial.isEmpty()) et.setText(initial);
        return et;
    }

    private View buildPeerCard() {
        LinearLayout card = (LinearLayout) Views.card(activity, theme);
        LinearLayout head = Views.hbox(activity);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Views.iconBadgeSized(activity, theme, R.drawable.ic_wifi, Views.BADGE_BLUE, 32, 18), iconLp(32));
        head.addView(Views.text(activity, s(R.string.peer_connect), 15, theme.textPrimary, true));
        card.addView(head);

        String savedAddr = prefs.getString("last_peer_addr", "");
        String savedCode = prefs.getString("last_peer_code", services.getPairCode());
        addrInput = makeInput(s(R.string.peer_addr_hint), savedAddr, android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        card.addView(addrInput, marginTop(12));

        LinearLayout codeRow = Views.hbox(activity);
        codeInput = makeInput(s(R.string.peer_code_hint), savedCode, android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        codeRow.addView(codeInput, weightLp(0));
        TextView fillMyBtn = Views.ghostButton(activity, theme, s(R.string.fill_my_code));
        fillMyBtn.setOnClickListener(v -> codeInput.setText(services.getPairCode()));
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.setMargins(Views.dp(activity, 8), 0, 0, 0);
        codeRow.addView(fillMyBtn, flp);
        card.addView(codeRow, marginTop(10));

        LinearLayout btns = Views.hbox(activity);
        LinearLayout dWrap = Views.hbox(activity);
        discoverBtn = Views.ghostButton(activity, theme, s(R.string.discover_btn));
        discoverBtn.setOnClickListener(v -> startDiscovery());
        btns.addView(discoverBtn, weightLp(0));

        LinearLayout diagWrap = Views.hbox(activity);
        diagBtn = Views.primaryButton(activity, theme, s(R.string.diag_btn));
        diagBtn.setOnClickListener(v -> runDiagnostics());
        btns.addView(diagBtn, weightLp(10));
        card.addView(btns, marginTop(12));

        peerResultContainer = Views.vbox(activity);
        card.addView(peerResultContainer);
        diagContainer = Views.vbox(activity);
        card.addView(diagContainer);
        return card;
    }

    private String[] parsePeerTarget() {
        String addrRaw = addrInput.getText().toString().trim();
        String code = codeInput.getText().toString().trim();
        if (addrRaw.isEmpty()) {
            addrInput.setError(s(R.string.peer_addr_hint));
            return null;
        }
        if (!LanProtocol.isValidCode(code)) {
            codeInput.setError(s(R.string.peer_code_hint));
            return null;
        }
        String host = addrRaw;
        int port = LanProtocol.DEFAULT_PORT;
        int idx = addrRaw.lastIndexOf(':');
        if (idx > 0 && addrRaw.indexOf(':') == idx) {
            try {
                host = addrRaw.substring(0, idx).trim();
                port = Integer.parseInt(addrRaw.substring(idx + 1).trim());
            } catch (NumberFormatException e) {
                addrInput.setError(s(R.string.peer_addr_hint));
                return null;
            }
        } else if (addrRaw.startsWith("[")) {
            int end = addrRaw.indexOf(']');
            host = addrRaw.substring(1, end);
            if (end + 2 < addrRaw.length()) {
                try { port = Integer.parseInt(addrRaw.substring(end + 2)); } catch (Exception ignored) {}
            }
        }
        prefs.edit().putString("last_peer_addr", addrRaw).putString("last_peer_code", code).apply();
        return new String[]{ host, String.valueOf(port), code };
    }

    private void startDiscovery() {
        discoverBtn.setText(s(R.string.discovering));
        discoverBtn.setEnabled(false);
        Thread t = new Thread(() -> {
            final List<LanTransferServer.PeerDevice> peers = services.server.discoverPeers(2500L);
            handler.post(() -> {
                discoverBtn.setText(s(R.string.discover_btn));
                discoverBtn.setEnabled(true);
                peerResultContainer.removeAllViews();
                if (peers.isEmpty()) {
                    TextView empty = Views.text(activity, s(R.string.no_devices), 12, theme.textSecondary, false);
                    empty.setPadding(0, Views.dp(activity, 10), 0, 0);
                    peerResultContainer.addView(empty);
                } else {
                    for (int i = 0; i < peers.size(); i++) {
                        LanTransferServer.PeerDevice pd = peers.get(i);
                        LinearLayout row = Views.hbox(activity);
                        row.setGravity(Gravity.CENTER_VERTICAL);
                        row.setPadding(Views.dp(activity, 10), Views.dp(activity, 9), Views.dp(activity, 10), Views.dp(activity, 9));
                        row.setBackground(Views.shape(activity, 10, theme.chipBg, 0, 0));
                        row.addView(Views.icon(activity, R.drawable.ic_monitor, theme.accent, 18), iconLp(18));
                        LinearLayout txt = Views.vbox(activity);
                        txt.addView(Views.text(activity, pd.name, 13, theme.textPrimary, true));
                        txt.addView(Views.text(activity, pd.addressText(), 11.5f, theme.textSecondary, false));
                        row.addView(txt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                        TextView useTv = Views.text(activity, pd.code, 12, theme.accent, true);
                        row.addView(useTv);
                        row.setOnClickListener(v -> {
                            addrInput.setText(pd.addressText());
                            codeInput.setText(pd.code);
                        });
                        Views.pressScale(row, 0.98f);
                        peerResultContainer.addView(row, marginTop(8));
                    }
                }
            });
        }, "lan-discover");
        t.start();
    }

    private void runDiagnostics() {
        final String[] target = parsePeerTarget();
        if (target == null) return;
        diagBtn.setText(s(R.string.diag_running));
        diagBtn.setEnabled(false);
        Thread t = new Thread(() -> {
            String result;
            try {
                double rtt = LanClient.ping(target[0], Integer.parseInt(target[1]), target[2]);
                double mbps = LanClient.speedTestDownload(target[0], Integer.parseInt(target[1]), target[2], 4L * 1024 * 1024);
                result = s(R.string.rtt_label) + ": " + String.format(Locale.US, "%.1f ms", rtt)
                        + "    " + s(R.string.speed_label) + ": " + String.format(Locale.US, "%.1f MB/s", mbps);
            } catch (Exception e) {
                result = s(R.string.status_failed) + ": " + String.valueOf(e.getMessage());
            }
            final String res = result;
            handler.post(() -> {
                diagBtn.setText(s(R.string.diag_btn));
                diagBtn.setEnabled(true);
                diagContainer.removeAllViews();
                LinearLayout box = Views.hbox(activity);
                box.setGravity(Gravity.CENTER_VERTICAL);
                box.setPadding(Views.dp(activity, 12), Views.dp(activity, 10), Views.dp(activity, 12), Views.dp(activity, 10));
                box.setBackground(Views.shape(activity, 10, theme.accentSoft(theme.dark ? 36 : 22), 0, 0));
                box.addView(Views.icon(activity, R.drawable.ic_gauge, theme.accent, 18), iconLp(18));
                TextView tv = Views.text(activity, res, 12.5f, theme.textPrimary, true);
                tv.setTextIsSelectable(true);
                box.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                diagContainer.addView(box, marginTop(10));
            });
        }, "lan-diag");
        t.start();
    }

    private View buildSendCard() {
        LinearLayout card = (LinearLayout) Views.card(activity, theme);
        LinearLayout head = Views.hbox(activity);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Views.iconBadgeSized(activity, theme, R.drawable.ic_folder_open, Views.BADGE_MINT, 32, 18), iconLp(32));
        head.addView(Views.text(activity, s(R.string.recv_dir_title), 15, theme.textPrimary, true));
        card.addView(head);

        LinearLayout pathRow = Views.hbox(activity);
        pathRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView pathTv = Views.text(activity, services.server.getReceiveDir().getAbsolutePath(), 11.5f, theme.textSecondary, false);
        pathTv.setMaxLines(2);
        pathTv.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams pathLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        pathLp.rightMargin = Views.dp(activity, 8);
        pathRow.addView(pathTv, pathLp);
        TextView changeTv = Views.pillTag(activity, s(R.string.change_dir), theme.accentSoft(theme.dark ? 40 : 24), theme.accent);
        pathRow.addView(changeTv);
        changeTv.setOnClickListener(v -> openChangeDirSheet(pathTv));
        pathTv.setOnClickListener(v -> openChangeDirSheet(pathTv));
        card.addView(pathRow, marginTop(10));

        LinearLayout btns = Views.hbox(activity);
        TextView pickBtn = Views.primaryButton(activity, theme, s(R.string.send_pick_btn));
        pickBtn.setOnClickListener(v -> pickFileAndSend());
        btns.addView(pickBtn, weightLp(0));
        TextView testBtn = Views.ghostButton(activity, theme, s(R.string.send_test_btn));
        testBtn.setOnClickListener(v -> sendTestFile());
        btns.addView(testBtn, weightLp(10));
        card.addView(btns, marginTop(14));
        return card;
    }

    private void openChangeDirSheet(TextView pathTv) {
        BottomSheet bs = new BottomSheet(activity, theme);
        LinearLayout box = Views.vbox(activity);
        box.addView(bs.createHeader(s(R.string.recv_dir_title)));
        File ext = activity.getExternalFilesDir("received");
        String opt1 = ext != null ? ext.getAbsolutePath() : new File(activity.getFilesDir(), "received").getAbsolutePath();
        String opt2 = "/sdcard/Download/LunathBox";
        for (String dirPath : new String[]{ opt1, opt2 }) {
            LinearLayout row = Views.hbox(activity);
            row.setPadding(Views.dp(activity, 12), Views.dp(activity, 12), Views.dp(activity, 12), Views.dp(activity, 12));
            row.setBackground(Views.shape(activity, 11, theme.chipBg, 0, 0));
            row.addView(Views.icon(activity, R.drawable.ic_folder, theme.accent, 18), iconLp(18));
            row.addView(Views.text(activity, dirPath, 12.5f, theme.textPrimary, false),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.setOnClickListener(v -> {
                File d = new File(dirPath);
                d.mkdirs();
                services.setReceiveDir(d);
                pathTv.setText(d.getAbsolutePath());
                bs.dismiss();
            });
            Views.pressScale(row, 0.98f);
            addBlockTo(box, row, 10);
        }
        EditText customEt = makeInput(s(R.string.change_dir), "", android.text.InputType.TYPE_CLASS_TEXT);
        addBlockTo(box, customEt, 12);
        TextView ok = Views.primaryButton(activity, theme, s(R.string.confirm));
        ok.setOnClickListener(v -> {
            String val = customEt.getText().toString().trim();
            if (!val.isEmpty() && val.startsWith("/")) {
                File d = new File(val);
                if (d.mkdirs() || d.isDirectory()) {
                    services.setReceiveDir(d);
                    pathTv.setText(d.getAbsolutePath());
                    bs.dismiss();
                }
            }
        });
        addBlockTo(box, ok, 12);
        bs.setContent(box, true);
        bs.show();
    }

    private void addBlockTo(LinearLayout parent, View child, int topMarginDp) {
        parent.addView(child, marginTop(topMarginDp));
    }

    private void pickFileAndSend() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            activity.startActivityForResult(i, REQ_PICK_FILE);
        } catch (Exception e) {
            activity.showMsg(s(R.string.status_failed));
        }
    }

    public void handleActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_PICK_FILE && resultCode == Activity.RESULT_OK && data != null && data.getData() != null) {
            final Uri uri = data.getData();
            final String[] target = parsePeerTarget();
            if (target == null) return;
            Thread t = new Thread(() -> {
                File tmp = null;
                try {
                    String name = queryDisplayName(uri);
                    tmp = new File(new File(activity.getCacheDir(), "outbox"), name);
                    tmp.getParentFile().mkdirs();
                    try (InputStream in = activity.getContentResolver().openInputStream(uri);
                         FileOutputStream out = new FileOutputStream(tmp)) {
                        byte[] buf = new byte[65536];
                        int r;
                        while ((r = in.read(buf)) != -1) out.write(buf, 0, r);
                    }
                    doSend(tmp, name, target[0], Integer.parseInt(target[1]), target[2], "error");
                } catch (Exception e) {
                    activity.showMsg(s(R.string.status_failed) + ": " + e.getMessage());
                }
            }, "lan-pick-copy");
            t.start();
        }
    }

    private String queryDisplayName(Uri uri) {
        String name = "LunathBox_File.bin";
        try (Cursor c = activity.getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) name = c.getString(idx);
            }
        } catch (Exception ignored) {
        }
        return LanProtocol.sanitizeFileName(name);
    }

    public void sendTestFile() {
        final String[] target = parsePeerTarget();
        if (target == null) return;
        // Escaped unicode: "\u6d4b\u8bd5\u6587\u4ef6" = test file (ASCII source stays locale-test clean)
        final String fileName = LanProtocol.sanitizeFileName("LunathBox_\u6d4b\u8bd5\u6837\u672c_"
                + new SimpleDateFormat("HHmmss", Locale.US).format(new Date()) + ".bin");
        Thread t = new Thread(() -> {
            try {
                File dir = new File(activity.getExternalFilesDir("outbox"), "demo");
                dir.mkdirs();
                File f = new File(dir, fileName);
                if (!f.exists() || f.length() != 12L * 1024 * 1024) {
                    byte[] chunk = new byte[256 * 1024];
                    new java.util.Random(42L).nextBytes(chunk);
                    try (FileOutputStream out = new FileOutputStream(f)) {
                        for (int i = 0; i < 48; i++) out.write(chunk);
                    }
                }
                doSend(f, fileName, target[0], Integer.parseInt(target[1]), target[2], "error");
            } catch (Exception e) {
                activity.showMsg(s(R.string.status_failed) + ": " + e.getMessage());
            }
        }, "lan-test-send");
        t.start();
    }

    private void doSend(File file, String fileName, String host, int port, String code, String conflict) {
        QueueRow row = addQueueRow(fileName);
        try {
            LanClient.SendResult r = LanClient.sendFile(file, fileName, host, port, code, conflict, (sent, total, mbps, status) -> {
                handler.post(() -> {
                    if (row.bar == null) return;
                    float pct = total > 0 ? (sent * 100f / total) : 0f;
                    row.bar.setProgress(pct, false);
                    row.pctTv.setText(String.format(Locale.US, "%.0f%%  ·  %s", pct, Theme.formatMbps(mbps)));
                    row.statusTv.setText(s(R.string.status_resuming) + "  " + s(R.string.remaining_mb_fmt,
                            String.format(Locale.US, "%.1f", Math.max(0, (total - sent) / 1_000_000.0))));
                });
            });
            final boolean ok = r.success;
            handler.post(() -> {
                if (row.bar != null) {
                    row.bar.setProgress(r.skippedTarget ? 100f : (ok ? 100f : 0f), true);
                    row.pctTv.setText(r.skippedTarget ? s(R.string.status_skipped)
                            : String.format(Locale.US, "%s", Theme.formatMbps(r.speedMbps)));
                    row.statusTv.setText(ok ? (s(R.string.status_done) + "  ·  "
                            + String.format(Locale.US, "%.2f s", r.durationMs / 1000.0)) : s(R.string.status_failed));
                    row.statusTv.setTextColor(ok ? Color.rgb(31, 169, 122) : Color.rgb(255, 106, 94));
                    if (r.resumedFromOffset > 0) {
                        row.statusTv.setText(s(R.string.status_done) + " · " + s(R.string.status_resumed_from,
                                String.format(Locale.US, "%.1f", r.resumedFromOffset / 1_000_000.0)));
                    }
                }
                AppServices.HistoryItem item = new AppServices.HistoryItem();
                item.direction = "send";
                item.name = r.targetName != null && !r.targetName.isEmpty() ? r.targetName : fileName;
                item.size = r.totalBytes;
                item.speedMbps = r.speedMbps;
                item.durationMs = r.durationMs;
                item.success = r.success;
                item.timestampMs = System.currentTimeMillis();
                item.peer = host + ":" + port;
                if (r.skippedTarget) item.error = s(R.string.status_skipped);
                services.addHistory(item);
                refreshHistory();
            });
        } catch (LanClient.TargetExistsException e) {
            handler.post(() -> {
                if (row.statusTv != null) {
                    row.statusTv.setText(s(R.string.conflict_title));
                    row.statusTv.setTextColor(theme.accent);
                }
                showConflictSheet(file, fileName, host, port, code, row);
            });
        } catch (Exception e) {
            final String msg = e.getMessage();
            handler.post(() -> {
                if (row.statusTv != null) {
                    row.statusTv.setText(s(R.string.status_failed) + (msg != null ? ": " + msg : ""));
                    row.statusTv.setTextColor(Color.rgb(255, 106, 94));
                }
            });
        }
    }

    private void showConflictSheet(File file, String fileName, String host, int port, String code, QueueRow row) {
        BottomSheet bs = new BottomSheet(activity, theme);
        LinearLayout box = Views.vbox(activity);
        box.addView(bs.createHeader(s(R.string.conflict_title)));
        TextView msg = Views.text(activity, s(R.string.conflict_msg), 13.5f, theme.textSecondary, false);
        msg.setLineSpacing(Views.dp(activity, 4), 1.1f);
        addBlockTo(box, msg, 10);
        TextView renameBtn = Views.primaryButton(activity, theme, s(R.string.conflict_rename));
        renameBtn.setOnClickListener(v -> {
            bs.dismiss();
            if (row.root != null) {
                row.bar = null;
            }
            new Thread(() -> doSend(file, fileName, host, port, code, "rename")).start();
        });
        addBlockTo(box, renameBtn, 16);
        LinearLayout skipWrap = Views.hbox(activity);
        TextView skipBtn = Views.primaryButton(activity, theme, s(R.string.conflict_skip));
        skipBtn.setBackground(Views.shape(activity, 12, theme.chipBg, 1, theme.divider));
        skipBtn.setTextColor(theme.textPrimary);
        skipWrap.setGravity(Gravity.CENTER);
        skipWrap.addView(skipBtn);
        skipWrap.setMinimumHeight(Views.dp(activity, 46));
        skipWrap.setOnClickListener(v -> {
            bs.dismiss();
            new Thread(() -> doSend(file, fileName, host, port, code, "skip")).start();
        });
        addBlockTo(box, skipWrap, 10);
        bs.setContent(box, true);
        bs.show();
    }

    private View buildQueueCard() {
        LinearLayout card = (LinearLayout) Views.card(activity, theme);
        LinearLayout head = Views.hbox(activity);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Views.iconBadgeSized(activity, theme, R.drawable.ic_send, Views.BADGE_BLUE, 32, 18), iconLp(32));
        head.addView(Views.text(activity, s(R.string.transfer_queue), 15, theme.textPrimary, true));
        card.addView(head);
        queueContainer = Views.vbox(activity);
        card.addView(queueContainer, marginTop(10));
        TextView idleHint = Views.text(activity, s(R.string.status_waiting) + " --", 12, theme.textSecondary, false);
        queueContainer.addView(idleHint);
        return card;
    }

    private QueueRow addQueueRow(String name) {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            return addQueueRowOnUi(name);
        }
        final QueueRow[] box = new QueueRow[1];
        final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
        handler.post(() -> {
            try { box[0] = addQueueRowOnUi(name); } finally { latch.countDown(); }
        });
        try { latch.await(8, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        return box[0];
    }

    private QueueRow addQueueRowOnUi(String name) {
        QueueRow r = new QueueRow();
        LinearLayout box = Views.vbox(activity);
        box.setPadding(Views.dp(activity, 12), Views.dp(activity, 10), Views.dp(activity, 12), Views.dp(activity, 10));
        box.setBackground(Views.shape(activity, 11, theme.chipBg, 0, 0));

        LinearLayout top = Views.hbox(activity);
        r.nameTv = Views.text(activity, name, 13, theme.textPrimary, true);
        r.nameTv.setMaxLines(1);
        r.nameTv.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        top.addView(r.nameTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r.pctTv = Views.numText(activity, s(R.string.status_waiting), 12, theme.accent, true);
        top.addView(r.pctTv);
        box.addView(top);

        r.bar = new ProgressLineView(activity, theme, 4.5f);
        r.bar.setProgress(2f, false);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Views.dp(activity, 8);
        box.addView(r.bar, blp);

        r.statusTv = Views.text(activity, s(R.string.status_waiting), 11.5f, theme.textSecondary, false);
        box.addView(r.statusTv, marginTop(6));

        if (queueContainer.getChildCount() == 1 && queueContainer.getChildAt(0) instanceof TextView) {
            queueContainer.removeAllViews();
        }
        r.root = box;
        queueContainer.addView(box, marginTop(queueContainer.getChildCount() == 0 ? 0 : 8));
        return r;
    }

    private View buildHistoryCard() {
        LinearLayout card = (LinearLayout) Views.card(activity, theme);
        LinearLayout head = Views.hbox(activity);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Views.iconBadgeSized(activity, theme, R.drawable.ic_clock, Views.BADGE_PURPLE, 32, 18), iconLp(32));
        head.addView(Views.text(activity, s(R.string.history_title), 15, theme.textPrimary, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(head);
        historyContainer = Views.vbox(activity);
        card.addView(historyContainer, marginTop(10));
        return card;
    }

    private void refreshHistory() {
        List<AppServices.HistoryItem> list = services.getHistorySnapshot();
        if (lastTransferBox != null) {
            lastTransferBox.removeAllViews();
            AppServices.HistoryItem latestOk = null;
            for (AppServices.HistoryItem h : list) {
                if (h.success) { latestOk = h; break; }
            }
            if (latestOk != null) {
                lastTransferBox.setVisibility(View.VISIBLE);
                lastTransferBox.setPadding(Views.dp(activity, 10), Views.dp(activity, 9), Views.dp(activity, 10), Views.dp(activity, 9));
                lastTransferBox.setBackground(Views.shape(activity, 11, Color.argb(theme.dark ? 36 : 20, 31, 169, 122), 0, 0));
                lastTransferBox.addView(Views.icon(activity, R.drawable.ic_circle_check, Color.rgb(31, 169, 122), 17),
                        new LinearLayout.LayoutParams(Views.dp(activity, 22), Views.dp(activity, 22)));
                boolean snd = "send".equals(latestOk.direction);
                TextView mid = Views.text(activity, (snd ? s(R.string.dir_send) : s(R.string.dir_recv)) + " · " + latestOk.name, 11.5f, theme.textPrimary, true);
                mid.setMaxLines(1);
                mid.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                mlp.setMargins(0, 0, Views.dp(activity, 8), 0);
                lastTransferBox.addView(mid, mlp);
                TextView sp = Views.numText(activity, Theme.formatBytes(latestOk.size) + " · " + Theme.formatMbps(latestOk.speedMbps), 11.5f, Color.rgb(31, 169, 122), true);
                lastTransferBox.addView(sp);
            } else {
                lastTransferBox.setVisibility(View.GONE);
            }
        }
        if (historyContainer == null) return;
        historyContainer.removeAllViews();
        if (list.isEmpty()) {
            LinearLayout emptyBox = Views.vbox(activity);
            emptyBox.setGravity(Gravity.CENTER_HORIZONTAL);
            FrameLayout badgeWrap = new FrameLayout(activity);
            badgeWrap.setBackground(Views.shape(activity, 32, theme.chipBg, 0, 0));
            ImageView ic = Views.icon(activity, R.drawable.ic_inbox, theme.accent, 28);
            FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(Views.dp(activity, 28), Views.dp(activity, 28), Gravity.CENTER);
            badgeWrap.addView(ic, ilp);
            emptyBox.addView(badgeWrap, new LinearLayout.LayoutParams(Views.dp(activity, 64), Views.dp(activity, 64)));

            TextView t1 = Views.text(activity, s(R.string.history_empty), 13.5f, theme.textPrimary, true);
            t1.setGravity(Gravity.CENTER);
            emptyBox.addView(t1, marginTop(12));
            TextView t2 = Views.text(activity, s(R.string.history_empty_sub), 11.5f, theme.textSecondary, false);
            t2.setGravity(Gravity.CENTER);
            emptyBox.addView(t2, marginTop(4));
            historyContainer.addView(emptyBox, marginTop(8));
            return;
        }
        SimpleDateFormat fmt = new SimpleDateFormat("MM-dd HH:mm", Locale.US);
        int n = Math.min(8, list.size());
        for (int i = 0; i < n; i++) {
            AppServices.HistoryItem h = list.get(i);
            LinearLayout row = Views.vbox(activity);
            row.setPadding(Views.dp(activity, 12), Views.dp(activity, 10), Views.dp(activity, 12), Views.dp(activity, 10));
            row.setBackground(Views.shape(activity, 11, theme.chipBg, 0, 0));

            LinearLayout top = Views.hbox(activity);
            top.setGravity(Gravity.CENTER_VERTICAL);
            boolean send = "send".equals(h.direction);
            TextView dirTag = Views.pillTag(activity, s(send ? R.string.dir_send : R.string.dir_recv),
                    send ? Color.argb(theme.dark ? 40 : 22, 74, 158, 255) : Color.argb(theme.dark ? 40 : 22, 31, 169, 122),
                    send ? Color.rgb(74, 158, 255) : Color.rgb(31, 169, 122));
            top.addView(dirTag, iconLp(8));
            TextView nameTv = Views.text(activity, h.name, 13, theme.textPrimary, true);
            nameTv.setMaxLines(1);
            nameTv.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            top.addView(nameTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView st = Views.text(activity, h.success ? (TextUtils.isEmpty(h.error) ? s(R.string.status_done) : s(R.string.status_skipped))
                    : s(R.string.status_failed), 11.5f, h.success ? Color.rgb(31, 169, 122) : Color.rgb(255, 106, 94), true);
            top.addView(st);
            row.addView(top);

            String stats = Theme.formatBytes(h.size) + "  ·  " + Theme.formatMbps(h.speedMbps)
                    + "  ·  " + String.format(Locale.US, "%.2f s", h.durationMs / 1000.0)
                    + "  ·  " + fmt.format(new Date(h.timestampMs));
            TextView sub = Views.text(activity, stats, 11, theme.textSecondary, false);
            row.addView(sub, marginTop(5));
            historyContainer.addView(row, marginTop(i == 0 ? 0 : 8));
        }
    }

    private LinearLayout.LayoutParams weightLp(int leftMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(Views.dp(activity, leftMarginDp), 0, 0, 0);
        return lp;
    }

    private LinearLayout.LayoutParams iconLp(int rightMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, Views.dp(activity, Math.min(12, rightMarginDp)), 0);
        return lp;
    }

    private LinearLayout.LayoutParams marginTop(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Views.dp(activity, topDp);
        return lp;
    }

    @Override
    public void onShow() {
        super.onShow();
        services.addListener(servicesListener);
        Thread t = new Thread(() -> {
            if (!services.server.isRunning()) {
                services.server.start();
            }
            services.server.setCode(services.getPairCode());
        });
        t.start();
        handler.postDelayed(this::refreshServerInfo, 300L);
        refreshHistory();
    }

    @Override
    public void onHide() {
        super.onHide();
        services.removeListener(servicesListener);
    }
}
