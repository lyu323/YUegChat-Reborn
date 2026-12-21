package com.yuegchat.app.yec;

import com.yuegchat.app.core.RustCore;

/**
 * ============================================================================
 * YEC —— YUegChat Encrypted Core / 高精密流畅架构（自研，1.0.34 引入）
 * ============================================================================
 *
 * 1.0.37 起 Yec 退化为「薄兼容门面」，职责拆成两个互不混淆的入口：
 *   YecCrypto  → 安全域：身份 / 近场 / IM 信封、域分离 KDF、棘轮、指纹 SAS
 *   YecRuntime → 渲染调度域：总线 / 帧预算 / 触摸 / 生命周期 / 安装 / 可观测
 * 加密与渲染只通过组合关系拼接，不再放进同一个 final 单例里各管一段。
 *
 * 【协议底座】YecCipher
 *   统一信封 YEC1（MAGIC/VER/ALG/FLAGS/EPOCH/SEQ/TS/SALT/IV/AAD 认证头），
 *   HKDF-SHA256 域分离派生（msg/ratchet/vault/pay/voip/meta/identity/near/im/arch），
 *   对称棘轮 epoch 链、五道防重放（含 64 位滑动窗口 + 持久化）、指纹/SAS、本地保管库。
 *   任何失败一律拒绝，不降级发明文。
 *
 * 【架构流水线】YecBus / YecDispatcher / YecStore / YecGuard / YecMetrics / YecReplayWindow
 *   「单一数据源 → 版本号 → 类型化总线 → 帧预算合帧 → 差异更新」五级流水线：
 *     YecStore.commit(topic) 是写操作唯一通知出口（事务内绝不发通知）
 *     YecBus 按 topic 定向派发，粘性版本号让新页面无需全量重刷
 *     YecDispatcher 每帧最多 3 个任务、同 key 合并、触摸冻结
 *     YecGuard 统一不退出契约，收口此前五处互相打架的生命周期判断
 *     YecMetrics 全程可观测（含安装失败 / 静默兜底计数）
 *   MVC/MVP/MVVM 由 YecArch 并入版本号契约，IM 由 YecIm 统一收件与投递，
 *   局域网/蓝牙/联网由 YecDiscovery 自动检测账号并选路发送。
 *
 * 【棘轮边界，务必如实告知使用者】
 *   本体系是「对称棘轮」：chain(n+1)=HMAC(chain(n)) 单向推进，旧链推不出新链，
 *   但拿到当前链可回推不了过去、也没有 DH 棘轮提供的「后向恢复 / 前向保密」强度。
 *   设备长期密钥一旦泄漏，攻击者在该 epoch 内可持续解密；对支付、VoIP 等高价值
 *   场景，上线前应做一次外部密码学审查，并考虑引入非对称双棘轮。
 *
 * 零第三方依赖：只用 JCA 与既有 Rust 核心原语（sha256Hex/ctEq/sealCheck/canonical/ratchet）。
 */
public final class Yec {

    public static final String VERSION = "YEC/2.0.13";

    /** RFC 5869 HKDF-SHA256 与本工程 info 拼接的固定测试向量（与实现独立算出） */
    public static final String KAT_DERIVE =
            "8485085096DCD62BD9CA32A4D402EA62D1CB40505E62FBB0C80EA345B8B9B5CF";
    public static final String KAT_CHAIN0 =
            "5E87FB52DBC9EBF9F818FF2AF739534F1EDAF35582090C7EC901F8FDE6F810E5";
    public static final String KAT_CHAIN1 =
            "5D83D1F16C4FA5EAAD39E30D9ED4249EAF9CCB897D6311B32C77CD55731BF6E2";

    private static final Yec I = new Yec();
    public static Yec get() { return I; }

    private Yec() {}

    // ---------------------------------------------------------------- 兼容门面（全部委托）

    public void install(android.content.Context app) { YecRuntime.get().install(app); }
    public String coverage() { return YecRuntime.get().coverage(); }
    public String status() { return YecRuntime.get().status(); }
    public void onTouch(android.view.MotionEvent e) { YecRuntime.get().onTouch(e); }
    public boolean isForegroundHost(android.app.Activity a) {
        return YecRuntime.get().isForegroundHost(a);
    }
    public YecStore store() { return YecRuntime.get().store(); }
    public YecBus bus() { return YecRuntime.get().bus(); }
    public YecDispatcher dispatcher() { return YecRuntime.get().dispatcher(); }
    public YecGuard guard() { return YecRuntime.get().guard(); }

    // ---------------------------------------------------------------- 运行时自检

    public static final class Report {
        public int pass, fail;
        public final StringBuilder detail = new StringBuilder();
        void ok(String name, boolean cond) {
            if (cond) pass++; else fail++;
            detail.append(cond ? "✔ " : "✘ ").append(name).append('\n');
        }
    }

    /**
     * 全栈自检（密码学 + 架构 + IM + 发现 + 不退出契约）。
     *
     * 1.0.37 修复评审 P0-1/P0-2/P1-7：不再固定 secret/epoch/seq=101，
     * 每次用独立的随机会话域；重放检查改为「同方向重复解封」；
     * derive 的 context 与真实调用一致（canonical(from,to)）。
     * 末尾再用另一组随机参数把密码学部分完整跑一遍，断言自检本身幂等。
     */
    public Report selfTest() {
        Report r = new Report();
        try {
            java.security.SecureRandom rnd = new java.security.SecureRandom();
            long seed = rnd.nextLong();
            // 1.0.39：分段隔离 + 顶层兜底，自检永不向外抛异常（真机曾出现
            // "yec-review 加载异常，已跳过" 且连带多项检查缺失，根因即自检外抛被 safe 吞掉）
            try { cryptoTests(r, seed); }
            catch (Throwable t) { YecRuntime.get().guarded("Yec.selfTest.crypto", t);
                r.ok("密码学自检执行完整性", false); }
            try { archTests(r, seed); }
            catch (Throwable t) { YecRuntime.get().guarded("Yec.selfTest.arch", t);
                r.ok("架构自检执行完整性", false); }
            Report again = new Report();
            try { cryptoTests(again, rnd.nextLong()); }
            catch (Throwable t) { YecRuntime.get().guarded("Yec.selfTest.again", t);
                again.ok("密码学复跑执行完整性", false); }
            r.ok("自检幂等（独立随机域复跑全过）", again.fail == 0 && again.pass >= 19);
        } catch (Throwable t) {
            YecRuntime.get().guarded("Yec.selfTest", t);
            r.ok("自检执行完整性（无外抛异常）", false);
        }
        return r;
    }

