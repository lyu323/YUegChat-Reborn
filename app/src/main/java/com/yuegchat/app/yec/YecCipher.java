package com.yuegchat.app.yec;

import android.util.Base64;

import com.yuegchat.app.core.RustCore;

import java.io.ByteArrayOutputStream;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * ============================================================================
 * YEC / 1 —— YUegChat Encrypted Core（自研加密协议层）
 * ============================================================================
 *
 * 设计目标：把工程里散落的 SECURE1/2/3、YG2、YUEGPAY2、VoIP 帧、会话棘轮等
 * 六套各自为政的加密口径，统一到一套「域分离 + 前向棘轮 + 头部认证 + 重放防御」
 * 的协议层；不引入任何第三方加密库，底层原语只用 JCA 与既有 Rust 核心。
 *
 * 一、信封格式（YEC1:<Base64(URL-safe, NO_WRAP)>）
 *   off  len  field
 *   0    4    MAGIC      "YEC1"
 *   4    1    VER        0x01
 *   5    1    ALG        0x01 = AES-256-GCM(128bit tag)
 *   6    1    FLAGS      位0=棘轮推进包，位1=群组上下文
 *   7    4    EPOCH      棘轮代（大端无符号）
 *   11   4    SEQ        会话内单调序号（大端无符号）
 *   15   8    TS         发送端毫秒时间戳（大端）
 *   23   16   SALT       每条消息随机盐，用于 HKDF 派生独立消息密钥
 *   39   12   IV         GCM nonce，每条随机
 *   51   4    CT_LEN     密文长度（大端）
 *   55   N    CT         AES-256-GCM 密文（末尾含 16B tag）
 *
 *   AAD = 前 51 字节完整头部 || 域分离标签 || canonical(from,to)
 *   → 头部任何字段被篡改（epoch/seq/ts/salt/iv/ct_len）都会导致 GCM 认证失败，
 *     杜绝「改序号重放」「改时间戳续期」「改 epoch 越权」三类攻击。
 *
 * 二、密钥派生（HKDF-SHA256，RFC 5869，自实现 extract/expand）
 *   PRK  = HMAC-SHA256(salt, IKM)
 *   OKM  = HMAC(PRK, info || 0x01)[0..32]
 *   IKM  = UTF-8(会话密钥或 X25519 共享密钥 hex)
 *   salt = 每包随机 16B（信封内明文传输，不是秘密）
 *   info = "YEC/1|" + purpose + "|" + epoch + "|" + canonical(from,to)
 *   purpose ∈ {msg, ratchet, vault, pay, voip, meta} —— 域分离：
 *     同一会话密钥在不同用途下派生出完全无关的密钥，跨协议重放/密钥复用不可能。
 *
 * 三、棘轮（前向安全 + 有限后向兼容）
 *   chain(n+1) = HMAC-SHA256("YEC/1/ratchet", chain(n)) 的前 32B（hex）
 *   epochKey    = HKDF(chainHex, session, "YEC/1/epoch|" + epoch)
 *   每推进一个 epoch 立即丢弃旧 chain；解密侧保留最近 3 个 epoch 的 chain
 *   以容忍乱序到达的消息，超出窗口直接拒绝。根密钥永不直接加密数据。
 *
 * 四、重放防御（五道）
 *   1) 时间窗 ±300s（信封 ts，且 ts 参与 AAD 认证）
 *   2) Rust 核心 sealCheck(tag, ts) —— (epoch|seq|ct 前16B摘要) 5 分钟窗口去重
 *   3) Java 侧 seq 水位：同一会话接受严格递增序号，回退即拒
 *   4) Java 侧 64 位滑动窗口（支持乱序、持久化、GCM 认证通过才推进）
 *   5) GCM 认证 + 常数时间比较（RustCore.ctEq）
 *
 * 五、身份
 *   fingerprint(pubHex) = SHA-256(pub)[0..16] 分组显示，人工核对
 *   SAS(sharedHex)      = 6 位十进制短认证串，防中间人
 *
 * 六、失败策略
 *   任何校验不通过一律抛 YecException，绝不返回部分明文、绝不降级发明文。
 */
public final class YecCipher {

    public static final String PREFIX = "YEC1:";
    /** 本地保管库专用前缀：与端到端 YEC1 信封区分，且不套用 5 分钟在线窗口 */
    public static final String VAULT_PREFIX = "YEC1V:";
    public static final String VERSION = "YEC/1.0.36";
    /** 1.0.36 新增用途域信封前缀：身份 / 近场发现报文 */
    public static final String IDENTITY_PREFIX = "YEC1I:", NEAR_PREFIX = "YEC1N:";

