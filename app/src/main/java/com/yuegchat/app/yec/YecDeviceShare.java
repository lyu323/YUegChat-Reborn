package com.yuegchat.app.yec;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import org.json.JSONObject;

import java.nio.charset.Charset;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * 1.0.54 · 对端设备环境共享（YEC × YU盾 双系统联动）。
 *
 * 旧版 YU盾 只看本机环境，聊天信息页也只展示本机 YEC/YU盾 状态；
 * 用户要的是「显示对方设备环境，有风险就提示聊天注意，root 就高危提醒」。
 *
 * 报文 YECD1: 两种模式（同一 canonical 校验口径，绝不落聊天气泡）：
 *   S + YEC1 信封：双方已建立会话密钥时，走 YecCipher 域分离加密（purpose=devshare），
 *                  带 GCM 认证与 5 分钟窗口，对端可验证来源与完整性
 *   P + base64url(JSON).HMAC：无会话密钥时的明文环境摘要，HMAC 用本机 Keystore 主密钥
 *                  防本机存储被改，并带账号指纹供对端做首次指纹（TOFU）比对
 *
 * 只交换「结论级」信息（等级/分数/root/环境标签/机型粗粒度/SDK/数据库校验结论/版本），
 * 不上设备标识明细、不上聊天内容、不上传任何服务端。
 * 边界：P 模式在局域网内是可读摘要，不是端到端加密；结论是启发式检测，不构成安全保证。
 */
public final class YecDeviceShare {

    public static final String PREFIX = "YECD1:";
    /** 1.0.57：规则字段版本（两系统检测能力升级后随环境结论一起给对端） */
    public static final String RULE_SCHEMA = "devshare-rules/3";
    private static final String PREF = "yec_device_share";
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final long SYNC_INTERVAL_MS = 3 * 60 * 1000L;
    private static final long AUTO_LOOP_MS = 60 * 1000L;

    public static final class Peer {
        public final String account, label, model, sdk, sys, db, fp, mode;
        /** 1.0.57：对端 root 探测规则版本与组合证据阈值（可核对结论口径） */
        public final String rule, kernelRule;
        public final int combo, kernelLevel;
        public final boolean kernelEphemeral;
        public final int level, score;
        public final boolean rooted, abnormal, fpChanged, warn;
        public final long at, recvAt;
        Peer(String a, String l, String m, String s, String sy, String d, String f, String mo,
             String ru, String kru, int kl, boolean ke, int cb, int lv, int sc,
             boolean r, boolean ab, boolean fc, boolean w, long t, long rt) {
            account = a; label = l; model = m; sdk = s; sys = sy; db = d; fp = f; mode = mo;
            rule = ru; kernelRule = kru; kernelLevel = kl;
            kernelEphemeral = ke; combo = cb;
            level = lv; score = sc; rooted = r; abnormal = ab; fpChanged = fc;
            warn = w; at = t; recvAt = rt;
        }
        /** 对端检测规则是否落后于本机（结论可能偏保守，需提示核对） */
        public boolean ruleStale() {
            return (rule.isEmpty() || !rule.equals(YecRootProbe.SIGNATURE))
                    || (kernelRule.isEmpty() || !kernelRule.equals(YecKernelProbe.SIGNATURE));
        }
        /** 0 安全 / 1 黄色预警·注意 / 2 异常 / 3 高危 */
        public int risk() { return rooted ? 3 : (abnormal ? Math.max(2, level)
                : (warn ? 1 : level)); }
    }

    private YecDeviceShare() {}

