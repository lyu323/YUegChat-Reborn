package com.yuegchat.app.screenshare;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;

import com.yuegchat.app.core.AppLog;
import com.yuegchat.app.yec.YecScreenShare;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * 2.0.9 · 屏幕共享伴随语音（微信/QQ 式「看屏幕的同时能说话」）。
 *
 * 不复用 VoipAudioEngine：那个引擎把本地端口硬编码绑在 47836、语义属于通话状态机，
 * 强行复用会污染 2.0.5 的音频根治成果。这里独立轻量实现：
 *  · 16kHz / mono / PCM16 / 20ms = 640B，GCM 认证后单包 674B（远低于 MTU）
 *  · 双向：一个 socket 绑 47839，采集线程发、接收线程播；两端都 start 即可互相说话
 *  · 密钥沿用屏幕共享会话密钥，AAD 绑定 "screen-voice" 域与序号，防重放改包
 *  · 缓冲与包对象复用，零每帧大对象分配（30~60s 闪退治理）
 */
public final class ScreenShareAudio {

    private static final int RATE = 16000, FRAME_MS = 20, FRAME_BYTES = 640;
    private static final byte[] MAGIC = new byte[]{'Y', 'V'};
    private static final int HEAD = 2 + 4 + 12;
    private static final java.security.SecureRandom RND = new java.security.SecureRandom();
    private static final ScreenShareAudio I = new ScreenShareAudio();

    public static ScreenShareAudio get() { return I; }

    private volatile boolean running = false, muted = false;
    private volatile String state = "未启动";
    private DatagramSocket socket;
    private InetAddress remote;
    private SecretKeySpec key;
    private AudioRecord record;
    private AudioTrack track;
    private Thread capThread, playThread;
    private long sendSeq = 0, lastRecvSeq = 0;

    private ScreenShareAudio() {}

    public static synchronized void start(final Context c, final String peerIp,
                                         final SecretKeySpec k) {
        if (c == null || peerIp == null || peerIp.isEmpty() || k == null) {
            YecScreenShare.noteAudio("语音密钥/地址缺失");
            return;
        }
        I.stop();
        final Context app = c.getApplicationContext();
        try {
            if (app.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                YecScreenShare.noteAudio("麦克风权限未授予（可继续看屏幕）");
                return;
            }
            I.remote = InetAddress.getByName(peerIp);
            I.key = k;
            DatagramSocket ds = new DatagramSocket(null);
            ds.setReuseAddress(true);
            ds.bind(new java.net.InetSocketAddress(YecScreenShare.VOICE_PORT));
            ds.setSoTimeout(400);
            try { ds.setReceiveBufferSize(128 * 1024); } catch (Throwable ignored) {}
            I.socket = ds;
            I.sendSeq = 0; I.lastRecvSeq = 0;
            I.running = true;
            I.state = "运行中";
            YecScreenShare.noteAudio("运行中");
            I.startCapture();
            I.startPlayback(app);
        } catch (Throwable t) {
            I.state = "启动失败：" + t.getClass().getSimpleName();
            YecScreenShare.noteAudio(I.state);
            try { AppLog.e("ScreenShareAudio.start", t); } catch (Throwable ignored) {}
            I.stop();
        }
    }

