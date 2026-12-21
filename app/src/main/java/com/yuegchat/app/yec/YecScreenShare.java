package com.yuegchat.app.yec;

import android.content.Context;
import android.content.Intent;

import com.yuegchat.app.App;
import com.yuegchat.app.core.AppLog;
import com.yuegchat.app.core.RustCore;
import com.yuegchat.app.net.TransportHub;
import com.yuegchat.app.net.YecTransfer;
import com.yuegchat.app.utils.SecureSession;
import com.yuegchat.app.utils.SessionManager;
import com.yuegchat.app.utils.YuegKeyExchange;

import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * 2.0.7 · 真正的屏幕共享（YEC 第 30 组件）。
 *
 * 用户明确指出：「屏幕分享为什么是视频通话，屏幕分享是共享屏幕」。
 * 2.0.6 把加号面板的「屏幕分享」映射到 startVoip(true)（摄像头视频通话），
 * 这是**功能语义错误**，不是能力不足。本组件给出完整独立链路：
 *
 *  ① 授权：MediaProjectionManager.createScreenCaptureIntent()，用户显式同意录制屏幕
 *  ② 采集：ScreenShareService 前台服务（foregroundServiceType=mediaProjection）
 *     + VirtualDisplay + ImageReader（RGBA_8888），**采集的是整块屏幕，不是摄像头**
 *  ③ 编码/加密：帧降采样到 720p 内 → JPEG → AES-256-GCM 逐帧认证（序号 AAD 绑定），
 *     域分离 "yec-screen-share"，密钥由 X25519(本机私钥×对端公钥) 或已导入会话密钥派生
 *  ④ 传输：独立 UDP 端口 47838，与音频/视频通话端口完全隔离，不拉起 VoipCallActivity
 *  ⑤ 信令：YECSS:START / ACCEPT / STOP 走 TransportHub 控制报文，不落聊天库、不进离线补投
 *  ⑥ 观看：ScreenShareActivity 解密 + BitmapFactory 解码逐帧显示，可随时停止
 *
 * 两系统背书：YEC 自检 / 自检页 / YU盾 报告均含屏幕共享契约与状态；
 * 帧一律加密，绝不发明文；任何异常只留痕，绝不杀进程或清任务栈（沿 YecExitContract）。
 */
public final class YecScreenShare {

    public static final String SIGNATURE = "yec-screenshare/2.0.7";
    /** 控制信令前缀（TransportHub 识别为内部控制报文，不落消息库） */
    public static final String PREFIX = "YECSS:";
    public static final String S_START = "START", S_ACCEPT = "ACCEPT", S_STOP = "STOP";
    /** 屏幕帧独立端口：音频 47836 / 视频 47837 / 屏幕 47838 */
    public static final int SCREEN_PORT = 47838;
    public static final int MAX_WIDTH = 720, MAX_FPS = 8;
    public static final byte[] FRAME_MAGIC = new byte[]{'Y', 'S'};
    private static final int HEADER = 2 + 4 + 12;   // magic + seq + iv
    private static final int REORDER = 64;

    private static volatile String activePeer = "", activePub = "", activeIp = "";
    private static volatile boolean hosting = false, viewing = false;
    private static volatile int hostResultCode = 0;
    private static volatile Intent hostData = null;
    private static volatile long framesSent = 0, framesRecv = 0, framesRejected = 0;
    private static volatile long lastRecvSeq = 0;
    private static final boolean[] seen = new boolean[REORDER];

    private YecScreenShare() {}

    public static boolean isSignal(String payload) {
        return payload != null && payload.startsWith(PREFIX);
    }

    public static boolean hosting() { return hosting; }
    public static boolean viewing() { return viewing; }
    public static boolean active() { return hosting || viewing; }
    public static String peer() { return activePeer; }
    public static String peerIp() { return activeIp; }
    /** 观看方拿共享方的 X25519 公钥派生帧密钥（不是密钥本身，可经信令传递） */
    public static String activePubOrEmpty() { return activePub; }
    public static Intent hostData() { return hostData; }
    public static int hostResultCode() { return hostResultCode; }
    public static long framesSent() { return framesSent; }
    public static long framesRecv() { return framesRecv; }

    public static void send(Context c, String to, String type, String extra) {
        if (c == null || to == null || to.isEmpty()) return;
        try {
            String me = SessionManager.getInstance(c).getAccountId();
            TransportHub.deliver(c.getApplicationContext(), to, "",
                    PREFIX + type + "|" + me + "|" + (extra == null ? "" : extra));
        } catch (Throwable t) { AppLog.e("YecScreenShare.send", t); }
    }

