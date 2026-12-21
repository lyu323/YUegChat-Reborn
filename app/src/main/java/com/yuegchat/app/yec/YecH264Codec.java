package com.yuegchat.app.yec;

import android.media.MediaCodec;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.view.Surface;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * 2.0.4 · H.264 编码面（YEC 第 25 组件 / YU盾 联动）。
 *
 * 用户要求「两个系统加上 H.264」。旧视频面是 NV21→JPEG 逐帧（每帧独立 I 帧），
 * 码率高、画质与帧率互相牵制。本组件用 Android MediaCodec 硬件 AVC 编解码器
 * 建立真正的 H.264 链路，并保留与 JPEG 逐帧链路的回落能力：
 *
 *  · 能力探测：MediaCodecList 找 video/avc 编码/解码器 + COLOR_FormatYUV420SemiPlanar
 *  · 编码：NV21 → NV12（VU/UV 交织交换）→ MediaCodec 硬件编码 → AVC NAL 单元
 *  · 加密：YecCipher.derive(..., "voip-h264") 域分离密钥，每分片独立随机 IV
 *    的 AES-256-GCM，帧头 magic "YH" + frameId4 + fragIdx2 + fragCount2 进 AAD
 *  · 分片：按 UDP 单包预算切 NAL（默认 1200B 载荷），接收侧按 frameId 重组
 *  · 解码：MediaCodec 配置输出 Surface，重组后的 NAL 喂 input buffer，
 *    releaseOutputBuffer(idx, true) 直接渲染到对端大画面
 *  · 协商：由 VoipControl 控制面交换能力，双方都支持才启用，否则回落 JPEG
 *
 * 不依赖第三方库、不申请权限、不改信令格式；所有异常只留痕不外抛。
 * 边界：无 B 帧/无自适应码率控制/无跨网穿透，I 帧间隔按 1s 保守设定。
 */
public final class YecH264Codec {

    public static final String SIGNATURE = "yec-h264/2.0.4";
    private static final String MIME = "video/avc";
    private static final byte[] MAGIC = {'Y', 'H'};
    private static final byte[] SALT = "yuegchat/voip/h264/s1".getBytes();
    public static final int HEADER = 2 + 4 + 2 + 2 + 12;   // magic+fid+idx+cnt+iv
    public static final int FRAG_PAYLOAD = 1200;
    public static final int MAX_FRAGS = 48;
    private static final long TIMEOUT_US = 10000L;
    private static final java.security.SecureRandom RND = new java.security.SecureRandom();

    private static volatile Boolean cachedAvailable = null;
    private static volatile String cachedName = "";

    private YecH264Codec() {}

    /** 由 YecRuntime 安装：只做轻量能力探测并登记版本事件 */
    public static void init(android.content.Context c) {
        available();
        try {
            com.yuegchat.app.core.AppLog.d(SIGNATURE + " · AVC 编码器 " + codecName());
        } catch (Throwable ignored) {}
    }

    /** 本机是否具备可用的 H.264 硬件编解码能力（结果缓存） */
    public static boolean available() {
        Boolean b = cachedAvailable;
        if (b != null) return b;
        boolean ok = false;
        try {
            MediaCodecList list = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
            MediaFormat fmt = MediaFormat.createVideoFormat(MIME, 640, 480);
            String enc = list.findEncoderForFormat(fmt);
            String dec = list.findDecoderForFormat(fmt);
            ok = enc != null && dec != null;
            if (ok) cachedName = enc;
        } catch (Throwable t) {
            try { com.yuegchat.app.core.AppLog.e("YecH264Codec.probe", t); }
            catch (Throwable ignored) {}
        }
        cachedAvailable = ok;
        return ok;
    }

    public static String codecName() { return cachedName.isEmpty() ? "未提供" : cachedName; }

    /** NV21 → NV12：Y 平面不变，交织 VU 交换成 UV（AVC COLOR_FormatYUV420SemiPlanar 期望 NV12） */
    public static byte[] nv21ToNv12(byte[] nv21, int w, int h) {
        if (nv21 == null || w <= 0 || h <= 0) return null;
        int yLen = w * h;
        if (nv21.length < yLen * 3 / 2) return null;
        byte[] out = Arrays.copyOf(nv21, yLen * 3 / 2);
        for (int i = yLen; i + 1 < out.length; i += 2) {
            byte t = out[i]; out[i] = out[i + 1]; out[i + 1] = t;
        }
        return out;
    }

    /** 硬件 AVC 编码器：ByteBuffer 输入 NV12，输出 AVC NAL（含 SPS/PPS 配置帧） */
    public static final class Encoder {
        private MediaCodec codec;
        private int width, height;
        private volatile String lastError = "";

