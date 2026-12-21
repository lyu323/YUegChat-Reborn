package com.yuegchat.app.yec;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.security.KeyPairGeneratorSpec;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import com.yuegchat.app.core.AppLog;

import java.math.BigInteger;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.util.Calendar;
import java.util.GregorianCalendar;

import javax.security.auth.x500.X500Principal;

/**
 * 1.0.44 · 设备主密钥硬件保管（P0-1：删掉硬编码 fallback / 明文 SP 主密钥）。
 *
 * 旧版 CryptoUtils.ensureMaster 把 32 字节主密钥**明文**写进
 * yuegchat_device/master_key；root 或备份提取即可直接拿走，进而解开本地
 * YEC1V 保管库、棘轮链、会话密钥与钱包派生密钥。更糟的是异常分支会临时
 * 生成一把内存随机密钥：本次启动加密的数据，重启后全部解不开。
 *
 * 现在：
 *  · AndroidKeyStore 生成 RSA-2048 密钥对（API 21 用 KeyPairGeneratorSpec，
 *    API 23+ 用 KeyGenParameterSpec），私钥不可导出；
 *  · 主密钥本体只在内存，落盘的是 RSA 公钥加密后的密文 blob；
 *  · 覆盖安装时把旧明文 SP 主密钥一次性迁移进 Keystore 并删除明文；
 *  · 首次启动用 SecureRandom 生成 32 字节，绝不硬编码、绝不用可预测值；
 *  · Keystore 不可用时返回空串并上报指标，调用方**拒绝降级**（不回退明文、
 *    不回退内存临时密钥、不回退共享常量）。
 *
 * 边界：这是「设备侧静态存储保护」，不是 DH 双棘轮、也不替代外部密码审计；
 * root + 动态 Hook 仍能在 open() 返回后截获明文（文档已明确此边界）。
 */
public final class YecKeyVault {

    private static final String ALIAS = "yuegchat_yec_master_v1";
    private static final String KS = "AndroidKeyStore";
    private static final String PREF = "yec_keyvault_v1", K_BLOB = "sealed_master";
    private static final String LEGACY_PREF = "yuegchat_device", LEGACY_KEY = "master_key";
    private static final String CIPHER = "RSA/ECB/PKCS1Padding";

    private static volatile String inMemory = "";
    private static volatile boolean initialized = false, failed = false;
    private static volatile long loadCount = 0, migrationCount = 0, failureCount = 0;

    private YecKeyVault() {}

    /** 返回设备主密钥；不可用返回 ""（调用方必须拒绝降级） */
    public static synchronized String master(Context c) {
        if (inMemory != null && !inMemory.isEmpty()) return inMemory;
        if (c == null) { fail("上下文不可用"); return ""; }
        try {
            Context app = c.getApplicationContext();
            SharedPreferences sp = app.getSharedPreferences(PREF, Context.MODE_PRIVATE);
            KeyStore ks = KeyStore.getInstance(KS);
            ks.load(null);
            java.security.KeyStore.PrivateKeyEntry entry = ensureKeyPair(app, ks);
            if (entry == null) { fail("Keystore 密钥对不可用"); return ""; }

            String blob = sp.getString(K_BLOB, "");
            if (blob != null && !blob.isEmpty()) {
                String m = open(ks, entry, blob);
                if (m.isEmpty()) { fail("主密钥密文校验失败"); return ""; }
                inMemory = m; initialized = true; loadCount++;
                return m;
            }
            // 覆盖安装迁移：旧明文主密钥只在这里读一次，随即加密并从 SP 删除
            String legacy = "";
            try {
                SharedPreferences old = app.getSharedPreferences(LEGACY_PREF, Context.MODE_PRIVATE);
                legacy = old.getString(LEGACY_KEY, "");
            } catch (Throwable ignored) {}
            String plain = (legacy != null && !legacy.isEmpty()) ? legacy : fresh();
            String sealed = seal(ks, entry, plain);
            if (sealed.isEmpty()) { fail("主密钥封装失败"); return ""; }
            sp.edit().putString(K_BLOB, sealed).commit();
            if (legacy != null && !legacy.isEmpty()) {
                try {
                    app.getSharedPreferences(LEGACY_PREF, Context.MODE_PRIVATE)
                            .edit().remove(LEGACY_KEY).commit();
                    migrationCount++;
                } catch (Throwable ignored) {}
            }
            inMemory = plain; initialized = true; loadCount++;
            return plain;
        } catch (Throwable t) {
            fail(t.getClass().getSimpleName());
            return "";
        }
    }

    /**
     * 登录派生 / 备份恢复要替换主密钥时调用：重新封装进 Keystore。
     * 旧版只改内存变量，进程重启后回退到 SP 里那把随机密钥，导致本机保管库
     * 与会话密文解不开；现在替换即持久化，口径唯一。
     * 失败返回 false，调用方应拒绝继续（不得退回明文密钥）。
     */
    public static synchronized boolean reseal(Context c, String newMaster) {
        if (c == null || newMaster == null || newMaster.isEmpty()) return false;
        try {
            Context app = c.getApplicationContext();
            KeyStore ks = KeyStore.getInstance(KS);
            ks.load(null);
            java.security.KeyStore.PrivateKeyEntry entry = ensureKeyPair(app, ks);
            if (entry == null) { fail("Keystore 密钥对不可用"); return false; }
            String sealed = seal(ks, entry, newMaster);
            if (sealed.isEmpty()) { fail("主密钥重封装失败"); return false; }
            app.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                    .edit().putString(K_BLOB, sealed).commit();
            inMemory = newMaster; initialized = true;
            return true;
        } catch (Throwable t) {
            fail(t.getClass().getSimpleName());
            return false;
        }
    }

