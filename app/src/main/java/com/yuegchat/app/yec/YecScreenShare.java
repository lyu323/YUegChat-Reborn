package com.yuegchat.app.yec;

import android.content.Context;
import android.content.Intent;

import com.yuegchat.app.App;
import com.yuegchat.app.core.AppExecutors;
import com.yuegchat.app.core.AppLog;
import com.yuegchat.app.core.RustCore;
import com.yuegchat.app.net.TransportHub;
import com.yuegchat.app.net.YecTransfer;
import com.yuegchat.app.utils.SecureSession;
import com.yuegchat.app.utils.SessionManager;
import com.yuegchat.app.utils.YuegKeyExchange;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * 2.0.9 · 微信/QQ 式屏幕共享总控（YEC 第 30 组件，重写版）。
 *
 * 2.0.7 的问题是「授权链路对了，但一帧都发不出去」：
 *  ① 采集前台服务由 ACCEPT 信令（网络收件线程）拉起，App 此刻可能不在前台，
 *     Android 12+ 抛 ForegroundServiceStartNotAllowedException，被静默吞掉 → 已发送 0 帧
 *  ② 整帧 JPEG 直接一个 UDP 包发，超过观看端 64000 上限 / IP 分片丢失 → 观看端黑屏
 *  ③ 每帧 new SecureRandom() 取熵，8fps 持续消耗，是 30~60s 卡顿/被回收的 Hidden 源
 *
 * 本版（对齐微信/QQ 的「能看屏幕 + 能同时说话」）：
 *  · 授权结果回来时**立即由前台 Activity 启动 FGS**，不等对端 ACCEPT，彻底绕开后台启动限制
 *  · Service 先 startForeground 就绪，ACCEPT 到达后再用 startService(SESSION) 送入对端地址开采集
 *  · 加密帧**分片**（每片 ≤ 1100B）规避 MTU/IP 分片丢失，观看端按帧号重组后 GCM 认证
 *  · 新增伴随语音链路：ScreenShareAudio 在独立端口 47839 双向收发加密 PCM 20ms 帧
 *  · 全链路诊断 diagnosis()：服务状态/密钥/帧数/分片/音频，UI 直接显示失败原因而非黑屏
 */
public final class YecScreenShare {

    public static final String SIGNATURE = "yec-screenshare/2.0.13";
    /** 控制信令前缀（TransportHub 识别为内部控制报文，不落消息库） */
    public static final String PREFIX = "YECSS:";
    public static final String S_START = "START", S_ACCEPT = "ACCEPT", S_STOP = "STOP",
            S_QUALITY = "QUALITY", S_BEAT = "BEAT", S_PLI = "PLI";
    /** 屏幕帧 47838 / 伴随语音 47839；音频通话 47836、视频通话 47837 */
    public static final int SCREEN_PORT = 47838, VOICE_PORT = 47839;
    /** 2.0.10：完整画面 + 12fps 实时（原 8fps 且 ROM 镜像冻结无检测） */
    public static final int MAX_WIDTH = 720, MAX_FPS = 12;
    /** 连续 N 帧画面摘要完全相同 → 判定 VirtualDisplay 镜像冻结并自动重建 */
    public static final int STALE_LIMIT = 24;
    /**
     * 2.0.11 画质档（借鉴 Lumen 硬编 + 丢弃陈旧帧 / LAN-Meeting 按需观看思路）：
     * 流畅 720p q62、高清 960p q82（默认）、超清 1080p q88。
     * 每档绑定采集宽度、JPEG 质量、帧率与分片预算，弱链路只降档不堆积陈旧帧。
     */
    public static final int Q_SMOOTH = 0, Q_HD = 1, Q_ULTRA = 2;
    private static volatile int quality = Q_HD;
    public static final int[] Q_WIDTH = {720, 960, 1080};
    public static final int[] Q_JPEG = {62, 82, 88};
    public static final int[] Q_FPS = {12, 12, 10};
    public static final String[] Q_NAME = {"流畅", "高清", "超清"};
    /** 分片：片头 24B + 载荷 ≤ 1100B，远低于以太网 MTU，绝不触发 IP 分片 */
    public static final int FRAG_PAYLOAD = 1100, FRAG_HEADER = 24;
    public static final int MAX_FRAME = 512000;
    public static final byte[] FRAME_MAGIC = new byte[]{'Y', 'S'};
    private static final int HEADER = 2 + 4 + 12;   // magic + seq + iv
    private static final int REORDER = 64;
    /** 2.0.9：全局复用熵源，杜绝每帧 new SecureRandom 阻塞 */
    private static final java.security.SecureRandom RND = new java.security.SecureRandom();