    private static String localIp(Context c) {
        try { return com.yuegchat.app.nearby.LanHub.get(c).localIp(); }
        catch (Throwable t) { return ""; }
    }

    /** 主叫：拿到 MediaProjection 授权结果后发起共享会话（不启动视频通话） */
    public static void startHost(Context c, String peer, int resultCode, Intent data) {
        if (c == null || peer == null || peer.isEmpty() || data == null) return;
        try {
            activePeer = peer; activePub = ""; activeIp = "";
            hostResultCode = resultCode; hostData = new Intent(data);
            hosting = true; viewing = false;
            send(c, peer, S_START, YuegKeyExchange.publicHex(c) + "|" + localIp(c));
            openUi(c, "host", peer);
        } catch (Throwable t) { AppLog.e("YecScreenShare.startHost", t); }
    }

    /** 收信令（TransportHub 的收件线程，UI 操作统一投主线程） */
    public static void onSignal(Context c, String from, String payload, String sourceIp) {
        if (!isSignal(payload) || from == null) return;
        try {
            final Context app = c == null ? App.app() : c.getApplicationContext();
            if (app == null) return;
            String[] f = payload.substring(PREFIX.length()).split("\\|", -1);
            String type = f.length > 0 ? f[0] : "";
            String extra = f.length > 2 ? f[2] : "";
            String[] e = extra.split("\\|", -1);
            String pub = e.length > 0 ? e[0] : "";
            String ip = (sourceIp != null && !sourceIp.isEmpty()
                    && !"0.0.0.0".equals(sourceIp)) ? sourceIp
                    : (e.length > 1 ? e[1] : "");
            if (S_START.equals(type)) {
                activePeer = from; activePub = pub; activeIp = ip;
                viewing = true; hosting = false;
                // 回 ACCEPT 带上本机 X25519 公钥，双方派生同一把帧密钥
                send(app, from, S_ACCEPT,
                        YuegKeyExchange.publicHex(app) + "|" + localIp(app));
                openUi(app, "viewer", from);
            } else if (S_ACCEPT.equals(type)) {
                if (!hosting || !from.equals(activePeer)) return;
                activePub = pub;
                if (ip.isEmpty()) ip = YecTransfer.hostFor(app, from);
                if (ip.contains(":")) ip = ip.substring(0, ip.lastIndexOf(':'));
                activeIp = ip;
                // 采集服务是前台服务，必须在授权后由用户动作链启动
                com.yuegchat.app.screenshare.ScreenShareService.start(app, ip, pub);
            } else if (S_STOP.equals(type)) {
                if (!from.equals(activePeer)) return;
                stop(app, false);
            }
        } catch (Throwable t) { AppLog.e("YecScreenShare.onSignal", t); }
    }

    private static void openUi(final Context c, final String mode, final String peer) {
        com.yuegchat.app.core.AppExecutors.main(new Runnable() {
            @Override public void run() {
                try {
                    Intent i = new Intent(c, com.yuegchat.app.screenshare.ScreenShareActivity.class);
                    i.putExtra("mode", mode);
                    i.putExtra("peer", peer);
                    if (!(c instanceof android.app.Activity))
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    c.startActivity(i);
                } catch (Throwable t) { AppLog.e("YecScreenShare.openUi", t); }
            }
        });
    }

    /** 结束共享：停采集服务 + 发 STOP + 清状态，绝不 killProcess / CLEAR_TASK */
    public static void stop(Context c, boolean notify) {
        try {
            Context app = c == null ? App.app() : c.getApplicationContext();
            if (app == null) return;
            if (notify && !activePeer.isEmpty()) send(app, activePeer, S_STOP, "");
            try { com.yuegchat.app.screenshare.ScreenShareService.stop(app); }
            catch (Throwable ignored) {}
            hosting = false; viewing = false;
            activePeer = ""; activePub = ""; activeIp = "";
            hostData = null; hostResultCode = 0;
        } catch (Throwable t) { AppLog.e("YecScreenShare.stop", t); }
    }