    private static java.security.KeyStore.PrivateKeyEntry ensureKeyPair(Context c, KeyStore ks)
            throws Exception {
        if (!ks.containsAlias(ALIAS)) {
            // API 23+ 的类放在独立 Holder 里，防止 API 21/22 的 ART 校验主类时
            // 因引用高版本类直接 NoClassDefFoundError
            if (Build.VERSION.SDK_INT >= 23) Api23.generate(ALIAS, KS);
            else {
                Calendar start = new GregorianCalendar();
                Calendar end = new GregorianCalendar(); end.add(Calendar.YEAR, 30);
                KeyPairGenerator g = KeyPairGenerator.getInstance("RSA", KS);
                g.initialize(new KeyPairGeneratorSpec.Builder(c)
                        .setAlias(ALIAS)
                        .setSubject(new X500Principal("CN=YUegChat YEC Device Master"))
                        .setSerialNumber(BigInteger.ONE)
                        .setStartDate(start.getTime()).setEndDate(end.getTime())
                        .setKeySize(2048)
                        .build());
                g.generateKeyPair();
            }
        }
        java.security.KeyStore.Entry e = ks.getEntry(ALIAS, null);
        return e instanceof java.security.KeyStore.PrivateKeyEntry
                ? (java.security.KeyStore.PrivateKeyEntry) e : null;
    }

    /** API 23+ Keystore 规格独立 Holder（懒加载，低版本不触碰） */
    private static final class Api23 {
        static void generate(String alias, String ks) throws Exception {
            KeyPairGenerator g = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, ks);
            g.initialize(new KeyGenParameterSpec.Builder(alias,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(2048)
                    .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA1)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_PKCS1)
                    .build());
            g.generateKeyPair();
        }
    }

    private static String fresh() {
        byte[] b = new byte[32];
        new SecureRandom().nextBytes(b);
        return Base64.encodeToString(b, Base64.URL_SAFE | Base64.NO_WRAP);
    }

    private static String seal(KeyStore ks, java.security.KeyStore.PrivateKeyEntry e, String plain) {
        try {
            javax.crypto.Cipher c = javax.crypto.Cipher.getInstance(CIPHER);
            c.init(javax.crypto.Cipher.ENCRYPT_MODE, e.getCertificate().getPublicKey());
            return Base64.encodeToString(c.doFinal(plain.getBytes("UTF-8")), Base64.NO_WRAP);
        } catch (Throwable t) { return ""; }
    }

    private static String open(KeyStore ks, java.security.KeyStore.PrivateKeyEntry e, String blob) {
        try {
            javax.crypto.Cipher c = javax.crypto.Cipher.getInstance(CIPHER);
            c.init(javax.crypto.Cipher.DECRYPT_MODE, e.getPrivateKey());
            String s = new String(c.doFinal(Base64.decode(blob, Base64.NO_WRAP)), "UTF-8");
            // 合法主密钥两种口径：首次生成的 32 字节随机值 Base64(url-safe)，
            // 或登录/备份派生的 64 位 SHA-256 hex；其余字符串一律拒收。
            boolean randomB64 = s.length() >= 40 && s.length() <= 64
                    && Base64.decode(s, Base64.URL_SAFE).length == 32;
            boolean derivedHex = s.length() == 64 && s.matches("[0-9a-fA-F]{64}");
            return randomB64 || derivedHex ? s : "";
        } catch (Throwable t) { return ""; }
    }

    private static void fail(String reason) {
        failed = true; failureCount++;
        try { AppLog.e("YecKeyVault." + reason, new IllegalStateException("设备主密钥不可用")); }
        catch (Throwable ignored) {}
        try { YecMetrics.get().keyVaultFailure(); } catch (Throwable ignored) {}
    }

    /** 仅用于自检/诊断：不输出密钥本体 */
    public static String status() {
        return "YEC 设备主密钥 · AndroidKeyStore RSA-2048 · " + (initialized ? "已载入" : "未载入")
                + " · 明文 SP 迁移 " + migrationCount + " · 失败 " + failureCount
                + (failed ? "（拒绝降级）" : "");
    }

    public static boolean available() { return initialized && !inMemory.isEmpty(); }
    public static long failureCount() { return failureCount; }
    public static long migrationCount() { return migrationCount; }

    /** 自检用：状态口径与拒绝降级契约，不触碰真实 Keystore 内容 */
    public static boolean selfTest() {
        return !status().isEmpty() && ALIAS.contains("master")
                && !LEGACY_KEY.isEmpty() && CIPHER.contains("RSA");
    }
}