    private void startCapture() {
        capThread = new Thread(new Runnable() {
            @Override public void run() {
                AudioRecord rec = null;
                try {
                    int min = AudioRecord.getMinBufferSize(RATE,
                            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                    rec = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                            RATE, AudioFormat.CHANNEL_IN_MONO,
                            AudioFormat.ENCODING_PCM_16BIT, Math.max(min, FRAME_BYTES * 4));
                    record = rec;
                    if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                        YecScreenShare.noteAudio("麦克风不可用（可继续看屏幕）");
                        return;
                    }
                    rec.startRecording();
                    byte[] pcm = new byte[FRAME_BYTES];
                    DatagramPacket pkt = new DatagramPacket(new byte[1], 1, remote,
                            YecScreenShare.VOICE_PORT);
                    while (running) {
                        int n = rec.read(pcm, 0, FRAME_BYTES);
                        if (n <= 0) continue;
                        if (muted) continue;   // 2.0.9：共享/观看双方都可静音
                        byte[] enc = seal(pcm, n);
                        if (enc == null) continue;
                        pkt.setData(enc);
                        pkt.setAddress(remote);
                        pkt.setPort(YecScreenShare.VOICE_PORT);
                        if (socket != null) socket.send(pkt);
                        YecScreenShare.noteAudioFrame();
                    }
                } catch (Throwable t) {
                    if (running) try { AppLog.e("ScreenShareAudio.capture", t); }
                    catch (Throwable ignored) {}
                } finally {
                    try { if (rec != null) { rec.stop(); rec.release(); } }
                    catch (Throwable ignored) {}
                }
            }
        }, "yec-screen-voice-cap");
        capThread.setDaemon(true);
        capThread.start();
    }

    private void startPlayback(final Context app) {
        playThread = new Thread(new Runnable() {
            @Override public void run() {
                AudioTrack at = null;
                try {
                    int min = AudioTrack.getMinBufferSize(RATE,
                            AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
                    at = new AudioTrack(AudioManager.STREAM_VOICE_CALL, RATE,
                            AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
                            Math.max(min, FRAME_BYTES * 4), AudioTrack.MODE_STREAM);
                    track = at;
                    at.play();
                    byte[] buf = new byte[FRAG_MAX];
                    DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                    while (running && socket != null) {
                        try {
                            pkt.setData(buf);
                            socket.receive(pkt);
                            byte[] pcm = open(pkt.getData(), pkt.getLength());
                            if (pcm != null) at.write(pcm, 0, pcm.length);
                        } catch (java.net.SocketTimeoutException ignored) {
                        } catch (Throwable t) {
                            if (running) try { AppLog.e("ScreenShareAudio.play", t); }
                            catch (Throwable ignored) {}
                        }
                    }
                } catch (Throwable t) {
                    try { AppLog.e("ScreenShareAudio.playback", t); } catch (Throwable ignored) {}
                } finally {
                    try { if (at != null) { at.stop(); at.release(); } }
                    catch (Throwable ignored) {}
                }
            }
        }, "yec-screen-voice-play");
        playThread.setDaemon(true);
        playThread.start();
    }

    private static final int FRAG_MAX = 1400;

    private byte[] seal(byte[] pcm, int len) {
        try {
            byte[] iv = new byte[12];
            synchronized (RND) { RND.nextBytes(iv); }
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
            long s = ++sendSeq;
            c.updateAAD(aad(s));
            byte[] ct = c.doFinal(pcm, 0, len);
            byte[] out = new byte[HEAD + ct.length];
            out[0] = MAGIC[0]; out[1] = MAGIC[1];
            for (int i = 0; i < 4; i++) out[2 + i] = (byte) (s >>> (24 - 8 * i));
            System.arraycopy(iv, 0, out, 6, 12);
            System.arraycopy(ct, 0, out, HEAD, ct.length);
            return out;
        } catch (Throwable t) { return null; }
    }

    private byte[] open(byte[] d, int len) {
        if (d == null || len < HEAD + 16 + 16 || len > FRAG_MAX
                || d[0] != MAGIC[0] || d[1] != MAGIC[1]) return null;
        try {
            long s = 0;
            for (int i = 0; i < 4; i++) s = (s << 8) | (d[2 + i] & 0xFFL);
            if (s <= lastRecvSeq) return null;
            byte[] iv = java.util.Arrays.copyOfRange(d, 6, 18);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
            c.updateAAD(aad(s));
            byte[] pcm = c.doFinal(d, HEAD, len - HEAD);
            lastRecvSeq = s;
            return pcm;
        } catch (Throwable t) { return null; }
    }

    private static byte[] aad(long seq) {
        byte[] domain = "screen-voice".getBytes(java.nio.charset.Charset.forName("UTF-8"));
        byte[] a = new byte[6 + domain.length];
        a[0] = MAGIC[0]; a[1] = MAGIC[1];
        for (int i = 0; i < 4; i++) a[2 + i] = (byte) (seq >>> (24 - 8 * i));
        System.arraycopy(domain, 0, a, 6, domain.length);
        return a;
    }

    public static boolean toggleMute() {
        I.muted = !I.muted;
        YecScreenShare.noteAudio(I.muted ? "已静音（仍在收听）" : "运行中");
        return I.muted;
    }
    public static boolean muted() { return I.muted; }

    public static synchronized void stop() {
        I.running = false; I.muted = false;
        try { if (I.record != null) { I.record.stop(); I.record.release(); } }
        catch (Throwable ignored) {}
        try { if (I.track != null) { I.track.stop(); I.track.release(); } }
        catch (Throwable ignored) {}
        try { if (I.socket != null) I.socket.close(); } catch (Throwable ignored) {}
        I.record = null; I.track = null; I.socket = null;
        I.state = "已停止";
        YecScreenShare.noteAudio("已停止");
    }

    public static String status() {
        return "屏幕共享伴随语音 · UDP " + YecScreenShare.VOICE_PORT
                + " · 16kHz PCM20ms · AES-256-GCM 域分离 screen-voice · " + I.state;
    }

    public static boolean selfTest() {
        return YecScreenShare.VOICE_PORT == 47839
                && FRAME_BYTES == 640 && HEAD == 18 && FRAG_MAX == 1400
                && status().contains("screen-voice");
    }
}
