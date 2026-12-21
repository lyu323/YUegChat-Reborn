package com.yuegchat.app.yushield;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;

/** 1.0.47 · YU盾 报告（纯本地生成，不上传、不持久化账号/密钥/设备标识） */
public final class YuShieldReport {

    public static final class Item {
        public final String name, detail;
        public final int weight;
        public final boolean abnormal;
        public Item(String n, String d, int w, boolean a) {
            name = n; detail = d; weight = w; abnormal = a;
        }
    }

    private YuShieldReport() {}

    public static String text(int score, int level, List<Item> items, String yecStatus) {
        StringBuilder b = new StringBuilder();
        b.append("YU盾 · 设备与环境防护报告\n")
         .append("等级 ").append(YuShieldPolicy.levelName(level))
         .append(" · 风险分 ").append(score).append("/100\n")
         .append("YEC ").append(yecStatus == null ? "" : yecStatus).append('\n');
        if (level >= YuShieldPolicy.LEVEL_HIGH)
            b.append("⚠ 高危环境 root：本机检出 root 方案或注入痕迹\n");
        else if (level == YuShieldPolicy.LEVEL_NOTICE)
            b.append("· 黄色预警：设备环境可能有 root 环境（不代表已 root）\n");
        if (items.isEmpty()) b.append("· 未发现异常项\n");
        for (Item i : items) {
            b.append("· [").append(i.abnormal ? "异常" : "提示").append("] ")
             .append(i.name).append("：").append(i.detail).append('\n');
        }
        return b.toString();
    }

    public static String json(int score, int level, List<Item> items) {
        try {
            JSONObject o = new JSONObject();
            o.put("system", "YU盾").put("version", YuShield.VERSION);
            o.put("score", score).put("level", level)
             .put("levelName", YuShieldPolicy.levelName(level));
            JSONArray a = new JSONArray();
            for (Item i : items) {
                // 1.0.50：单条明细异常只跳过该条，不让整份报告退化成 "{}"
                try {
                    JSONObject x = new JSONObject();
                    x.put("name", i.name == null ? "" : i.name)
                     .put("detail", i.detail == null ? "" : i.detail)
                     .put("weight", i.weight).put("abnormal", i.abnormal);
                    a.put(x);
                } catch (Throwable ignored) {}
            }
            o.put("items", a);
            return o.toString();
        } catch (Throwable t) { return "{}"; }
    }
}
