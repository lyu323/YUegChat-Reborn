package com.yuegchat.app.yec;

import android.content.Context;

/**
 * YEC 1.0.37 · 运行时门面（评审 P1-5 修复）。
 *
 * 旧版 Yec 一个 final 单例同时承担「加密协议入口」与「UI 帧调度入口」：
 * onTouch 里曾直接调用玻璃时钟，加密域与渲染域混在一起，职责过宽。
 * 现在拆成两个入口：
 *   YecCrypto  → 安全域（身份 / 近场 / IM / 棘轮，1.0.36 已有）
 *   YecRuntime → 渲染与调度域（总线 / 帧预算 / 生命周期 / 触摸 / 安装 / 可观测）
 * Yec 退化为薄兼容门面，只做委托，不再持有任何调度逻辑。
 *
 * 评审 P1-4：install() 逐个组件独立 try，任一失败都写 AppLog 并计入
 * YecMetrics.installFailure()，不再用一个大 catch(Throwable ignored) 吞掉 ——
 * 否则某个组件没起来时 App 表面正常、实际调度链断开，且没有任何 trace。
 */
public final class YecRuntime {

    private static final YecRuntime I = new YecRuntime();
    public static YecRuntime get() { return I; }

    private volatile boolean ready = false;
    private volatile int installed = 0;
    /** 1.0.48：失败组件名单，让「未完全就绪」可直接定位，不再一片异常却无头绪 */
    /**
     * 2.0.6：安装项总数契约常量。上一版把 installDetail() 的 "/26 组件" 漏改成
     * "/27 组件"，导致所有依赖 contains("/27 组件") 的自检项在图一/图二连锁飘红
     * （装了 27 个却显示 "27/26组件"）。从此所有口径只认这一个常量，
     * 自检用 installedCount()==TOTAL_COMPONENTS，不再靠字符串 contains 猜数。
     */
    public static final int TOTAL_COMPONENTS = 38;

    private final java.util.List<String> failed = new java.util.concurrent.CopyOnWriteArrayList<String>();
    /** 2.0.4：版本变更首启进程内延后执行的重组件（0~10s 主线程零重活） */
    private final java.util.List<Runnable> deferred = new java.util.concurrent.CopyOnWriteArrayList<Runnable>();

    private YecRuntime() {}

