package com.lunath.mobile.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class NoticeParser {
    public static class Notice {
        public String title = "";
        public String content = "";
        public String createTime = "";
        public boolean important = false;
    }

    public static class Result {
        public int version = 1;
        public boolean validPayload = false;
        public List<Notice> items = new ArrayList<>();
    }

    private NoticeParser() {
    }

    public static Result parse(String json) {
        Result out = new Result();
        if (json == null || json.trim().isEmpty()) {
            return out;
        }
        JsonElement root;
        try {
            root = JsonParser.parseString(json);
        } catch (Exception e) {
            return out;
        }
        JsonArray arr = null;
        if (root.isJsonObject()) {
            JsonObject obj = root.getAsJsonObject();
            if (obj.has("version") && obj.get("version").isJsonPrimitive()) {
                try {
                    out.version = obj.get("version").getAsInt();
                } catch (Exception ignored) {
                }
            }
            if (obj.has("announce_list") && obj.get("announce_list").isJsonArray()) {
                arr = obj.getAsJsonArray("announce_list");
            } else if (obj.has("items") && obj.get("items").isJsonArray()) {
                arr = obj.getAsJsonArray("items");
            }
        } else if (root.isJsonArray()) {
            arr = root.getAsJsonArray();
        }
        if (arr == null) {
            return out;
        }
        out.validPayload = true;
        for (JsonElement el : arr) {
            if (!el.isJsonObject()) {
                continue;
            }
            JsonObject o = el.getAsJsonObject();
            Notice n = new Notice();
            n.title = firstString(o, "title", "name").trim();
            n.content = firstString(o, "content", "body", "message").trim();
            n.createTime = firstString(o, "create_time", "created_at", "date", "time").trim();
            if (o.has("important") && o.get("important").isJsonPrimitive()) {
                n.important = parseImportant(o.get("important"));
            }
            if (!n.title.isEmpty() || !n.content.isEmpty()) {
                out.items.add(n);
            }
        }
        return out;
    }

    private static boolean parseImportant(JsonElement el) {
        try {
            if (el.isJsonPrimitive()) {
                String raw = el.getAsString().trim().toLowerCase(Locale.US);
                return "true".equals(raw) || "1".equals(raw);
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private static String firstString(JsonObject o, String... keys) {
        for (String k : keys) {
            if (o.has(k) && o.get(k).isJsonPrimitive()) {
                try {
                    String v = o.get(k).getAsString();
                    if (v != null && !v.isEmpty()) {
                        return v;
                    }
                } catch (Exception ignored) {
                }
            }
        }
        return "";
    }
}
