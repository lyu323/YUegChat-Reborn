package com.yuegchat.app.voip;

import android.content.Context;
import android.content.Intent;

import com.yuegchat.app.App;
import com.yuegchat.app.core.AppExecutors;
import com.yuegchat.app.utils.SecureSession;
import com.yuegchat.app.utils.SessionManager;

/**
 * VoIP 呼叫状态机（单例）：IDLE → OUTGOING/INCOMING → ACTIVE → IDLE。
 * 信令由 TransportHub 拦截后送进 onSignal；音频面由 VoipAudioEngine 管理。
 * 所有页面跳转与音频启停都收敛在这里，Activity 只做 UI 绑定，避免生命周期散落导致漏挂断。
 */
public final class VoipManager {

    public static final int IDLE = 0, OUTGOING = 1, INCOMING = 2, ACTIVE = 3;

    public interface Listener {
        void onState(int state, String info);
        void onTick(long seconds);
    }

    private static final VoipManager I = new VoipManager();
    public static VoipManager get() { return I; }

    private int state = IDLE;
    private String callId = "", peer = "", remoteAddr = "";
    /** 1.0.45：信令交换公钥派生出的专用通话密钥，独立于消息会话密钥 */
    private String voipKey = "", audioDiag = "未启动";
    private String info = "";
    private long activeAt = 0L;
    /** 1.0.48：对端结束通话标志，供通话页自动返回（只消费一次） */
    private boolean remoteEnded = false;
    private Listener listener;
    private Runnable timeout, ticker;
    private final VoipAudioEngine audio = new VoipAudioEngine();
    /** 1.0.54：视频面与音频面并列，独立端口/独立密钥域/独立启停 */
    private final VoipVideoEngine video = new VoipVideoEngine();
    private android.view.SurfaceHolder videoHolder;
    private VoipVideoEngine.FrameListener videoListener;
    private String videoPeerIp = "";
    private int videoPeerPort = VoipSignaling.VIDEO_PORT;
    /** 2.0.4：对端期望的画质档 / 声明的编码能力 / 本机协商结果 */
    private volatile int peerQuality = VoipControl.Q_HD;
    private volatile int peerCodec = VoipControl.CODEC_JPEG;
    /** 1.0.55：信令包真实来源 IP（对方自报网卡地址不可信，尤其 5G+WiFi 双网卡机型） */
    private volatile String signalSourceIp = "";
    private long lastPeerSeen = 0L, lastTickSent = 0L;

    private VoipManager() {}

    public synchronized int state() { return state; }
    public synchronized String peer() { return peer; }
    public synchronized String info() { return info; }
    /** 1.0.46：通话页显示音频链路诊断（密钥来源 / 对端地址 / 权限 / 收发帧数） */
    public synchronized String audioDiag() { return audioDiag; }
    public synchronized void setAudioDiag(String v) { audioDiag = v == null ? "" : v; }
    public synchronized String callId() { return callId; }
    /** 对端结束：消费一次，供通话页自动返回，避免停留在结束页 */
    public synchronized boolean consumeRemoteEnd() {
        boolean r = remoteEnded; remoteEnded = false; return r;
    }
    /** 超时/异常收尾同样不允许把通话页定格 */
    public synchronized void markRemoteEnd() { remoteEnded = true; }
    public synchronized long activeAt() { return activeAt; }

    public synchronized void setListener(Listener l) { listener = l; }

    /** 主叫：发 INVITE（带本机音频地址候选），30 秒无应答自动结束 */
    public void startCall(Context c, String to) { startCall(c, to, false); }

