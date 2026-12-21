package com.yuegchat.app.yec;

import android.content.Context;
import android.os.Build;

import com.yuegchat.app.core.AppLog;
import com.yuegchat.app.core.RustCore;
import com.yuegchat.app.screenshare.YecScreenShareOverlay;

import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.util.Arrays;

/**
 * 2.0.11 · 完整性 V3：开源工程实践落地到两个系统（YEC 第 32 组件）。
 *
 * 开源参考（借鉴工程实践与检测口径，不引入依赖、不复制代码）：
 *  · sqlcipher/sqlcipher v5：AES-256-GCM AEAD 文件加密、8192 字节默认页、防篡改设计
 *    → 本版把「8192 字节块对齐摘要链」用于本地库摘要口径
 *  · libsodium / NaCl（ISC）：域分离、常量时间比较、现代 AEAD 原语组织
 *    → 本版收敛全部用途域清单并做契约校验
 *  · TianshangGuard：SQLCipher + Android Keystore、**fail-closed**、API34+ MediaProjection 信号
 *    → 本版 failClosed() 与投影会话信号纳入门控结论
 *  · BruceWind/AESJniEncrypt：签名校验 / 反调试的"拒绝降级"口径
 *
 * 严格保持 2.0.10 的无闪退成果：init() 只做纯常量契约与状态读取，
 * 不扫描全库、不开线程、不投递任务；由 YecStartupScheduler 串行队列安装。
 */
public final class YecIntegrityV3 {

    public static final String SIGNATURE = "yec-integrity-v3/2.0.11";
    /** SQLCipher v5 默认页大小：块对齐摘要口径 */
    public static final int BLOCK = 8192;
    /** 全部密码学用途域（libsodium 式域分离），新增用途必须先登记 */
    public static final String[] DOMAINS = {
            "msg", "ratchet", "voip", "voip-h264", "yec-screen-share",
            "screen-voice", "db-chain", "vault", "near", "identity"
    };

    private static final YecIntegrityV3 I = new YecIntegrityV3();
    public static YecIntegrityV3 get() { return I; }

    private volatile boolean installed = false, lastFailClosed = false;
    private volatile String lastReason = "";

    private YecIntegrityV3() {}

    public static void init(Context c) {
        try {
            I.installed = true;
            I.lastFailClosed = I.failClosed(c);
            YecMetrics.get().event();
            AppLog.d("YEC 完整性 V3 已安装 · " + I.status());
        } catch (Throwable t) {
            try { AppLog.e("YecIntegrityV3.init", t); } catch (Throwable ignored) {}
        }
    }

    /** 8192 字节块对齐 SHA-256 摘要链：输入被静默改一个字节，输出必变 */
    public static byte[] blockAlignedDigest(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] mac = new byte[32];
            int n = data == null ? 0 : data.length;
            for (int off = 0; off < n; off += BLOCK) {
                int len = Math.min(BLOCK, n - off);
                md.update(mac);
                md.update(data, off, len);
                md.update(new byte[]{(byte) (off >>> 24), (byte) (off >>> 16),
                        (byte) (off >>> 8), (byte) off});
                mac = md.digest();
            }
            return mac;
        } catch (Throwable t) { return new byte[32]; }
    }

    /** fail-closed：任一信任根不可用即关闸并留痕，绝不静默降级发明文/明文库 */
    public boolean failClosed(Context c) {
        try {
            if (!YecKeyVault.available()) { lastReason = "设备主密钥不可用（拒绝降级）"; return false; }
            if (!YecDbChain.selfTest()) { lastReason = "本地库行链契约异常"; return false; }
            if (!YecConstants.consistent() || !YecKeyVault.selfTest()) {
                lastReason = "密码学/主密钥契约异常"; return false;
            }
            if (!RustCore.available()) { lastReason = "Rust 内核不可用"; return false; }
            if (!domainConsistent()) { lastReason = "用途域分离清单不一致"; return false; }
            lastReason = "信任根齐备";
            return true;
        } catch (Throwable t) {
            lastReason = "校验异常：" + t.getClass().getSimpleName();
            try { YecMetrics.get().integrityViolation(); } catch (Throwable ignored) {}
            return false;
        }
    }

    public static boolean domainConsistent() {
        return DOMAINS.length == 10 && Arrays.asList(DOMAINS).contains("yec-screen-share")
                && Arrays.asList(DOMAINS).contains("screen-voice")
                && Arrays.asList(DOMAINS).contains("db-chain")
                && Arrays.asList(DOMAINS).contains("voip-h264");
    }

    /** API 34+ MediaProjection 会话信号（TianshangGuard 思路）：只读取，不做行为阻断 */
    public String projectionSignal() {
        try {
            if (Build.VERSION.SDK_INT < 34) return "API<34 · 无投影会话信号接口";
            return YecScreenShare.hosting() ? "投影会话进行中（悬浮窗 "
                    + YecScreenShare.overlayState() + "）" : "无投影会话";
        } catch (Throwable t) { return "信号不可读"; }
    }

    public boolean installed() { return installed; }
    public boolean failClosedOk() { return lastFailClosed; }
    public String reason() { return lastReason; }

    public String status() {
        return SIGNATURE + " · 8192B 块对齐摘要链 · 用途域 " + DOMAINS.length + " 类"
                + " · fail-closed " + (lastFailClosed ? "放行" : "关闸") + " / " + lastReason
                + " · " + projectionSignal()
                + " · 参考 SQLCipher v5 / libsodium / TianshangGuard / AESJniEncrypt";
    }

    public String snapshot() {
        return "{\"installed\":" + installed + ",\"failClosed\":" + lastFailClosed
                + ",\"reason\":\"" + lastReason + "\",\"domains\":" + DOMAINS.length
                + ",\"block\":" + BLOCK + "}";
    }

    public static boolean selfTest() {
        byte[] a = blockAlignedDigest("YUegChat".getBytes(Charset.forName("UTF-8")));
        byte[] b = blockAlignedDigest("YUegCha!".getBytes(Charset.forName("UTF-8")));
        return SIGNATURE.contains("2.0.11") && BLOCK == 8192 && domainConsistent()
                && a.length == 32 && !Arrays.equals(a, b)
                && I.status().contains("SQLCipher")
                && I.snapshot().contains("failClosed");
    }
}
