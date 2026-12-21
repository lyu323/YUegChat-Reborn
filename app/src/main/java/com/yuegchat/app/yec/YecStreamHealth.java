package com.yuegchat.app.yec;

import android.content.Context;

import com.yuegchat.app.core.AppLog;

/**
 * 2.0.12 · 屏幕共享链路健康与会话状态机（YEC 第 35 组件）。
 *
 * 开源参考（GitHub 检索结论，借鉴工程实践，不引入依赖、不复制代码）：
 *  · Echoshare：心跳检测 + 断线自动恢复
 *  · DroidLink：4s 心跳、掉线秒级重连、mDNS 发现
 *  · LocalCast：广播健康卡（网络/发热/延迟/设备上限）、自动重连、暂停/恢复
 *  · PartyScreen：编码器只取最新帧、丢弃陈旧帧、PLI 限速、按丢包自适应码率
 *  · MyCast：MediaCodec 硬编、动态码率、关键帧请求、mDNS/UDP 自动发现、零第三方依赖
 *  · ScreenLiveStream：收发合一、分辨率/帧率/码率可调、实时 FPS/码率/RTT 监控
 *
 * 本组件把上述「可观测 + 状态收敛」口径落到现有 UDP 分片链路：
 * 状态机 IDLE → LIVE → STALE → ENDED，只做记账与结论，不改采集/加密/传输契约，
 * 不开线程（由既有 2s 看门狗与观看端超时分支驱动），不制造每帧主线程工作。
 */
public final class YecStreamHealth {

    public static final String SIGNATURE = "yec-stream-health/2.0.12";
    public static final int IDLE = 0, LIVE = 1, STALE = 2, ENDED = 3;

    private static final YecStreamHealth I = new YecStreamHealth();
    public static YecStreamHealth get() { return I; }

    private volatile int state = IDLE;
    private volatile long frames = 0, bytes = 0, beats = 0, stale = 0, drops = 0;
    private volatile long lastFrameAt = 0, lastBeatAt = 0, startedAt = 0;
    private volatile String note = "";

    private YecStreamHealth() {}

    public static void init(Context c) {
        try {
            I.startedAt = System.currentTimeMillis();
            YecMetrics.get().event();
            AppLog.d("YEC 链路健康已安装 · " + I.status());
        } catch (Throwable t) {
            try { AppLog.e("YecStreamHealth.init", t); } catch (Throwable ignored) {}
        }
    }

    /** 采集端每帧调用（已在采集线程，只做计数） */
    public static void onFrame(int bytesLen) {
        if (bytesLen <= 0) return;
        I.frames++; I.bytes += bytesLen;
        I.lastFrameAt = System.currentTimeMillis();
        if (I.state != ENDED) I.state = LIVE;
    }
    /** 心跳（Echoshare / DroidLink 4s 口径） */
    public static void onBeat() {
        I.beats++; I.lastBeatAt = System.currentTimeMillis();
        if (I.state == STALE) { I.state = LIVE; I.note = "心跳恢复"; }
    }
    public static void onStale() { I.stale++; I.state = STALE; I.note = "画面冻结，触发重建"; }
    public static void onDrop() { I.drops++; }

    /** 收敛：超时无帧无心跳 → ENDED（观看端据此自动收尾，不再停在旧画面） */
    public static int evaluate() {
        long now = System.currentTimeMillis();
        if (I.state == ENDED) return ENDED;
        if (I.lastFrameAt == 0 && I.lastBeatAt == 0) return I.state;
        long ref = Math.max(I.lastFrameAt, I.lastBeatAt);
        if (now - ref > YecScreenShare.REMOTE_TIMEOUT_MS) {
            I.state = ENDED;
            I.note = "会话超时收敛（心跳/帧均静默）";
            try { YecScreenShare.noteRemoteStopped(); } catch (Throwable ignored) {}
        } else if (now - ref > YecScreenShare.BEAT_MS * 2 && I.state == LIVE) {
            I.state = STALE;
            I.note = "链路静默，等待心跳或新帧";
        }
        return I.state;
    }

    /** 会话显式结束（STOP / 远端结束）：状态机收口，保留统计供报告读取 */
    public static void markEnded(String why) {
        I.state = ENDED;
        I.note = why == null ? "会话已结束" : why;
    }

    public static void reset() {
        I.state = IDLE; I.frames = 0; I.bytes = 0; I.beats = 0;
        I.stale = 0; I.drops = 0; I.lastFrameAt = 0; I.lastBeatAt = 0; I.note = "";
        I.startedAt = System.currentTimeMillis();
    }

    /** LocalCast 广播健康卡 / ScreenLiveStream 实时监控口径：FPS + 码率 + 状态 */
    public static String healthCard() {
        long dur = Math.max(1L, (System.currentTimeMillis() - I.startedAt) / 1000L);
        long fps = I.frames / dur;
        long kbps = I.bytes * 8L / 1000L / dur;
        return "链路 " + stateName() + " · 实测 " + fps + "fps / " + kbps + " kbps"
                + " · 帧 " + I.frames + " / 心跳 " + I.beats
                + " / 冻结重建 " + I.stale + " / 陈旧丢弃 " + I.drops
                + (I.note.isEmpty() ? "" : " · " + I.note);
    }

    private static String stateName() {
        switch (I.state) {
            case LIVE: return "实时";
            case STALE: return "静默";
            case ENDED: return "已结束";
            default: return "空闲";
        }
    }

    public static String status() {
        return SIGNATURE + " · IDLE/LIVE/STALE/ENDED 四态机"
                + " · " + healthCard()
                + " · 参考 Echoshare / DroidLink / LocalCast / PartyScreen / MyCast / ScreenLiveStream";
    }

    public static boolean selfTest() {
        reset();
        onFrame(1000); onBeat(); onStale(); onDrop();
        boolean mid = I.state == STALE && I.frames == 1 && I.beats == 1 && I.drops == 1;
        onBeat();
        boolean recover = I.state == LIVE && "心跳恢复".equals(I.note);
        boolean card = healthCard().contains("kbps") && status().contains("四态机");
        reset();
        return SIGNATURE.contains("2.0.12") && mid && recover && card
                && ENDED == 3 && BEAT_REF_OK();
    }

    private static boolean BEAT_REF_OK() {
        return YecScreenShare.BEAT_MS == 4000L
                && YecScreenShare.REMOTE_TIMEOUT_MS == 12000L;
    }

    public String snapshot() {
        return "{\"state\":" + I.state + ",\"frames\":" + I.frames
                + ",\"beats\":" + I.beats + ",\"stale\":" + I.stale
                + ",\"drops\":" + I.drops + "}";
    }
}