    /** 1.0.52：带通话形态（语音/视频）的主叫，UI 标题据此区分 */
    public void startCall(Context c, String to, final boolean video) {
        if (c == null || to == null || to.isEmpty()) return;
        videoCall = video;
        synchronized (this) {
            if (state != IDLE) { notify(VoipSignaling.BUSY, "已在通话中"); return; }
            state = OUTGOING; peer = to; callId = VoipSignaling.newCallId();
            info = video ? "正在发起加密视频通话…" : "正在呼叫…";
            remoteAddr = "";
        }
        // 2.0.5：不再用「对方接听后将无法解密音频」误导用户 ——
        // VoipCallKey 有三级兜底，接通后两端必然派生出同一把会话密钥。
        if (!SecureSession.has(c, to)) {
            info = "正在协商加密通话密钥（X25519 / 信令兜底）…";
        }
        String host = com.yuegchat.app.nearby.LanHub.get(c).localIp();
        String pub = com.yuegchat.app.utils.YuegKeyExchange.publicHex(c);
        String extra = VoipSignaling.extraOf(host, VoipSignaling.AUDIO_PORT, pub,
                video ? "V" : "A");
        VoipSignaling.send(c, to, VoipSignaling.INVITE, callId, extra);
        armTimeout(c);
        openUi(c);
        fire();
    }

    /** 收信令（已在 TransportHub 的收件线程，UI 操作统一 post 主线程） */
    public void onSignal(final Context c, String from, String payload) {
        onSignal(c, from, payload, "");
    }

    /** 1.0.55：带来源 IP 的收信令入口，由 TransportHub.onRaw 调用 */
    public void onSignal(final Context c, String from, String payload, String sourceIp) {
        final String[] f = VoipSignaling.parse(payload);
        if (f == null) return;
        final String type = f[0], cid = f[1], extra = f.length > 4 ? f[4] : "";
        Context ctx = c == null ? null : c.getApplicationContext();
        if (ctx == null) ctx = App.app();
        final Context app = ctx;
        if (sourceIp != null && !sourceIp.isEmpty()
                && !"0.0.0.0".equals(sourceIp) && !"127.0.0.1".equals(sourceIp))
            signalSourceIp = sourceIp;
        synchronized (this) {
            lastPeerSeen = System.currentTimeMillis();
            if (VoipSignaling.INVITE.equals(type)) {
                if (state != IDLE) {
                    VoipSignaling.send(app, from, VoipSignaling.BUSY, cid, "");
                    return;
                }
                state = INCOMING; peer = from; callId = cid; remoteAddr = extra;
                // 1.0.53：形态随信令到达，被叫与主叫显示同一通话形态
                videoCall = "V".equals(VoipSignaling.splitExtra(extra)[3]);
                info = videoCall ? "邀请你进行加密视频通话" : "邀请你进行加密语音通话";
                // 1.0.45：随信令交换 X25519 公钥 → 自动派生通话密钥
                ensureVoipKey(app, from, extra);
                if (voipKey.isEmpty() && !SecureSession.has(app, from))
                    info += "\n（未建立会话密钥，接听后可能无声音）";
                VoipSignaling.send(app, from, VoipSignaling.RINGING, cid, "");
                armTimeout(app);
            } else if (VoipSignaling.RINGING.equals(type)) {
                if (state == OUTGOING && cid.equals(callId)) info = "对方已收到呼叫，等待接听…";
            } else if (VoipSignaling.ACCEPT.equals(type)) {
                if (state != OUTGOING || !cid.equals(callId)) return;
                remoteAddr = extra;
                ensureVoipKey(app, peer, extra);
                state = ACTIVE; activeAt = System.currentTimeMillis();
                info = "通话中 · 端到端加密";
                cancelTimeout();
                startAudio(app, extra);
                startTicker();
                publishControl(app);
            } else if (VoipSignaling.REJECT.equals(type)) {
                if (!cid.equals(callId)) return;
                info = "对方已拒绝";
                remoteEnded = true;
                end(app, false);
            } else if (VoipSignaling.BUSY.equals(type)) {
                if (!cid.equals(callId)) return;
                info = "对方忙";
                remoteEnded = true;
                end(app, false);
            } else if (VoipSignaling.TICK.equals(type)) {
                // 1.0.55：通话中双向心跳；只刷新存活时间，不发通知、不落库、不重绘
                if (state == ACTIVE && cid.equals(callId)) lastPeerSeen = System.currentTimeMillis();
                return;
            } else if (VoipSignaling.CTRL.equals(type)) {
                // 2.0.4：画质/编码协商。对端声明它想看的画质 → 应用到本机采集档；
                // 双方都支持 H264 且 MediaCodec 可用 → 切换编码链路。
                if (state == ACTIVE && cid.equals(callId)) applyPeerControl(extra);
                return;
            } else if (VoipSignaling.HANGUP.equals(type)) {
                if (!cid.equals(callId)) return;
                info = "通话已结束";
                remoteEnded = true;
                end(app, false);
            } else return;
        }
        if (VoipSignaling.INVITE.equals(type)) openUi(app);
        fire();
    }

