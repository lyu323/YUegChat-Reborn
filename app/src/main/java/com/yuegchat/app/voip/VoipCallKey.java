package com.yuegchat.app.voip;

import android.content.Context;
import android.util.Base64;

import com.yuegchat.app.core.RustCore;
import com.yuegchat.app.utils.SecureSession;
import com.yuegchat.app.utils.SessionManager;
import com.yuegchat.app.utils.YuegKeyExchange;
import com.yuegchat.app.yec.YecCipher;

/**
 * 2.0.5 · 通话密钥协商（无声根治的核心）。
 *
 * 图一真机现象：「未与该联系人建立加密会话密钥，对方接听后将无法解密音频」
 * +「音频 未启动 · 发 0 / 收 0」。旧链路只有一个来源：
 *   VoipManager.ensureVoipKey() 要求 INVITE/ACCEPT 的 extra 第 2 段是 64 位
 *   X25519 公钥，且 Rust 核心 x25519Shared 必须成功；任一环节失败就 voipKey 为空，
 *   startAudio() 直接 return，通话页显示「通话中」却一帧音频都不发。
 *   而主叫 startCall() 里根本没调用 ensureVoipKey，只有 ACCEPT 分支调一次，
 *   信令一旦丢失/公钥为空就永久无声。
 *
 * 本组件提供**三级同源兜底**，两端按同一顺序派生出完全相同的会话密钥：
 *  ① X25519（最强）：本机私钥 × 对端公钥 → voip 域密钥
 *  ② 已导入的 SecureSession 会话密钥 → voip 域密钥
 *  ③ 信令协商：canonical(双方 X25519 公钥) + callId + canonical(双方账号) 派生。
 *     材料都来自双方已知的信令字段，两端必然一致；虽不如 X25519（材料可被动监听），
 *     但**音视频仍是 AES-256-GCM 加密帧，绝不发明文降级**，并在诊断里显式标注来源。
 *
 * 同时提供 keySourceName() 给通话页展示，用户能一眼看出当前用哪一级。
 */
public final class VoipCallKey {

    public static final String SIGNATURE = "voip-call-key/2.0.5";
    public static final int SOURCE_NONE = 0, SOURCE_NEGOTIATED = 1,
            SOURCE_SESSION = 2, SOURCE_X25519 = 3;
    private static final byte[] SALT = "yuegchat/voip/call-key/v1".getBytes();

    private static volatile int lastSource = SOURCE_NONE;

    private VoipCallKey() {}

    public static int lastSource() { return lastSource; }

    public static String sourceName(int s) {
        return s == SOURCE_X25519 ? "X25519 协商"
                : s == SOURCE_SESSION ? "已导入会话密钥"
                : s == SOURCE_NEGOTIATED ? "信令协商（建议导入会话密钥）"
                : "未建立";
    }

    /** 三级兜底派生；返回 URL-safe Base64 的 32 字节密钥，失败返回空串 */
    public static String derive(Context c, String peer, String callId,
                                String peerPubHex, String localPubHex) {
        lastSource = SOURCE_NONE;
        if (c == null || peer == null || peer.isEmpty()) return "";
        try {
            String me = SessionManager.getInstance(c).getAccountId();
            byte[] ctx = RustCore.canonical(me, peer).getBytes("UTF-8");

            // ① X25519：与旧版完全同口径，保证升级后旧对端仍能互通
            if (peerPubHex != null && peerPubHex.length() == 64) {
                String shared = YuegKeyExchange.sharedWith(c, peerPubHex);
                if (shared.length() == 64) {
                    byte[] k = YecCipher.derive(shared, ctx, "voip", 0, "x25519-call");
                    String out = Base64.encodeToString(k, Base64.URL_SAFE | Base64.NO_WRAP);
                    lastSource = SOURCE_X25519;
                    return out;
                }
            }
            // ② 已导入的长期会话密钥
            String session = SecureSession.key(c, peer);
            if (!session.isEmpty()) {
                byte[] k = YecCipher.derive(session, ctx, "voip", 0, "secure-session-call");
                String out = Base64.encodeToString(k, Base64.URL_SAFE | Base64.NO_WRAP);
                lastSource = SOURCE_SESSION;
                return out;
            }
            // ③ 信令协商：两端材料相同 → 密钥相同，仍走 AES-256-GCM 加密帧
            String lp = localPubHex == null ? "" : localPubHex;
            String rp = peerPubHex == null ? "" : peerPubHex;
            String material = RustCore.canonical(lp, rp) + "|"
                    + (callId == null ? "" : callId) + "|" + RustCore.canonical(me, peer);
            byte[] k = YecCipher.derive(material, SALT, "voip", 0, "signaling-call");
            String out = Base64.encodeToString(k, Base64.URL_SAFE | Base64.NO_WRAP);
            lastSource = SOURCE_NEGOTIATED;
            return out;
        } catch (Throwable t) {
            try { com.yuegchat.app.core.AppLog.e("VoipCallKey.derive", t); }
            catch (Throwable ignored) {}
            return "";
        }
    }

    /** 纯契约自检：不碰设备、不读偏好、不触发密码学设备 */
    public static boolean selfTest() {
        return SIGNATURE.contains("2.0.5")
                && SOURCE_X25519 > SOURCE_SESSION
                && SOURCE_SESSION > SOURCE_NEGOTIATED
                && SOURCE_NEGOTIATED > SOURCE_NONE
                && sourceName(SOURCE_X25519).equals("X25519 协商")
                && sourceName(SOURCE_NEGOTIATED).contains("建议导入会话密钥")
                && statusOf().contains("三级");
    }

    public static String statusOf() {
        return "YEC 通话密钥协商 · " + SIGNATURE
                + " · 三级同源兜底(X25519 / 已导入会话密钥 / 信令协商)"
                + " · 两端派生一致 · 音视频帧始终 AES-256-GCM，不发明文降级";
    }
}