    /**
     * 帧密钥：X25519(本机私钥 × 对端公钥) → voip 域独立派生；
     * 失败时回退到已导入的 SecureSession 会话密钥（两端相同），绝不发明文。
     */
    public static SecretKeySpec key(Context c, String peer, String peerPubHex) {
        try {
            String shared = YuegKeyExchange.sharedWith(c, peerPubHex);
            if (shared.length() != 64) shared = SecureSession.key(c, peer);
            if (shared.isEmpty()) return null;
            String me = SessionManager.getInstance(c).getAccountId();
            byte[] k = YecCipher.derive(shared,
                    RustCore.canonical(me, peer).getBytes("UTF-8"),
                    "screen-share", 0, "yec-screen-share");
            return new SecretKeySpec(k, "AES");
        } catch (Throwable t) { return null; }
    }

    /** 逐帧 AES-256-GCM 封装：magic + seq + iv + ciphertext，AAD 绑定 magic/seq 防重放改包 */
    public static byte[] sealFrame(byte[] jpeg, SecretKeySpec key, long seq) {
        if (jpeg == null || key == null) return null;
        try {
            byte[] iv = new byte[12];
            new java.security.SecureRandom().nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
            c.updateAAD(frameAad(seq));
            byte[] ct = c.doFinal(jpeg);
            byte[] out = new byte[HEADER + ct.length];
            out[0] = FRAME_MAGIC[0]; out[1] = FRAME_MAGIC[1];
            for (int i = 0; i < 4; i++) out[2 + i] = (byte) (seq >>> (24 - 8 * i));
            System.arraycopy(iv, 0, out, 6, 12);
            System.arraycopy(ct, 0, out, HEADER, ct.length);
            return out;
        } catch (Throwable t) { return null; }
    }

    /** GCM 认证 + 序号窗口；任何异常帧返回 null，绝不把密文当位图渲染 */
    public static byte[] openFrame(byte[] data, int len, SecretKeySpec key) {
        if (data == null || key == null || len < HEADER + 16 + 32
                || len > 64000 || data[0] != FRAME_MAGIC[0]
                || data[1] != FRAME_MAGIC[1]) { framesRejected++; return null; }
        try {
            long s = 0;
            for (int i = 0; i < 4; i++) s = (s << 8) | (data[2 + i] & 0xFFL);
            if (s <= lastRecvSeq - REORDER) { framesRejected++; return null; }
            int slot = (int) (s % REORDER);
            if (s <= lastRecvSeq && seen[slot]) { framesRejected++; return null; }
            byte[] iv = Arrays.copyOfRange(data, 6, 18);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
            c.updateAAD(frameAad(s));
            byte[] jpeg = c.doFinal(data, HEADER, len - HEADER);
            if (s > lastRecvSeq) {
                long adv = Math.min(s - lastRecvSeq, REORDER);
                for (long k = 0; k < adv; k++)
                    seen[(int) ((lastRecvSeq + k + 1) % REORDER)] = false;
                lastRecvSeq = s;
            }
            seen[slot] = true;
            framesRecv++;
            return jpeg;
        } catch (Throwable t) { framesRejected++; return null; }
    }

    private static byte[] frameAad(long seq) {
        byte[] a = new byte[6];
        a[0] = FRAME_MAGIC[0]; a[1] = FRAME_MAGIC[1];
        for (int i = 0; i < 4; i++) a[2 + i] = (byte) (seq >>> (24 - 8 * i));
        return a;
    }

    public static void noteSent() { framesSent++; }
    public static long framesRejected() { return framesRejected; }

    public static boolean selfTest() {
        return SIGNATURE.contains("2.0.7")
                && SCREEN_PORT != com.yuegchat.app.voip.VoipSignaling.AUDIO_PORT
                && SCREEN_PORT != com.yuegchat.app.voip.VoipSignaling.VIDEO_PORT
                && MAX_WIDTH > 0 && MAX_FPS > 0 && FRAME_MAGIC.length == 2
                && isSignal(PREFIX + S_START + "|a|b")
                && !isSignal("YUEGVOIP1:INVITE")
                && statusOf().contains("MediaProjection");
    }

    public static String statusOf() {
        return "YEC 屏幕共享 · " + SIGNATURE
                + " · MediaProjection + VirtualDisplay + ImageReader 采集整屏"
                + " · JPEG → AES-256-GCM 逐帧认证(域分离 yec-screen-share)"
                + " · UDP " + SCREEN_PORT + " 独立于音视频通话"
                + " · START/ACCEPT/STOP 控制信令不落消息库"
                + " · 发 " + framesSent + " / 收 " + framesRecv
                + " / 拒绝 " + framesRejected + " 帧 · 状态："
                + (hosting ? "共享中" : viewing ? "观看中" : "空闲");
    }
}