    /** 被叫接听：发 ACCEPT（带本机音频地址），并启动加密音频 */
    public void accept(Context c) {
        Context app = c == null ? App.app() : c.getApplicationContext();
        String cid, to, addr;
        synchronized (this) {
            if (state != INCOMING) return;
            cid = callId; to = peer; addr = remoteAddr;
            state = ACTIVE; activeAt = System.currentTimeMillis();
            info = "通话中 · 端到端加密";
            cancelTimeout();
        }
        String host = com.yuegchat.app.nearby.LanHub.get(app).localIp();
        String mine = VoipSignaling.extraOf(host, VoipSignaling.AUDIO_PORT,
                com.yuegchat.app.utils.YuegKeyExchange.publicHex(app),
                videoCall ? "V" : "A");
        VoipSignaling.send(app, to, VoipSignaling.ACCEPT, cid, mine);
        ensureVoipKey(app, peer, addr);
        startAudio(app, addr);
        startTicker();
        publishControl(app);
        fire();
    }

    public void reject(Context c) {
        Context app = c == null ? App.app() : c.getApplicationContext();
        String cid, to;
        synchronized (this) { if (state == IDLE) return; cid = callId; to = peer; }
        VoipSignaling.send(app, to, VoipSignaling.REJECT, cid, "");
        end(app, false);
    }

    public void hangup(Context c) {
        Context app = c == null ? App.app() : c.getApplicationContext();
        remoteEnded = false;
        String cid, to;
        synchronized (this) {
            if (state == IDLE) return;
            cid = callId; to = peer;
        }
        VoipSignaling.send(app, to, VoipSignaling.HANGUP, cid, "");
        end(app, false);
    }

    /** 统一收尾：停音频、停计时、清状态，绝不残留采集线程或 UDP socket */
    private synchronized void end(Context c, boolean sendHangup) {
        cancelTimeout(); cancelTicker();
        try { audio.stop(); } catch (Throwable ignored) {}
        try { video.stop(); } catch (Throwable ignored) {}
        videoPeerIp = ""; videoPeerPort = VoipSignaling.VIDEO_PORT;
        videoHolder = null; videoListener = null;
        signalSourceIp = ""; lastPeerSeen = 0L; lastTickSent = 0L;
        peerQuality = VoipControl.Q_HD; peerCodec = VoipControl.CODEC_JPEG;
        state = IDLE; callId = ""; remoteAddr = ""; voipKey = ""; videoCall = false;
        audioDiag = "未启动";
        activeAt = 0L;
    }

    /** 2.0.5：由信令里的 X25519 公钥 + callId 走 VoipCallKey 三级兜底派生通话密钥 */
    private void ensureVoipKey(Context c, String who, String extra) {
        try {
            String[] e = VoipSignaling.splitExtra(extra);
            String cid;
            synchronized (this) { cid = callId; }
            String k = com.yuegchat.app.voip.VoipCallKey.derive(c, who, cid,
                    e[2], com.yuegchat.app.utils.YuegKeyExchange.publicHex(c));
            if (!k.isEmpty()) voipKey = k;
        } catch (Throwable t) {
            com.yuegchat.app.core.AppLog.e("VoipManager.ensureVoipKey", t);
        }
    }

    /** 2.0.5：通话页展示当前密钥来源（无声问题可一眼定位） */
    public String keySourceName() {
        return com.yuegchat.app.voip.VoipCallKey.sourceName(
                com.yuegchat.app.voip.VoipCallKey.lastSource());
    }