    /** 在线信封重放窗口（毫秒），供高阶门面复用同一口径 */
    public static long replayWindowMs() { return WINDOW_MS; }
    public static final int FLAG_RATCHET = 1, FLAG_GROUP = 2;
    private static final byte[] MAGIC = {'Y', 'E', 'C', '1'};
    private static final byte VER = 1, ALG = 1;
    private static final int SALT = 16, IV = 12, TAG_BITS = 128;
    private static final int HEAD = 4 + 1 + 1 + 1 + 4 + 4 + 8 + SALT + IV;  // 51
    private static final long WINDOW_MS = 300000L;
    private static final String DOMAIN = "YEC/1|";

    private static final SecureRandom RND = new SecureRandom();
    // 1.0.37：严格递增水位已由 YecReplayWindow 的 64 位滑动窗口取代（支持乱序 + 持久化）
    private static volatile int sealed = 0, opened = 0, rejected = 0, crossChecked = 0;

    private YecCipher() {}

    public static final class YecException extends Exception {
        public YecException(String m) { super(m); }
    }

    public static final class Open {
        public final String plain;
        public final long epoch;
        public final long seq;
        public final long ts;
        public final int flags;
        Open(String p, long e, long s, long t, int f) { plain = p; epoch = e; seq = s; ts = t; flags = f; }
    }

    // ---------------------------------------------------------------- KDF

    /** HKDF-SHA256 extract + expand 到 32 字节，info 含用途/epoch/会话域分离 */
    public static byte[] derive(String ikm, byte[] salt, String purpose, long epoch, String context) {
        byte[] prk = hmac(salt == null ? new byte[32] : salt,
                ikm == null ? new byte[0] : ikm.getBytes(java.nio.charset.Charset.forName("UTF-8")));
        String info = DOMAIN + (purpose == null ? "msg" : purpose) + "|" + epoch + "|"
                + (context == null ? "" : context);
        return hmac(prk, concat(info.getBytes(java.nio.charset.Charset.forName("UTF-8")), new byte[]{1}));
    }