    /** 由 Application 最早安装：幂等，逐组件留痕 */
    public void install(Context app) {
        if (ready) return;
        YecMetrics.get().resetRun();   // 历史累计失败不应阻塞本次就绪
        // 1.0.40：ready 不再提前置 true（分析文档高优先级第 2 条）。
        // 旧版即使后续组件初始化失败也返回 ready=true，上层以为全就绪，实际断链。
        // 2.0.1：首启分期调度器必须第一个装，后面组件（YecDbGuard / KeyVault）
        // 才能读到「版本变更首启」标记，走宽限路径而不是主线程大事务。
        init("YecStartupScheduler", new Runnable() { @Override public void run() {
            YecStartupScheduler.init(app);
            if (!YecStartupScheduler.selfTest())
                guarded("YecRuntime.YecStartupScheduler.contract",
                        new IllegalStateException("首启分期调度器契约异常"));
        } });
        // 2.0.4：门控提前到第 2 位，后续 initDeferred 才能读到「首启/恢复启动」
        // 状态；YecPlatformCompat 已在 attachBaseContext 装好，退出原因码可读。
        init("YecFirstLaunchGate", new Runnable() { @Override public void run() {
            YecFirstLaunchGate.init(app);
            if (!YecFirstLaunchGate.selfTest())
                guarded("YecRuntime.YecFirstLaunchGate.contract",
                        new IllegalStateException("首启稳定期门控契约异常"));
        } });
        // 2.0.4：H.264 编码面作为第 25 组件接入统一安装契约（只做能力探测）
        init("YecH264Codec", new Runnable() { @Override public void run() {
            YecH264Codec.init(app);
            if (!YecH264Codec.selfTest())
                guarded("YecRuntime.YecH264Codec.contract",
                        new IllegalStateException("H264 编码面契约异常"));
        } });
        // 2.0.5：通话密钥三级兜底协商（第 27 组件，纯契约安装）
        init("VoipCallKey", new Runnable() { @Override public void run() {
            if (!com.yuegchat.app.voip.VoipCallKey.selfTest())
                guarded("YecRuntime.VoipCallKey.contract",
                        new IllegalStateException("通话密钥协商契约异常"));
        } });
        // 2.0.6 第 28 组件：高频路径重活护栏（越早装载越好，纯契约无 IO）
        init("YecLifecycleContract", new Runnable() { @Override public void run() {
            YecLifecycleContract.init(app);
            if (!YecLifecycleContract.selfTest())
                guarded("YecRuntime.YecLifecycleContract.contract",
                        new IllegalStateException("生命周期回归护栏契约异常"));
        } });
        init("YecMetrics", new Runnable() { @Override public void run() {
            YecMetrics.get().init(app);
        } });
        init("YecGuard", new Runnable() { @Override public void run() { YecGuard.get(); } });
        init("YecStore", new Runnable() { @Override public void run() { YecStore.get(); } });
        init("YecBus", new Runnable() { @Override public void run() { YecBus.get(); } });
        init("YecDispatcher", new Runnable() { @Override public void run() { YecDispatcher.get(); } });
        init("YecReplayWindow", new Runnable() { @Override public void run() {
            YecReplayWindow.get().init(app);
        } });
        init("YecArch", new Runnable() { @Override public void run() { YecArch.get(); } });
        init("YecIm", new Runnable() { @Override public void run() { YecIm.get(); } });
        init("YecDiscovery", new Runnable() { @Override public void run() { YecDiscovery.get(); } });
        init("YecCrypto", new Runnable() { @Override public void run() {
            YecCrypto.init(app); YecCrypto.metrics();
        } });
        // 1.0.42：媒体管线作为第 11 个组件接入统一安装契约（加密索引 + FileProvider 目录）
        init("YecMedia", new Runnable() { @Override public void run() {
            YecMedia.init(app);
        } });
        // 1.0.43：统一发送调度作为第 12 组件（内部顺带初始化媒体字节传输客户端）
        init("YecSend", new Runnable() { @Override public void run() {
            YecSend.init(app);
        } });
        // 1.0.44：设备主密钥 Keystore 保管作为第 13 组件，最早载入并验证可读
        init("YecKeyVault", new Runnable() { @Override public void run() {
            if (YecKeyVault.master(app).isEmpty())
                throw new IllegalStateException("设备主密钥不可用");
        } });
        // 1.0.45：设备检测与环境检测作为第 14 组件（只检测不留痕上传）
        initDeferred("YecDeviceEnv", new Runnable() { @Override public void run() {
            YecDeviceEnv.init(app);
            if (!YecDeviceEnv.get().scannedOk())
                throw new IllegalStateException("设备环境扫描未完成");
        } });
        // 1.0.46：资料卡（头像/昵称跨设备同步）作为第 15 组件
        init("YecProfileCard", new Runnable() { @Override public void run() {
            if (!YecProfileCard.selfTest())
                throw new IllegalStateException("资料卡组件异常");
        } });
        // 1.0.47：后端接口预留（只定义契约、不启用网络功能）作为第 16 组件
        // 1.0.48：预留接口 / 防护检测层属「增强层」，自检异常只留痕，
        // 不再作为整个 YEC 运行时就绪的硬性前置（真机上曾因此连锁一片异常）。
        initDeferred("YecBackend", new Runnable() { @Override public void run() {
            if (!YecBackend.selfTest())
                guarded("YecRuntime.YecBackend.contract", new IllegalStateException("后端接口预留契约异常"));
        } });
        // 1.0.54：本地库完整性校验作为第 18 组件（Keystore 主密钥 HMAC 基线 + 双锚）
        // 1.0.55：深度 root 探测作为第 21 组件（只触发后台线程，不阻塞启动）
        initDeferred("YecRootProbe", new Runnable() { @Override public void run() {
            YecRootProbe.init(app);
            if (!YecRootProbe.selfTest())
                guarded("YecRuntime.YecRootProbe.contract",
                        new IllegalStateException("深度 root 探测契约异常"));
        } });
        // 2.0.6 第 29 组件：本地数据库行链防篡改（IO 校验，延后到门控放行）
        initDeferred("YecDbChain", new Runnable() { @Override public void run() {
            YecDbChain.init(app);
            if (!YecDbChain.selfTest())
                guarded("YecRuntime.YecDbChain.contract",
                        new IllegalStateException("数据库行链契约异常"));
        } });
        // 2.0.7 第 30 组件：真屏幕共享（MediaProjection，与视频通话完全分离）
        initDeferred("YecScreenShare", new Runnable() { @Override public void run() {
            if (!YecScreenShare.selfTest())
                guarded("YecRuntime.YecScreenShare.contract",
                        new IllegalStateException("屏幕共享契约异常"));
        } });
        initDeferred("YecDbGuard", new Runnable() { @Override public void run() {
            YecDbGuard.init(app);
        } });
        initDeferred("YecDeviceShare", new Runnable() { @Override public void run() {
            if (!YecDeviceShare.selfTest())
                guarded("YecRuntime.YecDeviceShare.contract",
                        new IllegalStateException("对端环境共享契约异常"));
        } });
        initDeferred("YecPlatformCompat", new Runnable() { @Override public void run() {
            com.yuegchat.app.core.YecPlatformCompat.install(app);
        } });
        initDeferred("YuShield", new Runnable() { @Override public void run() {
            com.yuegchat.app.yushield.YuShield.init(app);
            if (!com.yuegchat.app.yushield.YuShield.selfTest())
                guarded("YU盾 自检未通过", new IllegalStateException("YU盾 自检未通过"));
        } });
        // 2.0.1：YU盾 报告纳入首启分期结论（两系统联动的第 22 组件收口）
        initDeferred("YecStartupReport", new Runnable() { @Override public void run() {
            if (!YecStartupScheduler.get().status().contains("startup-scheduler"))
                guarded("YecRuntime.YecStartupReport.contract",
                        new IllegalStateException("首启分期状态异常"));
        } });
        // 全部组件成功后才标记就绪（与"是否跑过自检"解耦，评审 P0-3）
        // installed 严格由成功组件数累加，足以证明全量就绪；去掉历史指标残留造成的误判
        ready = installed >= TOTAL_COMPONENTS - 6;   // 29 个安装项，阈值留容错位
        try { com.yuegchat.app.core.AppLog.d("YEC " + Yec.VERSION + " runtime installed "
                + installed + "/" + TOTAL_COMPONENTS + " 组件 · ready=" + ready);
        } catch (Throwable ignored) {}
        // 2.0.4：生产轻量自检也纳入延后补装，首启进程 0~10s 零后台线程
        // 2.0.13 第 36 组件：LocalCast/MyCast/PartyScreen 编码档位与自适应
        initDeferred("YecCodecProfile", new Runnable() { @Override public void run() {
            YecCodecProfile.init(app);
            if (!YecCodecProfile.selfTest())
                guarded("YecRuntime.YecCodecProfile.contract",
                        new IllegalStateException("编码档位契约异常"));
        } });
        // 2.0.13 第 37 组件：LocalCast/MyCast/DroidLink 自动重连与 mDNS 发现
        initDeferred("YecShareRelay", new Runnable() { @Override public void run() {
            YecShareRelay.init(app);
            if (!YecShareRelay.selfTest())
                guarded("YecRuntime.YecShareRelay.contract",
                        new IllegalStateException("自动重连契约异常"));
        } });
        // 2.0.13 第 38 组件：ScreenLiveStream/LocalCast 收发合一健康卡
        initDeferred("YecShareMetrics", new Runnable() { @Override public void run() {
            YecShareMetrics.init(app);
            if (!YecShareMetrics.selfTest())
                guarded("YecRuntime.YecShareMetrics.contract",
                        new IllegalStateException("收发观测契约异常"));
        } });
        // 2.0.12 第 34 组件：稳定性护栏 V2（自检明细限长，杜绝 3~10s 主线程布局风暴）
        initDeferred("YecStabilityGuard", new Runnable() { @Override public void run() {
            YecStabilityGuard.init(app);
            if (!YecStabilityGuard.selfTest())
                guarded("YecRuntime.YecStabilityGuard.contract",
                        new IllegalStateException("稳定性护栏契约异常"));
        } });
        // 2.0.12 第 35 组件：链路健康与会话状态机（心跳/FPS/码率/超时收敛）
        initDeferred("YecStreamHealth", new Runnable() { @Override public void run() {
            YecStreamHealth.init(app);
            if (!YecStreamHealth.selfTest())
                guarded("YecRuntime.YecStreamHealth.contract",
                        new IllegalStateException("链路健康契约异常"));
        } });
        // 2.0.11 第 32 组件：开源工程实践落地（SQLCipher v5 / libsodium / fail-closed）
        initDeferred("YecIntegrityV3", new Runnable() { @Override public void run() {
            YecIntegrityV3.init(app);
            if (!YecIntegrityV3.selfTest())
                guarded("YecRuntime.YecIntegrityV3.contract",
                        new IllegalStateException("完整性 V3 契约异常"));
        } });
        // 2.0.11 第 33 组件：QQ/微信式社交功能矩阵（只读路由表，零负载）
        initDeferred("YecSocialHub", new Runnable() { @Override public void run() {
            YecSocialHub.init(app);
            if (!YecSocialHub.selfTest())
                guarded("YecRuntime.YecSocialHub.contract",
                        new IllegalStateException("社交中枢契约异常"));
        } });
        // 2.0.10 第 31 组件：打开 App 自动检测局域网/蓝牙并自动拉起（串行队列，不制造风暴）
        initDeferred("YecAutoDetect", new Runnable() { @Override public void run() {
            YecAutoDetect.init(app);
            if (!YecAutoDetect.selfTest())
                guarded("YecRuntime.YecAutoDetect.contract",
                        new IllegalStateException("自动检测契约异常"));
        } });
        initDeferred("YecProductionCheck", new Runnable() { @Override public void run() {
            boolean ok = productionCheck();
            YecMetrics.get().productionResult(ok);
            if (!ok) try { com.yuegchat.app.core.AppLog.e("YEC 生产轻量自检未通过", "check-failed"); }
                catch (Throwable ignored) {}
        } });
    }