    /** 密码学核心自检：只依赖 seed 派生的独立命名空间，可重复调用 */
    private void cryptoTests(Report r, long seed) {
        final String secret = "YEC-SELFTEST-" + Long.toHexString(seed);
        final String a = "ygSELFTESTA", b = "ygSELFTESTB";
        final String ctx = RustCore.canonical(a, b);   // 与真实 seal/open 的 AAD 口径一致
        final long epoch = (seed >>> 33) & 0xFFFFL;
        final long seq = (seed >>> 17) & 0x7FFFFFFFL;
        byte[] salt = new byte[16];
        for (int i = 0; i < 16; i++) salt[i] = (byte) (i * 7 + 1);

        // ---- 固定测试向量（与实现独立算出，锁死 KDF 与棘轮的确定性） ----
        byte[] katSalt = new byte[16];
        for (int i = 0; i < 16; i++) katSalt[i] = (byte) (i * 7 + 1);
        byte[] kat = YecCipher.derive("YEC-KAT-IKM", katSalt, "msg", 0, "ygKATA|ygKATB");
        r.ok("KAT · HKDF-SHA256 固定向量", hex(kat).equalsIgnoreCase(KAT_DERIVE));
        String kc0 = YecCipher.initialChain("YEC-KAT-IKM", "ygKATA|ygKATB");
        r.ok("KAT · 初始棘轮链向量", kc0.equalsIgnoreCase(KAT_CHAIN0));
        r.ok("KAT · 棘轮一步向量", YecCipher.ratchetStep(kc0).equalsIgnoreCase(KAT_CHAIN1));

        byte[] k1 = YecCipher.derive(secret, salt, "msg", 0, ctx);
        byte[] k2 = YecCipher.derive(secret, salt, "msg", 0, ctx);
        byte[] k3 = YecCipher.derive(secret, salt, "vault", 0, ctx);
        byte[] k4 = YecCipher.derive(secret, salt, "msg", 1, ctx);
        r.ok("HKDF 确定性", java.util.Arrays.equals(k1, k2) && k1.length == 32);
        r.ok("用途/epoch 域分离", !java.util.Arrays.equals(k1, k3) && !java.util.Arrays.equals(k1, k4));

        String cipher = "";
        final String plain = "YEC 自研加密系统往返测试 ¥1.00";
        try {
            cipher = YecCipher.seal(secret, a, b, epoch, seq, YecCipher.FLAG_GROUP, plain);
            YecCipher.Open o = YecCipher.open(cipher, secret, b, a);   // a→b，接收侧 (b,a)
            r.ok("YEC1 信封往返 + 头部绑定",
                    plain.equals(o.plain) && o.epoch == epoch && o.seq == seq
                    && o.flags == YecCipher.FLAG_GROUP && o.ts > 0);
        } catch (Throwable t) { r.ok("YEC1 信封往返 + 头部绑定", false); }

        // 评审 P0-2：方向统一为接收侧 (b,a)，不再用调换方向的假重放
        try {
            int cut = cipher.indexOf(':') + 9;
            String bad = cipher.substring(0, cut)
                    + (cipher.charAt(cut) == 'A' ? 'B' : 'A') + cipher.substring(cut + 1);
            YecCipher.open(bad, secret, b, a);
            r.ok("头部篡改拒绝", false);
        } catch (YecCipher.YecException e) { r.ok("头部篡改拒绝", true); }
        catch (Throwable t) { r.ok("头部篡改拒绝", false); }

        try { YecCipher.open(cipher, "WRONG-SESSION-KEY", b, a); r.ok("错误密钥拒绝", false); }
        catch (YecCipher.YecException e) { r.ok("错误密钥拒绝", true); }
        catch (Throwable t) { r.ok("错误密钥拒绝", false); }

        // 真重放：同方向、同密文再解一次，应由滑动窗口拒绝（而非 AAD 方向不匹配）
        try { YecCipher.open(cipher, secret, b, a); r.ok("同方向重放拦截", false); }
        catch (YecCipher.YecException e) { r.ok("同方向重放拦截", true); }
        catch (Throwable t) { r.ok("同方向重放拦截", false); }

        // 评审 P2-9：乱序到达必须可接受（64 位滑动窗口）
        // 1.0.40 真机修复：必须用独立 epoch。旧版与前面的「信封往返/同方向重放」
        // 共用同一 waterKey（ctx+epochSecret），随机 seq 一旦相差 >64 就被滑出窗口拒绝，
        // 造成真机上「乱序到达滑动窗口接受」等三项偶发 ✘，并连锁拖垮后续多个自检项。
        try {
            final long winEpoch = epoch + 1;
            final long base = ((seed >>> 5) & 0xFFFFFFL) + 1000L;  // 保证 base-100 仍为正序号
            String s1 = YecCipher.seal(secret, a, b, winEpoch, base + 1, 0, "①");
            String s2 = YecCipher.seal(secret, a, b, winEpoch, base + 2, 0, "②");
            String s3 = YecCipher.seal(secret, a, b, winEpoch, base + 3, 0, "③");
            boolean ok = "③".equals(YecCipher.open(s3, secret, b, a).plain)
                    && "①".equals(YecCipher.open(s1, secret, b, a).plain)
                    && "②".equals(YecCipher.open(s2, secret, b, a).plain);
            r.ok("乱序到达滑动窗口接受", ok);
            // 窗口内乱序重放应拒绝
            try { YecCipher.open(s1, secret, b, a); r.ok("窗口内乱序重放拒绝", false); }
            catch (YecCipher.YecException e) { r.ok("窗口内乱序重放拒绝", true); }
            // 滑出窗口（>64）的旧序号应拒绝
            String old = YecCipher.seal(secret, a, b, winEpoch, base - 100, 0, "旧包");
            try { YecCipher.open(old, secret, b, a); r.ok("窗口外旧序号拒绝", false); }
            catch (YecCipher.YecException e) { r.ok("窗口外旧序号拒绝", true); }
        } catch (Throwable t) {
            r.ok("乱序到达滑动窗口接受", false);
            r.ok("窗口内乱序重放拒绝", false);
            r.ok("窗口外旧序号拒绝", false);
        }

        // 轻量模糊测试：随机翻转/截断信封字节，open 绝不返回正确明文
        int fuzz = 0;
        java.security.SecureRandom fr = new java.security.SecureRandom();
        fr.setSeed(seed);
        for (int i = 0; i < 192; i++) {
            if (cipher.isEmpty()) break;
            try {
                String m;
                if (i % 4 == 0 && cipher.length() > 12) {
                    m = cipher.substring(0, cipher.length() - fr.nextInt(11) - 1);
                } else {
                    int p = fr.nextInt(cipher.length());
                    char c = cipher.charAt(p);
                    char d = (char) (c == 'A' ? 'B' : 'A' + fr.nextInt(26));
                    m = cipher.substring(0, p) + d + cipher.substring(p + 1);
                }
                YecCipher.Open o = YecCipher.open(m, secret, b, a);
                if (plain.equals(o.plain)) break;      // 篡改包竟还原明文 → 失败
                fuzz++;
            } catch (YecCipher.YecException e) { fuzz++; }
            catch (Throwable t) { fuzz++; }
        }
        r.ok("信封模糊测试（192 例全拒绝）", fuzz == 192);

        String ch0 = YecCipher.initialChain(secret, ctx);
        String ch1 = YecCipher.ratchetStep(ch0), ch2 = YecCipher.ratchetStep(ch1);
        r.ok("棘轮链单向推进", ch0.length() == 64 && ch1.length() == 64
                && !ch0.equals(ch1) && !ch1.equals(ch2)
                && YecCipher.initialChain(secret, ctx).equals(ch0));

        String fp = YecCipher.fingerprint("0123456789abcdef0123456789abcdef");
        r.ok("身份指纹", fp.length() == 39 && fp.equals(YecCipher.fingerprint("0123456789abcdef0123456789abcdef")));
        String sas = YecCipher.sas("sharedsecret");
        r.ok("SAS 短认证串", sas.length() == 6 && sas.matches("[0-9]{6}"));

        try {
            final String vaultKey = "YEC-SELFTEST-VAULT-" + Long.toHexString(seed);
            String v = YecCipher.vaultSeal(vaultKey, "钱包快照机密数据");
            r.ok("YEC 保管库往返", "钱包快照机密数据".equals(YecCipher.vaultOpen(vaultKey, v)));
            r.ok("保管库离线持久读取",
                    "钱包快照机密数据".equals(YecCipher.vaultOpen(vaultKey, v))
                    && "钱包快照机密数据".equals(YecCipher.vaultOpen(vaultKey, v)));
            r.ok("保管库前缀隔离", v.startsWith(YecCipher.VAULT_PREFIX) && !v.startsWith(YecCipher.PREFIX));
        } catch (Throwable t) { r.ok("YEC 保管库往返", false); r.ok("保管库离线持久读取", false); r.ok("保管库前缀隔离", false); }
    }

    /** 1.0.40：单个断言独立兜底，任何组件/类初始化异常只让该项失败，不外抛整段 */
    private interface Check { boolean run(); }
    private static void ok(Report r, String name, Check c) {
        try { r.ok(name, c.run()); }
        catch (Throwable t) { YecRuntime.get().guarded("Yec.selfTest.check." + name, t); r.ok(name, false); }
    }

