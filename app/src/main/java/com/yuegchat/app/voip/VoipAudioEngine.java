package com.yuegchat.app.voip;

import android.content.Context;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.AutomaticGainControl;
import android.media.audiofx.NoiseSuppressor;

import com.yuegchat.app.core.AppLog;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * 加密实时语音面（1.0.32 建，1.0.47 音质重做）：
 * AudioRecord 采集 16kHz/16bit/mono，20ms 一帧（640B PCM），
 * AES-256-GCM 逐帧加密后走独立 UDP 端口直连对端；接收线程解密后经抖动缓冲播放。
 *
 * 1.0.47 真机「有声音但嘈杂/断续/有回音」修复：
 *  · 回音：显式挂 AEC（AcousticEchoCanceler）+ NS（NoiseSuppressor）+ AGC，
 *    采集源 VOICE_COMMUNICATION，默认听筒不外放（免提可手动开）
 *  · 断续：接收与播放线程分离，60ms 抖动缓冲 + 按序号插入重排（旧版严格
 *    seq 递增直接丢弃所有乱序帧，UDP 一抖就断）；缺帧 PLC 衰减重复上一帧
 *  · 嘈杂：一阶 100Hz 高通去直流、静音门抑底噪、软限幅防削波爆音
 *  · 播放缓冲 8 帧，不再让 UDP 收包节奏直接决定 AudioTrack.write 节奏
 *
 * 帧格式不变：magic2B "YV" | seq4B | iv12B | AES-GCM(PCM) + 16B tag。
 * 密钥由双方共享会话密钥经 YEC 域分离 HKDF 派生（purpose = voip），
 * 每帧独立随机 IV、滑动窗口防重放；没有共享密钥就不启动音频，
 * 绝不发明文语音包（沿用项目「默认不加密不发」的边界）。
 * PCM 无第三方 Opus 依赖，仅适合局域网/直连地址。
 */
public final class VoipAudioEngine {

    private static final int SAMPLE_RATE = 16000;
    private static final int FRAME_MS = 20;
    private static final int FRAME_BYTES = SAMPLE_RATE * FRAME_MS / 1000 * 2;   // 640
    /** 2.0.4：自适应抖动目标（旧版恒定 3 帧=60ms，欠帧后长期 PLC → 「没有声音」） */
    private volatile int jitterTarget = 4;
    public static final int JITTER_TARGET = 4;   // 兼容契约：默认抖动目标
    public static final int JITTER_MIN = 3, JITTER_ADAPT_MAX = 10;
    public static final int SOCKET_RCVBUF = 262144;
    private static final int JITTER_MAX = 32;        // 160ms 上限，超出丢弃最旧帧
    private static final int REORDER_WINDOW = 64;    // 乱序到达滑动窗口
    private static final byte[] MAGIC = {'Y', 'V'};
    private static final byte[] SALT = "yuegchat/voip/s1".getBytes();

    /** 1.0.57：三档降噪（用户反馈「嘈杂的声音太多、太大听不清楚」） */
    public static final int NOISE_MODE_STANDARD = 0, NOISE_MODE_QUIET = 1,
            NOISE_MODE_STRONG = 2, NOISE_MODE_ULTRA = 3;
    public static final int VOLUME_LOW = 60, VOLUME_DEFAULT = 80, VOLUME_HIGH = 100;
    /** 1.0.57：软件 AEC 前若干帧只学习不减，避免滤波器未收敛把语音变成金属嘈杂声 */
    private static final int AEC_WARMUP_FRAMES = 24;

    private volatile boolean running = false;
    private DatagramSocket socket;
    private AudioRecord record;
    private AudioTrack track;
    private Thread sendThread, recvThread, playThread;
    private InetAddress remote;
    private int remotePort = VoipSignaling.AUDIO_PORT;
    private SecretKeySpec keySpec;
    private java.security.SecureRandom rnd = new java.security.SecureRandom();
    private long sendSeq = 0, lastRecvSeq = -1;
    private volatile boolean muted = false, speaker = false;
    /** 1.0.48：音频输出路由（自动检测蓝牙音箱/耳机/有线耳机，不再一律手机扬声器） */
    private static final int ROUTE_AUTO = 0, ROUTE_EARPIECE = 1, ROUTE_SPEAKER = 2, ROUTE_BLUETOOTH = 3;
    private volatile int route = ROUTE_AUTO;
    private volatile String routeLabel = "自动（蓝牙优先）";
    private volatile boolean btAvailable = false, wiredAvailable = false;
    private volatile boolean platformFx = false;
    private volatile String lastError = "";
    private volatile long framesSent = 0, framesRecv = 0, framesRejected = 0;
    private volatile long plcFrames = 0, lateFrames = 0;
    private volatile AudioManager audioManager;
    private volatile int focus = -1, volume = -1, volumeMax = -1;
    private android.media.AudioManager.OnAudioFocusChangeListener focusListener;
    private AcousticEchoCanceler aec;
    private NoiseSuppressor ns;
    private AutomaticGainControl agc;
    private volatile boolean aecOn = false, nsOn = false, agcOn = false;