    private static volatile String activePeer = "", activePub = "", activeIp = "";
    private static volatile boolean hosting = false, viewing = false, sessionReady = false;
    private static volatile int hostResultCode = 0;
    private static volatile Intent hostData = null;
    private static volatile long framesSent = 0, framesRecv = 0, framesRejected = 0;
    private static volatile long fragsSent = 0, fragsRecv = 0, audioFrames = 0;
    /** 2.0.10：画面实际变化帧数 / 冻结重建次数（用户「一直卡在这个界面」的可观测证据） */
    private static volatile long changedFrames = 0, staleRebuilds = 0, staleDrops = 0;
    /** 2.0.12：会话心跳与远端结束（借鉴 Echoshare 心跳 / DroidLink 4s 心跳 / LocalCast 自动重连） */
    private static volatile long lastBeatAt = 0, lastFrameAt = 0, bytesSent = 0;
    private static volatile boolean remoteStopped = false;
    public static final long BEAT_MS = 4000L, REMOTE_TIMEOUT_MS = 12000L;
    /** 2.0.13：信令重发/自动重连节拍（LocalCast 自动重连 / Echoshare 自动恢复 / DroidLink） */
    public static final long RELAY_MS = 4000L;
    private static volatile long lastPump = 0, lastAcceptAt = 0, lastStartAt = 0;
    private static volatile String waitNote = "";
    /** 2.0.11：悬浮窗状态（LAN-Meeting 悬浮小窗思路） */
    private static volatile String overlayState = "未启用";
    private static volatile long lastRecvSeq = 0;
    private static volatile String lastError = "", serviceState = "未启动", audioState = "未启动";
    private static final boolean[] seen = new boolean[REORDER];
    /** 观看端重组缓冲：frameSeq → 已收分片，严格限长防内存膨胀（闪退治理） */
    private static final Map<Long, byte[][]> ASSEMBLY = new java.util.concurrent.ConcurrentHashMap<Long, byte[][]>();

    private YecScreenShare() {}

    public static boolean isSignal(String payload) {
        return payload != null && payload.startsWith(PREFIX);
    }

    public static boolean hosting() { return hosting; }
    public static boolean viewing() { return viewing; }
    public static boolean active() { return hosting || viewing; }
    public static boolean sessionReady() { return sessionReady; }
    public static String peer() { return activePeer; }
    public static String peerIp() { return activeIp; }
    public static String activePubOrEmpty() { return activePub; }
    public static Intent hostData() { return hostData; }
    public static int hostResultCode() { return hostResultCode; }
    public static long framesSent() { return framesSent; }
    public static long framesRecv() { return framesRecv; }
    public static long fragsSent() { return fragsSent; }
    public static long fragsRecv() { return fragsRecv; }
    public static long framesRejected() { return framesRejected; }
    public static String lastError() { return lastError; }
    public static void noteError(String s) { lastError = s == null ? "" : s; }
    public static void noteService(String s) { serviceState = s == null ? "" : s; }
    public static void noteAudio(String s) { audioState = s == null ? "" : s; }
    public static void noteAudioFrame() { audioFrames++; }
    public static long audioFrames() { return audioFrames; }
    public static long changedFrames() { return changedFrames; }
    public static int quality() { return quality; }
    public static String qualityName() { return Q_NAME[quality] + "·" + Q_WIDTH[quality] + "p q" + Q_JPEG[quality]; }
    public static int captureWidth() { return Q_WIDTH[quality]; }
    public static int jpegQuality() { return Q_JPEG[quality]; }
    public static int frameRate() { return Q_FPS[quality]; }
    /** 切档并通知对端显示；返回新档位 */
    public static int cycleQuality(Context c) {
        quality = (quality + 1) % Q_NAME.length;
        if (c != null && !activePeer.isEmpty()) send(c, activePeer, S_QUALITY, Q_NAME[quality]);
        return quality;
    }
    public static long staleDrops() { return staleDrops; }
    public static boolean remoteStopped() { return remoteStopped; }
    public static String linkStats() {
        long now = System.currentTimeMillis();
        long ref = Math.max(lastFrameAt, lastBeatAt);
        long span = Math.max(1000L, now - (ref == 0 ? now - 1000L : ref));
        long kbps = bytesSent * 8L / 1000L / Math.max(1L, span / 1000L);
        String beat = ref == 0 ? "等待建立"
                : (now - ref <= BEAT_MS * 2 ? "在线" : "静默");
        return "实时 " + frameRate() + "fps 目标 / 约 " + kbps + " kbps"
                + " · 心跳 " + beat
                + " · 对端 " + (remoteStopped ? "已结束" : "会话中")
                + (waitNote.isEmpty() ? "" : " · " + waitNote);
    }
    public static void noteBeat() {
        lastBeatAt = System.currentTimeMillis();
        try { YecStreamHealth.onBeat(); } catch (Throwable ignored) {}
    }
    /** 2.0.13：等待对端画面≠对端结束（图三误报根治） */
    public static void noteWaiting(String s) { waitNote = s == null ? "" : s; }
    public static String waitNote() { return waitNote; }
    /** 2.0.13：由 Service 真实开始/结束采集回调，诊断不再说谎 */
    public static void noteCaptureStarted() { sessionReady = true; noteService("采集中 · 对端 " + activeIp); noteWaiting(""); }
    public static void noteCaptureStopped() { sessionReady = false; }
    public static long lastBeatAt() { return lastBeatAt; }
    public static long lastFrameAt() { return lastFrameAt; }