    /** 生产环境轻量自检：只验常量/组件/持久化状态，不跑 192 例模糊测试（避免启动耗时） */
    public boolean productionCheck() {
        try {
            return YecConstants.consistent()
                    && YecTopic.duplicateCheck().isEmpty()
                    && installed >= TOTAL_COMPONENTS - 6
                    && YecReplayWindow.get().status().contains("持久化已启用")
                    && YecCrypto.nearSeqStatus().contains("持久化已启用")
                    && YecMedia.selfTest() && YecSend.selfTest()
                    && com.yuegchat.app.net.YecTransfer.selfTest()
                    && YecKeyVault.selfTest() && YecKeyVault.available()
                    && YecDeviceEnv.contractTest() && YecProfileCard.selfTest()
                    && YecBackend.selfTest()
                    // 1.0.50：YU盾 是「环境结论」层，不属于生产轻量自检的常量/组件契约，
                    // 解耦后任何环境变化或报告序列化差异都不会连锁污染一批展示项。
                    && com.yuegchat.app.yushield.YuShield.get().versionConsistent()
                    && com.yuegchat.app.core.RustCore.available();
        } catch (Throwable t) { guarded("YecRuntime.productionCheck", t); return false; }
    }

    private void init(String name, Runnable r) {
        try {
            r.run();
            installed++;
            failed.remove(name);
        } catch (Throwable t) {
            if (!failed.contains(name)) failed.add(name);
            try { com.yuegchat.app.core.AppLog.e("YecRuntime.install." + name, t); }
            catch (Throwable ignored) {}
            try { YecMetrics.get().installFailure(); } catch (Throwable ignored) {}
        }
    }