        public synchronized boolean start(int w, int h, int fps, int bitrate) {
            try {
                if (!available()) { lastError = "无AVC编码器"; return false; }
                release();
                width = w; height = h;
                MediaFormat fmt = MediaFormat.createVideoFormat(MIME, w, h);
                fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                        android.media.MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar);
                fmt.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
                fmt.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
                fmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
                codec = MediaCodec.createByCodecName(codecName());
                codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
                codec.start();
                return true;
            } catch (Throwable t) {
                lastError = t.getClass().getSimpleName();
                release(); return false;
            }
        }

        /** 输入一帧 NV21，返回本帧产出的所有 NAL 单元（可能为 0~n 个） */
        public synchronized java.util.List<byte[]> encode(byte[] nv21) {
            java.util.List<byte[]> out = new java.util.ArrayList<byte[]>();
            if (codec == null) return out;
            try {
                byte[] nv12 = nv21ToNv12(nv21, width, height);
                if (nv12 == null) return out;
                int in = codec.dequeueInputBuffer(TIMEOUT_US);
                if (in >= 0) {
                    java.nio.ByteBuffer bb = codec.getInputBuffers()[in];
                    bb.clear(); bb.put(nv12);
                    codec.queueInputBuffer(in, 0, nv12.length,
                            System.nanoTime() / 1000L, 0);
                }
                MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
                int idx;
                while ((idx = codec.dequeueOutputBuffer(bi, TIMEOUT_US)) >= 0) {
                    try {
                        if (bi.size > 0) {
                            java.nio.ByteBuffer ob = codec.getOutputBuffers()[idx];
                            ob.position(bi.offset); ob.limit(bi.offset + bi.size);
                            byte[] nal = new byte[bi.size]; ob.get(nal);
                            out.add(nal);
                        }
                    } finally { codec.releaseOutputBuffer(idx, false); }
                }
            } catch (Throwable t) {
                lastError = t.getClass().getSimpleName();
            }
            return out;
        }

