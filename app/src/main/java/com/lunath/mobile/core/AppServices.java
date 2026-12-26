package com.lunath.mobile.core;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

public class AppServices {
    public static class HistoryItem {
        public String direction = "send"; // send / receive
        public String name = "";
        public long size;
        public double speedMbps;
        public long durationMs;
        public boolean success = true;
        public String error = "";
        public long timestampMs;
        public String peer = "";
    }

    private static volatile AppServices instance;

    public static AppServices get(Context context) {
        if (instance == null) {
            synchronized (AppServices.class) {
                if (instance == null) {
                    instance = new AppServices(context.getApplicationContext());
                }
            }
        }
        return instance;
    }

    public final Context appContext;
    public final LanTransferServer server;
    private final SharedPreferences prefs;
    private final File historyFile;
    private final Gson gson = new Gson();
    private List<HistoryItem> history = new ArrayList<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private String pairCode;

    private AppServices(Context context) {
        this.appContext = context;
        this.prefs = context.getSharedPreferences("lunath_prefs", Context.MODE_PRIVATE);
        this.historyFile = new File(context.getFilesDir(), "lan_history.json");
        String savedCode = prefs.getString("lan_pair_code", null);
        if (savedCode == null || !LanProtocol.isValidCode(savedCode)) {
            savedCode = generateCode();
            prefs.edit().putString("lan_pair_code", savedCode).apply();
        }
        pairCode = savedCode;
        File defaultDir = context.getExternalFilesDir("received");
        if (defaultDir == null) {
            defaultDir = new File(context.getFilesDir(), "received");
        }
        String savedDir = prefs.getString("lan_receive_dir", null);
        if (savedDir != null && !savedDir.isEmpty()) {
            defaultDir = new File(savedDir);
        }
        server = new LanTransferServer(pairCode, defaultDir, Build.MODEL != null ? Build.MODEL : "Android",
                new LanTransferServer.Callback() {
                    @Override
                    public void onReceiveComplete(String name, long size, long durationMs, double speedMbps, boolean success, String error) {
                        HistoryItem item = new HistoryItem();
                        item.direction = "receive";
                        item.name = name;
                        item.size = size;
                        item.durationMs = durationMs;
                        item.speedMbps = speedMbps;
                        item.success = success;
                        item.error = error == null ? "" : error;
                        item.timestampMs = System.currentTimeMillis();
                        item.peer = "LAN";
                        addHistory(item);
                    }

                    @Override
                    public void onServerStateChanged(boolean running, int port) {
                        notifyListeners();
                    }
                });
        loadHistory();
        server.start();
    }

    public static String generateCode() {
        SecureRandom sr = new SecureRandom();
        StringBuilder sb = new StringBuilder(10);
        String alphabet = LanProtocol.CODE_ALPHABET;
        for (int i = 0; i < 10; i++) {
            sb.append(alphabet.charAt(sr.nextInt(alphabet.length())));
        }
        return sb.toString();
    }

    public String getPairCode() {
        return pairCode;
    }

    public void regenerateCode() {
        pairCode = generateCode();
        prefs.edit().putString("lan_pair_code", pairCode).apply();
        server.setCode(pairCode);
        notifyListeners();
    }

    public void setReceiveDir(File dir) {
        if (dir != null) {
            prefs.edit().putString("lan_receive_dir", dir.getAbsolutePath()).apply();
            server.setReceiveDir(dir);
            notifyListeners();
        }
    }

    public synchronized List<HistoryItem> getHistorySnapshot() {
        return new ArrayList<>(history);
    }

    public synchronized void addHistory(HistoryItem item) {
        history.add(0, item);
        while (history.size() > 60) {
            history.remove(history.size() - 1);
        }
        saveHistory();
        notifyListeners();
    }

    private void loadHistory() {
        try {
            if (historyFile.exists()) {
                try (FileInputStream in = new FileInputStream(historyFile)) {
                    String s = new String(LanProtocol.readAll(in, 2 * 1024 * 1024L), StandardCharsets.UTF_8);
                    List<HistoryItem> loaded = gson.fromJson(s, new TypeToken<List<HistoryItem>>() {}.getType());
                    if (loaded != null) {
                        history = loaded;
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    private synchronized void saveHistory() {
        try {
            File tmp = new File(historyFile.getParentFile(), "lan_history.json.tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(gson.toJson(history).getBytes(StandardCharsets.UTF_8));
                out.flush();
            }
            if (historyFile.exists()) {
                historyFile.delete();
            }
            tmp.renameTo(historyFile);
        } catch (Exception ignored) {
        }
    }

    public void addListener(Runnable r) {
        if (!listeners.contains(r)) {
            listeners.add(r);
        }
    }

    public void removeListener(Runnable r) {
        listeners.remove(r);
    }

    public void notifyListeners() {
        for (Runnable r : listeners) {
            try {
                r.run();
            } catch (Exception ignored) {
            }
        }
    }
}