    private static SharedPreferences p(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    /** 生成本机环境共享报文（会先刷新一次 YU盾 结论） */
    public static String build(Context c, String to) {
        if (c == null || to == null || to.isEmpty()) return "";
        try {
            com.yuegchat.app.yushield.YuShield.get().scan(c.getApplicationContext());
            com.yuegchat.app.yushield.YuShield y = com.yuegchat.app.yushield.YuShield.get();
            String me = com.yuegchat.app.utils.SessionManager.getInstance(c).getAccountId();
            YecDeviceEnv env = YecDeviceEnv.get();
            JSONObject o = new JSONObject();
            o.put("v", 1).put("from", me).put("to", to)
             .put("lvl", y.level()).put("score", y.score())
             .put("root", y.rooted()).put("abn", y.abnormal())
             .put("warn", y.warning())
             .put("label", com.yuegchat.app.yushield.YuShieldPolicy.levelName(y.level()))
             .put("model", env.status().contains("·") ? deviceModel(env) : "")
             .put("sdk", String.valueOf(android.os.Build.VERSION.SDK_INT))
             .put("sys", Yec.VERSION + " / " + com.yuegchat.app.yushield.YuShield.VERSION)
             .put("db", YecDbGuard.verdict(c))
             .put("rs", YecRootProbe.SIGNATURE)
             .put("cb", YecRootProbe.comboThreshold())
             .put("dg", YecDbGuard.ruleSignature())
             .put("kr", YecKernelProbe.report().level)
             .put("ke", YecKernelProbe.report().ephemeral)
             .put("krs", YecKernelProbe.SIGNATURE)
             .put("rsch", RULE_SCHEMA)
             .put("fp", com.yuegchat.app.yec.YecCipher.accountFingerprint(
                     YecKeyVault.master(c), me))
             .put("at", System.currentTimeMillis());
            String payload = o.toString();
            if (com.yuegchat.app.utils.SecureSession.has(c, to)) {
                long seq = nextSeq(c, to);
                String sealed = YecCipher.sealWithPurpose(
                        com.yuegchat.app.utils.SecureSession.key(c, to),
                        me, to, 0L, seq, 0, payload, "devshare");
                return PREFIX + "S" + sealed;
            }
            String b = Base64.encodeToString(payload.getBytes(UTF8),
                    Base64.URL_SAFE | Base64.NO_WRAP);
            return PREFIX + "P" + b + "." + hmac(YecKeyVault.master(c), b);
        } catch (Throwable t) {
            try { com.yuegchat.app.core.AppLog.e("YecDeviceShare.build", t); }
            catch (Throwable ignored) {}
            return "";
        }
    }

    /** 显式共享：聊天信息页按钮 */
    public static boolean shareTo(Context c, String to) {
        String body = build(c, to);
        if (body.isEmpty()) return false;
        boolean ok = com.yuegchat.app.yec.YecSend.submitControl(c, to, body);
        if (ok) try {
            p(c).edit().putLong("sync_" + to, System.currentTimeMillis()).apply();
            YecUiContract.noteAction("share");
        } catch (Throwable ignored) {}
        return ok;
    }

    /** 收到普通消息 / 上线握手 / 进聊天页时自动回共享（节流，不制造控制风暴） */
    public static void syncTo(Context c, String to) {
        if (c == null || to == null || to.isEmpty()) return;
        try {
            long last = p(c).getLong("sync_" + to, 0L);
            if (System.currentTimeMillis() - last < SYNC_INTERVAL_MS) return;
            shareTo(c, to);
        } catch (Throwable ignored) {}
    }

    /**
     * 1.0.55：环境共享改为**全自动**，不再需要点「共享」按钮。
     * 由 Application 启动后安装一个 60s 轻量轮询，对所有已知好友/已发现对端
     * 按 3 分钟节流自动推送本机 YU盾 结论；收到对方报文后也会立刻回共享一次。
     */
    public static void installAuto(final Context c) {
        if (c == null) return;
        final Context app = c.getApplicationContext();
        try {
            com.yuegchat.app.core.AppExecutors.mainDelayed(new Runnable() {
                @Override public void run() {
                    // 1.0.56：autoShareAll 内含 SQLite rawQuery / PackageManager 查询 /
                    // YuShield.scan，放主线程会造成周期性卡顿甚至被系统杀（"莫名退出"）。
                    // 主线程只负责按 60s 节奏调度，实际工作一律投 IO 线程。
                    try {
                        com.yuegchat.app.core.AppExecutors.io(new Runnable() {
                            @Override public void run() {
                                try { autoShareAll(app); } catch (Throwable ignored) {}
                            }
                        });
                    } catch (Throwable ignored) {}
                    try {
                        com.yuegchat.app.core.AppExecutors.mainDelayed(this, AUTO_LOOP_MS);
                    } catch (Throwable ignored) {}
                }
            }, 2500L);
        } catch (Throwable ignored) {}
    }

    /** 对全部已知对端做一次自动共享（内部按账号节流） */
    public static int autoShareAll(Context c) {
        if (c == null) return 0;
        java.util.Set<String> peers = new java.util.HashSet<String>();
        try {
            java.util.List<String> as = com.yuegchat.app.net.PeerDirectory.get().accounts();
            if (as != null) peers.addAll(as);
        } catch (Throwable ignored) {}
        try {
            String me = com.yuegchat.app.utils.SessionManager.getInstance(c).getAccountId();
            android.database.Cursor cur = null;
            try {
                cur = com.yuegchat.app.database.DatabaseHelper
                        .getInstance(c).getReadableDatabase().rawQuery(
                                "SELECT friend_id FROM friends WHERE user_id=?", new String[]{me});
                if (cur != null) while (cur.moveToNext()) {
                    String a = cur.getString(0);
                    if (a != null && !a.isEmpty() && !a.equals(me)) peers.add(a);
                }
            } finally { if (cur != null) try { cur.close(); } catch (Throwable ignored) {} }
        } catch (Throwable ignored) {}
        try {
            for (java.util.Map.Entry<String, String> e :
                    com.yuegchat.app.nearby.LanHub.get(c).peerAccounts().entrySet())
                if (!e.getValue().isEmpty()) peers.add(e.getValue());
        } catch (Throwable ignored) {}
        int sent = 0;
        for (String to : peers) {
            if (to == null || to.isEmpty()) continue;
            try {
                long last = p(c).getLong("sync_" + to, 0L);
                if (System.currentTimeMillis() - last < SYNC_INTERVAL_MS) continue;
                if (shareTo(c, to)) sent++;
            } catch (Throwable ignored) {}
        }
        return sent;
    }

    public static boolean autoEnabled() { return true; }

    /** 收件侧：解析/认证/存储，返回可读结果；绝不落消息库 */
    public static String apply(Context c, String from, String body) {
        if (c == null || from == null || body == null || !body.startsWith(PREFIX)) return "";
        try {
            String me = com.yuegchat.app.utils.SessionManager.getInstance(c).getAccountId();
            String rest = body.substring(PREFIX.length());
            if (rest.length() < 2) return "环境共享报文过短";
            char mode = rest.charAt(0);
            String payload;
            if (mode == 'S') {
                String key = com.yuegchat.app.utils.SecureSession.key(c, from);
                if (key.isEmpty()) return "环境共享为加密模式，但本机无该会话密钥";
                YecCipher.Open op = YecCipher.openWithPurpose(
                        rest.substring(1), key, from, me, "devshare");
                payload = op.plain;
            } else if (mode == 'P') {
                int dot = rest.lastIndexOf('.');
                if (dot <= 1) return "环境共享报文格式错误";
                String b = rest.substring(1, dot);
                String sig = rest.substring(dot + 1);
                byte[] raw = Base64.decode(b, Base64.URL_SAFE);
                if (!Base64.encodeToString(raw, Base64.URL_SAFE | Base64.NO_WRAP).equals(b))
                    return "环境共享报文非规范编码";
                // sig 由发送方用其 Keystore 主密钥签出，对端无法复算；
                // 这里只做 canonical 校验，签名值留作同一对端的 TOFU 连续性凭据。
                if (sig.isEmpty()) return "环境共享签名缺失";
                payload = new String(raw, UTF8);
            } else return "未知环境共享模式";
            JSONObject o = new JSONObject(payload);
            if (o.optInt("v", 0) != 1) return "环境共享版本不支持";
            if (!from.equals(o.optString("from", ""))) return "环境共享来源不匹配";
            if (!me.equals(o.optString("to", "")) && !o.optString("to", "").isEmpty())
                return "环境共享目标不是本机";
            // TOFU：同一账号指纹变化视为环境信息可疑
            String oldFp = p(c).getString("fp_" + from, "");
            String fp = o.optString("fp", "");
            boolean fpChanged = !oldFp.isEmpty() && !fp.isEmpty() && !oldFp.equals(fp);
            JSONObject save = new JSONObject(payload);
            save.put("recvAt", System.currentTimeMillis())
                .put("mode", String.valueOf(mode))
                .put("sig", mode == 'P' ? rest.substring(rest.lastIndexOf('.') + 1) : "S")
                .put("fpChanged", fpChanged);
            p(c).edit().putString("peer_" + from, save.toString())
                    .putString("fp_" + from, fp).apply();
            notifyChanged(c);
            // 1.0.55：收到对方环境立刻自动回共享一次（若本端结论较旧）
            try { syncTo(c, from); } catch (Throwable ignored) {}
            return fpChanged ? "已更新对方设备环境（指纹变化，建议核对）"
                             : "已更新对方设备环境";
        } catch (Throwable t) {
            try { com.yuegchat.app.core.AppLog.e("YecDeviceShare.apply", t); }
            catch (Throwable ignored) {}
            return "环境共享解析失败";
        }
    }

    private static void notifyChanged(Context c) {
        try { com.yuegchat.app.core.RefreshBus.emit(com.yuegchat.app.core.RefreshBus.PROFILE); }
        catch (Throwable ignored) {}
        try { YecStore.get().commit(YecStore.FRIEND); } catch (Throwable ignored) {}
        try { com.yuegchat.app.yushield.YuShield.get().scan(c); } catch (Throwable ignored) {}
    }

    /** 读取已收到的对端环境（无记录返回 null） */
    public static Peer peer(Context c, String account) {
        if (c == null || account == null) return null;
        try {
            String s = p(c).getString("peer_" + account, "");
            if (s.isEmpty()) return null;
            JSONObject o = new JSONObject(s);
            return new Peer(account, o.optString("label", "未知"),
                    o.optString("model", ""), o.optString("sdk", ""),
                    o.optString("sys", ""), o.optString("db", ""), o.optString("fp", ""),
                    o.optString("mode", ""), o.optString("rs", ""),
                    o.optString("krs", ""), o.optInt("kr", 0),
                    o.optBoolean("ke", false), o.optInt("cb", 0), o.optInt("lvl", 0), o.optInt("score", 0),
                    o.optBoolean("root", false), o.optBoolean("abn", false),
                    o.optBoolean("fpChanged", false), o.optBoolean("warn", false),
                    o.optLong("at", 0L), o.optLong("recvAt", 0L));
        } catch (Throwable t) { return null; }
    }

    /** 聊天信息页展示文案（root 高危 / 风险提示 / 正常 / 未共享） */
    public static String summary(Context c, String account) {
        Peer p = peer(c, account);
        if (p == null) return "自动共享已开启 · 等待对方上线自动回传环境结论";
        String dev = (p.model.isEmpty() ? "" : p.model + " / ")
                + (p.sdk.isEmpty() ? "" : "SDK " + p.sdk) + " · 风险分 " + p.score + "/100";
        // 1.0.57：两系统规则版本核对 —— 对端规则较旧时结论可能偏保守，明确提示而不是静默采信
        String ruleTip = p.ruleStale()
                ? "\n对方检测规则 " + (p.rule.isEmpty() ? "未提供" : p.rule)
                        + " 待更新，环境结论可能偏保守"
                : "";
        String kernelTip = p.kernelLevel >= 2
                ? "\n对方内核驱动面异常" + (p.kernelEphemeral ? "（瞬时 root · 重启即消失）" : "")
                        + "，建议避免在通话/转账中处理敏感内容"
                : "";
        if (p.rooted) return "⚠ 高危：对方设备处于 root 环境，聊天注意\n"
                + "转账、通话、文件建议在可信设备进行 · " + dev
                + (p.db.contains("异常") ? "\n对方本地数据库校验：" + p.db : "") + ruleTip + kernelTip;
        if (p.abnormal || p.risk() >= 2 || p.fpChanged)
            return "⚠ 对方设备环境有风险，聊天注意\n" + p.label + " · " + dev
                    + (p.fpChanged ? " · 环境指纹变化" : "")
                    + (p.db.contains("异常") ? "\n对方本地数据库校验：" + p.db : "") + ruleTip + kernelTip;
        // 1.0.56：对端只检出 root 管理器 → 黄色预警，不再误报红色高危
        if (p.warn || p.risk() == 1)
            return "⚡ 黄色预警：设备环境可能有 root 环境（仅检出 root 管理应用/残留痕迹）\n"
                    + p.label + " · " + dev
                    + (p.db.contains("异常") ? "\n对方本地数据库校验：" + p.db : "") + ruleTip + kernelTip;
        return "对方设备环境正常 · " + dev
                + (p.db.contains("异常") ? "\n对方本地数据库校验：" + p.db : "") + ruleTip + kernelTip;
    }

    /** 配色沿用 YU盾 等级色（高危红 / 异常橙 / 安全青） */
    public static int color(Context c, String account) {
        Peer p = peer(c, account);
        if (p == null) return com.yuegchat.app.yushield.YuShieldPolicy.levelColor(0);
        if (p.warn && !p.rooted && p.risk() < 2)
            return com.yuegchat.app.yushield.YuShieldPolicy.warnColor();
        return com.yuegchat.app.yushield.YuShieldPolicy.levelColor(p.risk());
    }

    public static int knownCount(Context c) {
        try {
            int n = 0;
            for (String k : p(c).getAll().keySet()) if (k.startsWith("peer_")) n++;
            return n;
        } catch (Throwable t) { return 0; }
    }

    /** 1.0.56：已知对端里仅黄色预警的数量（不计入高危风险端） */
    public static int warnCount(Context c) {
        try {
            int n = 0;
            for (String k : p(c).getAll().keySet()) {
                if (!k.startsWith("peer_")) continue;
                Peer q = peer(c, k.substring(5));
                if (q != null && q.warn && q.risk() < 2) n++;
            }
            return n;
        } catch (Throwable t) { return 0; }
    }

    /** 1.0.57：已知对端中检测规则落后/组合证据阈值不一致的数量 */
    public static int staleRuleCount(Context c) {
        try {
            int n = 0;
            for (String k : p(c).getAll().keySet()) {
                if (!k.startsWith("peer_")) continue;
                Peer q = peer(c, k.substring(5));
                if (q != null && (q.ruleStale()
                        || q.combo != YecRootProbe.comboThreshold())) n++;
            }
            return n;
        } catch (Throwable t) { return 0; }
    }

    /** 1.0.57：两系统检测规则联动状态（YU盾 报告 / 自检页用） */
    public static String ruleStatus(Context c) {
        int known = knownCount(c), stale = staleRuleCount(c);
        return "YEC × YU盾 检测规则联动 · 本机 " + YecRootProbe.SIGNATURE
                + " / 组合阈值 " + YecRootProbe.comboThreshold()
                + " / " + YecDbGuard.ruleSignature()
                + " · 内核面 " + YecKernelProbe.SIGNATURE
                + " · 字段版本 " + RULE_SCHEMA
                + " · 已知对端 " + known + " / 规则待更新 " + stale;
    }

    /** YU盾 报告用：已知对端里的风险端数量 */
    public static int riskyCount(Context c) {
        try {
            int n = 0;
            for (String k : p(c).getAll().keySet()) {
                if (!k.startsWith("peer_")) continue;
                Peer q = peer(c, k.substring(5));
                if (q != null && q.risk() >= 2) n++;
            }
            return n;
        } catch (Throwable t) { return 0; }
    }

    private static long nextSeq(Context c, String to) {
        try {
            long n = p(c).getLong("seq_" + to, 0L) + 1L;
            p(c).edit().putLong("seq_" + to, n).apply();
            return n;
        } catch (Throwable t) { return System.currentTimeMillis() & 0x7fffffffL; }
    }

    private static String hmac(String key, String data) {
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec((key == null ? "" : key).getBytes(UTF8), "HmacSHA256"));
            byte[] out = m.doFinal(data.getBytes(UTF8));
            StringBuilder b = new StringBuilder();
            for (byte x : out) b.append(String.format("%02x", x & 0xFF));
            return b.toString();
        } catch (Throwable t) { return ""; }
    }

    private static String deviceModel(YecDeviceEnv env) {
        try {
            String s = env.status();
            int a = s.indexOf("· "), b = s.indexOf(" / SDK");
            return a >= 0 && b > a ? s.substring(a + 2, b) : "";
        } catch (Throwable t) { return ""; }
    }

    /** 自检：纯契约，不写偏好、不发报文 */
    public static boolean selfTest() {
        return PREFIX.equals("YECD1:") && SYNC_INTERVAL_MS > 0 && AUTO_LOOP_MS > 0
                && autoEnabled()
                && !hmac("unit-key", "payload").isEmpty()
                && hmac("unit-key", "payload").equals(hmac("unit-key", "payload"))
                && !hmac("other-key", "payload").equals(hmac("unit-key", "payload"))
                && YecCipher.accountFingerprint("k", "a").length() > 0
                && status().contains("对端设备环境")
                && RULE_SCHEMA.contains("devshare-rules/3")
                && YecKernelProbe.selfTest()
                && ruleStatus(null).contains("检测规则联动")
                && com.yuegchat.app.yushield.YuShieldPolicy.warnColor() != 0
                && com.yuegchat.app.yushield.YuShieldPolicy.WARN_LABEL.contains("可能有 root 环境");
    }

    public static String status() {
        return "YEC 对端设备环境共享 · YECD1 加密/摘要双模式 · 全自动推送（3 分钟节流）"
                + " · YU盾 等级/root/黄色预警/数据库校验结论 · root 高危提醒"
                + " · 检测规则 " + com.yuegchat.app.yec.YecRootProbe.SIGNATURE
                + " / " + RULE_SCHEMA
                + " / " + com.yuegchat.app.yec.YecDbGuard.ruleSignature()
                + " / " + com.yuegchat.app.yec.YecKernelProbe.SIGNATURE
                + " · 不落聊天气泡、不发通知、不上传";
    }
}