    private void startAudio(Context c, String addr) {
        // 2.0.5：启动前再用当前信令 extra 重试一次密钥派生（ACCEPT/INVITE 可能漏过）
        if (voipKey.isEmpty() && addr != null && !addr.isEmpty())
            ensureVoipKey(c, peer, addr);
        String key = voipKey;
        boolean fallback = false;
        if (key == null || key.isEmpty()) {
            key = SecureSession.key(c, peer);
            fallback = !key.isEmpty();
        }
        // 1.0.46：权限显式检查。旧版主叫端从不申请麦克风权限，
        // AudioRecord 直接返回负值，界面显示「通话中」却一帧都发不出去（真机无声主因）。
        boolean perm = android.os.Build.VERSION.SDK_INT < 23
                || c.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                        == android.content.pm.PackageManager.PERMISSION_GRANTED;
        if (!perm) {
            setAudioDiag("麦克风权限未授予 · 音频未启动");
            info = "通话中，但麦克风权限未授予 → 没有声音。请在通话页授权后自动恢复";
            return;
        }
        if (key == null || key.isEmpty()) {
            setAudioDiag("无共享通话密钥 · 音频未启动");
            info = "通话密钥协商失败，音频未启动（可下拉重试或导入会话密钥）";
            return;
        }
        String[] e = VoipSignaling.splitExtra(addr);
        // 1.0.55 根因修复：extra 里的 host 是对方 LanHub.localIp() 自报值，
        // 在 5G+WiFi 双网卡机型上常是蜂窝网地址（对端不可达）→ 音视频「发 N / 收 0」。
        // 优先用信令 HTTP/LAN 包的真实来源 IP，其次已学习到的可达端点，最后才用自报值。
        String ip = signalSourceIp;
        if (ip.isEmpty()) {
            try { ip = com.yuegchat.app.net.YecTransfer.hostFor(c, peer); } catch (Throwable ignored) {}
        }
        if (ip.isEmpty()) ip = e[0].isEmpty() ? addr : e[0];
        int port = VoipSignaling.AUDIO_PORT;
        try { if (!e[1].isEmpty()) port = Integer.parseInt(e[1]); }
        catch (Throwable ignored) {}
        if (ip.isEmpty() || "0.0.0.0".equals(ip)) {
            ip = signalSourceIp;
        }
        if (ip.contains(":")) {   // hostFor 可能返回 host:port
            try {
                int k = ip.lastIndexOf(':');
                port = Integer.parseInt(ip.substring(k + 1));
                ip = ip.substring(0, k);
            } catch (Throwable ignored) {}
        }
        if (ip.isEmpty() || "0.0.0.0".equals(ip)) {
            try {
                com.yuegchat.app.nearby.LanHub lan = com.yuegchat.app.nearby.LanHub.get(c);
                for (java.util.Map.Entry<String, String> en : lan.peerAccounts().entrySet())
                    if (peer.equals(en.getValue())) { ip = en.getKey(); break; }
            } catch (Throwable ignored) {}
        }
        if (ip.isEmpty()) {
            setAudioDiag("对端地址未知 · 音频未启动");
            info = "对端音频地址未知（需同一局域网并可直连），音频未启动";
            return;
        }
        try {
            audio.start(c, key, ip, port);
            videoPeerIp = ip;
            try { videoPeerPort = Integer.parseInt(VoipSignaling.splitExtra(addr)[4]); }
            catch (Throwable ignored) { videoPeerPort = VoipSignaling.VIDEO_PORT; }
            // 1.0.54：视频通话接通后立即挂上加密视频收发面（若画面区已就绪）
            if (videoCall) startVideo(c, key);
            lastPeerSeen = System.currentTimeMillis();
            setAudioDiag("密钥 " + keySourceName() + (fallback ? "（临时兜底）" : "")
                    + " · 对端 " + ip + ":" + port + " · " + audio.status()
                    + (videoCall ? "\n" + video.status() : ""));
        } catch (Throwable t) {
            try { audio.stop(); } catch (Throwable ignored) {}
            setAudioDiag("启动失败 " + t.getClass().getSimpleName() + " · " + audio.status());
            info = "音频启动失败：" + t.getClass().getSimpleName()
                    + "（" + audio.lastError() + "）· " + audio.status();
        }
    }

