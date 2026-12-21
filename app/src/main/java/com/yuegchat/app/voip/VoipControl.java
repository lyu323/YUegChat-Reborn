package com.yuegchat.app.voip;

/**
 * 2.0.4 · 通话质量协商控制面（YEC 域）。
 *
 * 用户现象：「别人看我的视频是高清的很清楚，但是我看别人的画面非常模糊」。
 * 根因是 2.0.3 的画质档位**只作用于本机采集/发送**：我切「超清」后
 * 自己发出去的码流清晰（对端看我清楚），但对端仍在用它的默认档发低清码流，
 * 我这边收到的自然糊。档位没有随信令/控制面交换，双方各自为政。
 *
 * 本类提供轻量、不落库、不弹通知的控制报文，复用 VoipSignaling 的 TICK/CTRL
 * 通道（TransportHub 多通道投递）：
 *   extra = "Q:<画质档>;C:<编码>;R:<规则版本>"
 *   · Q：本机期望对端采用的发送档（0流畅 1高清 2超清 3自适应）
 *   · C：本机支持的编码（JPEG 逐帧 / H264 MediaCodec）
 *   · R：协商规则版本，旧版本对端收到未知字段自动忽略
 *
 * 收到对端 CTRL 后，本机把 Q 应用到自己的采集档位（即"对端想看什么画质"），
 * 双方都支持 H264 时协商启用 H264 编码链路，否则回落 JPEG 逐帧认证。
 */
public final class VoipControl {

    public static final String SIGNATURE = "voip-control/2.0.4";
    public static final int CODEC_JPEG = 0, CODEC_H264 = 1;
    /** 与 VoipVideoEngine.QUALITY_* 同口径 */
    public static final int Q_SMOOTH = 0, Q_HD = 1, Q_ULTRA = 2, Q_AUTO = 3;

    private VoipControl() {}

    public static String codecName(int c) { return c == CODEC_H264 ? "H264" : "JPEG"; }

    public static String encode(int quality, int codec) {
        return "Q:" + clampQ(quality) + ";C:" + (codec == CODEC_H264 ? CODEC_H264 : CODEC_JPEG)
                + ";R:" + SIGNATURE;
    }

    /** 返回 [quality, codec, ruleKnown]；任何异常都回落到保守值，绝不抛 */
    public static int[] parse(String extra) {
        int[] out = {Q_HD, CODEC_JPEG, 0};
        if (extra == null || extra.isEmpty()) return out;
        try {
            String[] seg = extra.split(";", -1);
            for (String p : seg) {
                if (p.startsWith("Q:")) out[0] = clampQ(parseInt(p.substring(2), Q_HD));
                else if (p.startsWith("C:")) {
                    int c = parseInt(p.substring(2), CODEC_JPEG);
                    out[1] = c == CODEC_H264 ? CODEC_H264 : CODEC_JPEG;
                } else if (p.startsWith("R:")) {
                    out[2] = SIGNATURE.equals(p.substring(2)) ? 1 : 0;
                }
            }
        } catch (Throwable ignored) {}
        return out;
    }

    private static int parseInt(String s, int def) {
        try { return Integer.parseInt(s.trim()); } catch (Throwable t) { return def; }
    }
    private static int clampQ(int q) { return q < Q_SMOOTH || q > Q_AUTO ? Q_HD : q; }

    /** 双方能力协商：本机与对端都声明 H264 且本机 MediaCodec 可用才启用 */
    public static int negotiate(int localCodec, int peerCodec, boolean h264Available) {
        return localCodec == CODEC_H264 && peerCodec == CODEC_H264 && h264Available
                ? CODEC_H264 : CODEC_JPEG;
    }

    public static boolean selfTest() {
        String e = encode(Q_ULTRA, CODEC_H264);
        int[] p = parse(e);
        int[] old = parse("");
        int[] bad = parse("Q:99;C:7;R:unknown");
        return SIGNATURE.contains("2.0.4")
                && p[0] == Q_ULTRA && p[1] == CODEC_H264 && p[2] == 1
                && old[0] == Q_HD && old[1] == CODEC_JPEG
                && bad[0] == Q_HD && bad[1] == CODEC_JPEG && bad[2] == 0
                && negotiate(CODEC_H264, CODEC_H264, true) == CODEC_H264
                && negotiate(CODEC_H264, CODEC_JPEG, true) == CODEC_JPEG
                && negotiate(CODEC_H264, CODEC_H264, false) == CODEC_JPEG
                && codecName(CODEC_H264).equals("H264");
    }

    public static String statusOf() {
        return "YEC 通话质量协商 · " + SIGNATURE
                + " · 双端画质档位同步 + H264/JPEG 能力协商 · 不落库/不通知/不补投";
    }
}