    /**
     * 2.0.13 信令重发泵（借鉴 LocalCast 自动重连 / Echoshare 心跳自动恢复 /
     * DroidLink 4s 保活 / MyCast 动态发现）：由既有 2s tick 调用，**不新建线程**。
     * 控制报文不进在途台账（TransportHub.isControl 判定），此前 START/ACCEPT 只发一次，
     * UDP 丢一包就永久「会话未就绪 / 一帧都收不到」——正是图一图四黑屏的根因。
     */
    public static void pump(Context c) {
        if (c == null) return;
        long now = System.currentTimeMillis();
        if (now - lastPump < 1900L) return;
        lastPump = now;
        try {
            final Context app = c.getApplicationContext();
            if (app == null || activePeer.isEmpty()) return;
            if (viewing) {
                // 首帧到达前每 4s 重发 ACCEPT（幂等），让 host 重新拿到地址与公钥
                if (framesRecv == 0 && now - lastAcceptAt >= RELAY_MS) {
                    lastAcceptAt = now;
                    send(app, activePeer, S_ACCEPT,
                            YuegKeyExchange.publicHex(app) + "|" + localIp(app));
                }
                if (now - lastBeatAt >= BEAT_MS) send(app, activePeer, S_BEAT, "");
                if (framesRecv == 0) noteWaiting("等待对端画面 · 已重发接收确认 "
                        + "（对端会话未就绪时不会误判结束）");
            } else if (hosting) {
                // 会话未建立前重发 START；已建立则只心跳
                if (!sessionReady && now - lastStartAt >= RELAY_MS) {
                    lastStartAt = now;
                    send(app, activePeer, S_START,
                            YuegKeyExchange.publicHex(app) + "|" + localIp(app));
                }
                if (now - lastBeatAt >= BEAT_MS) send(app, activePeer, S_BEAT, "");
                // 地址兜底：mDNS/发现表可能在会话建立后才更新（MyCast / ScrcpyForAndroid）
                if (activeIp.isEmpty()) {
                    String h = YecTransfer.hostFor(app, activePeer);
                    if (h != null && !h.isEmpty()) {
                        if (h.contains(":")) h = h.substring(0, h.lastIndexOf(':'));
                        activeIp = h;
                        noteService("已解析对端地址 " + h);
                    }
                }
            }
        } catch (Throwable t) {
            try { com.yuegchat.app.core.AppLog.e("YecScreenShare.pump", t); } catch (Throwable ignored) {}
        }
    }
    public static void noteFrameSent(int bytes) {
        lastFrameAt = System.currentTimeMillis();
        bytesSent += bytes;
        try { YecStreamHealth.onFrame(bytes); } catch (Throwable ignored) {}
    }
    public static long lastFrameAt() { return lastFrameAt; }
    public static void noteRemoteStopped() { remoteStopped = true; }
    public static void clearRemoteStopped() { remoteStopped = false; }
    public static void noteStaleDrop() {
        staleDrops++;
        try { YecStreamHealth.onDrop(); } catch (Throwable ignored) {}
    }
    public static void noteOverlay(String st) { overlayState = st == null ? "" : st; }
    public static String overlayState() { return overlayState; }
    public static long staleRebuilds() { return staleRebuilds; }
    public static void noteChanged() { changedFrames++; }
    public static void noteStaleRebuild() {
        staleRebuilds++;
        try { YecStreamHealth.onStale(); } catch (Throwable ignored) {}
        noteError("检测到镜像冻结，已自动重建采集画面");
    }
    /** 轻量帧摘要：抽样取字节，避免全帧遍历拖慢 12fps 采集 */
    public static long frameHash(byte[] jpeg) {
        long h = 0x9E3779B97F4A7C15L;
        int n = jpeg == null ? 0 : jpeg.length;
        h = (h ^ n) * 0x100000001B3L;
        for (int i = 0; i < n; i += Math.max(1, n / 64))
            h = (h ^ jpeg[i]) * 0x100000001B3L;
        return h;
    }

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