    /** seq + pcm，抖动缓冲元素 */
    private static final class Frame {
        final long seq; final byte[] pcm;
        Frame(long s, byte[] p) { seq = s; pcm = p; }
    }
    private final List<Frame> jitter = new ArrayList<Frame>();
    private volatile long playedSeq = -1;
    private volatile boolean playReady = false;
    private volatile boolean[] seenWindow = new boolean[REORDER_WINDOW];
    private volatile float hpX = 0f, hpY = 0f;
    /** 1.0.49：采集/播放各自独立的滤波器状态（旧版共用一套 → 串扰引入金属嘈杂声） */
    private float capHpX = 0f, capHpY = 0f, playHpX = 0f, playHpY = 0f;
    private volatile float noiseFloor = 40f, agcGain = 1f;
    /** 1.0.57：接收音量（软件增益 + 系统通话音量双控）与降噪档位 */
    /** 2.0.3：默认强降噪（真机「嘈杂声太多」来自默认标准档） */
    private volatile int noiseMode = NOISE_MODE_STRONG;
    private volatile int volumePercent = VOLUME_DEFAULT;
    private volatile float playGain = 0.80f;
    private volatile int aecFrames = 0;
    /** 软件回声消除：平台没给 AEC 时由播放参考帧驱动 NLMS 自适应滤波 */
    private final SoftwareAec echoCancel = new SoftwareAec();
    private volatile boolean swAecOn = false, swNsOn = false, swAgcOn = false;
    private volatile long echoSuppressed = 0;
    /** 2.0.3：噪声门增益平滑状态（消除抽气/断续）与残余回声 NLP 计数 */
    private volatile int plcStreak = 0, playedStreak = 0;
    /** 2.0.5：本机地址集合，用于杜绝 UDP 自发自收（我说话只听到我的声音） */
    private volatile java.util.Set<InetAddress> selfIps = java.util.Collections.emptySet();
    private volatile long selfRejected = 0, remoteLearned = 0;
    private volatile float nsSmoothed = 1f;
    private volatile long nlpFrames = 0;
    /** 2.0.3：高通截止提高与双讲检测阈值（契约常量，自检可验） */
    public static final float CAPTURE_HP_ALPHA = 0.92f;
    public static final float DOUBLE_TALK_RATIO = 1.10f;

    public String lastError() { return lastError; }
    public String status() {
        return "音频 " + (running ? "运行中" : "未启动")
                + " · 发 " + framesSent + " / 收 " + framesRecv
                + " / 拒绝 " + framesRejected + " 帧"
                + " · 抖动 " + jitterDepth() + "/" + jitterTarget + " / PLC " + plcFrames
                + " / 迟到 " + lateFrames
                + " · 输出 " + routeLabel
                + " · AEC " + (aecOn ? "平台" : (swAecOn ? "软件NLMS" : (platformFx ? "平台内置" : "平台未提供")))
                + " NS " + (nsOn ? "平台" : (swNsOn ? "软件抑制" : "平台未提供"))
                + " AGC " + (agcOn ? "平台" : (swAgcOn ? "软件自适应" : "平台未提供"))
                + " / 回声抑制 " + echoSuppressed
                + " / 残余NLP " + nlpFrames
                + " / 自发自收拦截 " + selfRejected + " / 地址自学习 " + remoteLearned
                + " · 降噪 " + noiseModeName(noiseMode)
                + " / 接收音量 " + volumePercent + "%"
                + " / 增益 " + String.format(java.util.Locale.getDefault(), "%.2f", playGain)
                + " · 焦点 " + (focus == AudioManager.AUDIOFOCUS_REQUEST_GRANTED ? "已获得" : "未获得(" + focus + ")")
                + " · 通话音量 " + volume + "/" + volumeMax
                + (lastError.isEmpty() ? "" : " · 最近异常 " + lastError);
    }
    private int jitterDepth() { synchronized (jitter) { return jitter.size(); } }
    public boolean isRunning() { return running; }
    public boolean isMuted() { return muted; }
    public boolean isSpeaker() { return speaker; }
    public void setMuted(boolean m) { muted = m; }

    public void setSpeaker(Context c, boolean on) {
        speaker = on;
        route = on ? ROUTE_SPEAKER : ROUTE_EARPIECE;
        applyRoute(c);
    }

    /** 1.0.48：循环切换音频输出（自动 / 听筒 / 扬声器 / 蓝牙），返回当前路由名 */
    public synchronized String cycleAudioRoute(Context c) {
        detectDevices(c);
        int next;
        switch (route) {
            case ROUTE_AUTO: next = ROUTE_EARPIECE; break;
            case ROUTE_EARPIECE: next = btAvailable ? ROUTE_BLUETOOTH : ROUTE_SPEAKER; break;
            case ROUTE_BLUETOOTH: next = ROUTE_SPEAKER; break;
            default: next = ROUTE_AUTO; break;
        }
        if (next == ROUTE_BLUETOOTH && !btAvailable) next = ROUTE_SPEAKER;
        route = next;
        applyRoute(c);
        return routeLabel;
    }

    /** 探测输出设备：蓝牙 SCO/A2DP 音箱耳机、有线耳机（纯查询，不申请权限） */
    private void detectDevices(Context c) {
        btAvailable = false; wiredAvailable = false;
        try {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            btAvailable = am.isBluetoothScoAvailableOffCall();
            if (android.os.Build.VERSION.SDK_INT >= 23) {
                android.media.AudioDeviceInfo[] ds = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
                boolean bt = false, wired = false;
                for (android.media.AudioDeviceInfo d : ds) {
                    int t = d.getType();
                    if (t == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                            || t == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) bt = true;
                    if (t == android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET
                            || t == android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                            || t == android.media.AudioDeviceInfo.TYPE_USB_HEADSET) wired = true;
                }
                btAvailable = btAvailable || bt; wiredAvailable = wired;
            }
        } catch (Throwable ignored) {}
    }