    /** 1.0.46：权限授予 / 地址学习完成后，通话页可重新拉起音频 */
    public void retryAudio(Context c) {
        Context app = c == null ? App.app() : c.getApplicationContext();
        if (app == null) return;
        synchronized (this) {
            if (state != ACTIVE || audio.isRunning()) return;
        }
        startAudio(app, remoteAddr);
        if (videoCall && !video.isRunning()) try { attachVideo(videoHolder, videoListener); }
        catch (Throwable ignored) {}
        fire();
    }

    /** 1.0.54：通话页把画面区（本机小窗 Surface + 对端帧回调）交给视频面 */
    public synchronized void attachVideo(android.view.SurfaceHolder h,
                                         VoipVideoEngine.FrameListener l) {
        if (h != null) videoHolder = h;
        if (l != null) videoListener = l;
        if (!videoCall) return;
        Context app = com.yuegchat.app.App.app();
        if (app == null) return;
        String key = "";
        if (state == ACTIVE) try {
            key = voipKey.isEmpty() ? SecureSession.key(app, peer) : voipKey;
            // 1.0.55：通话已接通但画面区才创建 → 一次性 start(带密钥+对端地址)，
            // 不走「先空密钥预览再 attachNetwork」两段式，避免网络面漏挂。
            if (!videoPeerIp.isEmpty() && !key.isEmpty() && !video.isRunning()) {
                try { video.start(app, key, videoPeerIp, videoPeerPort,
                        videoHolder, videoListener); }
                catch (Throwable t) {
                    com.yuegchat.app.core.AppLog.e("VoipManager.videoStart", t);
                }
            }
        } catch (Throwable ignored) {}
        if (!video.isRunning()) {
            // 来电未接听：只开本机预览，不启网络、不发明文帧
            try { video.start(app, "", "", VoipSignaling.VIDEO_PORT, videoHolder, videoListener); }
            catch (Throwable t) { com.yuegchat.app.core.AppLog.e("VoipManager.videoPreview", t); }
        } else video.attachPreview(videoHolder);
        if (state == ACTIVE && !key.isEmpty()) try {
            startVideo(app, key);
        } catch (Throwable ignored) {}
    }

    private void startVideo(Context c, String key) {
        if (!videoCall || videoPeerIp.isEmpty() || key == null || key.isEmpty()) return;
        try { video.attachNetwork(key, videoPeerIp, videoPeerPort); }
        catch (Throwable t) {
            com.yuegchat.app.core.AppLog.e("VoipManager.startVideo", t);
            setAudioDiag(audioDiag + " · 视频面启动失败 " + t.getClass().getSimpleName());
        }
    }

    public VoipVideoEngine video() { return video; }

    /** 2.0.4：把「我希望对端用什么画质/编码发给我」发给对端 */
    public void publishControl(Context c) {
        Context app = c == null ? com.yuegchat.app.App.app() : c.getApplicationContext();
        if (app == null) return;
        String to; String cid;
        synchronized (this) { to = peer; cid = callId; }
        if (to.isEmpty() || cid.isEmpty()) return;
        int want = video.quality();
        int codec = video.codec();
        try {
            VoipSignaling.send(app, to, VoipSignaling.CTRL, cid,
                    VoipControl.encode(want, codec));
        } catch (Throwable t) {
            try { com.yuegchat.app.core.AppLog.e("VoipManager.publishControl", t); }
            catch (Throwable ignored) {}
        }
    }

    /** 2.0.4：应用对端协商结果；画质档直接改变本机发送码流（对端看我） */
    private void applyPeerControl(String extra) {
        try {
            int[] p = VoipControl.parse(extra);
            peerQuality = p[0];
            peerCodec = p[1];
            int localCodec = video.codec();
            boolean av = com.yuegchat.app.yec.YecH264Codec.available();
            int agreed = VoipControl.negotiate(localCodec, peerCodec, av);
            video.setQuality(peerQuality);
            video.setCodec(agreed);
            try { com.yuegchat.app.core.AppLog.d("VoipManager.ctrl Q=" + peerQuality
                    + " C=" + VoipControl.codecName(agreed)); } catch (Throwable ignored) {}
        } catch (Throwable ignored) {}
    }