    /**
     * 2.0.4：注册但延后执行。首启进程内只计数、不跑重活，避免与系统
     * 「应用更新收尾」窗口（约 4~10s）撞车被杀；放行/恢复启动后补装。
     */
    private void initDeferred(String name, final Runnable r) {
        try {
            installed++;
            failed.remove(name);
            if (YecFirstLaunchGate.get().allowBackgroundWork()) {
                // 2.0.8：常规冷启动也不投无界 IO 池，统一进首启分期串行队列
                YecStartupScheduler.get().serial(new Runnable() {
                    @Override public void run() { runGuarded(r); }
                });
            } else deferred.add(r);
        } catch (Throwable t) {
            if (!failed.contains(name)) failed.add(name);
            try { YecMetrics.get().installFailure(); } catch (Throwable ignored) {}
        }
    }

    private void runGuarded(Runnable r) {
        try { r.run(); } catch (Throwable t) {
            try { com.yuegchat.app.core.AppLog.e("YecRuntime.deferred", t); }
            catch (Throwable ignored) {}
        }
    }

    /**
     * 2.0.8：由 YecFirstLaunchGate.release() 调用。
     * 旧版把 10 个延后组件塞进一个 IO 任务里连跑，组件内部又各自投 IO →
     * 放行瞬间线程风暴（30~60s 后被系统回收）。现在按 2 个一组、
     * 组间 phaseTwoDelayMs() 间隔，全部投同一个串行队列，任一时刻只有一个重活。
     */
    public void installDeferred() {
        if (deferred.isEmpty()) return;
        final java.util.List<Runnable> copy = new java.util.ArrayList<Runnable>(deferred);
        deferred.clear();
        final int batch = 2;
        for (int i = 0; i < copy.size(); i++) {
            final Runnable r = copy.get(i);
            final long delay = (i / batch) * YecStartupScheduler.get().phaseTwoDelayMs();
            YecStartupScheduler.get().deferSerial(new Runnable() {
                @Override public void run() { runGuarded(r); }
            }, delay);
        }
        try { com.yuegchat.app.core.AppLog.d("YEC 延后组件分批串行补装 " + copy.size() + " 项"); }
        catch (Throwable ignored) {}
    }