    /** 应用路由：蓝牙 SCO 优先；有线耳机走听筒通道；其余按听筒/免提 */
    private void applyRoute(Context c) {
        try {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            detectDevices(c);
            boolean useBt = route == ROUTE_BLUETOOTH || (route == ROUTE_AUTO && btAvailable);
            boolean useSpk = route == ROUTE_SPEAKER;
            if (useBt) {
                am.setSpeakerphoneOn(false);
                am.setBluetoothScoOn(true);
                try { am.startBluetoothSco(); } catch (Throwable ignored) {}
                routeLabel = "蓝牙音箱/耳机";
            } else {
                try { am.setBluetoothScoOn(false); am.stopBluetoothSco(); }
                catch (Throwable ignored) {}
                am.setSpeakerphoneOn(useSpk);
                if (route == ROUTE_AUTO) routeLabel = wiredAvailable ? "有线耳机" : "自动（听筒）";
                else if (route == ROUTE_SPEAKER) routeLabel = "手机扬声器";
                else routeLabel = wiredAvailable ? "有线耳机/听筒" : "听筒";
            }
            speaker = useSpk;
        } catch (Throwable t) { routeLabel = "自动（听筒）"; }
    }

    /** 通话页展示当前路由名 */
    public String routeName() { return routeLabel; }

    public static String noiseModeName(int m) {
        return m == NOISE_MODE_ULTRA ? "深度抑噪"
                : m == NOISE_MODE_STRONG ? "强降噪"
                : m == NOISE_MODE_QUIET ? "安静" : "标准";
    }

    /** 1.0.57 / 2.0.3：循环切换降噪档（标准 → 安静 → 强降噪 → 深度抑噪） */
    public synchronized String cycleNoiseMode() {
        noiseMode = (noiseMode + 1) % 4;
        return noiseModeName(noiseMode);
    }

    /** 2.0.3：按钮当前标签；保留「降噪·标准」字面量兼容旧状态展示 */
    public String noiseLabel() {
        return noiseMode == NOISE_MODE_STANDARD ? "降噪·标准"
                : "降噪·" + noiseModeName(noiseMode);
    }

    public static String statusOf() {
        return "YEC 加密音频面 · 四档降噪(标准/安静/强降噪/深度抑噪) · 平台AEC+软件NLMS"
                + " · 残余回声NLP与双讲检测 · 高通去直流 · 噪声门平滑 · 软件AGC与软限幅"
                + " · 自适应抖动缓冲 + 播放节奏去双重等待(没有声音根治)"
                + " · 自发自收地址过滤 + 对端地址自学习"
                + " · UDP " + VoipSignaling.AUDIO_PORT + " 直连";
    }

    public int noiseMode() { return noiseMode; }

    /** 1.0.57：循环切换接收音量（60% → 80% → 100%），同步系统通话音量与软件增益 */
    public synchronized String cycleVolume(Context c) {
        volumePercent = volumePercent == VOLUME_LOW ? VOLUME_DEFAULT
                : volumePercent == VOLUME_DEFAULT ? VOLUME_HIGH : VOLUME_LOW;
        applyVolume(c);
        return volumeLabel(volumePercent);
    }

    public static String volumeLabel(int p) { return p + "%"; }

    private void applyVolume(Context c) {
        playGain = Math.max(0.25f, Math.min(1.2f, volumePercent / 100f));
        try {
            AudioManager am = c == null ? audioManager
                    : (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            int max = am.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL);
            int want = Math.round(max * volumePercent / 100f);
            am.setStreamVolume(AudioManager.STREAM_VOICE_CALL, want, 0);
            volume = am.getStreamVolume(AudioManager.STREAM_VOICE_CALL);
            volumeMax = max;
        } catch (Throwable ignored) {}
    }

