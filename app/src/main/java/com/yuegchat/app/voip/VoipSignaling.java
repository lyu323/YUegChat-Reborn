package com.yuegchat.app.voip;

import android.content.Context;

import com.yuegchat.app.core.RustCore;
import com.yuegchat.app.net.TransportHub;
import com.yuegchat.app.utils.SessionManager;

/**
 * VoIP 呼叫信令（1.0.32）。
 * 不另起服务器：复用 TransportHub 已有的多通道投递（局域网 UDP / 蓝牙 / TCP 客户端 / 可选 HTTP），
 * 信令文本走 Envelope 的 payload，由 TransportHub.onRaw 统一拦截后交给 VoipManager，
 * 不落聊天库、不弹消息通知、不进离线队列语义（呼叫是实时动作，补发无意义）。
 *
 * 格式：YUEGVOIP1:TYPE|callId|from|to|extra
 * extra 目前是 "ip:port"（音频 UDP 地址候选），相当于极简 ICE candidate 交换。
 */
public final class VoipSignaling {

    public static final String PREFIX = "YUEGVOIP1:";
    // 1.0.45：改用独立 UDP 端口，不再与 LocalNetworkServer.HTTP_PORT(47832) 同号
    public static final int AUDIO_PORT = 47836;
    /** 1.0.54：视频帧走独立 UDP 端口，不与音频(47836)/HTTP(47832) 冲突 */
    public static final int VIDEO_PORT = 47837;
    public static final long RING_TIMEOUT_MS = 30000L;

    public static final String INVITE = "INVITE", RINGING = "RINGING", ACCEPT = "ACCEPT",
            REJECT = "REJECT", HANGUP = "HANGUP", BUSY = "BUSY",
            /** 1.0.55：通话中双向心跳，一端进程死亡后另一端能自动收尾 */
            TICK = "TICK",
            /** 2.0.4：通话质量/编码能力协商（不落库、不通知、不补投） */
            CTRL = "CTRL";
    public static final long TICK_MS = 4000L, TICK_LOST_MS = 12000L;

    /** 分帧用竖线字段，内容里不允许出现 |（IP/端口/账号都不会含） */
    public static String build(String type, String callId, String from, String to, String extra) {
        return PREFIX + type + "|" + callId + "|" + from + "|" + to + "|" + (extra == null ? "" : extra);
    }

    /**
     * 1.0.53：extra 再增第 4 段「通话形态」：;A=语音 / ;V=视频。
     * 旧版主叫把 video 存在本机变量里却不随 INVITE 发出，被叫永远按语音来电渲染，
     * 于是「点视频通话，对方收到的还是加密语音通话页」（图一异常的核心）。
     *
     * 1.0.45：extra 从「ip:port」扩展为「ip:port;X25519公钥hex」。
     * 用 ; 而非 | 是因为信令本身以 | 分帧。公钥随呼叫信令交换，对端
     * 用 X25519 派生同一会话密钥，通话无需事先手工导入密钥 ——
     * 这是真机「加密通话没有声音」最常见的根因（无共享密钥 → 音频不启动）。
     */
    public static String extraOf(String host, int port, String pubHex) {
        return extraOf(host, port, pubHex, "A");
    }

    /** 1.0.53：;A=语音 / ;V=视频，随 INVITE / ACCEPT 一起交换，两端形态一致 */
    public static String extraOf(String host, int port, String pubHex, String mode) {
        return extraOf(host, port, pubHex, mode, VIDEO_PORT);
    }

    /** 1.0.54：第 5 段带视频 UDP 端口，双方可用不同端口而不冲突 */
    public static String extraOf(String host, int port, String pubHex, String mode, int videoPort) {
        return (host == null ? "" : host) + ":" + port + ";" + (pubHex == null ? "" : pubHex)
                + ";" + ("V".equals(mode) ? "V" : "A")
                + ";" + (videoPort > 0 ? videoPort : VIDEO_PORT);
    }

    /** 返回 [ip, port, pubHex, mode, videoPort]；任何字段异常都不抛异常，旧码全兼容 */
    public static String[] splitExtra(String extra) {
        String[] out = {"", "", "", "A", String.valueOf(VIDEO_PORT)};
        if (extra == null || extra.isEmpty()) return out;
        try {
            String[] parts = extra.split(";", -1);
            String addr = parts[0];
            if (parts.length > 1) out[2] = parts[1];
            if (parts.length > 2 && "V".equals(parts[2])) out[3] = "V";
            if (parts.length > 3 && !parts[3].isEmpty()) out[4] = parts[3];
            int k = addr.lastIndexOf(':');
            if (k > 0) { out[0] = addr.substring(0, k); out[1] = addr.substring(k + 1); }
            else out[0] = addr;
        } catch (Throwable ignored) {}
        return out;
    }

    /** 自检用纯判据：形态/端口往返 + 旧 3/4 段码兼容 */
    public static boolean selfTest() {
        String[] v = splitExtra(extraOf("192.168.1.9", AUDIO_PORT, "abcd", "V"));
        String[] a = splitExtra(extraOf("192.168.1.9", AUDIO_PORT, "abcd"));
        String[] old3 = splitExtra("192.168.1.9:47836;abcd");
        String[] old4 = splitExtra("192.168.1.9:47836;abcd;A");
        return "V".equals(v[3]) && "A".equals(a[3]) && "A".equals(old3[3])
                && CTRL.equals("CTRL") && com.yuegchat.app.voip.VoipControl.selfTest()
                && "A".equals(old4[3])
                && String.valueOf(VIDEO_PORT).equals(v[4])
                && String.valueOf(VIDEO_PORT).equals(old3[4])
                && "192.168.1.9".equals(v[0]) && "47836".equals(v[1])
                && "abcd".equals(v[2]);
    }

    public static boolean isSignal(String payload) {
        return payload != null && payload.startsWith(PREFIX);
    }

    public static String[] parse(String payload) {
        if (!isSignal(payload)) return null;
        String[] f = payload.substring(PREFIX.length()).split("\\|", -1);
        return f.length >= 5 ? f : null;
    }

    public static void send(Context c, String to, String type, String callId, String extra) {
        if (c == null || to == null || to.isEmpty()) return;
        String me = SessionManager.getInstance(c).getAccountId();
        String payload = build(type, callId, me, to, extra);
        try { TransportHub.deliver(c.getApplicationContext(), to, "", payload); }
        catch (Throwable t) { com.yuegchat.app.core.AppLog.e("VoipSignaling.send", t); }
    }

    public static String newCallId() {
        try { return "VC" + RustCore.newMsgId(); }
        catch (Throwable t) { return "VC" + System.currentTimeMillis(); }
    }

    private VoipSignaling() {}
}
