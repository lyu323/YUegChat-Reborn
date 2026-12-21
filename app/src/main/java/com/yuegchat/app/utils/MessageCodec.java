package com.yuegchat.app.utils;

/**
 * 消息编解码统一入口（1.0.18）。
 * 分层：YG2 本地认证密文 / SECURE2 端到端 GCM 密文 / SECURE1 旧端到端 CBC /
 *       旧 AES-CBC 本地密文 / 明文，逐级兼容，任何异常都不吞掉消息也不崩。
 */
public final class MessageCodec {

    private MessageCodec() {}

    /**
     * 存储用：1.0.35 全局 YEC 化 —— 所有本地消息密文改用 YEC1V 保管库信封
     * （HKDF 域分离 + 头部 AAD + AES-256-GCM），失败回退旧 YG2，再失败才明文。
     */
    public static String encode(String plain) {
        if (plain == null) return "";
        // 1.0.44：主密钥不可用时拒绝降级成明文/可预测派生密钥（P0-1）。
        // 旧版 vaultSeal 失败 → CryptoUtils.encrypt → 直接返回 plain，业务层
        // 会把明文写进消息库并发出去，等于加密系统被静默绕过。
        String k = CryptoUtils.getMasterKey();
        if (k.isEmpty()) return "";
        try {
            return com.yuegchat.app.yec.YecCipher.vaultSeal(k, plain);
        } catch (Throwable t) {
            try { return CryptoUtils.encrypt(plain); } catch (Throwable ignored) { return ""; }
        }
    }

    /** 端到端加密消息封装（会话密钥由 SecureSession 提供） */
    public static String encodeSecure(String plain, String sessionKey) {
        if (plain == null) return "";
        try { return "SECURE2:" + CryptoUtils.encryptMessage(plain, sessionKey); }
        catch (Throwable t) { return plain; }
    }

    public static String decode(String stored) { return decode(stored, ""); }

    /**
     * 1.0.53：聊天页专用解码 —— 保留 YECC1 卡片原文供渲染成红包/转账/位置气泡；
     * 会话列表、通知、搜索继续用 decode() 拿到 controlPlaceholder 收敛后的可读摘要。
     * 其余控制报文（YECT1/YECV1/收款码）仍按 decodeRaw 既有规则收敛，不显示乱码。
     */
    public static String decodeForChat(String stored, String peer) {
        return decodeRaw(stored, peer);
    }

    public static String decode(String stored, String peer) {
        if (stored == null) return "";
        String decoded = decodeRaw(stored, peer);
        return controlPlaceholder(decoded);
    }

    /** 1.0.48：历史控制报文曾被加密落库，解密还原后仍是 YECT1:/YECV1: 原文，
     *  聊天页会显示成一大段 base64（图二/图三）。统一收敛成可读占位符。 */
    public static String controlPlaceholder(String s) {
        if (s == null || s.isEmpty()) return "";
        if (s.startsWith("YECT1:")) return "[转账通知]";
        if (s.startsWith("YECTA1:")) return "[到账确认]";
        if (s.startsWith("YECTR1:")) return "[收款请求]";
        if (s.startsWith("YECFR1:")) return "[好友请求]";
        if (s.startsWith("YECV1R:")) return "[资料同步]";
        if (s.startsWith("YECV1:")) return "[资料同步]";
        if (s.startsWith("YUEGVOIP1:")) return "[通话信令]";
        if (s.startsWith("YECD1:")) return "[设备环境共享]";
        if (s.startsWith(com.yuegchat.app.yec.YecClaimReceipt.PREFIX)) return "[领取回执]";
        if (s.startsWith("YEC1I:") || s.startsWith("YEC1N:")) return "[YEC 认证报文]";
        // 1.0.53：图三那一大段 YUEGPAY2:… 是签名收款码被当普通文本落库/发出。
        // 会话里只显示可读标签，码文本身仍可在钱包「扫码/粘贴付款」里使用。
        if (s.startsWith("YUEGPAY2:") || s.startsWith("YUEGPAY:")
                || s.startsWith("YEC1PAY:")) return "[收款码]";
        // 1.0.53：结构化卡片在会话列表/通知/搜索里显示摘要，不暴露 base64
        if (s.startsWith(com.yuegchat.app.yec.YecChatCard.PREFIX)) {
            String sum = com.yuegchat.app.yec.YecChatCard.summary(s);
            return sum.isEmpty() ? "[卡片消息]" : sum;
        }
        return s;
    }