    public int peerQuality() { return peerQuality; }
    public String codecName() { return VoipControl.codecName(video.codec()); }

    private void armTimeout(final Context c) {
        cancelTimeout();
        final String cid = callId;
        timeout = new Runnable() { @Override public void run() {
            synchronized (VoipManager.this) {
                if (state == IDLE || !cid.equals(callId)) return;
                if (state == ACTIVE) return;
                info = "呼叫超时，已自动结束";
            }
            VoipSignaling.send(c, peer, VoipSignaling.HANGUP, cid, "");
            end(c, false); fire();
        }};
        AppExecutors.mainDelayed(timeout, VoipSignaling.RING_TIMEOUT_MS);
    }

    private void cancelTimeout() {
        if (timeout != null) { try { AppExecutors.cancel(timeout); } catch (Throwable ignored) {} timeout = null; }
    }

    private void startTicker() {
        cancelTicker();
        ticker = new Runnable() { @Override public void run() {
            if (state != ACTIVE) return;
            long now = System.currentTimeMillis();
            Listener l = listener;
            if (l != null) try { l.onTick((now - activeAt) / 1000L); } catch (Throwable ignored) {}
            // 1.0.55：通话中链路心跳 —— 一端进程崩溃/被系统杀掉时，
            // 另一端 12s 内自动收尾，不再永远定格在「通话中」（图三另一台仍显示通话界面）
            if (now - lastTickSent >= VoipSignaling.TICK_MS) {
                lastTickSent = now;
                try {
                    Context app = com.yuegchat.app.App.app();
                    if (app != null) VoipSignaling.send(app, peer, VoipSignaling.TICK, callId, "");
                } catch (Throwable ignored) {}
            }
            if (lastPeerSeen > 0L && now - lastPeerSeen > VoipSignaling.TICK_LOST_MS) {
                synchronized (VoipManager.this) {
                    info = "对端链路失联，已自动结束通话";
                    remoteEnded = true;
                }
                Context app = com.yuegchat.app.App.app();
                end(app, false); fire();
                return;
            }
            AppExecutors.mainDelayed(this, 1000L);
        }};
        AppExecutors.mainDelayed(ticker, 1000L);
    }

    private void cancelTicker() {
        if (ticker != null) { try { AppExecutors.cancel(ticker); } catch (Throwable ignored) {} ticker = null; }
    }

    private void fire() {
        final int s; final String i;
        synchronized (this) { s = state; i = info; }
        AppExecutors.main(new Runnable() { @Override public void run() {
            Listener l = listener;
            if (l != null) try { l.onState(s, i); } catch (Throwable ignored) {}
        }});
    }

    private void notify(String type, String text) {
        info = text;
        fire();
    }

    /** 来电/去电拉起通话页：用 Application + NEW_TASK，避免持有已销毁 Activity */
    private volatile boolean videoCall = false;
    public synchronized boolean isVideoCall() { return videoCall; }

    /** 1.0.53：通话形态可观测，自检/YU盾 报告/自检页统一读这里 */
    public String modeStatus() {
        return "YEC VoIP · " + (isVideoCall() ? "视频(V)" : "语音(A)")
                + " 形态随 INVITE/ACCEPT 交换 · 音频/视频各自 AES-256-GCM 逐帧认证"
                + " · " + VoipVideoEngine.statusOf();
    }

    private void openUi(Context c) {
        Context app = c == null ? App.app() : c.getApplicationContext();
        if (app == null) return;
        try {
            Intent i = new Intent(app, VoipCallActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            com.yuegchat.app.yec.YecGuard.get().guardIntent(i, "voip.incoming");
            i.putExtra("peer", peer);
            i.putExtra("video", videoCall);
            app.startActivity(i);
        } catch (Throwable t) { com.yuegchat.app.core.AppLog.e("VoipManager.openUi", t); }
    }

    public VoipAudioEngine audio() { return audio; }
}
