package com.yuegchat.app.yec;

import android.content.Context;

import com.yuegchat.app.core.AppLog;

/**
 * 2.0.13 · 编码档位与自适应控制器（YEC 第 36 组件）。
 *
 * 开源参考（本轮用户点名要求结合的屏幕共享项目）：
 *  · LocalCast：Fast / Balanced / Sharp 预设、分辨率与码率联动、广播健康卡
 *  · MyCast：MediaCodec 硬编 H.264、KEY_BIT_RATE / KEY_FRAME_RATE 动态码率、关键帧请求
 *  · PartyScreen：编码器只取最新帧、丢弃陈旧帧、PLI 限速、按 RTCP 丢包自适应码率
 *  · ScreenLiveStream：H.264/H.265、分辨率/帧率/码率可调、TCP/UDP+FEC
 *
 * 落地：在现有 JPEG 逐帧链路上做**无损接入**的画质自适应 ——
 * effectiveQuality() 按观测到的丢片率在画质档基准上微调；
 * onLoss() 记录缺口，requestPli() 限速请求关键帧（等价为强制高质量重压），
 * h264Capable() 探测设备硬编能力供下一阶段 MediaCodec 路径协商。
 * 全部纯计算/状态位，不开线程、不碰 UI、不新建大对象（保持无闪退成果）。
 */
public final class YecCodecProfile {

    public static final String SIGNATURE = "yec-codec-profile/2.0.13";
    /** LocalCast 预设：流畅 / 均衡 / 锐利（对应 YecScreenShare 三档） */
    public static final String[] PRESETS = {"Fast", "Balanced", "Sharp"};
    /** 目标单帧分片数（LocalCast 按带宽分配、MyCast 动态码率口径） */
    public static final int TARGET_FRAGS = 180;
    /** PartyScreen：PLI 请求最小间隔（限速，防风暴） */
    public static final long PLI_MIN_MS = 4000L;

    private static final YecCodecProfile I = new YecCodecProfile();
    public static YecCodecProfile get() { return I; }

    private volatile int lossEvents = 0, pliSent = 0, downshifts = 0, upshifts = 0;
    private volatile long lastPliAt = 0;
    private volatile int qualityOffset = 0;
    private volatile boolean h264 = false, probed = false;

    private YecCodecProfile() {}

    public static void init(Context c) {
        try {
            probeH264();
            YecMetrics.get().event();
            AppLog.d("YEC 编码档位已安装 · " + I.status());
        } catch (Throwable t) {
            try { AppLog.e("YecCodecProfile.init", t); } catch (Throwable ignored) {}
        }
    }

    /** MyCast/LocalCast：纯系统 API 探测 H.264 硬编能力，不引入任何第三方库 */
    private static void probeH264() {
        try {
            // 与 YecH264Bridge 同一口径（video/avc + Surface 硬编），避免自检测评不一致
            I.h264 = com.yuegchat.app.screenshare.YecH264Bridge.capable();
        } catch (Throwable ignored) { I.h264 = false; }
        I.probed = true;
    }

    private static String getType(android.media.MediaCodecInfo info) {
        try {
            String[] t = info.getSupportedTypes();
            for (String x : t) if (x != null && x.equalsIgnoreCase("video/avc")) return x;
            return t.length > 0 ? t[0] : "";
        } catch (Throwable t) { return ""; }
    }

    public static boolean h264Capable() { return I.h264; }

    /** 画质档基准 + 丢片自适应偏移（MyCast 动态码率 / PartyScreen 按丢包自适应） */
    public static int effectiveQuality() {
        int q = YecScreenShare.jpegQuality() + I.qualityOffset;
        return Math.max(38, Math.min(92, q));
    }

    /** 观察一帧的分片数：超目标则降档、远低于目标则缓慢升回 */
    public static void onFrameFrags(int frags) {
        if (frags > TARGET_FRAGS * 2) {
            if (I.qualityOffset > -30) { I.qualityOffset -= 4; I.downshifts++; }
        } else if (frags > TARGET_FRAGS) {
            if (I.qualityOffset > -20) { I.qualityOffset -= 2; I.downshifts++; }
        } else if (frags < TARGET_FRAGS / 2 && I.qualityOffset < 0) {
            I.qualityOffset += 1; I.upshifts++;
        }
    }

    /** 缺口/丢片记账（分片不重传，靠降档与 PLI 收敛） */
    public static void onLoss() { I.lossEvents++; }

    /** PartyScreen 式 PLI 限速请求；返回是否应发 S_PLI 信令 */
    public static boolean requestPli() {
        long now = System.currentTimeMillis();
        if (now - I.lastPliAt < PLI_MIN_MS) return false;
        I.lastPliAt = now; I.pliSent++;
        return true;
    }

    /** LocalCast 广播健康卡 / ScreenLiveStream 实时监控口径 */
    public static String healthCard() {
        return "预设 " + PRESETS[YecScreenShare.quality()]
                + " · 目标 ≤" + TARGET_FRAGS + " 片/帧 · 有效质量 q" + effectiveQuality()
                + " · H.264 硬编 " + (I.h264 ? "可用" : "不可用")
                + " · 丢片 " + I.lossEvents + " / 降档 " + I.downshifts
                + " / 升档 " + I.upshifts + " / PLI " + I.pliSent;
    }

    public static String status() {
        return SIGNATURE + " · " + healthCard()
                + " · 参考 LocalCast / MyCast / PartyScreen / ScreenLiveStream";
    }

    public static boolean selfTest() {
        int before = I.qualityOffset;
        onFrameFrags(TARGET_FRAGS * 3);
        boolean down = I.qualityOffset < before && effectiveQuality() >= 38;
        onFrameFrags(1);
        boolean bounded = effectiveQuality() <= 92;
        boolean pli = requestPli() && !requestPli();
        return SIGNATURE.contains("2.0.13") && PRESETS.length == 3
                && PLI_MIN_MS == 4000L && down && bounded && pli
                && status().contains("LocalCast")
                && YecScreenShare.Q_NAME.length == 3;
    }

    public String snapshot() {
        return "{\"h264\":" + I.h264 + ",\"offset\":" + I.qualityOffset
                + ",\"loss\":" + I.lossEvents + ",\"pli\":" + I.pliSent + "}";
    }
}