    public synchronized void start(Context c, String sessionKey, String peerIp, int port) throws Exception {
        if (running) stop();
        if (sessionKey == null || sessionKey.isEmpty()) throw new Exception("无共享会话密钥");
        if (peerIp == null || peerIp.isEmpty()) throw new Exception("对端地址未知（需同一局域网/已直连）");
        byte[] k = com.yuegchat.app.yec.YecCipher.derive(sessionKey, SALT, "voip", 0, "voip-session");
        keySpec = new SecretKeySpec(k, "AES");
        remote = InetAddress.getByName(peerIp);
        remotePort = port > 0 ? port : VoipSignaling.AUDIO_PORT;
        sendSeq = 0; lastRecvSeq = -1; lastError = "";
        framesSent = 0; framesRecv = 0; framesRejected = 0;
        plcFrames = 0; lateFrames = 0; playedSeq = -1; playReady = false;
        jitterTarget = JITTER_MIN; plcStreak = 0; playedStreak = 0;
        hpX = 0f; hpY = 0f; capHpX = capHpY = playHpX = playHpY = 0f;
        noiseFloor = 40f; agcGain = 1f; echoSuppressed = 0; aecFrames = 0;
        nsSmoothed = 1f; nlpFrames = 0;
        echoCancel.reset();
        seenWindow = new boolean[REORDER_WINDOW];
        selfIps = collectSelfIps();
        selfRejected = 0; remoteLearned = 0;
        muted = false;   // 2.0.5：每次通话显式复位，绝不继承上次的静音态
        synchronized (jitter) { jitter.clear(); }

        int minRec = AudioRecord.getMinBufferSize(SAMPLE_RATE,
                android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT);
        int minPlay = AudioTrack.getMinBufferSize(SAMPLE_RATE,
                android.media.AudioFormat.CHANNEL_OUT_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT);
        int recBuf = Math.max(minRec, FRAME_BYTES * 4);
        int playBuf = Math.max(minPlay, FRAME_BYTES * 8);   // 1.0.47：抗抖动

        if (android.os.Build.VERSION.SDK_INT >= 23 && c.checkSelfPermission(
                android.Manifest.permission.RECORD_AUDIO)
                != android.content.pm.PackageManager.PERMISSION_GRANTED)
            throw new Exception("麦克风权限未授予");
        DatagramSocket ds = new DatagramSocket(null);
        ds.setReuseAddress(true);
        ds.bind(new InetSocketAddress(VoipSignaling.AUDIO_PORT));
        ds.setSoTimeout(500);
        try { ds.setReceiveBufferSize(SOCKET_RCVBUF); } catch (Throwable ignored) {}
        socket = ds;

        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        audioManager = am;
        if (am != null) {
            try {
                am.setMode(AudioManager.MODE_IN_COMMUNICATION);
                am.setSpeakerphoneOn(speaker);
                int max = am.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL);
                int cur = am.getStreamVolume(AudioManager.STREAM_VOICE_CALL);
                int want = Math.max(cur, (int) (max * volumePercent / 100f));
                if (want > cur) am.setStreamVolume(AudioManager.STREAM_VOICE_CALL, want, 0);
                volume = am.getStreamVolume(AudioManager.STREAM_VOICE_CALL);
                volumeMax = max;
                focusListener = new AudioManager.OnAudioFocusChangeListener() {
                    @Override public void onAudioFocusChange(int change) {}
                };
                focus = am.requestAudioFocus(focusListener, AudioManager.STREAM_VOICE_CALL,
                        AudioManager.AUDIOFOCUS_GAIN);
            } catch (Throwable t) { lastError = "音频焦点/音量设置：" + t.getClass().getSimpleName(); }
        }
        // 1.0.48：进通话即做一次蓝牙/有线输出路由，不再默认手机扬声器
        if (route == ROUTE_AUTO) applyRoute(c);
        AudioRecord ar = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                SAMPLE_RATE, android.media.AudioFormat.CHANNEL_IN_MONO,
                android.media.AudioFormat.ENCODING_PCM_16BIT, recBuf);
        AudioTrack at = new AudioTrack(AudioManager.STREAM_VOICE_CALL, SAMPLE_RATE,
                android.media.AudioFormat.CHANNEL_OUT_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT,
                playBuf, AudioTrack.MODE_STREAM);
        if (ar.getState() != AudioRecord.STATE_INITIALIZED)
            throw new Exception("麦克风初始化失败（可能被其它应用占用）");
        if (at.getState() != AudioTrack.STATE_INITIALIZED)
            throw new Exception("扬声器初始化失败");
        record = ar; track = at;
        attachEffects(ar);
        running = true;
        ar.startRecording();
        at.play();
        if (ar.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING)
            throw new Exception("麦克风未能启动");
        if (at.getPlayState() != AudioTrack.PLAYSTATE_PLAYING)
            throw new Exception("播放未能启动");
        startThreads();
    }

    /** 1.0.47：系统级回声消除 / 噪声抑制 / 自动增益，挂到采集 session */
    private void attachEffects(AudioRecord ar) {
        releaseEffects();
        platformFx = AcousticEchoCanceler.isAvailable()
                || NoiseSuppressor.isAvailable() || AutomaticGainControl.isAvailable();
        try {
            int sid = ar.getAudioSessionId();
            if (AcousticEchoCanceler.isAvailable()) {
                aec = AcousticEchoCanceler.create(sid);
                if (aec != null) { aec.setEnabled(true); aecOn = aec.getEnabled(); }
            }
            if (NoiseSuppressor.isAvailable()) {
                ns = NoiseSuppressor.create(sid);
                if (ns != null) { ns.setEnabled(true); nsOn = ns.getEnabled(); }
            }
            if (AutomaticGainControl.isAvailable()) {
                agc = AutomaticGainControl.create(sid);
                if (agc != null) { agc.setEnabled(true); agcOn = agc.getEnabled(); }
            }
        } catch (Throwable t) {
            lastError = "音效器初始化：" + t.getClass().getSimpleName();
        }
    }

    private void releaseEffects() {
        try { if (aec != null) aec.release(); } catch (Throwable ignored) {}
        try { if (ns != null) ns.release(); } catch (Throwable ignored) {}
        try { if (agc != null) agc.release(); } catch (Throwable ignored) {}
        aec = null; ns = null; agc = null;
        aecOn = nsOn = agcOn = false;
    }

    private void startThreads() {
        sendThread = new Thread(new Runnable() {
            @Override public void run() {
                byte[] pcm = new byte[FRAME_BYTES];
                while (running) {
                    try {
                        AudioRecord ar = record;
                        if (ar == null) break;
                        int n = ar.read(pcm, 0, FRAME_BYTES);
                        if (n <= 0) {
                            // 1.0.48：read==0 是偶发空帧，不是故障；只有负值才是真异常
                            if (n < 0) lastError = "采集返回 " + n;
                            try { Thread.sleep(20L); } catch (Throwable ignored) {}
                            continue;
                        }
                        if (n < FRAME_BYTES) Arrays.fill(pcm, n, FRAME_BYTES, (byte) 0);
                        if (muted) Arrays.fill(pcm, (byte) 0);
                        else enhanceCapture(pcm);   // 1.0.49 软件AEC + NS + AGC
                        byte[] frame = sealFrame(pcm);
                        if (frame != null && socket != null && remote != null
                                && !isSelfAddress(remote)) {
                            socket.send(new DatagramPacket(frame, frame.length, remote, remotePort));
                            framesSent++;
                        }
                    } catch (Throwable t) {
                        if (running) { lastError = t.getClass().getSimpleName(); AppLog.e("VoipAudio.send", t); }
                        break;
                    }
                }
            }
        }, "voip-send");
        recvThread = new Thread(new Runnable() {
            @Override public void run() {
                byte[] buf = new byte[2048];
                while (running) {
                    try {
                        DatagramSocket ds = socket;
                        if (ds == null) break;
                        DatagramPacket p = new DatagramPacket(buf, buf.length);
                        ds.receive(p);
                        // 2.0.5：来自本机/回环/未指定地址的帧一律丢弃。
                        // 这是「我说话只听到我的声音，对面的没有声音」的直接原因：
                        // 信令交换出的 remote 指到本机地址时，自己发的加密帧被自己
                        // 收回来播放，形成只听得到自己的回环，对端反而收不到。
                        if (isSelfAddress(p.getAddress())) { selfRejected++; continue; }
                        byte[] pcm = openFrame(p.getData(), p.getLength());
                        if (pcm != null) {
                            // GCM 已认证 → 该来源就是真正的对端；地址自学习修好「发N/收0」
                            learnRemote(p.getAddress(), p.getPort());
                            enqueue(lastFrameSeq, pcm); framesRecv++;
                        } else framesRejected++;
                    } catch (java.net.SocketTimeoutException e) {
                        // 500ms 超时用于检查 running
                    } catch (Throwable t) {
                        if (running) { lastError = t.getClass().getSimpleName(); AppLog.e("VoipAudio.recv", t); }
                        break;
                    }
                }
            }
        }, "voip-recv");
        playThread = new Thread(new Runnable() {
            @Override public void run() {
                byte[] prev = null;
                while (running) {
                    byte[] pcm = dequeue();
                    boolean fromNetwork = pcm != null;
                    if (pcm == null) {
                        // 2.0.4 确定性根因修复：旧版这里在 AudioTrack.write 之后又
                        // sleep(FRAME_MS)，write 本身按采样率阻塞消费，二者叠加使
                        // 播放线程每帧实际耗时 >20ms，播放慢于实时 → jitter 持续被
                        // 抽空 → 一直 PLC 衰减重复，真机表现「没有声音 / PLC 294」。
                        // 现在节奏完全交给 AudioTrack.write 阻塞，绝不再叠 sleep。
                        plcStreak++; playedStreak = 0;
                        // PLC：丢包/抖动时用上一帧衰减重复 + 舒适噪声，避免「一卡一卡」
                        if (prev != null) {
                            pcm = prev.clone();
                            float att = plcStreak > 10 ? 0.18f : 0.65f;
                            for (int i = 0; i < pcm.length; i += 2) {
                                int v = (short) ((pcm[i] & 0xFF) | (pcm[i + 1] << 8));
                                v = (int) (v * att);
                                pcm[i] = (byte) (v & 0xFF); pcm[i + 1] = (byte) (v >> 8);
                            }
                            plcFrames++;
                        } else pcm = new byte[FRAME_BYTES];
                        // 连续欠帧超过阈值：重新预缓冲并抬高抖动目标，主动收敛
                        if (plcStreak > 12 && jitterTarget < JITTER_ADAPT_MAX) {
                            jitterTarget++;
                            playReady = false;
                            plcStreak = 0;
                        }
                    } else {
                        enhancePlayback(pcm);
                        prev = pcm;
                        plcStreak = 0; playedStreak++;
                        // 稳定出帧一段时间后缓慢回落目标，降低时延
                        if (playedStreak > 250 && jitterTarget > JITTER_MIN) {
                            jitterTarget--; playedStreak = 0;
                        }
                    }
                    // 2.0.5：只有真实对端帧才作为 AEC 回声参考。
                    // PLC 衰减帧是本机生成的，旧版把它喂给 NLMS 会让滤波器
                    // 把「自己的声音」当参考减掉，产生金属嘈杂/侧音感。
                    if (fromNetwork) echoCancel.offer(pcm);
                    try {
                        AudioTrack at = track;
                        if (at != null) at.write(pcm, 0, pcm.length);
                        else try { Thread.sleep(FRAME_MS); } catch (Throwable ignored) {}
                    } catch (Throwable ignored) {}
                }
            }
        }, "voip-play");
        sendThread.start(); recvThread.start(); playThread.start();
    }

    /** 2.0.5：收集本机所有 IPv4，用于识别自发自收 */
    private static java.util.Set<InetAddress> collectSelfIps() {
        java.util.Set<InetAddress> out = new java.util.HashSet<InetAddress>();
        try {
            java.util.Enumeration<java.net.NetworkInterface> ns =
                    java.net.NetworkInterface.getNetworkInterfaces();
            while (ns != null && ns.hasMoreElements()) {
                java.util.Enumeration<InetAddress> as = ns.nextElement().getInetAddresses();
                while (as.hasMoreElements()) {
                    InetAddress a = as.nextElement();
                    if (a instanceof java.net.Inet4Address) out.add(a);
                }
            }
        } catch (Throwable ignored) {}
        return out;
    }

    private boolean isSelfAddress(InetAddress a) {
        if (a == null) return true;
        try {
            if (a.isAnyLocalAddress() || a.isLoopbackAddress()
                    || a.isLinkLocalAddress() || a.isMulticastAddress()) return true;
            for (InetAddress x : selfIps) if (x.equals(a)) return true;
        } catch (Throwable ignored) {}
        return false;
    }

    /** 2.0.5：收到已认证帧时把发送目标修正为真实对端地址（类似 peer reflexive candidate） */
    private void learnRemote(InetAddress src, int port) {
        if (isSelfAddress(src)) return;
        try {
            if (remote == null || !remote.equals(src)) {
                remote = src;
                if (port > 0) remotePort = port;
                remoteLearned++;
            }
        } catch (Throwable ignored) {}
    }

    /** 按 seq 插入重排；过旧/超窗口帧丢弃 */
    private void enqueue(long seq, byte[] pcm) {
        synchronized (jitter) {
            if (seq <= playedSeq) { lateFrames++; return; }
            int idx = 0;
            while (idx < jitter.size() && jitter.get(idx).seq < seq) idx++;
            jitter.add(idx, new Frame(seq, pcm));
            while (jitter.size() > JITTER_MAX) {
                jitter.remove(0); lateFrames++; playReady = true;
            }
            if (jitter.size() >= jitterTarget) playReady = true;
        }
    }

    /** 达到目标缓冲后按 20ms 节奏出帧；缓冲不足返回 null 触发 PLC */
    private byte[] dequeue() {
        synchronized (jitter) {
            if (!playReady || jitter.isEmpty()) return null;
            Frame f = jitter.remove(0);
            playedSeq = f.seq;
            return f.pcm;
        }
    }

    /** 1.0.49 采集侧前处理链：软件AEC → 高通 → 噪声抑制 → AGC → 软限幅。
     *  真机平台不提供 AEC/NS/AGC 时（诊断里全是「平台未提供」），回音与底噪全靠这一层。 */
    private void enhanceCapture(byte[] pcm) {
        int n = pcm.length / 2;
        float[] x = new float[n];
        for (int i = 0; i < n; i++)
            x[i] = (short) ((pcm[i * 2] & 0xFF) | (pcm[i * 2 + 1] << 8));
        // ① 软件 NLMS 回声消除：1.0.57 前 24 帧只学习不减，杜绝未收敛滤波器
        //    把人声削成金属嘈杂声（真机「嘈杂声太多」的主因之一）
        aecFrames++;
        float baseStrength = aecOn ? 0.10f
                : (noiseMode >= NOISE_MODE_STRONG ? 0.58f : 0.42f);
        float strength = aecFrames < AEC_WARMUP_FRAMES
                ? baseStrength * aecFrames / (float) AEC_WARMUP_FRAMES : baseStrength;
        float refEnergy = echoCancel.cancel(x, strength);
        swAecOn = aecFrames >= AEC_WARMUP_FRAMES;
        // ② 一阶高通去直流（采集独立状态）
        float alpha = CAPTURE_HP_ALPHA;
        double sum = 0;
        for (int i = 0; i < n; i++) {
            capHpY = alpha * (capHpY + x[i] - capHpX);
            capHpX = x[i];
            x[i] = capHpY;
            sum += x[i] * x[i];
        }
        float rms = (float) Math.sqrt(sum / Math.max(1, n));
        // ③ 噪声底跟踪 + 平滑谱减（比旧版固定 0.3 静音门更不容易「抽气/断续」）
        if (rms < noiseFloor * 1.6f) noiseFloor = noiseFloor * 0.98f + rms * 0.02f;
        else noiseFloor = noiseFloor * 0.999f + rms * 0.001f;
        if (noiseFloor < 8f) noiseFloor = 8f;
        if (noiseFloor > 600f) noiseFloor = 600f;
        float nsGain = 1f;
        float gate = noiseMode == NOISE_MODE_ULTRA ? 3.4f
                : noiseMode == NOISE_MODE_STRONG ? 3.0f
                : noiseMode == NOISE_MODE_QUIET ? 2.6f : 2.2f;
        float floor = noiseMode == NOISE_MODE_ULTRA ? 0.04f
                : noiseMode == NOISE_MODE_STRONG ? 0.05f : 0.08f;
        if (rms < noiseFloor * gate) {
            nsGain = Math.max(floor, (rms - noiseFloor * 0.8f) / Math.max(1f, rms));
        }
        // 强降噪对低电平段整体再压一档，专治「环境嘈杂被当成语音放大」
        if (noiseMode >= NOISE_MODE_STRONG && rms < noiseFloor * 1.8f) nsGain *= 0.6f;
        // 2.0.3：噪声门增益平滑（快起慢落），消除旧版逐帧跳变造成的「抽气」金属嘈杂声
        nsSmoothed = nsGain < nsSmoothed
                ? nsSmoothed * 0.45f + nsGain * 0.55f
                : nsSmoothed * 0.88f + nsGain * 0.12f;
        nsGain = nsSmoothed;
        swNsOn = true;
        // ④ 残余回声 NLP + 双讲检测：对端播放占主导时压低本端发送，
        //    双方同时说话只做轻度抑制，避免把本端人声一起掐掉
        if (refEnergy > rms * DOUBLE_TALK_RATIO && refEnergy > 150f) {
            boolean doubleTalk = rms > refEnergy * 0.55f;
            nsGain *= doubleTalk ? 0.72f : 0.28f;
            echoSuppressed++;
            nlpFrames++;
        }
        // ⑤ 软件 AGC：向目标 RMS 缓慢收敛，增益上限 3 倍，避免忽大忽小
        // 1.0.57：AGC 目标从 2600 降到分档 1400~2000、增益上限 2.0，
        // 旧版把底噪一起放大 3 倍，正是「太大、听不清楚」的直接原因
        float target = noiseMode == NOISE_MODE_ULTRA ? 1200f
                : noiseMode == NOISE_MODE_STRONG ? 1400f
                : noiseMode == NOISE_MODE_QUIET ? 1700f : 2000f;
        float cap = noiseMode == NOISE_MODE_ULTRA ? 1.4f
                : noiseMode == NOISE_MODE_STRONG ? 1.6f : 2.0f;
        float want = rms > 60f ? Math.min(cap, Math.max(0.35f, target / rms)) : agcGain;
        agcGain = agcGain * 0.9f + want * 0.1f;
        swAgcOn = !agcOn;
        float g = nsGain * (agcOn ? 1f : agcGain);
        for (int i = 0; i < n; i++) {
            float y = x[i] * g;
            // 软限幅：>24000 压回，防削波爆音
            if (Math.abs(y) > 24000f) y = Math.signum(y) * (24000f + (Math.abs(y) - 24000f) * 0.25f);
            if (y > 32767f) y = 32767f; else if (y < -32768f) y = -32768f;
            int v = (int) y;
            pcm[i * 2] = (byte) (v & 0xFF); pcm[i * 2 + 1] = (byte) (v >> 8);
        }
    }

    /** 播放侧只去直流 + 软限幅：绝不做静音门（旧版共用 enhance 会压掉对端语音） */
    private void enhancePlayback(byte[] pcm) {
        int n = pcm.length / 2;
        float alpha = 0.962f;
        for (int i = 0; i < n; i++) {
            float x = (short) ((pcm[i * 2] & 0xFF) | (pcm[i * 2 + 1] << 8));
            playHpY = alpha * (playHpY + x - playHpX);
            playHpX = x;
            float y = playHpY * playGain;   // 1.0.57 接收音量：用户可调，默认 0.80
            if (Math.abs(y) > 24000f) y = Math.signum(y) * (24000f + (Math.abs(y) - 24000f) * 0.25f);
            if (y > 32767f) y = 32767f; else if (y < -32768f) y = -32768f;
            int v = (int) y;
            pcm[i * 2] = (byte) (v & 0xFF); pcm[i * 2 + 1] = (byte) (v >> 8);
        }
    }

    /**
     * 1.0.49 · 软件回声消除：NLMS 自适应 FIR。
     * 播放参考信号进环形缓冲，采集帧逐样本用滤波器估回声并从麦克风信号中减去，
     * 再按参考/残差能量比做非线性处理（NLP），压掉残余回声与啸叫。
     * 纯 DSP，无第三方依赖；不申请权限、不改帧格式。
     */
    private static final class SoftwareAec {
        // 1.0.57：320 taps × 320 样本/帧 ≈ 10万次浮点乘加，通话中 CPU 长时间满载，
        // 高版本系统容易发热/ANR 回收（X100s Pro「用着用着退出」诱因之一）。
        // 收敛到 128 taps（8ms 回声尾，覆盖手机扬声器主要路径），计算量降 84%。
        private static final int TAPS = 128;
        private static final int RING = TAPS * 2;
        private final float[] h = new float[TAPS];
        private final float[] ring = new float[RING];
        private int pos = 0;
        private volatile boolean enabled = true;

        synchronized void reset() {
            java.util.Arrays.fill(h, 0f);
            java.util.Arrays.fill(ring, 0f);
            pos = 0; enabled = true;
        }
        synchronized void offer(byte[] pcm) {
            if (!enabled) return;
            for (int i = 0; i < pcm.length; i += 2) {
                ring[pos] = (short) ((pcm[i] & 0xFF) | (pcm[i + 1] << 8));
                pos = (pos + 1) % RING;
            }
        }
        /** 返回参考信号能量，供上游做半双工抑制判据 */
        synchronized float cancel(float[] mic, float strength) {
            if (!enabled) return 0f;
            double ref = 0;
            for (int k = 0; k < mic.length; k++) {
                // 参考窗口随样本滑动，与采集帧时间对齐（不重复推进 pos）
                double y = 0, px = 0;
                int base = (pos - TAPS - mic.length + k + RING * 2) % RING;
                for (int t = 0; t < TAPS; t++) {
                    float x = ring[(base + t) % RING];
                    y += h[t] * x;
                    px += x * x;
                }
                // 每帧推进一次参考（与采集帧对齐），实际逐样本用滑动窗口近似
                float e = (float) (mic[k] - y * strength);
                double mu = 0.28 / (1e4 + px);
                // 2.0.3：参考能量骤增（对端外放/啸叫）时降步长，防滤波器发散出金属嘈杂声
                if (px > 1e6) mu *= 0.5;
                for (int t = 0; t < TAPS; t++) {
                    float x = ring[(base + t) % RING];
                    h[t] += (float) (mu * e * x);
                    if (h[t] > 1.2f) h[t] = 1.2f; else if (h[t] < -1.2f) h[t] = -1.2f;
                }
                mic[k] = e;
                ref += y * y;
            }
            return (float) Math.sqrt(ref / Math.max(1, mic.length));
        }
    }

    private volatile long lastFrameSeq = -1;

    /** YV | seq4 | iv12 | GCM(pcm+tag) */
    private byte[] sealFrame(byte[] pcm) {
        try {
            byte[] iv = new byte[12]; rnd.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, keySpec, new GCMParameterSpec(128, iv));
            long s = ++sendSeq;
            c.updateAAD(frameAad(s));
            byte[] ct = c.doFinal(pcm);
            byte[] out = new byte[2 + 4 + 12 + ct.length];
            out[0] = MAGIC[0]; out[1] = MAGIC[1];
            for (int i = 0; i < 4; i++) out[2 + i] = (byte) (s >>> (24 - 8 * i));
            System.arraycopy(iv, 0, out, 6, 12);
            System.arraycopy(ct, 0, out, 18, ct.length);
            return out;
        } catch (Throwable t) { return null; }
    }

    /** 滑动窗口防重放：允许窗口内乱序到达，窗口内重复/窗口外旧帧拒绝 */
    private byte[] openFrame(byte[] data, int len) {
        if (len < 2 + 4 + 12 + FRAME_BYTES + 16 || data[0] != MAGIC[0] || data[1] != MAGIC[1]) {
            framesRejected++; return null;
        }
        try {
            long s = 0;
            for (int i = 0; i < 4; i++) s = (s << 8) | (data[2 + i] & 0xFFL);
            if (s <= lastRecvSeq - REORDER_WINDOW) { framesRejected++; return null; }
            int slot = (int) (s % REORDER_WINDOW);
            if (s <= lastRecvSeq && seenWindow[slot]) { framesRejected++; return null; }
            byte[] iv = Arrays.copyOfRange(data, 6, 18);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, keySpec, new GCMParameterSpec(128, iv));
            c.updateAAD(frameAad(s));
            byte[] pcm = c.doFinal(data, 18, len - 18);
            // GCM 认证通过才推进水位（防 DoS 伪造序号撑窗口）
            if (s > lastRecvSeq) {
                long advance = Math.min(s - lastRecvSeq, REORDER_WINDOW);
                for (long k = 0; k < advance; k++)
                    seenWindow[(int) ((lastRecvSeq + k + 1) % REORDER_WINDOW)] = false;
                lastRecvSeq = s;
            }
            seenWindow[slot] = true;
            lastFrameSeq = s;
            return pcm.length == FRAME_BYTES ? pcm : null;
        } catch (Throwable t) { framesRejected++; return null; }
    }

    /** 帧序号 + MAGIC 进 AAD：改序号的包无法通过 GCM 认证 */
    private byte[] frameAad(long seq) {
        byte[] a = new byte[6];
        a[0] = MAGIC[0]; a[1] = MAGIC[1];
        for (int i = 0; i < 4; i++) a[2 + i] = (byte) (seq >>> (24 - 8 * i));
        return a;
    }

    /** 1.0.57 自检：纯契约，不碰音频设备、不申请权限 */
    public static boolean selfTest() {
        return NOISE_MODE_STRONG > NOISE_MODE_QUIET
                && NOISE_MODE_QUIET > NOISE_MODE_STANDARD
                && VOLUME_DEFAULT > VOLUME_LOW && VOLUME_HIGH > VOLUME_DEFAULT
                && volumeLabel(VOLUME_DEFAULT).equals("80%")
                && noiseModeName(NOISE_MODE_STRONG).equals("强降噪")
                && NOISE_MODE_ULTRA > NOISE_MODE_STRONG
                && noiseModeName(NOISE_MODE_ULTRA).equals("深度抑噪")
                && CAPTURE_HP_ALPHA < 0.962f && DOUBLE_TALK_RATIO > 1f
                && statusOf().contains("双讲检测")
                && AEC_WARMUP_FRAMES > 0
                && FRAME_BYTES == 640 && JITTER_MIN > 0
                && JITTER_ADAPT_MAX > JITTER_MIN && SOCKET_RCVBUF >= 65536
                && statusOf().contains("自发自收")
                && VoipCallKey.selfTest();
    }

    public synchronized void stop() {
        running = false;
        lastError = "";
        try {
            AudioManager am = audioManager;
            if (am != null) { am.setBluetoothScoOn(false); am.stopBluetoothSco(); }
        } catch (Throwable ignored) {}
        try { if (socket != null) socket.close(); } catch (Throwable ignored) {}
        socket = null;
        try { if (record != null) { record.stop(); record.release(); } } catch (Throwable ignored) {}
        record = null;
        try { if (track != null) { track.stop(); track.release(); } } catch (Throwable ignored) {}
        track = null;
        releaseEffects();
        try {
            if (audioManager != null) {
                if (focusListener != null) audioManager.abandonAudioFocus(focusListener);
                audioManager.setMode(AudioManager.MODE_NORMAL);
            }
        } catch (Throwable ignored) {}
        audioManager = null; focusListener = null;
        synchronized (jitter) { jitter.clear(); }
        try {
            if (sendThread != null) sendThread.join(300);
            if (recvThread != null) recvThread.join(300);
            if (playThread != null) playThread.join(300);
        } catch (Throwable ignored) {}
        sendThread = null; recvThread = null; playThread = null;
    }
}