    /**
     * 主叫：拿到 MediaProjection 授权结果后，**立刻在 Activity 前台启动采集服务**。
     * 2.0.9 关键修复：不再等 ACCEPT 才 startForegroundService。
     */
    public static void startHost(Context c, String peer, int resultCode, Intent data) {
        if (c == null || peer == null || peer.isEmpty() || data == null) return;
        try {
            resetSession();
            activePeer = peer;
            hostResultCode = resultCode; hostData = new Intent(data);
            hosting = true; viewing = false;
            // 前台 Activity 上下文启动 FGS：Android 12+ 后台启动限制不再适用
            com.yuegchat.app.screenshare.ScreenShareService.prepare(c);
            noteService("前台服务已启动 · 等待对端接收");
            send(c, peer, S_START, YuegKeyExchange.publicHex(c) + "|" + localIp(c));
            openUi(c, "host", peer);
        } catch (Throwable t) {
            noteError("启动采集服务失败：" + t.getClass().getSimpleName());
            AppLog.e("YecScreenShare.startHost", t);
        }
    }

    /** ACCEPT 到达：把对端地址/公钥送进已在运行的前台服务，开始采集 + 伴随语音 */
    private static void startSession(Context app, String ip, String pub) {
        try {
            // sessionReady 由 Service 真正 beginCapture 成功后回调置位，不再提前谎报
            com.yuegchat.app.screenshare.ScreenShareService.session(app, ip, pub, activePeer);
            noteService("采集会话下发 · 对端 " + ip + "（等待采集就绪）");
        } catch (Throwable t) {
            noteError("开启会话失败：" + t.getClass().getSimpleName());
            AppLog.e("YecScreenShare.startSession", t);
        }
    }

