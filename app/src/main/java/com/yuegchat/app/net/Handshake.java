package com.yuegchat.app.net;

import android.content.Context;

import com.yuegchat.app.core.AppLog;
import com.yuegchat.app.net.Envelope;
import com.yuegchat.app.utils.SecureSession;
import com.yuegchat.app.utils.SessionManager;

/**
 * 会话密钥协商层：修复「加密通话没有密钥协商、只能手动导入密钥」的缺陷。
 * 流程：A 生成本机会话密钥 → 发 key_offer（可被扫码或经近场/联网通道投递）
 * → B 导入并校验指纹 → 回 key_ack → 双方按对端持同一密钥收发 SECURE2 认证密文。
 * 不引入服务端：offer/ack 只是可复制、可扫码、可经现有通道投递的文本。
 */
public final class Handshake {
    private Handshake() {}

    /** A 侧：为对端生成/复用会话密钥，产生协商邀请文本 */
    public static String offer(Context c, String peer) {
        try {
            String k = SecureSession.key(c, peer);
            if (k.isEmpty()) k = SecureSession.generate(c, peer);
            String payload = "YUEGSEC:" + SessionManager.getInstance(c).getAccountId() + ":" + k;
            return Envelope.control(c, Envelope.T_KEY_OFFER, payload).encode();
        } catch (Throwable t) { AppLog.e("Handshake.offer", t); return ""; }
    }

    /** B 侧：解析协商邀请，导入密钥并返回对端账号；失败返回 null */
    public static String accept(Context c, String text) {
        try {
            Env e = unpack(text);
            String p = e.payload;
            if (!p.startsWith("YUEGSEC:")) return null;
            String[] parts = p.split(":", 3);
            if (parts.length < 3) return null;
            String from = parts[1], key = parts[2];
            String got = SecureSession.importKeyEx(c, from, key);
            return got == null ? null : got;
        } catch (Throwable t) { AppLog.e("Handshake.accept", t); return null; }
    }

    /** B 侧确认包：带指纹便于 A 侧人工核对 */
    public static String ack(Context c, String peer) {
        try {
            String k = SecureSession.key(c, peer);
            if (k.isEmpty()) return "";
            return Envelope.control(c, Envelope.T_KEY_ACK,
                    "YUEGACK:" + SessionManager.getInstance(c).getAccountId()
                            + ":" + SecureSession.fingerprint(k)).encode();
        } catch (Throwable t) { AppLog.e("Handshake.ack", t); return ""; }
    }

    public static String ackInfo(String text) {
        try {
            Env e = unpack(text);
            String[] parts = e.payload.split(":", 3);
            return parts.length >= 3 ? "对端 " + parts[1] + " 已确认，指纹 " + parts[2] : "";
        } catch (Throwable t) { return ""; }
    }

    public static boolean isOffer(String text) { return type(text).equals(Envelope.T_KEY_OFFER); }
    public static boolean isAck(String text) { return type(text).equals(Envelope.T_KEY_ACK); }

    public static String type(String text) {
        Envelope e = Envelope.parse(text);
        return e == null ? "" : e.type;
    }

    private static Env unpack(String text) {
        Envelope e = Envelope.parse(text);
        Env r = new Env();
        if (e != null) { r.type = e.type; r.payload = e.payload; r.msgId = e.msgId; }
        else { r.type = ""; r.payload = text == null ? "" : text; }
        return r;
    }

    static final class Env { String type, payload, msgId; }
}
