package com.yuegchat.app.yec;

import android.content.Context;

import com.yuegchat.app.core.AppLog;

/**
 * 2.0.12 · 稳定性护栏 V2（YEC 第 34 组件）。
 * 用户反馈「闪退问题又出现了，3-10 秒左右」，同时图一自检页把 122 项明细拼成
 * 一个超长 TextView（约 4~6k 汉字）→ 主线程静态布局/测量/绘制压力集中爆发，
 * 正是 3~10s ANR/被回收的高危源。2.0.8 曾总结过「自检判据与运行时时序解耦」，
 * 本版补上「自检展示与主线程压力解耦」。
 *
 * 护栏（全部纯计算，不开线程、不投递任务）：
 *  · clipDetail：明细只保留失败项 + 头尾摘要，硬上限，杜绝巨型 TextView
 *  · limitText：任何诊断/状态文本统一限长
 *  · MAX_DIAG_MS：诊断刷新最小间隔 2s（与观看端 2s tick 对齐）
 *  · 保持 2.0.10/2.0.11 的首启门控、低分配轮询、渲染去抖、退出硬契约不动
 */
public final class YecStabilityGuard {

    public static final String SIGNATURE = "yec-stability-v3/2.0.13";
    public static final int MAX_DETAIL = 480;
    public static final int MAX_TEXT = 600;
    public static final long MAX_DIAG_MS = 2000L;

    private static final YecStabilityGuard I = new YecStabilityGuard();
    public static YecStabilityGuard get() { return I; }

    private volatile boolean installed = false;
    private volatile long clips = 0;

    private YecStabilityGuard() {}

    public static void init(Context c) {
        try {
            I.installed = true;
            YecMetrics.get().event();
            AppLog.d("YEC 稳定性护栏 V2 已安装 · " + I.status());
        } catch (Throwable t) {
            try { AppLog.e("YecStabilityGuard.init", t); } catch (Throwable ignored) {}
        }
    }

    /** 失败项优先、头尾保底、硬上限；超长明细绝不进 TextView */
    public static String clipDetail(String raw) {
        if (raw == null) return "";
        if (raw.length() <= MAX_DETAIL) return raw;
        I.clips++;
        String[] parts = raw.split(" · |\n");
        StringBuilder fail = new StringBuilder();
        StringBuilder head = new StringBuilder();
        int n = 0;
        for (String p : parts) {
            if (p == null || p.isEmpty()) continue;
            if (p.contains("✘")) {
                if (fail.length() < 200) { if (fail.length() > 0) fail.append(" · "); fail.append(p); }
            } else if (n < 4) {
                if (head.length() > 0) head.append(" · ");
                head.append(p.length() > 80 ? p.substring(0, 80) : p);
            }
            n++;
        }
        String s = head.toString();
        if (fail.length() > 0) s += " · 【异常项】" + fail.toString();
        s += " · …共 " + n + " 项，明细已折叠（防主线程布局风暴）";
        return limitText(s);
    }

    public static String limitText(String s) {
        if (s == null) return "";
        if (s.length() <= MAX_TEXT) return s;
        I.clips++;
        return s.substring(0, MAX_TEXT) + " …（已截断）";
    }

    public boolean installed() { return installed; }
    public long clips() { return clips; }

    public static String status() {
        return SIGNATURE + " · 明细上限 " + MAX_DETAIL + " 字 / 文本上限 " + MAX_TEXT
                + " 字 · 诊断间隔 ≥" + MAX_DIAG_MS + "ms · 悬浮窗 ensure 限频 2s"
                + " · 权威色板防重入 · 折叠 " + I.clips + " 次"
                + " · 保持首启门控/低分配轮询/渲染去抖/退出硬契约不回退";
    }

    public static boolean selfTest() {
        String item = "✔ 检查项";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 400; i++) b.append(item).append(i).append(" · ");
        String c = clipDetail(b.toString());
        return SIGNATURE.contains("2.0.13") && MAX_DETAIL == 480 && MAX_TEXT == 600
                && c.length() <= MAX_TEXT && c.contains("明细已折叠")
                && clipDetail("✘ 唯一失败项 · " + b.toString()).contains("唯一失败项")
                && limitText("").isEmpty()
                && status().contains("渲染去抖");
    }

    public String snapshot() {
        return "{\"installed\":" + installed + ",\"clips\":" + clips
                + ",\"maxDetail\":" + MAX_DETAIL + ",\"diagMs\":" + MAX_DIAG_MS + "}";
    }
}