    /** 收信令（TransportHub 的收件线程，UI 操作统一投主线程） */
    public static void onSignal(Context c, String from, String payload, String sourceIp) {
        if (!isSignal(payload) || from == null) return;
        try {
            final Context app = c == null ? App.app() : c.getApplicationContext();
            if (app == null) return;
            final String rest = payload.substring(PREFIX.length());
            int p1 = rest.indexOf('|');
            int p2 = p1 < 0 ? -1 : rest.indexOf('|', p1 + 1);
            // 2.0.13 关键修复：extra 是第 2 个 '|' 之后的**全部**内容。
            // 旧版只取 f[2]，把 ACCEPT 里 "|公钥|自报IP" 的 IP 段直接丢掉，
            // host 只能依赖 sourceIp，拿不到地址就永久「会话未就绪」→ 0 帧黑屏。
            String extra = p2 < 0 ? "" : rest.substring(p2 + 1);
            String type = p1 < 0 ? rest : rest.substring(0, p1);
            String[] e = extra.split("\\|", -1);
            String pub = e.length > 0 ? e[0] : "";
            String ip = (sourceIp != null && !sourceIp.isEmpty()
                    && !"0.0.0.0".equals(sourceIp)) ? sourceIp
                    : (e.length > 1 ? e[1] : "");
            if (ip != null && ip.contains(":")) ip = ip.substring(0, ip.lastIndexOf(':'));
            if (S_START.equals(type)) {
                // 2.0.13 幂等：重复 START 只回 ACCEPT，绝不 resetSession 清掉观看状态
                if (viewing && from.equals(activePeer)) {
                    noteBeat();
                    send(app, from, S_ACCEPT,
                            YuegKeyExchange.publicHex(app) + "|" + localIp(app));
                    return;
                }
                resetSession();
                activePeer = from; activePub = pub; activeIp = ip;
                if (ip == null || ip.isEmpty()) ip = YecTransfer.hostFor(app, from);
                if (ip != null && ip.contains(":")) ip = ip.substring(0, ip.lastIndexOf(':'));
                activeIp = ip == null ? "" : ip;
                viewing = true; hosting = false; sessionReady = true;
                clearRemoteStopped(); noteBeat(); lastAcceptAt = System.currentTimeMillis();
                try { YecStreamHealth.reset(); } catch (Throwable ignored) {}
                noteWaiting("等待对端画面");
                send(app, from, S_ACCEPT,
                        YuegKeyExchange.publicHex(app) + "|" + localIp(app));
                // 观看端也开伴随语音（双向：观众也能说话）
                com.yuegchat.app.screenshare.ScreenShareAudio.start(
                        app, activeIp, key(app, activePeer, activePub));
                openUi(app, "viewer", from);
            } else if (S_ACCEPT.equals(type)) {
                if (!hosting || !from.equals(activePeer)) return;
                noteBeat();
                activePub = pub;
                if (ip == null || ip.isEmpty()) ip = YecTransfer.hostFor(app, from);
                if (ip != null && ip.contains(":")) ip = ip.substring(0, ip.lastIndexOf(':'));
                activeIp = ip == null ? "" : ip;
                // 已有采集会话则幂等忽略，重复 ACCEPT 绝不重建 VirtualDisplay
                if (sessionReady) return;
                if (activeIp.isEmpty()) {
                    noteError("对端地址未解析，等待自动重连重发 START");
                    return;
                }
                startSession(app, activeIp, pub);
            } else if (S_BEAT.equals(type)) {
                if (!from.equals(activePeer)) return;
                noteBeat();
                // 心跳到达即证明对端在线，清除「等待」文案
                if (!waitNote.isEmpty()) noteWaiting("");
            } else if (S_PLI.equals(type)) {
                // PartyScreen 式关键帧请求（限速由 YecCodecProfile 控制）
                if (!from.equals(activePeer)) return;
                try { com.yuegchat.app.screenshare.ScreenShareService.requestKeyFrame(); }
                catch (Throwable ignored) {}
            } else if (S_QUALITY.equals(type)) {
                if (!from.equals(activePeer)) return;
                // 仅用于对端 UI 展示，不改本机采集档（空分支，绝不制造额外工作）
            } else if (S_STOP.equals(type)) {
                if (!from.equals(activePeer)) return;
                // 2.0.12：对端结束 → 标记远端结束，观看端据此自动收尾（不再停在旧画面）
                noteRemoteStopped();
                stop(app, false);
            }
        } catch (Throwable t) { AppLog.e("YecScreenShare.onSignal", t); }
    }

    private static void resetSession() {
        framesSent = 0; framesRecv = 0; framesRejected = 0;
        fragsSent = 0; fragsRecv = 0; audioFrames = 0; lastRecvSeq = 0;
        lastError = ""; sessionReady = false;
        synchronized (seen) { Arrays.fill(seen, false); }
        ASSEMBLY.clear();
    }