    private static String decodeRaw(String stored, String peer) {
        // 1.0.46：旧版本已落库的控制报文（转账到账 / 资料卡）不再渲染成 base64 乱码
        if (stored.startsWith("YECT1:")) return "[转账通知]";
        if (stored.startsWith("YECV1:")) return "[资料同步]";
        if (stored.startsWith("YUEGVOIP1:")) return "[通话信令]";
        if (stored.startsWith("YECD1:")) return "[设备环境共享]";
        if (stored.startsWith(com.yuegchat.app.yec.YecClaimReceipt.PREFIX))
            return "[领取回执]";
        // 1.0.53：历史明文落库的收款码也收敛成标签（不解密、不外发）
        if (stored.startsWith("YUEGPAY2:") || stored.startsWith("YUEGPAY:")
                || stored.startsWith("YEC1PAY:")) return "[收款码]";
        // 1.0.35 YEC1V 本地保管库密文（全工程消息存储统一格式）
        if (stored.startsWith(com.yuegchat.app.yec.YecCipher.VAULT_PREFIX)) return decodeVault(stored);
        // 1.0.34 YEC/1 自研加密信封（优先于旧格式）
        if (stored.startsWith(com.yuegchat.app.yec.YecCipher.PREFIX)) return decodeYec(stored, peer);
        // 1.0.22 端到端：会话上下文绑定 + 防重放窗口
        if (stored.startsWith(com.yuegchat.app.utils.MessageCipher.PREFIX)) return decodeSealed(stored, peer);
        // 新版端到端：会话密钥 + GCM 认证
        if (stored.startsWith("SECURE2:")) return decodeSecure(stored.substring(8), peer);
        // 旧版端到端：AES-CBC，保持可读
        if (stored.startsWith("SECURE1:")) return decodeSecure(stored.substring(8), peer);
        // 新版本地密文
        if (stored.startsWith(CryptoUtils.PREFIX)) {
            try { String s = CryptoUtils.decrypt(stored); return s == null ? "" : s; }
            catch (Throwable t) { return "🔒 加密消息（完整性校验失败或密钥已更换）"; }
        }
        try {
            String s = CryptoUtils.decrypt(stored);
            return s == null ? "" : s;
        } catch (Throwable ignored) {}
        String s = stored.trim();
        if (s.isEmpty()) return "";
        if (!looksLikeBase64(s)) return stored;
        return "🔒 加密消息";
    }

    /** SECURE3：AAD 绑定收发双方与时间戳，Rust 窗口拦截重放 */
    private static String decodeSealed(String stored, String peer) {
        android.content.Context c = com.yuegchat.app.App.app();
        if (c == null) return "🔒 加密消息（会话未初始化）";
        String k = SecureSession.key(c, peer);
        if (k.isEmpty()) return "🔒 加密消息（未导入会话密钥）";
        String me = com.yuegchat.app.utils.SessionManager.getInstance(c).getAccountId();
        try {
            String s = com.yuegchat.app.utils.MessageCipher.open(stored, k, peer, me);
            return "🔐 " + (s == null ? "" : s);
        } catch (Throwable t) {
            String m = t.getMessage();
            return "🔒 加密消息（" + (m == null ? "校验失败" : m) + "）";
        }
    }

    /** YEC1V 本地保管库：GCM 认证后还原，任何篡改都不出明文 */
    private static String decodeVault(String stored) {
        try {
            return com.yuegchat.app.yec.YecCipher.vaultOpen(CryptoUtils.getMasterKey(), stored);
        } catch (Throwable t) { return "🔒 加密消息（完整性校验失败或密钥已更换）"; }
    }

    /** YEC/1：epoch 代密钥 + 头部 AAD 认证 + 序号/重放窗口 */
    private static String decodeYec(String stored, String peer) {
        android.content.Context c = com.yuegchat.app.App.app();
        if (c == null) return "🔒 YEC 加密消息（会话未初始化）";
        String k = SecureSession.key(c, peer);
        if (k.isEmpty()) return "🔒 YEC 加密消息（未导入会话密钥）";
        String me = com.yuegchat.app.utils.SessionManager.getInstance(c).getAccountId();
        try {
            String s = com.yuegchat.app.utils.MessageCipher.openYec(stored, k, peer, me);
            return "🔐 " + (s == null ? "" : s);
        } catch (Throwable t) {
            String m = t.getMessage();
            return "🔒 YEC 加密消息（" + (m == null ? "校验失败" : m) + "）";
        }
    }

    private static String decodeSecure(String body, String peer) {
        android.content.Context c = com.yuegchat.app.App.app();
        if (c == null) return "🔒 加密通话消息（会话未初始化）";
        String k = SecureSession.key(c, peer);
        if (k.isEmpty()) return "🔒 加密通话消息（未导入会话密钥）";
        try {
            String s = CryptoUtils.decryptMessage(body, k);
            return "🔐 " + (s == null ? "" : s);
        } catch (Throwable t) { return "🔒 加密通话消息（密钥不匹配或内容被篡改）"; }
    }

    private static boolean looksLikeBase64(String s) {
        if (s.length() < 16) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '+' || c == '/' || c == '=' || c == '\n' || c == '\r') continue;
            return false;   // 中文、空格、标点、冒号 → 明文
        }
        return true;
    }
}