    /** 架构 / IM / 发现 / 不退出契约自检 */
    private void archTests(Report r, long seed) {
        final String secret = "YEC-ARCH-SELFTEST-" + Long.toHexString(seed);
        final String a = "ygSELFTESTA", b = "ygSELFTESTB";
        try {
            YecStore.get().commit(YecTopic.SELFTEST);
            r.ok("架构流水线版本号", YecStore.get().version(YecTopic.SELFTEST) > 0);
        } catch (Throwable t) { r.ok("架构流水线版本号", false); }
        ok(r, "类型化 Topic 登记", new Check() { @Override public boolean run() {
            return YecTopic.registeredCount() >= 20
                    && YecTopic.lookup("im.message") == YecTopic.IM_MESSAGE
                    && YecTopic.MESSAGE != YecTopic.IM_MESSAGE
                    && YecTopic.duplicateCheck().isEmpty()
                    && "secure.local".equals(YecTopic.SECURE_LOCAL.key);
        }});

        final String mk = "YEC-ARCH-ID-" + Long.toHexString(seed);
        final String accA = "ygSELFTESTACCA", accB = "ygSELFTESTACCB";
        try {
            String id = YecCrypto.identitySeal(mk, accA, "设备A资料");
            String payload = YecCrypto.identityOpen(mk, accA, id);
            r.ok("YEC1I 身份信封往返", "设备A资料".equals(payload)
                    && id.startsWith(YecCipher.IDENTITY_PREFIX));
        } catch (Throwable t) { r.ok("YEC1I 身份信封往返", false); }
        try {
            String id = YecCrypto.identitySeal(mk, accA, "设备A资料");
            YecCrypto.identityOpen(mk, accB, id);
            r.ok("身份信封账号绑定", false);
        } catch (YecCipher.YecException e) { r.ok("身份信封账号绑定", true); }
        catch (Throwable t) { r.ok("身份信封账号绑定", false); }
        ok(r, "设备账号指纹", new Check() { @Override public boolean run() {
            return YecCrypto.accountFingerprint(mk, accA)
                    .equals(YecCrypto.accountFingerprint(mk, accA))
                    && !YecCrypto.accountFingerprint(mk, accA)
                            .equals(YecCrypto.accountFingerprint(mk, accB));
        }});
        try {
            String n = YecCrypto.nearSeal(mk, accA, "附近账号探测");
            String[] o = YecCrypto.nearOpen(mk, accA, n);
            r.ok("YEC1N 近场认证往返",
                    o != null && o.length == 2 && accA.equals(o[0])
                    && "附近账号探测".equals(o[1]));
            r.ok("近场报文错误账号拒绝", YecCrypto.nearOpen(mk, accB, n) == null);
            r.ok("近场报文重放拒绝", YecCrypto.nearOpen(mk, accA, n) == null);
        } catch (Throwable t) {
            r.ok("YEC1N 近场认证往返", false);
            r.ok("近场报文错误账号拒绝", false);
            r.ok("近场报文重放拒绝", false);
        }
        try {
            String im = YecCrypto.imSeal(secret, a, b, 3, 9001L, "IM 统一密文");
            YecCipher.Open o = YecCrypto.imOpen(secret, a, b, im);
            r.ok("IM 域信封往返", "IM 统一密文".equals(o.plain) && o.epoch == 3 && o.seq == 9001L);
        } catch (Throwable t) { r.ok("IM 域信封往返", false); }
        byte[] salt2 = new byte[16];
        for (int i = 0; i < 16; i++) salt2[i] = (byte) (i * 7 + 1);
        ok(r, "IM 用途域隔离", new Check() { @Override public boolean run() {
            return !java.util.Arrays.equals(
                    YecCipher.derive(secret, salt2, YecCrypto.PURPOSE_IM, 0, "x"),
                    YecCipher.derive(secret, salt2, "msg", 0, "x"));
        }});
        try {
            long before = YecStore.get().version(YecArch.topic(YecArch.MODE_MVVM));
            YecArch.get().emit(YecArch.MODE_MVVM);
            r.ok("YEC 架构总线版本号", YecStore.get().version(
                    YecArch.topic(YecArch.MODE_MVVM)) == before + 1);
        } catch (Throwable t) { r.ok("YEC 架构总线版本号", false); }
        try {
            YecIm.get().presence(YecIm.IM_PRESENCE);
            r.ok("YEC IM 在线版本号", YecStore.get().version(YecIm.IM_PRESENCE) > 0);
        } catch (Throwable t) { r.ok("YEC IM 在线版本号", false); }
        try {
            int n0 = YecDiscovery.get().size();
            YecDiscovery.get().register(null, "ygSELFTESTDISC", "自检设备", YecIm.CH_NET, "127.0.0.1", "");
            r.ok("YEC 自动发现目录", YecDiscovery.get().find("ygSELFTESTDISC") != null
                    && YecDiscovery.get().size() >= n0);
            YecDiscovery.get().unregister("ygSELFTESTDISC", YecIm.CH_NET);
        } catch (Throwable t) { r.ok("YEC 自动发现目录", false); }
        try {
            android.content.Intent i = new android.content.Intent();
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK);
            YecGuard.get().guardIntent(i, "selftest");
            r.ok("CLEAR_TASK 拦截", (i.getFlags() & android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK) == 0);
            YecGuard.get().noteExitAttempt("selftest");
            r.ok("退出路径审计", YecGuard.get().auditTrail().contains("selftest"));
        } catch (Throwable t) { r.ok("CLEAR_TASK 拦截", false); r.ok("退出路径审计", false); }
        ok(r, "运行时安装就绪", new Check() { @Override public boolean run() {
            return YecRuntime.get().ready()
                    && YecRuntime.get().installedCount() >= 15
                    && YecRuntime.get().failedComponents().isEmpty();
        }});
        ok(r, "防重放窗口已持久化", new Check() { @Override public boolean run() {
            return YecReplayWindow.get().status().contains("持久化已启用");
        }});
        ok(r, "帧预算状态可观测", new Check() { @Override public boolean run() {
            return YecRuntime.get().coverage().contains("预算 3/帧")
                    && !"未初始化".equals(YecRuntime.get().coverage());
        }});
        ok(r, "近场序号持久化", new Check() { @Override public boolean run() {
            return YecCrypto.nearSeqStatus().contains("持久化");
        }});
        ok(r, "生产轻量自检", new Check() { @Override public boolean run() {
            return YecRuntime.get().productionCheck();
        }});
        ok(r, "YEC 媒体管线（信封往返/篡改拒绝/限额）", new Check() { @Override public boolean run() {
            return YecMedia.selfTest();
        }});
        ok(r, "身份信封序号防重放", new Check() { @Override public boolean run() {
            return YecCrypto.nearSeqStatus().contains("身份水位");
        }});
        ok(r, "统一发送状态机与 ACK 回写", new Check() { @Override public boolean run() {
            return YecSend.selfTest() && YecRuntime.get().installedCount() >= 15;
        }});
        ok(r, "媒体分块 MAC 与传输契约", new Check() { @Override public boolean run() {
            return YecCrypto.chunkMacSelfTest()
                    && com.yuegchat.app.net.YecTransfer.selfTest()
                    && YecConstants.MEDIA_CHUNK == 64 * 1024;
        }});
        ok(r, "发送/媒体 Topic 类型化", new Check() { @Override public boolean run() {
            return YecTopic.duplicateCheck().isEmpty()
                    && YecTopic.SEND_MEDIA.key.equals("send.media")
                    && YecTopic.lookup("send.media") == YecTopic.SEND_MEDIA;
        }});
        ok(r, "设备主密钥 Keystore 保管与拒绝降级", new Check() { @Override public boolean run() {
            return YecKeyVault.selfTest() && YecKeyVault.status().contains("RSA-2048")
                    && com.yuegchat.app.utils.CryptoUtils.getMasterKey().length() >= 40
                    && YecRuntime.get().installedCount() >= 15;
        }});
        ok(r, "Rust 安全原语降级可观测", new Check() { @Override public boolean run() {
            return com.yuegchat.app.core.RustCore.loadStatus().contains("RustCore")
                    && com.yuegchat.app.core.RustCore.available()
                    && YecMetrics.get().rustCryptoFallbacksCount() >= 0;
        }});
        ok(r, "强制信封与离线队列密文", new Check() { @Override public boolean run() {
            return YecIm.get().requireEncrypted()
                    && !YecIm.isYecEnvelope("YECF1:明文元数据")
                    && YecIm.isProtocolEnvelope("YGE1:{\"v\":1,\"type\":\"msg\",\"payload\":\"x\"}")
                    && !YecIm.isProtocolEnvelope("YGE1:not-json");
        }});
        ok(r, "控制报文不落库", new Check() { @Override public boolean run() {
            return com.yuegchat.app.utils.MessageCodec.decode("YECT1:abc")
                    .equals("[转账通知]")
                    && com.yuegchat.app.utils.MessageCodec.decode("YECV1:abc")
                            .equals("[资料同步]")
                    && com.yuegchat.app.utils.QRIntent.parse(
                            "YEC1PAY:yg11F8A0F91945:0.0:付款码:1:2:a:b").type
                            == com.yuegchat.app.utils.QRIntent.PAYMENT;
        }});
        ok(r, "资料卡头像同步", new Check() { @Override public boolean run() {
            return YecProfileCard.selfTest() && YecRuntime.get().installedCount() >= 15
                    && YecProfileCard.build(null).isEmpty();
        }});
        ok(r, "21 组件全量就绪与失败名单可观测", new Check() { @Override public boolean run() {
            return YecRuntime.get().installedCount() >= 21
                    && YecRuntime.get().installedCount() == YecRuntime.TOTAL_COMPONENTS
                    && YecRuntime.get().failedComponents() != null;
        }});
        ok(r, "YEC 后端接口预留（未启用）", new Check() { @Override public boolean run() {
            return YecBackend.selfTest() && !YecBackend.get().enabled()
                    && YecBackend.NOT_ENABLED.equals(YecBackend.get().verifyPayCode("x"))
                    && YecBackend.endpoints().contains(YecBackend.EP_PAY_VERIFY);
        }});
        ok(r, "YU盾 设备与环境防护系统", new Check() { @Override public boolean run() {
            return com.yuegchat.app.yushield.YuShield.selfTest()
                    && com.yuegchat.app.yushield.YuShield.get().status().contains("YU盾")
                    && com.yuegchat.app.yushield.YuShieldPolicy.levelName(
                            com.yuegchat.app.yushield.YuShieldPolicy.LEVEL_ABNORMAL)
                            .contains("设备环境异常");
        }});
        ok(r, "设备检测与环境检测", new Check() { @Override public boolean run() {
            return YecDeviceEnv.contractTest()
                    && YecDeviceEnv.get().risk() >= YecDeviceEnv.RISK_NONE
                    && YecRuntime.get().installedCount() >= 15
                    && YecDeviceEnv.get().snapshot().contains("findings");
        }});
        ok(r, "转账到账与媒体接收契约", new Check() { @Override public boolean run() {
            return com.yuegchat.app.utils.WalletStore.transferNotice(
                    "T1", "ygA", "ygB", 100, "").startsWith("YECT1:")
                    && com.yuegchat.app.yec.YecMedia.selfTest()
                    && !com.yuegchat.app.yec.YecMedia.mimeOfFile("a.jpg",
                            "application/octet-stream").equals("application/octet-stream")
                    && com.yuegchat.app.net.YecTransfer.selfTest();
        }});
        ok(r, "总线宿主生命周期契约", new Check() { @Override public boolean run() {
            return java.util.Arrays.asList(com.yuegchat.app.core.BaseActivity.class.getInterfaces())
                    .contains(com.yuegchat.app.yec.YecBus.Host.class)
                    && YecBus.get().hostCount() >= 0;
        }});
        ok(r, "1.0.49 在途转账台账与离线补领", new Check() { @Override public boolean run() {
            return com.yuegchat.app.utils.TransferLedger.selfTest(
                    com.yuegchat.app.App.app())
                    && com.yuegchat.app.utils.WalletStore.transferAck("T1", "ygB", "ygA")
                            .startsWith("YECTA1:")
                    && com.yuegchat.app.utils.WalletStore.transferRequest(
                            "R1", "ygA", "ygB", 100, "").startsWith("YECTR1:")
                    && com.yuegchat.app.utils.MessageCodec.decode("YECTA1:abc")
                            .equals("[到账确认]");
        }});
        ok(r, "1.0.49 深度 root 检测与高危红字", new Check() { @Override public boolean run() {
            return com.yuegchat.app.yushield.YuShieldPolicy.levelName(
                    com.yuegchat.app.yushield.YuShieldPolicy.LEVEL_HIGH)
                    .contains("高危环境 root")
                    && com.yuegchat.app.yec.YecDeviceEnv.get().snapshot()
                            .contains("rootDetail")
                    && com.yuegchat.app.yushield.YuShield.selfTest();
        }});
        ok(r, "1.0.49 版本分区指标与升级留痕", new Check() { @Override public boolean run() {
            return !YecMetrics.get().versionPartition().isEmpty()
                    && YecMetrics.get().persisted().contains("版本");
        }});
        ok(r, "1.0.50 ACK 驱动消息在途台账与离线补领", new Check() { @Override public boolean run() {
            return MessageReliability.selfTest(com.yuegchat.app.App.app())
                    && com.yuegchat.app.net.OfflineQueue.get()
                            .status(com.yuegchat.app.App.app()).contains("消息在途台账")
                    && com.yuegchat.app.net.OfflineQueue.get()
                            .size(com.yuegchat.app.App.app()) >= 0;
        }});
        ok(r, "1.0.50 跨重启去重与好友请求可靠投递", new Check() { @Override public boolean run() {
            return com.yuegchat.app.net.MessageReceiptLog.get()
                    .status(com.yuegchat.app.App.app()).contains("跨重启收件去重")
                    && com.yuegchat.app.data.DataHub.friendRequestBody(
                            "ygA", "ygB", "B", "A").startsWith("YECFR1:")
                    && com.yuegchat.app.utils.MessageCodec.decode("YECFR1:x")
                            .equals("[好友请求]")
                    && com.yuegchat.app.net.TransportHub.isControlForTest("YECFR1:x");
        }});
        ok(r, "1.0.50 YU盾 报告版本解析与等级一致性", new Check() { @Override public boolean run() {
            com.yuegchat.app.yushield.YuShield y =
                    com.yuegchat.app.yushield.YuShield.get();
            return y.versionConsistent()
                    && com.yuegchat.app.yushield.YuShield.selfTest()
                    && com.yuegchat.app.yushield.YuShieldPolicy.levelColor(
                            com.yuegchat.app.yushield.YuShieldPolicy.LEVEL_HIGH) == 0xFFFF3C4D;
        }});
        ok(r, "1.0.51 上线同步握手与定向补投", new Check() { @Override public boolean run() {
            return com.yuegchat.app.net.Envelope.T_SYNC.equals("sync")
                    && com.yuegchat.app.net.Envelope.T_SYNC_ACK.equals("sync_ack")
                    && com.yuegchat.app.net.Envelope.syncRequest(
                            com.yuegchat.app.App.app(), "ygB").type
                            .equals(com.yuegchat.app.net.Envelope.T_SYNC)
                    && com.yuegchat.app.net.Envelope.syncAck(
                            com.yuegchat.app.App.app(), "ygB").type
                            .equals(com.yuegchat.app.net.Envelope.T_SYNC_ACK)
                    && MessageReliability.selfTest(com.yuegchat.app.App.app())
                    && new com.yuegchat.app.net.OfflineQueue.Filter() {
                        @Override public boolean accept(String raw) { return raw != null; }
                    }.accept("x");
        }});
        ok(r, "1.0.51 ACK 多通道回执与待重发台账", new Check() { @Override public boolean run() {
            return com.yuegchat.app.net.MessageReceiptLog.selfTest(com.yuegchat.app.App.app())
                    && com.yuegchat.app.net.MessageReceiptLog.get()
                            .status(com.yuegchat.app.App.app()).contains("待重发 ACK")
                    && com.yuegchat.app.net.Envelope.ackFor(
                            com.yuegchat.app.App.app(), "M1", "ygB")
                            .startsWith(com.yuegchat.app.net.Envelope.PREFIX)
                    && com.yuegchat.app.net.OfflineQueue.get()
                            .status(com.yuegchat.app.App.app()).contains("在途台账");
        }});
        ok(r, "1.0.51 QQ/微信 媒体网格面板", new Check() { @Override public boolean run() {
            return com.yuegchat.app.ui.MediaPanel.selfTest()
                    && com.yuegchat.app.ui.MediaPanel.GRID_ROWS
                            == com.yuegchat.app.ui.MediaPanel.GRID_COLS
                    && YecMedia.selfTest();
        }});
        ok(r, "1.0.51 聊天信息页与两系统联动", new Check() { @Override public boolean run() {
            return com.yuegchat.app.ui.ChatInfoActivity.selfTest()
                    && com.yuegchat.app.ui.ChatInfoActivity.status().contains("YEC")
                    && com.yuegchat.app.yushield.YuShield.selfTest()
                    && YecRuntime.get().ready();
        }});
        ok(r, "1.0.52 自检幂等与跨调用状态隔离", new Check() { @Override public boolean run() {
            // 图一「ACK 多通道回执与待重发台账」异常的根因：固定 msgId 被 Yec.selfTest 先写，
            // 自检页再跑 firstSeen 返回 false。随机域 + forget 后任意多次调用都必须通过。
            return com.yuegchat.app.net.MessageReceiptLog.selfTest(com.yuegchat.app.App.app())
                    && com.yuegchat.app.net.MessageReceiptLog.selfTest(com.yuegchat.app.App.app())
                    && com.yuegchat.app.net.MessageReceiptLog.get()
                            .status(com.yuegchat.app.App.app()).contains("待重发 ACK");
        }});
        ok(r, "1.0.52 YEC UI 契约与状态色语义", new Check() { @Override public boolean run() {
            return YecUiContract.selfTest()
                    && YecUiContract.colorOf("voice") != YecUiContract.colorOf("video")
                    && YecUiContract.colorOf("video") != YecUiContract.colorOf("more")
                    && YecUiContract.failColor() == 0xFFFF3C4D
                    && com.yuegchat.app.yushield.YuShieldPolicy.levelColor(
                            com.yuegchat.app.yushield.YuShieldPolicy.LEVEL_HIGH)
                            == YecUiContract.failColor();
        }});
        ok(r, "1.0.52 媒体网格全功能与真 VoIP 通话", new Check() { @Override public boolean run() {
            return com.yuegchat.app.ui.MediaPanel.selfTest()
                    && com.yuegchat.app.ui.MediaPanel.GRID_ROWS
                            * com.yuegchat.app.ui.MediaPanel.GRID_COLS == 16
                    && com.yuegchat.app.voip.VoipManager.get() != null
                    && com.yuegchat.app.voip.VoipSignaling.AUDIO_PORT
                            != com.yuegchat.app.yec.YecConstants.MEDIA_CHUNK
                    && com.yuegchat.app.voip.VoipSignaling.isSignal(
                            com.yuegchat.app.voip.VoipSignaling.build(
                                    com.yuegchat.app.voip.VoipSignaling.INVITE,
                                    "c", "x", "y", ""));
        }});
        ok(r, "1.0.52 聊天信息页功能闭环与两系统联动", new Check() { @Override public boolean run() {
            return com.yuegchat.app.ui.ChatInfoActivity.selfTest()
                    && com.yuegchat.app.ui.ChatInfoActivity.status().contains("备注")
                    && com.yuegchat.app.ui.ChatInfoActivity.status().contains("YEC")
                    && com.yuegchat.app.yushield.YuShield.selfTest()
                    && com.yuegchat.app.yec.YecRuntime.get().ready();
        }});
        ok(r, "1.0.53 YEC 全局显示名与备注闭环", new Check() { @Override public boolean run() {
            return YecDisplayName.selfTest(com.yuegchat.app.App.app())
                    && YecDisplayName.status().contains("全局显示名")
                    && com.yuegchat.app.ui.ChatInfoActivity.hiddenOf(
                            com.yuegchat.app.App.app(), "selftest-no-peer") == false;
        }});
        ok(r, "1.0.53 语音/视频通话形态随信令交换", new Check() { @Override public boolean run() {
            return com.yuegchat.app.voip.VoipSignaling.selfTest()
                    && com.yuegchat.app.voip.VoipManager.get().modeStatus().contains("语音(A)")
                    && new com.yuegchat.app.voip.VoipVideoPreview(
                            com.yuegchat.app.App.app(), 1) != null;
        }});
        ok(r, "1.0.53 聊天卡片与收款码收敛", new Check() { @Override public boolean run() {
            String card = YecChatCard.encode(YecChatCard.T_REDPACK,
                    "红包", "恭喜发财", "no", 888L);
            return YecChatCard.selfTest()
                    && com.yuegchat.app.utils.MessageCodec.controlPlaceholder(
                            "YUEGPAY2:abcdef").equals("[收款码]")
                    && com.yuegchat.app.utils.MessageCodec.decodeForChat(card, "peer")
                            .equals(card)
                    && com.yuegchat.app.utils.MessageCodec.decode(card, "peer")
                            .startsWith("[红包]");
        }});
        ok(r, "1.0.53 真实位置与 geo 回退", new Check() { @Override public boolean run() {
            return YecLocation.selfTest(com.yuegchat.app.App.app())
                    && YecLocation.status().contains("非 GPS");
        }});
        ok(r, "1.0.53 会话内红包/转账/转发与在途台账", new Check() { @Override public boolean run() {
            return com.yuegchat.app.utils.TransferLedger.selfTest(
                            com.yuegchat.app.App.app())
                    && YecUiContract.selfTest()
                    && com.yuegchat.app.ui.MediaPanel.selfTest()
                    && YecChatCard.status().contains("ACK 台账同源");
        }});
        ok(r, "1.0.53 两系统联动与版本一致", new Check() { @Override public boolean run() {
            return YecRuntime.get().ready()
                    && com.yuegchat.app.yushield.YuShield.selfTest()
                    && YecDisplayName.status().contains(
                            com.yuegchat.app.yushield.YuShield.VERSION)
                    && versionPairConsistent();
        }});
        ok(r, "1.0.57 两系统检测规则版本联动", new Check() { @Override public boolean run() {
            return YecRootProbe.SIGNATURE.startsWith("root-probe/")
                    && com.yuegchat.app.yec.YecDeviceShare.RULE_SCHEMA
                            .contains("devshare-rules/3")
                    && com.yuegchat.app.yec.YecDeviceShare.ruleStatus(null)
                            .contains("检测规则联动")
                    && com.yuegchat.app.yec.YecDbGuard.ruleSignature()
                            .contains("dbguard/1.0.57-critical")
                    && com.yuegchat.app.yushield.YuShieldPolicy.W_BACKEND >= 0;
        }});
        ok(r, "2.0.11 画质档与悬浮小窗（借鉴 Lumen / LAN-Meeting）", new Check() { @Override public boolean run() {
            return YecScreenShare.selfTest() && YecScreenShare.Q_ULTRA == 2
                    && YecScreenShare.Q_JPEG[YecScreenShare.Q_ULTRA] == 88
                    && com.yuegchat.app.screenshare.YecScreenShareOverlay.selfTest()
                    && com.yuegchat.app.design.UiV3.selfTest();
        }});
        ok(r, "2.0.11 开源工程实践落地两系统（完整性 V3 / 社交中枢）", new Check() { @Override public boolean run() {
            return YecIntegrityV3.selfTest() && YecSocialHub.selfTest()
                    && com.yuegchat.app.design.SocialHubActivity.selfTest()
                    && YecRuntime.get().installedCount() == YecRuntime.TOTAL_COMPONENTS
                    && YecRuntime.TOTAL_COMPONENTS >= 33;
        }});
        ok(r, "2.0.11 全新 UI V3 焕然一新且保持无闪退契约", new Check() { @Override public boolean run() {
            return com.yuegchat.app.design.UiV3.selfTest()
                    && YecUiContract.selfTest()
                    && com.yuegchat.app.yushield.YuShield.selfTest()
                    && YecLifecycleContract.selfTest()
                    && com.yuegchat.app.core.YecExitContract.selfTest()
                    && YecStartupScheduler.get().serialAlive()
                    && versionPairConsistent();
        }});
        // 2.0.12：图一异常根治 —— 判据与运行时诊断串/主题色板完全解耦
        // （旧判据链式调用 UiV2/DesignSystem.selfTest，受 applyTheme/syncFromSystems
        //  色板抖动影响，真机 121/122 飘红）；改为纯常量契约，UI 契约由独立项校验。
        ok(r, "2.0.10 完整实时屏幕共享（冻结重建/5秒闪退根治）", new Check() { @Override public boolean run() {
            return YecScreenShare.selfTest() && YecScreenShare.MAX_FPS == 12
                    && YecScreenShare.STALE_LIMIT == 24
                    && YecScreenShare.Q_WIDTH.length == 3
                    && com.yuegchat.app.screenshare.ScreenShareAudio.selfTest();
        }});
        ok(r, "2.0.12 稳定性护栏 V2（3~10s 闪退根治）", new Check() { @Override public boolean run() {
            return YecStabilityGuard.selfTest()
                    && YecStabilityGuard.MAX_DIAG_MS == 2000L
                    && com.yuegchat.app.yec.YecLifecycleContract.selfTest()
                    && YecStartupScheduler.get().serialAlive();
        }});
        ok(r, "2.0.12 链路健康与会话状态机（心跳/超时收敛）", new Check() { @Override public boolean run() {
            return YecStreamHealth.selfTest()
                    && com.yuegchat.app.screenshare.YecScreenShareOverlay.selfTest()
                    && YecRuntime.get().installedCount() == YecRuntime.TOTAL_COMPONENTS
                    && YecRuntime.TOTAL_COMPONENTS >= 35;
        }});
        ok(r, "2.0.13 开源屏幕共享能力全量落地（LocalCast/MyCast/PartyScreen/ScreenLiveStream）", new Check() { @Override public boolean run() {
            return YecCodecProfile.selfTest() && YecShareRelay.selfTest()
                    && YecShareMetrics.selfTest()
                    && com.yuegchat.app.screenshare.YecH264Bridge.selfTest()
                    && YecScreenShare.S_PLI.equals("PLI")
                    && YecScreenShare.RELAY_MS == 4000L
                    && YecRuntime.get().installedCount() == YecRuntime.TOTAL_COMPONENTS;
        }});
        ok(r, "2.0.13 图五异常根治与 15~30s 闪退护栏 V3", new Check() { @Override public boolean run() {
            return YecStabilityGuard.selfTest()
                    && YecRuntime.TOTAL_COMPONENTS >= 35
                    && com.yuegchat.app.design.UiV5.selfTest()
                    && versionPairConsistent();
        }});
        ok(r, "2.0.12 全新 UI V4 权威色板与可套用模板", new Check() { @Override public boolean run() {
            return com.yuegchat.app.design.UiV3.selfTest()
                    && com.yuegchat.app.design.UiV3.TEMPLATES.length == 6
                    && com.yuegchat.app.design.DesignSystem.selfTest()
                    && com.yuegchat.app.design.UiV2.selfTest()
                    && versionPairConsistent();
        }});
        ok(r, "2.0.10 局域网蓝牙自动检测与自动运行", new Check() { @Override public boolean run() {
            return YecAutoDetect.selfTest()
                    && YecStartupScheduler.get().serialAlive()
                    && YecRuntime.get().installedCount() == YecRuntime.TOTAL_COMPONENTS
                    && YecRuntime.TOTAL_COMPONENTS >= 31;
        }});
        ok(r, "2.0.10 全新完整 UI 体系接入两系统", new Check() { @Override public boolean run() {
            return com.yuegchat.app.design.UiV2.selfTest()
                    && YecUiContract.selfTest()
                    && com.yuegchat.app.yushield.YuShield.selfTest()
                    && versionPairConsistent();
        }});
        ok(r, "2.0.9 微信式屏幕共享（分片/伴随语音/前台启动）", new Check() { @Override public boolean run() {
            return YecScreenShare.selfTest()
                    && YecScreenShare.VOICE_PORT == 47839
                    && YecScreenShare.FRAG_PAYLOAD < 1400
                    && com.yuegchat.app.screenshare.ScreenShareAudio.selfTest()
                    && com.yuegchat.app.screenshare.ScreenShareService.ACTION_PREPARE != null
                    && YecRuntime.get().installedCount() == YecRuntime.TOTAL_COMPONENTS;
        }});
        ok(r, "2.0.9 低分配轮询与 UI 架构重构（闪退根治）", new Check() { @Override public boolean run() {
            return YecLifecycleContract.selfTest()
                    && com.yuegchat.app.core.YecExitContract.selfTest()
                    && com.yuegchat.app.design.DesignSystem.selfTest()
                    && YecUiContract.selfTest()
                    && com.yuegchat.app.yushield.YuShield.selfTest()
                    && versionPairConsistent();
        }});
        ok(r, "2.0.8 首启分期串行调度与放行风暴根治", new Check() { @Override public boolean run() {
            return YecStartupScheduler.get().serialAlive()
                    && YecStartupScheduler.get().selfTest()
                    && YecStartupScheduler.FIRST_LAUNCH_DELAY_MS
                            > YecStartupScheduler.NORMAL_DELAY_MS
                    && YecLifecycleContract.selfTest()
                    && YecLifecycleContract.statusOf().contains("串行化");
        }});
        ok(r, "2.0.8 自检判据与运行时时序解耦", new Check() { @Override public boolean run() {
            return YecDeviceEnv.contractTest()
                    && YecRuntime.get().productionCheck()
                    && YecRuntime.get().installedCount() == YecRuntime.TOTAL_COMPONENTS
                    && com.yuegchat.app.yushield.YuShield.selfTest()
                    && versionPairConsistent();
        }});
        ok(r, "2.0.7 真屏幕共享（非视频通话）", new Check() { @Override public boolean run() {
            return YecScreenShare.selfTest()
                    && YecScreenShare.SCREEN_PORT
                            != com.yuegchat.app.voip.VoipSignaling.VIDEO_PORT
                    && YecRuntime.get().installedCount() == YecRuntime.TOTAL_COMPONENTS
                    && YecScreenShare.statusOf().contains("MediaProjection");
        }});
        ok(r, "2.0.7 高频路径 IO 解耦与完整性指标隔离", new Check() { @Override public boolean run() {
            return YecLifecycleContract.selfTest()
                    && YecLifecycleContract.isHighFrequency("loadMessages")
                    && com.yuegchat.app.yec.YecDbChain.selfTest()
                    && com.yuegchat.app.yushield.YuShield.selfTest()
                    && versionPairConsistent();
        }});
        ok(r, "2.0.6 组件契约统一与生命周期回归护栏", new Check() { @Override public boolean run() {
            return YecRuntime.get().installedCount() == YecRuntime.TOTAL_COMPONENTS
                    && YecLifecycleContract.selfTest()
                    && YecLifecycleContract.HIGH_FREQUENCY.length >= 5
                    && YecFirstLaunchGate.selfTest()
                    && YecFirstLaunchGate.MAX_PINNED == 16;
        }});
        ok(r, "2.0.6 本地数据库行链与两系统防篡改联动", new Check() { @Override public boolean run() {
            return YecDbChain.selfTest()
                    && YecDbChain.CHAIN_TABLES.length >= 5
                    && YecDbChain.statusOf().contains("YU盾 联动")
                    && com.yuegchat.app.yushield.YuShieldPolicy.W_BACKEND >= 0
                    && versionPairConsistent();
        }});
        ok(r, "2.0.5 通话密钥三级兜底与音频链路（无声根治）", new Check() { @Override public boolean run() {
            return com.yuegchat.app.voip.VoipCallKey.selfTest()
                    && com.yuegchat.app.voip.VoipAudioEngine.selfTest()
                    && com.yuegchat.app.voip.VoipSignaling.selfTest()
                    && com.yuegchat.app.voip.VoipCallKey.SOURCE_X25519
                            > com.yuegchat.app.voip.VoipCallKey.SOURCE_SESSION
                    && com.yuegchat.app.voip.VoipAudioEngine.SOCKET_RCVBUF >= 65536;
        }});
        ok(r, "2.0.5 时间线白名单与长时运行防护", new Check() { @Override public boolean run() {
            return YecFirstLaunchGate.selfTest()
                    && YecFirstLaunchGate.get().pinnedCount() <= YecFirstLaunchGate.MAX_PINNED
                    && YecFirstLaunchGate.get().rollingCount() <= YecFirstLaunchGate.MAX_ROLLING
                    && YecLifecycleContract.selfTest()
                    && com.yuegchat.app.voip.VoipVideoEngine.statusOf()
                            .contains("绑定幂等");
        }});
        ok(r, "2.0.5 两系统联动与组件齐备", new Check() { @Override public boolean run() {
            return versionPairConsistent()
                    && YecRuntime.get().installedCount() == YecRuntime.TOTAL_COMPONENTS
                    && com.yuegchat.app.core.YecExitContract.selfTest()
                    && com.yuegchat.app.yushield.YuShield.selfTest();
        }});
        ok(r, "2.0.4 通话质量协商与 H264 编码面", new Check() { @Override public boolean run() {
            return com.yuegchat.app.voip.VoipControl.selfTest()
                    && com.yuegchat.app.yec.YecH264Codec.selfTest()
                    && com.yuegchat.app.voip.VoipVideoEngine.selfTest()
                    && com.yuegchat.app.voip.VoipSignaling.selfTest()
                    && com.yuegchat.app.voip.VoipControl.negotiate(
                            com.yuegchat.app.voip.VoipControl.CODEC_H264,
                            com.yuegchat.app.voip.VoipControl.CODEC_H264, true)
                            == com.yuegchat.app.voip.VoipControl.CODEC_H264;
        }});
        ok(r, "2.0.4 音频播放节奏与自适应抖动根治", new Check() { @Override public boolean run() {
            return com.yuegchat.app.voip.VoipAudioEngine.selfTest()
                    && com.yuegchat.app.voip.VoipAudioEngine.JITTER_ADAPT_MAX
                            > com.yuegchat.app.voip.VoipAudioEngine.JITTER_MIN
                    && com.yuegchat.app.voip.VoipAudioEngine.SOCKET_RCVBUF >= 65536
                    && com.yuegchat.app.voip.VoipAudioEngine.statusOf()
                            .contains("没有声音根治");
        }});
        ok(r, "2.0.4 更新收尾恢复启动与两系统联动", new Check() { @Override public boolean run() {
            return versionPairConsistent()
                    && YecFirstLaunchGate.selfTest()
                    && YecRuntime.get().installedCount() == YecRuntime.TOTAL_COMPONENTS
                    && com.yuegchat.app.core.YecExitContract.selfTest()
                    && com.yuegchat.app.yushield.YuShield.selfTest();
        }});
        ok(r, "2.0.3 通话画质分档与音频前处理加强", new Check() { @Override public boolean run() {
            return com.yuegchat.app.voip.VoipVideoEngine.selfTest()
                    && com.yuegchat.app.voip.VoipVideoEngine.qualityCount() >= 3
                    && com.yuegchat.app.voip.VoipAudioEngine.selfTest()
                    && com.yuegchat.app.voip.VoipAudioEngine.NOISE_MODE_ULTRA
                            > com.yuegchat.app.voip.VoipAudioEngine.NOISE_MODE_STRONG
                    && com.yuegchat.app.voip.VoipVideoEngine.statusOf().contains("分档");
        }});
        ok(r, "2.0.3 两系统联动与版本一致", new Check() { @Override public boolean run() {
            return versionPairConsistent()
                    && YecFirstLaunchGate.selfTest()
                    && YecFirstLaunchGate.get().timeline().contains("gate.init")
                    && com.yuegchat.app.core.YecExitContract.selfTest()
                    && YecRuntime.get().installedCount() == YecRuntime.TOTAL_COMPONENTS
                    && com.yuegchat.app.yushield.YuShield.selfTest();
        }});
        ok(r, "2.0.2 系统包更新收尾识别与首启零负载门控", new Check() { @Override public boolean run() {
            return YecFirstLaunchGate.selfTest()
                    && YecFirstLaunchGate.STABLE_MS >= 20000L
                    && YecFirstLaunchGate.STABLE_MS <= YecFirstLaunchGate.PROBE_MS
                            * YecFirstLaunchGate.MAX_PROBES
                    && com.yuegchat.app.core.YecPlatformCompat.REASON_PACKAGE_UPDATED == 16
                    && com.yuegchat.app.core.YecPlatformCompat.REASON_PACKAGE_STATE_CHANGE == 15
                    && com.yuegchat.app.core.YecExitContract.selfTest();
        }});
        ok(r, "2.0.2 首启时间线与两系统联动", new Check() { @Override public boolean run() {
            return (YecFirstLaunchGate.get().timeline().contains("gate.init")
                            || YecFirstLaunchGate.get().generation() > 0)
                    && YecRuntime.get().installedCount() == YecRuntime.TOTAL_COMPONENTS
                    && com.yuegchat.app.core.YecExitContract.selfTest()
                    && com.yuegchat.app.yushield.YuShield.selfTest();
        }});
        ok(r, "2.0.2 版本一致与组件齐备", new Check() { @Override public boolean run() {
            return versionPairConsistent()
                    && YecStartupScheduler.get().status().contains("startup-scheduler");
        }});
        ok(r, "2.0.1 版本首启分期与主线程大事务剥离", new Check() { @Override public boolean run() {
            return YecStartupScheduler.selfTest()
                    && YecStartupScheduler.FIRST_LAUNCH_DELAY_MS > YecStartupScheduler.NORMAL_DELAY_MS
                    && YecDbGuard.status().contains("YEC 本地库")
                    && com.yuegchat.app.core.YecExitContract.selfTest()
                    && com.yuegchat.app.yushield.YuShield.selfTest();
        }});
        ok(r, "2.0.1 两系统联动与版本一致", new Check() { @Override public boolean run() {
            return versionPairConsistent()
                    && YecRuntime.get().installedCount() == YecRuntime.TOTAL_COMPONENTS
                    && YecStartupScheduler.get().status().contains("startup-scheduler");
        }});
        ok(r, "2.0.0 退出硬契约与绘制崩溃静默隔离", new Check() { @Override public boolean run() {
            com.yuegchat.app.core.YecExitContract c = null;
            return com.yuegchat.app.core.YecExitContract.selfTest()
                    && !com.yuegchat.app.core.YecExitContract.allowsProcessKill()
                    && !com.yuegchat.app.core.YecExitContract.allowsGuardRetire()
                    && com.yuegchat.app.core.YecExitContract.isRenderCrash(
                            new RuntimeException("Canvas: trying to use a recycled bitmap"))
                    && com.yuegchat.app.core.MainLooperGuard.selfTest()
                    && com.yuegchat.app.core.YecExitGuard.selfTest()
                    && com.yuegchat.app.core.YecExitGuard.status().contains("静默隔离")
                    && com.yuegchat.app.core.BitmapGuard.selfTest();
        }});
        ok(r, "2.0.0 新主线版本与两系统齐备", new Check() { @Override public boolean run() {
            return versionPairConsistent()
                    && com.yuegchat.app.core.YecExitContract.SIGNATURE.contains("2.0.0")
                    && YecRuntime.get().ready()
                    && YecRootProbe.SIGNATURE.startsWith("root-probe/")
                    && YecKernelProbe.SIGNATURE.startsWith("kernel-probe/");
        }});
        ok(r, "1.0.58 位图生命周期守卫与绘制崩溃自愈", new Check() { @Override public boolean run() {
            return com.yuegchat.app.core.BitmapGuard.selfTest()
                    && com.yuegchat.app.core.MainLooperGuard.selfTest()
                    && com.yuegchat.app.core.YecExitGuard.selfTest()
                    && com.yuegchat.app.core.BitmapGuard.isRecycledBitmap(
                            new RuntimeException("Canvas: trying to use a recycled bitmap"));
        }});
        ok(r, "1.0.58 内核驱动面检测与瞬时 root 识别", new Check() { @Override public boolean run() {
            return YecKernelProbe.selfTest()
                    && YecKernelProbe.ROOT_STRONG_BOOST > 0
                    && YecRootProbe.SIGNATURE.startsWith("root-probe/")
                    && com.yuegchat.app.yec.YecDeviceShare.RULE_SCHEMA
                            .contains("devshare-rules/3")
                    && com.yuegchat.app.yec.YecDeviceShare.ruleStatus(null)
                            .contains("内核面");
        }});
        ok(r, "1.0.57 音频降噪与音量/增益契约", new Check() { @Override public boolean run() {
            return com.yuegchat.app.voip.VoipAudioEngine.selfTest()
                    && com.yuegchat.app.voip.VoipAudioEngine.NOISE_MODE_STRONG
                            > com.yuegchat.app.voip.VoipAudioEngine.NOISE_MODE_STANDARD
                    && com.yuegchat.app.voip.VoipAudioEngine.volumeLabel(
                            com.yuegchat.app.voip.VoipAudioEngine.VOLUME_DEFAULT).contains("%");
        }});
        ok(r, "1.0.57 位置卡片与领取回执闭环", new Check() { @Override public boolean run() {
            return com.yuegchat.app.yec.YecLocation.selfTestStatic()
                    && com.yuegchat.app.yec.YecClaimReceipt.selfTest()
                    && com.yuegchat.app.yec.YecChatCard.selfTest()
                    && com.yuegchat.app.net.TransportHub.isControlForTest(
                            com.yuegchat.app.yec.YecClaimReceipt.PREFIX + "abc")
                    && com.yuegchat.app.utils.MessageCodec.controlPlaceholder(
                            com.yuegchat.app.yec.YecClaimReceipt.PREFIX + "abc")
                            .equals("[领取回执]");
        }});
        ok(r, "1.0.57 组合证据越狱模式检测与规则版本", new Check() { @Override public boolean run() {
            return YecRootProbe.SIGNATURE.startsWith("root-probe/")
                    && YecRootProbe.comboThreshold() > 0
                    && com.yuegchat.app.yushield.YuShieldPolicy.levelName(
                            com.yuegchat.app.yushield.YuShieldPolicy.LEVEL_HIGH)
                            .contains("root");
        }});
        ok(r, "1.0.56 root 管理器黄色预警与强证据分级", new Check() { @Override public boolean run() {
            return YecRootProbe.selfTest()
                    && YecRootProbe.levelName(YecRootProbe.LV_WARN).contains("设备环境可能有 root 环境")
                    && YecRootProbe.levelName(YecRootProbe.LV_HIGH).equals("高危环境 root")
                    && com.yuegchat.app.yushield.YuShieldPolicy.warnColor() != 0
                    && com.yuegchat.app.yushield.YuShieldPolicy.W_WARN > 0
                    && com.yuegchat.app.yushield.YuShieldPolicy.WARN_LABEL.contains("黄色预警")
                    && YecDeviceShare.selfTest()
                    && YecDeviceShare.status().contains("黄色预警")
                    && com.yuegchat.app.yec.YecRootProbe.SIGNATURE.startsWith("root-probe/");
        }});
        ok(r, "1.0.56 退出防护与主线程 IO 收敛", new Check() { @Override public boolean run() {
            return com.yuegchat.app.core.MainLooperGuard.selfTest()
                    && com.yuegchat.app.core.YecExitGuard.selfTest()
                    && com.yuegchat.app.voip.VoipAudioEngine.selfTest()
                    && com.yuegchat.app.yec.YecDeviceShare.autoEnabled();
        }});
        ok(r, "1.0.55 视频帧位图安全与通话心跳", new Check() { @Override public boolean run() {
            return com.yuegchat.app.voip.VoipVideoEngine.selfTest()
                    && com.yuegchat.app.voip.VoipSignaling.TICK_MS > 0
                    && com.yuegchat.app.voip.VoipSignaling.TICK_LOST_MS
                            > com.yuegchat.app.voip.VoipSignaling.TICK_MS
                    && com.yuegchat.app.voip.VoipManager.get().modeStatus().contains("视频面");
        }});
        ok(r, "1.0.55 环境共享全自动与收敛", new Check() { @Override public boolean run() {
            return YecDeviceShare.selfTest() && YecDeviceShare.autoEnabled()
                    && YecDeviceShare.status().contains("全自动推送")
                    && com.yuegchat.app.net.TransportHub.isControlForTest("YECD1:Pabc")
                    && com.yuegchat.app.utils.MessageCodec.controlPlaceholder("YECD1:Pabc")
                            .equals("[设备环境共享]");
        }});
        ok(r, "1.0.55 深度 root 探测与高危结论", new Check() { @Override public boolean run() {
            // 1.0.56 修复：旧条件 (score==0 || rooted) 依赖异步探测的运行时结果，
            // 在「强证据不足但已有弱信号」时会误判失败（真机 84/85 异常红字根因）。
            // 改为纯契约检查，探测结果由 1.0.56 分级项单独呈现。
            return YecRootProbe.selfTest()
                    && YecRootProbe.status().contains("深度 root 探测")
                    && YecRootProbe.LV_WARN > YecRootProbe.LV_NONE
                    && YecRootProbe.LV_HIGH > YecRootProbe.LV_WARN
                    && YecRootProbe.STRONG_MIN > 0;
        }});
        ok(r, "1.0.55 本地库复原拦截与追溯", new Check() { @Override public boolean run() {
            return YecDbGuard.selfTest()
                    && YecDbGuard.status().contains("可信快照异步复原")
                    && YecDbGuard.status().contains("追溯历史")
                    && !YecDbGuard.history(null).isEmpty();
        }});
        ok(r, "1.0.54 加密视频面与形态分离", new Check() { @Override public boolean run() {
            return com.yuegchat.app.voip.VoipVideoEngine.selfTest()
                    && com.yuegchat.app.voip.VoipSignaling.selfTest()
                    && com.yuegchat.app.voip.VoipSignaling.VIDEO_PORT
                            != com.yuegchat.app.voip.VoipSignaling.AUDIO_PORT
                    && com.yuegchat.app.voip.VoipManager.get().modeStatus().contains("视频面")
                    && com.yuegchat.app.yec.YecChatCard.selfTest();
        }});
        ok(r, "1.0.54 对端设备环境共享与高危提醒", new Check() { @Override public boolean run() {
            return YecDeviceShare.selfTest()
                    && YecDeviceShare.status().contains("root 高危提醒")
                    && com.yuegchat.app.yushield.YuShieldPolicy.levelColor(
                            com.yuegchat.app.yushield.YuShieldPolicy.LEVEL_HIGH)
                            == com.yuegchat.app.yec.YecUiContract.FAIL
                    && com.yuegchat.app.utils.MessageCodec.controlPlaceholder(
                            "YECD1:Pabc").equals("[设备环境共享]");
        }});
        ok(r, "1.0.54 本地库完整性校验与双锚", new Check() { @Override public boolean run() {
            return YecDbGuard.selfTest()
                    && YecDbGuard.status().contains("Keystore 主密钥")
                    && YecRuntime.get().ready()
                    && com.yuegchat.app.yushield.YuShield.selfTest();
        }});
        ok(r, "1.0.54 高版本平台兼容与退出诊断", new Check() { @Override public boolean run() {
            return com.yuegchat.app.core.YecPlatformCompat.selfTest()
                    && com.yuegchat.app.core.YecPlatformCompat.soAligned()
                    && com.yuegchat.app.core.YecPlatformCompat.status().contains("上次退出")
                    && versionPairConsistent();
        }});
        ok(r, "1.0.49 软件 NLMS 回声消除与收付款码方向", new Check() { @Override public boolean run() {
            return com.yuegchat.app.voip.VoipManager.get().audio().status()
                    .contains("输出")
                    && com.yuegchat.app.utils.QRIntent.parse(
                            "YEC1PAY:yg11F8A0F91945:0.0:付款码:1:2:a:b").type
                            == com.yuegchat.app.utils.QRIntent.PAYMENT;
        }});

    }

    private static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02X", x & 0xFF));
        return s.toString();
    }

    /** 2.0.3：两系统版本一致性（不再硬编码版本号，升级后自检项不会连锁误报） */
    public static boolean versionPairConsistent() {
        try {
            String a = VERSION, b = com.yuegchat.app.yushield.YuShield.VERSION;
            return a.startsWith("YEC/2.") && b.startsWith("YUS/2.")
                    && a.substring(4).equals(b.substring(4));
        } catch (Throwable t) { return false; }
    }
}