    private static void openUi(final Context c, final String mode, final String peer) {
        AppExecutors.main(new Runnable() {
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

    /** 结束共享：停采集服务 + 语音 + 发 STOP + 清状态，绝不 killProcess / CLEAR_TASK */
    public static void stop(Context c, boolean notify) {
        try {
            Context app = c == null ? App.app() : c.getApplicationContext();
            if (app == null) return;
            if (notify && !activePeer.isEmpty()) send(app, activePeer, S_STOP, "");
            try { com.yuegchat.app.screenshare.ScreenShareService.stop(app); }
            catch (Throwable ignored) {}
            try { com.yuegchat.app.screenshare.ScreenShareAudio.stop(); }
            catch (Throwable ignored) {}
            hosting = false; viewing = false; sessionReady = false;
            waitNote = ""; lastPump = 0;
            activePeer = ""; activePub = ""; activeIp = "";
            hostData = null; hostResultCode = 0;
            noteService("已停止"); noteAudio("已停止");
            try { YecStreamHealth.markEnded("会话停止"); } catch (Throwable ignored) {}
        } catch (Throwable t) { AppLog.e("YecScreenShare.stop", t); }
    }

    /** 帧密钥：X25519 派生，失败回退已导入会话密钥；两者都无则拒绝明文共享 */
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
            synchronized (RND) { RND.nextBytes(iv); }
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
        } catch (Throwable t) { noteError("帧加密失败：" + t.getClass().getSimpleName()); return null; }
    }

    /** 把加密整帧切成 ≤1100B 分片；片头含 magic/帧号/片序/片数/长度/iv */
    public static byte[][] fragment(byte[] frame) {
        if (frame == null || frame.length <= HEADER) return null;
        int n = (frame.length - HEADER + FRAG_PAYLOAD - 1) / FRAG_PAYLOAD;
        if (n <= 0 || n > 512) return null;
        long seq = 0;
        for (int i = 0; i < 4; i++) seq = (seq << 8) | (frame[2 + i] & 0xFFL);
        byte[][] out = new byte[n][];
        for (int i = 0; i < n; i++) {
            int off = HEADER + i * FRAG_PAYLOAD;
            int len = Math.min(FRAG_PAYLOAD, frame.length - off);
            byte[] p = new byte[FRAG_HEADER + len];
            p[0] = FRAME_MAGIC[0]; p[1] = FRAME_MAGIC[1];
            for (int k = 0; k < 4; k++) p[2 + k] = (byte) (seq >>> (24 - 8 * k));
            p[6] = (byte) (i >>> 8); p[7] = (byte) i;
            p[8] = (byte) (n >>> 8); p[9] = (byte) n;
            p[10] = (byte) (len >>> 8); p[11] = (byte) len;
            System.arraycopy(frame, 6, p, 12, 12);          // iv
            System.arraycopy(frame, off, p, FRAG_HEADER, len);
            out[i] = p;
        }
        return out;
    }

    /**
     * 观看端收一片：校验 → 按帧号重组 → 集齐后交 openFrame 做 GCM 认证与序号窗口。
     * 返回解密后的 JPEG，或 null（未集齐/异常片）。
     */
    public static byte[] onFragment(byte[] data, int len, SecretKeySpec key) {
        if (data == null || len < FRAG_HEADER || len > FRAG_HEADER + FRAG_PAYLOAD
                || data[0] != FRAME_MAGIC[0] || data[1] != FRAME_MAGIC[1]) {
            framesRejected++; return null;
        }
        try {
            long seq = 0;
            for (int i = 0; i < 4; i++) seq = (seq << 8) | (data[2 + i] & 0xFFL);
            int idx = ((data[6] & 0xFF) << 8) | (data[7] & 0xFF);
            int cnt = ((data[8] & 0xFF) << 8) | (data[9] & 0xFF);
            int plen = ((data[10] & 0xFF) << 8) | (data[11] & 0xFF);
            if (cnt <= 0 || cnt > 512 || idx >= cnt || plen <= 0
                    || plen > FRAG_PAYLOAD || plen + FRAG_HEADER > len) {
                framesRejected++; return null;
            }
            if (seq <= lastRecvSeq - REORDER) { framesRejected++; return null; }
            fragsRecv++;
            // 缓冲上限，避免恶意/异常片把内存撑爆（30~60s 闪退治理）
            if (ASSEMBLY.size() > 8) ASSEMBLY.clear();
            byte[][] parts = ASSEMBLY.get(seq);
            if (parts == null) {
                parts = new byte[cnt][];
                ASSEMBLY.put(seq, parts);
            }
            if (parts[idx] == null) {
                byte[] copy = Arrays.copyOfRange(data, FRAG_HEADER, FRAG_HEADER + plen);
                parts[idx] = copy;
            }
            for (byte[] p : parts) if (p == null) return null;
            ASSEMBLY.remove(seq);
            int total = HEADER;
            for (byte[] p : parts) total += p.length;
            if (total > MAX_FRAME) { framesRejected++; return null; }
            byte[] frame = new byte[total];
            frame[0] = FRAME_MAGIC[0]; frame[1] = FRAME_MAGIC[1];
            for (int i = 0; i < 4; i++) frame[2 + i] = (byte) (seq >>> (24 - 8 * i));
            System.arraycopy(data, 12, frame, 6, 12);       // iv（同帧各片一致）
            int off = HEADER;
            for (byte[] p : parts) { System.arraycopy(p, 0, frame, off, p.length); off += p.length; }
            return openFrame(frame, frame.length, key);
        } catch (Throwable t) { framesRejected++; return null; }
    }

    /** GCM 认证 + 序号窗口；任何异常帧返回 null，绝不把密文当位图渲染 */
    public static byte[] openFrame(byte[] data, int len, SecretKeySpec key) {
        if (data == null || key == null || len < HEADER + 16 + 32
                || len > MAX_FRAME || data[0] != FRAME_MAGIC[0]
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
            synchronized (seen) {
                if (s > lastRecvSeq) {
                    long adv = Math.min(s - lastRecvSeq, REORDER);
                    for (long k = 0; k < adv; k++)
                        seen[(int) ((lastRecvSeq + k + 1) % REORDER)] = false;
                    lastRecvSeq = s;
                }
                seen[slot] = true;
            }
            framesRecv++;
            return jpeg;
        } catch (Throwable t) { framesRejected++; noteError("帧认证失败（密钥或分片不一致）"); return null; }
    }

    private static byte[] frameAad(long seq) {
        byte[] a = new byte[6];
        a[0] = FRAME_MAGIC[0]; a[1] = FRAME_MAGIC[1];
        for (int i = 0; i < 4; i++) a[2 + i] = (byte) (seq >>> (24 - 8 * i));
        return a;
    }

    public static void noteSent() { framesSent++; }
    public static void noteFrags(int n) { fragsSent += n; }

    /** 全链路诊断：UI 直接显示，用户不再面对黑屏/0 帧无提示 */
    public static String diagnosis() {
        return "服务 " + serviceState + " · 会话 " + (sessionReady ? "就绪" : "未就绪")
                + " · 帧 发 " + framesSent + " / 收 " + framesRecv + " / 拒 " + framesRejected
                + " · 分片 发 " + fragsSent + " / 收 " + fragsRecv
                + " · 画面变化 " + changedFrames + " 帧 / 冻结重建 " + staleRebuilds
                + " / 陈旧帧丢弃 " + staleDrops
                + " · 画质 " + qualityName() + " (" + frameRate() + "fps)"
                + " · " + linkStats()
                + " · 悬浮窗 " + overlayState
                + " · 语音 " + audioState + " / " + audioFrames + " 帧"
                + (lastError.isEmpty() ? "" : " · 诊断：" + lastError);
    }

    public static String statusOf() {
        return "YEC 屏幕共享 · " + SIGNATURE
                + " · MediaProjection + VirtualDisplay + ImageReader 采集整屏"
                + " · JPEG → AES-256-GCM 逐帧认证 → 分片(" + FRAG_PAYLOAD + "B)"
                + " · UDP " + SCREEN_PORT + " 独立于音视频通话"
                + " · 伴随语音双向 UDP " + VOICE_PORT
                + " · START/ACCEPT/STOP 控制信令不落消息库"
                + " · " + diagnosis();
    }

    public static boolean selfTest() {
        return SIGNATURE.contains("2.0.13")
                && SCREEN_PORT != com.yuegchat.app.voip.VoipSignaling.AUDIO_PORT
                && SCREEN_PORT != com.yuegchat.app.voip.VoipSignaling.VIDEO_PORT
                && VOICE_PORT != SCREEN_PORT && FRAG_PAYLOAD > 0 && FRAG_PAYLOAD < 1400
                && FRAG_HEADER == 24 && MAX_FRAME > 64000
                && isSignal(PREFIX + S_START + "|a|b")
                && !isSignal("YUEGVOIP1:INVITE")
                && statusOf().contains("MediaProjection")
                && statusOf().contains("伴随语音")
                && MAX_FPS == 12 && STALE_LIMIT == 24
                && frameHash(new byte[]{1,2,3}) != frameHash(new byte[]{1,2,4})
                && Q_WIDTH.length == 3 && Q_JPEG[Q_ULTRA] == 88
                && frameRate() == Q_FPS[quality]
                && S_QUALITY.equals("QUALITY") && S_BEAT.equals("BEAT")
                && S_PLI.equals("PLI") && RELAY_MS == 4000L
                && BEAT_MS == 4000L && REMOTE_TIMEOUT_MS == 12000L
                && linkStats().contains("心跳")
                && Q_NAME.length == 3;
    }
}