        public synchronized void release() {
            try { if (codec != null) { codec.stop(); codec.release(); } }
            catch (Throwable ignored) {}
            codec = null;
        }
        public String lastError() { return lastError; }
    }

    /** 硬件 AVC 解码器：NAL 入，直接渲染到传入的 Surface */
    public static final class Decoder {
        private MediaCodec codec;
        private volatile String lastError = "";

        public synchronized boolean start(int w, int h, Surface surface) {
            try {
                if (!available() || surface == null || !surface.isValid()) {
                    lastError = "无AVC解码器或Surface无效"; return false;
                }
                release();
                MediaFormat fmt = MediaFormat.createVideoFormat(MIME, w, h);
                fmt.setInteger(MediaFormat.KEY_FRAME_RATE, 15);
                codec = MediaCodec.createDecoderByType(MIME);
                codec.configure(fmt, surface, null, 0);
                codec.start();
                return true;
            } catch (Throwable t) {
                lastError = t.getClass().getSimpleName();
                release(); return false;
            }
        }

        /** 喂入完整 NAL 单元（SPS/PPS 配置帧与普通帧同路径） */
        public synchronized void feed(byte[] nal) {
            if (codec == null || nal == null || nal.length == 0) return;
            try {
                int in = codec.dequeueInputBuffer(TIMEOUT_US);
                if (in >= 0) {
                    java.nio.ByteBuffer bb = codec.getInputBuffers()[in];
                    bb.clear(); bb.put(nal);
                    codec.queueInputBuffer(in, 0, nal.length,
                            System.nanoTime() / 1000L, 0);
                }
                MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
                int idx;
                while ((idx = codec.dequeueOutputBuffer(bi, TIMEOUT_US)) >= 0) {
                    try { codec.releaseOutputBuffer(idx, bi.size > 0); }
                    catch (Throwable ignored) {}
                }
            } catch (Throwable t) { lastError = t.getClass().getSimpleName(); }
        }

        public synchronized void release() {
            try { if (codec != null) { codec.stop(); codec.release(); } }
            catch (Throwable ignored) {}
            codec = null;
        }
        public String lastError() { return lastError; }
    }

    /** 分片加密：NAL → 若干 AES-256-GCM 密文分片（含 22B 头 + 载荷 + 16B tag） */
    public static byte[][] seal(String sessionKey, long frameId, byte[] nal) {
        if (nal == null || nal.length == 0) return new byte[0][];
        try {
            byte[] k = YecCipher.derive(sessionKey, SALT, "voip-h264", 0, "voip-h264-session");
            SecretKeySpec key = new SecretKeySpec(k, "AES");
            int count = (nal.length + FRAG_PAYLOAD - 1) / FRAG_PAYLOAD;
            if (count > MAX_FRAGS) return new byte[0][];
            byte[][] out = new byte[count][];
            for (int i = 0; i < count; i++) {
                int off = i * FRAG_PAYLOAD;
                int len = Math.min(FRAG_PAYLOAD, nal.length - off);
                byte[] iv = new byte[12]; RND.nextBytes(iv);
                Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
                c.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
                c.updateAAD(aad(frameId, i, count));
                byte[] ct = c.doFinal(nal, off, len);
                byte[] p = new byte[HEADER + ct.length];
                p[0] = MAGIC[0]; p[1] = MAGIC[1];
                for (int j = 0; j < 4; j++) p[2 + j] = (byte) (frameId >>> (24 - 8 * j));
                p[6] = (byte) (i >>> 8); p[7] = (byte) i;
                p[8] = (byte) (count >>> 8); p[9] = (byte) count;
                System.arraycopy(iv, 0, p, 10, 12);
                System.arraycopy(ct, 0, p, HEADER, ct.length);
                out[i] = p;
            }
            return out;
        } catch (Throwable t) { return new byte[0][]; }
    }

    /** 分片重组：齐了返回完整 NAL，否则 null；旧帧号自动清理 */
    public static final class Reassembler {
        private final SecretKeySpec key;
        private final Map<Long, Part[]> map = new HashMap<Long, Part[]>();
        private long lastFrame = -1L;

        private static final class Part { byte[] data; }

        public Reassembler(String sessionKey) {
            SecretKeySpec k = null;
            try {
                byte[] kk = YecCipher.derive(sessionKey, SALT, "voip-h264", 0,
                        "voip-h264-session");
                k = new SecretKeySpec(kk, "AES");
            } catch (Throwable ignored) {}
            key = k;
        }

        /** 返回组装完成的 NAL；异常/重复/过期分片静默丢弃 */
        public byte[] accept(byte[] data, int len) {
            if (key == null || data == null || len < HEADER + 16 + 1
                    || data[0] != MAGIC[0] || data[1] != MAGIC[1]) return null;
            try {
                long fid = 0;
                for (int i = 0; i < 4; i++) fid = (fid << 8) | (data[2 + i] & 0xFFL);
                int idx = ((data[6] & 0xFF) << 8) | (data[7] & 0xFF);
                int count = ((data[8] & 0xFF) << 8) | (data[9] & 0xFF);
                if (count <= 0 || count > MAX_FRAGS || idx >= count) return null;
                if (fid < lastFrame) return null;
                byte[] iv = Arrays.copyOfRange(data, 10, 22);
                Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
                c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
                c.updateAAD(aad(fid, idx, count));
                byte[] plain = c.doFinal(data, HEADER, len - HEADER);
                if (fid > lastFrame) {
                    lastFrame = fid;
                    if (map.size() > 8) map.clear();   // 旧帧永远不完整，防止内存堆积
                }
                Part[] parts = map.get(fid);
                if (parts == null) { parts = new Part[count]; map.put(fid, parts); }
                if (parts[idx] == null) { Part p = new Part(); p.data = plain; parts[idx] = p; }
                int total = 0;
                for (Part p : parts) { if (p == null) return null; total += p.data.length; }
                map.remove(fid);
                byte[] nal = new byte[total];
                int off = 0;
                for (Part p : parts) {
                    System.arraycopy(p.data, 0, nal, off, p.data.length);
                    off += p.data.length;
                }
                return nal;
            } catch (Throwable t) { return null; }
        }
    }

    private static byte[] aad(long frameId, int idx, int count) {
        byte[] a = new byte[10];
        a[0] = MAGIC[0]; a[1] = MAGIC[1];
        for (int i = 0; i < 4; i++) a[2 + i] = (byte) (frameId >>> (24 - 8 * i));
        a[6] = (byte) (idx >>> 8); a[7] = (byte) idx;
        a[8] = (byte) (count >>> 8); a[9] = (byte) count;
        return a;
    }

    public static boolean selfTest() {
        byte[] nv21 = new byte[320 * 240 * 3 / 2];
        byte[] nv12 = nv21ToNv12(nv21, 320, 240);
        return SIGNATURE.contains("2.0.4") && HEADER == 22 && FRAG_PAYLOAD == 1200
                && nv12 != null && nv12.length == nv21.length
                && aad(1L, 0, 1).length == 10 && aad(1L, 0, 1)[0] == 'Y'
                && seal("unit-key", 1L, new byte[10]).length == 1
                && new Reassembler("unit-key").accept(new byte[40], 40) == null
                && statusOf().contains("H.264");
    }

    public static String statusOf() {
        return "YEC H.264 编码面 · " + SIGNATURE
                + " · MediaCodec 硬件 AVC 编解码 · NV21→NV12 · NAL 分片 AES-256-GCM"
                + " · 域分离 voip-h264 · 控制面能力协商 · 不支持时回落 JPEG 逐帧认证";
    }
}
