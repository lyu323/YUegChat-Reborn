package com.yuegchat.app.yec;

import android.content.Context;

import com.yuegchat.app.core.AppLog;

/**
 * 2.0.13 · 收发合一链路观测（YEC 第 38 组件）。
 *
 * 开源参考：
 *  · ScreenLiveStream：同一 APK 收发角色切换、实时 FPS / 码率 / RTT(Ping) / 分辨率监控
 *  · LocalCast：一张「广播健康卡」显示网络、发热、延迟、设备上限与每观看者详情
 *  · Echoshare：心跳检测 + 中断自动恢复 + Inspector 查看 WebRTC 状态
 *  · Lumen：丢弃陈旧帧而非堆积延迟；LAN-Meeting：按需观看
 *
 * 落地：把 host/viewer 双向计数收敛到一处，输出可读健康卡与 JSON 快照，
 * 供诊断串、YU盾 报告、自检页共用；纯记账，不开线程、不碰 UI。
 */
public final class YecShareMetrics {

    public static final String SIGNATURE = "yec-share-metrics/2.0.13";

    private static final YecShareMetrics I = new YecShareMetrics();
    public static YecShareMetrics get() { return I; }

    private volatile long txFrames = 0, txBytes = 0, rxFrames = 0, rxBytes = 0;
    private volatile long startedAt = 0, lastTxAt = 0, lastRxAt = 0;
    private volatile long rttMs = 0, pliCount = 0, lossGaps = 0;

    private YecShareMetrics() {}

    public static void init(Context c) {
        try {
            I.startedAt = System.currentTimeMillis();
            YecMetrics.get().event();
            AppLog.d("YEC 收发观测已安装 · " + I.status());
        } catch (Throwable t) {
            try { AppLog.e("YecShareMetrics.init", t); } catch (Throwable ignored) {}
        }
    }

    public static void onTx(int bytes) {
        I.txFrames++; I.txBytes += bytes; I.lastTxAt = System.currentTimeMillis();
    }
    public static void onRx(int bytes) {
        I.rxFrames++; I.rxBytes += bytes; I.lastRxAt = System.currentTimeMillis();
    }
    public static void onRtt(long ms) { if (ms >= 0 && ms < 60000) I.rttMs = ms; }
    public static void onPli() { I.pliCount++; }
    public static void onGap() { I.lossGaps++; }

    public static String healthCard() {
        long dur = Math.max(1L, (System.currentTimeMillis() - I.startedAt) / 1000L);
        long txKbps = I.txBytes * 8L / 1000L / dur;
        long rxKbps = I.rxBytes * 8L / 1000L / dur;
        return "收发合一 · 发 " + (I.txFrames / dur) + "fps/" + txKbps + "kbps"
                + " · 收 " + (I.rxFrames / dur) + "fps/" + rxKbps + "kbps"
                + " · RTT " + I.rttMs + "ms · PLI " + I.pliCount
                + " · 分片缺口 " + I.lossGaps
                + " · 画质 " + YecScreenShare.qualityName();
    }

    /** 一屏能读完的健康卡（诊断串专用，避免长 TextView 造成布局风暴） */
    public static String brief() {
        long dur = Math.max(1L, (System.currentTimeMillis() - I.startedAt) / 1000L);
        return SIGNATURE + " · 发" + (I.txFrames / dur) + "fps 收" + (I.rxFrames / dur)
                + "fps · RTT" + I.rttMs + "ms · " + YecCodecProfile.healthCard();
    }

    public static String status() {
        return SIGNATURE + " · " + healthCard()
                + " · 参考 ScreenLiveStream / LocalCast / Echoshare / Lumen / LAN-Meeting";
    }

    public static boolean selfTest() {
        onTx(1000); onRx(1000); onRtt(18); onPli(); onGap();
        boolean ok = I.txFrames == 1 && I.rxFrames == 1 && I.rttMs == 18
                && healthCard().contains("kbps") && brief().contains("RTT");
        return SIGNATURE.contains("2.0.13") && ok
                && status().contains("ScreenLiveStream")
                && YecCodecProfile.selfTest() && YecShareRelay.selfTest();
    }

    public String snapshot() {
        return "{\"txFrames\":" + I.txFrames + ",\"rxFrames\":" + I.rxFrames
                + ",\"rttMs\":" + I.rttMs + ",\"pli\":" + I.pliCount + "}";
    }
}