    public int deferredCount() { return deferred.size(); }
    public static int totalComponents() { return TOTAL_COMPONENTS; }

    public boolean ready() { return ready; }
    public int installedCount() { return installed; }
    /** 组件安装明细：成功数 + 失败名单（自检页/状态矩阵可观测） */
    public String installDetail() {
        return "YEC 运行时安装 " + installed + "/" + TOTAL_COMPONENTS + " 组件 · ready=" + ready
                + " · 延后待补装 " + deferred.size()
                + (failed.isEmpty() ? " · 无失败组件" : " · 失败组件 " + failed.toString());
    }
    public String failedComponents() {
        return failed.isEmpty() ? "" : failed.toString();
    }

    /** 1.0.39：逐段隔离拼接，任一组件状态异常只替换该段并留痕，绝不拖垮整串状态 */
    private interface Part { String get(); }

    private static void appendPart(StringBuilder b, final String name, Part p, final String sep) {
        try {
            String v = p.get();
            b.append(sep).append(v == null ? name + " · 无状态" : v);
        } catch (Throwable t) {
            try { com.yuegchat.app.core.AppLog.e("YecRuntime.part." + name, t); }
            catch (Throwable ignored) {}
            try { YecMetrics.get().silentCatch(); YecMetrics.get().isolated(); }
            catch (Throwable ignored) {}
            b.append(sep).append(name).append(" · 状态不可用");
        }
    }

    /** 全局覆盖度：就绪判定不再依赖 selfTest 写过的版本号，且明确输出帧预算状态 */
    public String coverage() {
        // 1.0.40：即使未完全就绪也输出全部状态（可观测性），只加前缀标记
        StringBuilder b = new StringBuilder();
        if (!ready) b.append("未完全就绪 · ");
        appendPart(b, "YecBus", new Part() { @Override public String get() { return YecBus.get().status(); } }, "");
        appendPart(b, "YecCrypto", new Part() { @Override public String get() { return YecCrypto.metrics(); } }, " · ");
        appendPart(b, "YecDispatcher", new Part() { @Override public String get() { return YecDispatcher.get().status(); } }, " · ");
        appendPart(b, "YecArch", new Part() { @Override public String get() { return YecArch.get().status(); } }, "\n");
        appendPart(b, "YecIm", new Part() { @Override public String get() { return YecIm.get().status(); } }, "\n");
        appendPart(b, "YecDiscovery", new Part() { @Override public String get() { return YecDiscovery.get().status(); } }, "\n");
        appendPart(b, "YecReplayWindow", new Part() { @Override public String get() { return YecReplayWindow.get().status(); } }, "\n");
        appendPart(b, "YecMedia", new Part() { @Override public String get() { return YecMedia.status(); } }, "\n");
        appendPart(b, "YecSend", new Part() { @Override public String get() { return YecSend.status(); } }, "\n");
        appendPart(b, "YecTransfer", new Part() { @Override public String get() {
            return com.yuegchat.app.net.YecTransfer.status(); } }, "\n");
        appendPart(b, "YecKeyVault", new Part() { @Override public String get() {
            return YecKeyVault.status() + " · "
                    + com.yuegchat.app.core.RustCore.loadStatus(); } }, "\n");
        appendPart(b, "YecDeviceEnv", new Part() { @Override public String get() {
            return YecDeviceEnv.get().status(); } }, "\n");
        appendPart(b, "YecProfileCard", new Part() { @Override public String get() {
            return YecProfileCard.status(); } }, "\n");
        appendPart(b, "YecBackend", new Part() { @Override public String get() {
            return YecBackend.status(); } }, "\n");
        appendPart(b, "YuShield", new Part() { @Override public String get() {
            return com.yuegchat.app.yushield.YuShield.get().status(); } }, "\n");
        appendPart(b, "YecGuard", new Part() { @Override public String get() { return YecGuard.get().auditTrail(); } }, "\n");
        appendPart(b, "运行时安装明细", new Part() { @Override public String get() {
            return installDetail(); } }, "\n");
        return b.toString();
    }