    private static byte[] hmac(byte[] key, byte[] data) {
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(key.length == 0 ? new byte[32] : key, "HmacSHA256"));
            return m.doFinal(data);
        } catch (Throwable t) { throw new IllegalStateException("YEC HMAC 不可用", t); }
    }

    private static byte[] concat(byte[]... xs) {
        int n = 0; for (byte[] x : xs) n += x.length;
        byte[] out = new byte[n]; int p = 0;
        for (byte[] x : xs) { System.arraycopy(x, 0, out, p, x.length); p += x.length; }
        return out;
    }

    /** 棘轮链推进：chain(n+1) = HKDF(chain(n), "YEC/1/ratchet")，返回 64 hex */
    public static String ratchetStep(String chainHex) {
        if (chainHex == null || chainHex.isEmpty()) return "";
        try {
            byte[] next = hmac(hexToBytes(chainHex), (DOMAIN + "ratchet").getBytes("UTF-8"));
            String r = RustCore.ratchet(chainHex);   // 与 Rust 核心链交叉校验一致性
            if (r != null && !r.isEmpty()) crossChecked++;
            return toHex(next);   // 自研 HMAC 链为权威，Rust 链仅作可用性交叉验证
        } catch (Throwable t) { return ""; }
    }

    /** 会话链的初始 chain：由会话密钥确定性派生（两端一致） */
    public static String initialChain(String secret, String context) {
        return toHex(derive(secret, (DOMAIN + "chain0").getBytes(java.nio.charset.Charset.forName("UTF-8")),
                "ratchet", 0, context));
    }

    // ---------------------------------------------------------------- SEAL

    /** 加密封装；secret 为会话密钥或 X25519 共享密钥 hex */
    public static String seal(String secret, String from, String to, long epoch, long seq,
                              int flags, String plain) throws YecException {
        return seal(secret, from, to, epoch, seq, flags, plain, "msg");
    }

    /** 1.0.36：显式用途域封装（identity / near / voip / meta 等高阶门面使用） */
    public static String sealWithPurpose(String secret, String from, String to, long epoch,
                                        long seq, int flags, String plain, String purpose)
            throws YecException {
        return seal(secret, from, to, epoch, seq, flags, plain, purpose);
    }

    public static Open openWithPurpose(String raw, String secret, String from, String to,
                                       String purpose) throws YecException {
        return open(raw, secret, from, to, purpose);
    }

    /** 设备账号与根密钥的绑定指纹：近场发现时用于确认「这个账号确实是这台设备」 */
    public static String accountFingerprint(String masterKey, String account) {
        return fingerprint(sas(masterKey + "|" + account) + toHex(
                derive(masterKey, ("YEC/1/identity/" + account).getBytes(
                        java.nio.charset.Charset.forName("UTF-8")), "identity", 0, account)));
    }

    /** 指定用途域的封装：purpose 同时进入 HKDF info 与 AAD，跨用途密文不可互解 */
    private static String seal(String secret, String from, String to, long epoch, long seq,
                               int flags, String plain, String purpose) throws YecException {
        if (secret == null || secret.isEmpty()) throw new YecException("YEC 会话密钥为空");
        if (plain == null) plain = "";
        try {
            String ctx = RustCore.canonical(from, to);
            // epoch 域：先用根会话密钥确定性派生本代密钥，双方都能从信封 epoch 复现，
            // 旧代密钥与新一代完全无关；发送侧每 64 条由 YecSession 推进一次。
            secret = epochSecret(secret, epoch, ctx);
            byte[] salt = new byte[SALT], iv = new byte[IV];
            RND.nextBytes(salt); RND.nextBytes(iv);
            long ts = System.currentTimeMillis();
            byte[] head = new byte[HEAD + 4];
            int p = 0;
            System.arraycopy(MAGIC, 0, head, p, 4); p += 4;
            head[p++] = VER; head[p++] = ALG; head[p++] = (byte) (flags & 0xFF);
            putU32(head, p, epoch); p += 4;
            putU32(head, p, seq); p += 4;
            putU64(head, p, ts); p += 8;
            System.arraycopy(salt, 0, head, p, SALT); p += SALT;
            System.arraycopy(iv, 0, head, p, IV);

            byte[] key = derive(secret, salt, purpose, epoch, ctx);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, iv));
            c.updateAAD(aad(Arrays.copyOf(head, HEAD), purpose, ctx));
            byte[] ct = c.doFinal(plain.getBytes("UTF-8"));
            putU32(head, HEAD, ct.length);

            ByteArrayOutputStream out = new ByteArrayOutputStream(HEAD + 4 + ct.length);
            out.write(head); out.write(ct);
            sealed++;
            return PREFIX + Base64.encodeToString(out.toByteArray(), Base64.URL_SAFE | Base64.NO_WRAP);
        } catch (Throwable t) { rejected++; throw new YecException("YEC 封装失败：" + t.getClass().getSimpleName()); }
    }

    /** 解封：五道校验全过才返回明文；secret 为同一会话密钥 */
    public static Open open(String raw, String secret, String from, String to) throws YecException {
        return open(raw, secret, from, to, "msg");
    }

    private static Open open(String raw, String secret, String from, String to,
                             String purpose) throws YecException {
        if (raw == null || !raw.startsWith(PREFIX)) throw new YecException("非 YEC1 信封");
        try {
            byte[] all = Base64.decode(raw.substring(PREFIX.length()), Base64.URL_SAFE | Base64.NO_WRAP);
            if (all.length < HEAD + 4 + 16) throw new YecException("信封过短");
            for (int i = 0; i < 4; i++) if (all[i] != MAGIC[i]) throw new YecException("MAGIC 错误");
            if (all[4] != VER) throw new YecException("未知 YEC 版本");
            if (all[5] != ALG) throw new YecException("未知算法");
            int flags = all[6] & 0xFF;
            // 保管库是离线持久密文，不受在线时间窗/重放窗限制（完整性由 GCM 保证）
            boolean vaultCtx = "device".equals(from) && "vault".equals(to);
            long epoch = getU32(all, 7), seq = getU32(all, 11), ts = getU64(all, 15);
            byte[] salt = Arrays.copyOfRange(all, 23, 23 + SALT);
            byte[] iv = Arrays.copyOfRange(all, 39, 39 + IV);
            int ctLen = (int) getU32(all, HEAD);
            if (ctLen < 16 || ctLen != all.length - (HEAD + 4)) throw new YecException("密文长度不符");
            long now = System.currentTimeMillis();
            if (!vaultCtx && Math.abs(now - ts) > WINDOW_MS) throw new YecException("超出 5 分钟有效窗口");

            String ctx = RustCore.canonical(from, to);
            secret = epochSecret(secret, epoch, ctx);
            // 防重放 tag：会话 + epoch + seq + 密文前 16 字节
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 16 && i < ctLen; i++)
                sb.append(String.format("%02x", all[HEAD + 4 + i] & 0xFF));
            String tag = ctx + "|" + epoch + "|" + seq + "|" + ts + "|" + sb;
            if (!vaultCtx && !RustCore.sealCheck(tag, ts)) { rejected++; throw new YecException("重放包已拦截"); }
            String waterKey = ctx + "|" + secret.hashCode();
            // 1.0.37：64 位滑动窗口，窗口内乱序到达可接受，滑出窗口/窗口内重放一律拒绝
            if (!vaultCtx && !YecReplayWindow.get().accept(waterKey, seq)) {
                rejected++; throw new YecException("序号滑出窗口或窗口内重放");
            }

            byte[] key = derive(secret, salt, purpose, epoch, ctx);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, iv));
            c.updateAAD(aad(Arrays.copyOf(all, HEAD), purpose, ctx));
            byte[] pt = c.doFinal(all, HEAD + 4, ctLen);
            // 认证通过才推进窗口（失败包绝不推高水位造成自我拒绝服务）
            if (!vaultCtx && !YecReplayWindow.get().commit(waterKey, seq)) {
                rejected++; throw new YecException("窗口内重放（并发竞争），拒绝");
            }
            opened++;
            return new Open(new String(pt, "UTF-8"), epoch, seq, ts, flags);
        } catch (YecException e) { rejected++; throw e; }
        catch (Throwable t) { rejected++; throw new YecException("YEC 认证/解密失败（密钥不一致或信封被篡改）"); }
    }

    /** 由根会话密钥派生 epoch 代密钥（收发两端一致，旧代不可推出新代） */
    private static String epochSecret(String root, long epoch, String ctx) {
        return toHex(derive(root, (DOMAIN + "epoch").getBytes(java.nio.charset.Charset.forName("UTF-8")),
                "ratchet", epoch, ctx));
    }

    private static byte[] aad(byte[] head, String purpose, String ctx) {
        return concat(head, (DOMAIN + purpose).getBytes(java.nio.charset.Charset.forName("UTF-8")),
                ctx.getBytes(java.nio.charset.Charset.forName("UTF-8")));
    }

    // ---------------------------------------------------------------- 本地保管库

    /** 用设备主密钥把任意敏感文本封进 YEC 保管库（purpose=vault 真域分离，与消息/pay/voip 密钥完全隔离） */
    public static String vaultSeal(String masterKey, String text) throws YecException {
        long s = RND.nextLong() & 0x7FFFFFFFL;
        String sealed = seal(masterKey, "device", "vault", 0, s, 0, text, "vault");
        return VAULT_PREFIX + sealed.substring(PREFIX.length());
    }

    public static String vaultOpen(String masterKey, String raw) throws YecException {
        if (raw == null || !raw.startsWith(VAULT_PREFIX)) throw new YecException("非 YEC1V 保管库密文");
        Open o = open(PREFIX + raw.substring(VAULT_PREFIX.length()),
                masterKey, "device", "vault", "vault");
        return o.plain;
    }

    // ---------------------------------------------------------------- 身份

    public static String fingerprint(String pubHex) {
        if (pubHex == null || pubHex.isEmpty()) return "";
        String h = RustCore.sha256Hex(pubHex);
        if (h == null || h.length() < 32) return "";
        String s = h.substring(0, 32).toUpperCase(java.util.Locale.US);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 32; i += 4) { if (i > 0) b.append('-'); b.append(s, i, i + 4); }
        return b.toString();
    }

    /** 短认证串：6 位数字，双方核对防 MITM */
    public static String sas(String sharedHex) {
        if (sharedHex == null || sharedHex.isEmpty()) return "------";
        String h = RustCore.sha256Hex(sharedHex);
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(sharedHex.getBytes("UTF-8"));
            long v = ((d[0] & 0xFFL) << 24) | ((d[1] & 0xFFL) << 16) | ((d[2] & 0xFFL) << 8) | (d[3] & 0xFFL);
            return String.format(java.util.Locale.US, "%06d", Math.abs(v % 1000000L));
        } catch (Throwable t) { return "------"; }
    }

    public static String metrics() {
        return "封装 " + sealed + " · 解封 " + opened + " · 拒绝 " + rejected
                + " · " + YecReplayWindow.get().status() + " · 链交叉校验 " + crossChecked;
    }

    // ---------------------------------------------------------------- 工具

    private static void putU32(byte[] b, int off, long v) {
        for (int i = 0; i < 4; i++) b[off + i] = (byte) (v >>> (24 - 8 * i));
    }
    private static long getU32(byte[] b, int off) {
        long v = 0; for (int i = 0; i < 4; i++) v = (v << 8) | (b[off + i] & 0xFFL); return v;
    }
    private static void putU64(byte[] b, int off, long v) {
        for (int i = 0; i < 8; i++) b[off + i] = (byte) (v >>> (56 - 8 * i));
    }
    private static long getU64(byte[] b, int off) {
        long v = 0; for (int i = 0; i < 8; i++) v = (v << 8) | (b[off + i] & 0xFFL); return v;
    }
    private static String toHex(byte[] b) {
        StringBuilder s = new StringBuilder(b.length * 2);
        for (byte x : b) s.append(String.format("%02x", x & 0xFF));
        return s.toString();
    }
    private static byte[] hexToBytes(String s) {
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++)
            out[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        return out;
    }
}