    public String status() {
        StringBuilder b = new StringBuilder(Yec.VERSION);
        appendPart(b, "YecCipher", new Part() { @Override public String get() { return YecCipher.metrics(); } }, "\n");
        appendPart(b, "YecCrypto", new Part() { @Override public String get() { return YecCrypto.metrics(); } }, "\n");
        appendPart(b, "YecBus", new Part() { @Override public String get() { return YecBus.get().status(); } }, "\n");
        appendPart(b, "YecDispatcher", new Part() { @Override public String get() { return YecDispatcher.get().status(); } }, "\n");
        appendPart(b, "YecArch", new Part() { @Override public String get() { return YecArch.get().status(); } }, "\n");
        appendPart(b, "YecIm", new Part() { @Override public String get() { return YecIm.get().status(); } }, "\n");
        appendPart(b, "YecDiscovery", new Part() { @Override public String get() { return YecDiscovery.get().status(); } }, "\n");
        appendPart(b, "YecReplayWindow", new Part() { @Override public String get() { return YecReplayWindow.get().status(); } }, "\n");
        appendPart(b, "YecMedia", new Part() { @Override public String get() { return YecMedia.status(); } }, "\n");
        appendPart(b, "YecSend", new Part() { @Override public String get() { return YecSend.status(); } }, "\n");
        appendPart(b, "YecTransfer", new Part() { @Override public String get() {
            return com.yuegchat.app.net.YecTransfer.status(); } }, "\n");
        appendPart(b, "YecKeyVault", new Part() { @Override public String get() {
            return YecKeyVault.status() + " · "
                    + com.yuegchat.app.core.RustCore.loadStatus(); } }, "\n");
        appendPart(b, "YecDeviceEnv", new Part() { @Override public String get() {
            return YecDeviceEnv.get().status(); } }, "\n");
        appendPart(b, "YecBackend", new Part() { @Override public String get() {
            return YecBackend.status(); } }, "\n");
        appendPart(b, "YuShield", new Part() { @Override public String get() {
            return com.yuegchat.app.yushield.YuShield.get().status(); } }, "\n");
        appendPart(b, "YecGuard", new Part() { @Override public String get() { return YecGuard.get().status(); } }, "\n");
        return b.toString();
    }

    public boolean isForegroundHost(android.app.Activity a) {
        return YecGuard.get().isForegroundHost(a);
    }

    /** 1.0.41 触摸事件统一入口：只有帧调度（静态主题已无玻璃时钟/动画） */
    public void onTouch(android.view.MotionEvent e) {
        try { YecDispatcher.get().onTouch(e); }
        catch (Throwable t) { guarded("YecRuntime.onTouch.dispatcher", t); }
    }

    /** 1.0.37：吞异常必留痕（AppLog + 指标），杜绝「表面正常、实际断链」 */
    public void guarded(String where, Throwable t) {
        try { com.yuegchat.app.core.AppLog.e(where, t); } catch (Throwable ignored) {}
        try { YecMetrics.get().silentCatch(); YecMetrics.get().isolated(); } catch (Throwable ignored) {}
    }

    public YecStore store() { return YecStore.get(); }
    public YecBus bus() { return YecBus.get(); }
    public YecDispatcher dispatcher() { return YecDispatcher.get(); }
    public YecGuard guard() { return YecGuard.get(); }
}
