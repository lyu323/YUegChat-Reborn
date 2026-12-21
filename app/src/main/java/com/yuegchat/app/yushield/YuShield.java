package com.yuegchat.app.yushield;

import android.app.Activity;
import android.content.Context;
import android.view.WindowManager;

import com.yuegchat.app.core.AppLog;
import com.yuegchat.app.yec.YecBackend;
import com.yuegchat.app.yec.YecDeviceEnv;
import com.yuegchat.app.yec.YecKeyVault;
import com.yuegchat.app.yec.YecRuntime;

import java.util.ArrayList;
import java.util.List;

/**
 * 1.0.47 · YU盾（YUegChat Shield）：全新设备与环境防护系统。
 *
 * 定位：YEC 负责「加密 + 响应式架构」，YU盾 负责「跑在什么环境里、环境是否可信」。
 * 数据全部来自 YEC 既有组件（YecDeviceEnv 设备/环境检测、YecKeyVault 主密钥、
 * YecRuntime 组件就绪、RustCore 原语、YecBackend 后端预留状态），不重复实现检测，
 * 不申请新权限、不提权、不执行利用代码、不上传任何信息。
 *
 * 输出：
 *  · 风险分 0-100、四级等级；检测到 root / test-keys / 调试注入等直接显示「设备环境异常」
 *  · 逐项命中清单与纯本地报告（文本 + JSON）
 *  · guard(Activity) 可选 FLAG_SECURE 防截屏；高价值动作给出风险提示但不阻断业务
 *
 * 边界：启发式检测既有误报也可能被绕过，不构成安全保证；高风险只提示 + 留痕。
 */
public final class YuShield {

    public static final String VERSION = "YUS/2.0.13";

    private static final YuShield I = new YuShield();
    public static YuShield get() { return I; }

    private volatile int score = 0, level = YuShieldPolicy.LEVEL_SAFE;
    /** 1.0.48：环境异常与「运行时未就绪」分离，避免把组件状态误报成设备环境异常 */
    private volatile boolean rootWarning = false;
    private volatile String rootWarnDetail = "";
    private volatile boolean envAnomaly = false, runtimeNotice = false;
    /** 1.0.49：检出 root 环境（YU盾 控制台红色高危显示） */
    private volatile boolean rootDetected = false;
    private volatile String rootDetail = "";
    private volatile long scannedAt = 0L, scanCount = 0L;
    private volatile String lastReport = "";
    private final List<YuShieldReport.Item> items = new ArrayList<YuShieldReport.Item>();

    private YuShield() {}

    /** 由 YecRuntime 作为第 17 组件安装 */
    public static void init(Context c) { I.scan(c); }

    public synchronized void scan(Context c) {
        scanInternal(c, true);
    }

    /** 1.0.56：用最新探测结论重算报告，但**不触发后台重探测**（杜绝 scan↔rescan 递归） */
    public synchronized void scanCached(Context c) {
        scanInternal(c, false);
    }

    private synchronized void scanInternal(Context c, boolean triggerProbe) {
        if (triggerProbe) try { com.yuegchat.app.yec.YecRootProbe.rescan(c); }
        catch (Throwable ignored) {}
        List<YuShieldReport.Item> out = new ArrayList<YuShieldReport.Item>();
        int s = 0;
        boolean anomalyHit = false, runtimeHit = false, rootHit = false, warnHit = false;
        String rootWhy = "", warnWhy = "";
        try {
            YecDeviceEnv env = YecDeviceEnv.get();
            if (!env.scanned() || !env.scannedOk()) {
                out.add(new YuShieldReport.Item("环境扫描未完成", "YecDeviceEnv 未就绪",
                        YuShieldPolicy.W_DEBUG, true));
                s += YuShieldPolicy.W_DEBUG;
            }
            int risk = env.risk();
            String findings = env.findings();
            // 1.0.56：只认**已提权/已注入**强证据。
            // 旧版把 findings 含「root 管理应用」直接判高危 —— 装了管理器不代表有 root，
            // 现改为黄色预警（设备环境可能有 root 环境），不再写红色「高危环境 root」。
            boolean rooted = env.rooted()
                    || findings.contains("root 痕迹") || findings.contains("PATH 中发现 root")
                    || findings.contains("挂载表含 root") || findings.contains("检出 root 环境")
                    || findings.contains("进程映射注入") || findings.contains("root 方案明细");
            if (env.rootWarn() && !rooted) {
                warnHit = true;
                warnWhy = env.warnDetail();
                out.add(new YuShieldReport.Item("黄色预警（root 管理器 / 残留痕迹）",
                        YuShieldPolicy.WARN_LABEL + " · 未检出已提权/已注入强证据 · "
                                + (warnWhy.isEmpty() ? findings : warnWhy),
                        YuShieldPolicy.W_WARN, false));
                s += YuShieldPolicy.W_WARN;
            }
            if (rooted) {
                rootWhy = env.rootDetail().isEmpty() ? findings : env.rootDetail();
                out.add(new YuShieldReport.Item("高危环境 root（KernelSU/Magisk/APatch 类）",
                        rootWhy, YuShieldPolicy.W_ROOT, true));
                anomalyHit = true; rootHit = true;
                // root 直接定为高危，不再被「提示项」加权稀释成「注意」
                s += YuShieldPolicy.W_ROOT + YuShieldPolicy.W_TAMPER;
            }
            if (risk == YecDeviceEnv.RISK_HIGH && !rooted) {
                out.add(new YuShieldReport.Item("高风险环境痕迹", findings,
                        YuShieldPolicy.W_TAMPER, true));
                anomalyHit = true;
                s += YuShieldPolicy.W_TAMPER;
            }
            // 1.0.50：ADB 开启 / test-keys / 无障碍 / 多用户只是「环境提示」，
            // 不能判成设备环境异常；只有调试器已连接、当前包 debuggable 才是注入态。
            // 旧版把 ADB 当异常，导致「注意 · 17/100」却显示「设备环境异常」自相矛盾。
            if (findings.contains("test-keys") || findings.contains("ADB")) {
                out.add(new YuShieldReport.Item("调试/开发态环境提示", findings,
                        YuShieldPolicy.W_NOTICE, false));
                s += YuShieldPolicy.W_NOTICE;
            }
            if (findings.contains("调试器") || findings.contains("debuggable")) {
                out.add(new YuShieldReport.Item("调试注入态（调试器/debuggable）", findings,
                        YuShieldPolicy.W_DEBUG, true));
                anomalyHit = true;
                s += YuShieldPolicy.W_DEBUG;
            }
            if (findings.contains("模拟器")) {
                out.add(new YuShieldReport.Item("疑似模拟器/虚拟环境", findings,
                        YuShieldPolicy.W_NOTICE, false));
                s += YuShieldPolicy.W_NOTICE;
            }
            if (findings.contains("无障碍") || findings.contains("VPN")
                    || findings.contains("多用户")) {
                out.add(new YuShieldReport.Item("环境提示项", findings,
                        YuShieldPolicy.W_NOTICE, false));
                s += YuShieldPolicy.W_NOTICE;
            }
            // YEC 加密内核可用性
            boolean cryptoOk = false;
            try { cryptoOk = YecKeyVault.available() && YecRuntime.get().ready(); }
            catch (Throwable ignored) {}
            if (!cryptoOk) {
                // 属于「系统状态提示」，不是设备被 root/注入的环境异常
                out.add(new YuShieldReport.Item("YEC 运行时状态提示",
                        "组件链未完全就绪或正在安装中（YEC 仍拒绝明文降级）",
                        YuShieldPolicy.W_NOTICE, false));
                s += YuShieldPolicy.W_NOTICE;
                runtimeHit = true;
            }
            // 1.0.50「两个系统结合」：YU盾 报告显式携带 YEC 加密内核与可靠投递状态，
            // 让「跑在什么环境」与「链路是否健康」在同一份报告里可对照（不计分）。
            try {
                out.add(new YuShieldReport.Item("YEC 加密内核联动",
                        "就绪=" + YecRuntime.get().ready() + " · "
                        + YecRuntime.get().installDetail()
                        + " · 主密钥=" + YecKeyVault.available()
                        + " · 失败组件=" + YecRuntime.get().failedComponents(),
                        YuShieldPolicy.W_BACKEND, false));
            } catch (Throwable ignored) {}
            try {
                out.add(new YuShieldReport.Item("YEC 可靠投递联动",
                        com.yuegchat.app.yec.MessageReliability.status(c),
                        YuShieldPolicy.W_BACKEND, false));
            } catch (Throwable ignored) {}
            // 1.0.53：会话能力（全局显示名/卡片/位置/VoIP 形态）也纳入同一份报告
            try {
                out.add(new YuShieldReport.Item("YEC 1.0.53 会话能力联动",
                        com.yuegchat.app.yec.YecDisplayName.status()
                        + " · " + com.yuegchat.app.yec.YecChatCard.status()
                        + " · " + com.yuegchat.app.yec.YecLocation.status()
                        + " · " + com.yuegchat.app.voip.VoipManager.get().modeStatus(),
                        YuShieldPolicy.W_BACKEND, false));
            } catch (Throwable ignored) {}
            // 1.0.54：对端环境共享 / 本地库校验 / 视频面 / 高版本兼容 写进同一份报告
            try {
                out.add(new YuShieldReport.Item("YEC 深度 root 探测联动",
                        com.yuegchat.app.yec.YecRootProbe.status()
                        + " · 组合证据阈值 "
                        + com.yuegchat.app.yec.YecRootProbe.comboThreshold(),
                        YuShieldPolicy.W_BACKEND,
                        com.yuegchat.app.yec.YecRootProbe.result().rooted));
            } catch (Throwable ignored) {}
            try {
                // 2.0.13：开源屏幕共享能力落地两系统
                out.add(new YuShieldReport.Item("YEC 开源屏幕共享能力与两系统联动",
                        com.yuegchat.app.yec.YecCodecProfile.status()
                        + "\n" + com.yuegchat.app.yec.YecCodecProfile.get().snapshot()
                        + "\n" + com.yuegchat.app.yec.YecShareRelay.status()
                        + "\n" + com.yuegchat.app.yec.YecShareMetrics.status()
                        + "\n" + new com.yuegchat.app.screenshare.YecH264Bridge().status()
                        + "\n" + com.yuegchat.app.design.UiV5.status(),
                        YuShieldPolicy.W_BACKEND, false));
            } catch (Throwable ignored) {}
            try {
                // 2.0.12：稳定性护栏与链路健康（3~10s 闪退 / 远端结束治理）
                out.add(new YuShieldReport.Item("YEC 稳定性护栏 V2 与链路健康联动",
                        com.yuegchat.app.yec.YecStabilityGuard.get().status()
                        + "\n" + com.yuegchat.app.yec.YecStabilityGuard.get().snapshot()
                        + "\n" + com.yuegchat.app.yec.YecStreamHealth.get().status()
                        + "\n" + com.yuegchat.app.screenshare.YecScreenShareOverlay.status(),
                        YuShieldPolicy.W_BACKEND, false));
            } catch (Throwable ignored) {}
            try {
                // 2.0.12：全新 UI V4 权威色板与可套用模板
                out.add(new YuShieldReport.Item("YEC 全新 UI V4 与开源模板联动",
                        com.yuegchat.app.design.UiV3.status()
                        + "\n" + com.yuegchat.app.design.UiV3.brief()
                        + "\n契约 " + com.yuegchat.app.design.UiV3.selfTest(),
                        YuShieldPolicy.W_BACKEND, false));
            } catch (Throwable ignored) {}
            try {
                // 2.0.11：GitHub 开源工程实践落地结论
                out.add(new YuShieldReport.Item("YEC 开源参考落地（SQLCipher/libsodium/LAN-Meeting/M3）",
                        com.yuegchat.app.yec.YecIntegrityV3.get().status()
                        + "\n" + com.yuegchat.app.yec.YecIntegrityV3.get().snapshot()
                        + "\n" + com.yuegchat.app.yec.YecSocialHub.status()
                        + "\n" + com.yuegchat.app.design.UiV3.status(),
                        YuShieldPolicy.W_BACKEND, false));
            } catch (Throwable ignored) {}
            try {
                // 2.0.11：画质档 / 悬浮小窗 / 陈旧帧收敛
                out.add(new YuShieldReport.Item("YEC 屏幕共享画质与悬浮窗联动",
                        com.yuegchat.app.yec.YecScreenShare.statusOf()
                        + "\n" + com.yuegchat.app.screenshare.YecScreenShareOverlay.status()
                        + "\n画质档 " + com.yuegchat.app.yec.YecScreenShare.qualityName()
                        + " · 陈旧帧丢弃 " + com.yuegchat.app.yec.YecScreenShare.staleDrops(),
                        YuShieldPolicy.W_BACKEND, false));
            } catch (Throwable ignored) {}
            try {
                // 2.0.10：局域网/蓝牙自动检测与自动运行状态
                out.add(new YuShieldReport.Item("YEC 局域网蓝牙自动检测联动",
                        com.yuegchat.app.yec.YecAutoDetect.get().status()
                        + "\n" + com.yuegchat.app.yec.YecAutoDetect.get().snapshot()
                        + "\n契约 " + com.yuegchat.app.yec.YecAutoDetect.selfTest(),
                        YuShieldPolicy.W_BACKEND, false));
            } catch (Throwable ignored) {}
            try {
                // 2.0.10：全新完整 UI 体系接入两系统
                out.add(new YuShieldReport.Item("YEC 全新完整 UI 体系联动",
                        com.yuegchat.app.design.UiV2.status()
                        + "\n" + com.yuegchat.app.design.DesignSystem.status()
                        + "\n契约 " + com.yuegchat.app.design.UiV2.selfTest(),
                        YuShieldPolicy.W_BACKEND, false));
            } catch (Throwable ignored) {}
            try {
                // 2.0.9：全新 UI 架构 / 设计系统与两系统联动
                out.add(new YuShieldReport.Item("YEC UI 架构与设计系统联动",
                        com.yuegchat.app.design.DesignSystem.status()
                        + "\n" + com.yuegchat.app.yec.YecUiContract.status()
                        + "\n设计契约自检 " + com.yuegchat.app.design.DesignSystem.selfTest(),
                        YuShieldPolicy.W_BACKEND, false));
            } catch (Throwable ignored) {}
            try {
                // 2.0.9：屏幕共享分片与伴随语音链路状态
                out.add(new YuShieldReport.Item("YEC 屏幕共享与伴随语音",
                        com.yuegchat.app.yec.YecScreenShare.statusOf()
                        + "\n" + com.yuegchat.app.screenshare.ScreenShareAudio.status(),
                        YuShieldPolicy.W_BACKEND, false));
            } catch (Throwable ignored) {}
            try {
                // 2.0.8：首启分期串行调度状态（30~60s 退出窗口的可观测证据）
                out.add(new YuShieldReport.Item("YEC 首启分期与退出防护联动",
                        com.yuegchat.app.yec.YecStartupScheduler.get().status()
                        + "\n" + com.yuegchat.app.yec.YecFirstLaunchGate.get().status()
                        + "\n" + com.yuegchat.app.yec.YecLifecycleContract.statusOf()
                        + "\n环境检测契约与扫描状态已解耦："
                        + com.yuegchat.app.yec.YecDeviceEnv.contractTest(),
                        YuShieldPolicy.W_BACKEND, false));
            } catch (Throwable ignored) {}
            try {
                // 2.0.7：屏幕共享契约与完整性独立指标（两个系统联合诊断）
                out.add(new YuShieldReport.Item("YEC 屏幕共享与完整性联动",
                        com.yuegchat.app.yec.YecScreenShare.statusOf()
                        + "\n" + com.yuegchat.app.yec.YecLifecycleContract.statusOf()
                        + "\n完整性违规累计 "
                        + com.yuegchat.app.yec.YecMetrics.get().integrityViolations(),
                        YuShieldPolicy.W_BACKEND, false));
            } catch (Throwable ignored) {}
            try {
                // 2.0.6：本地数据库行链防篡改（root 设备越权改库显式告警）
                boolean bad = com.yuegchat.app.yec.YecDbChain.violated(c);
                out.add(new YuShieldReport.Item(
                        bad ? "⚠ 本地数据库行链完整性异常（疑似 root 越权篡改）"
                            : "YEC 本地数据库行链完整性",
                        com.yuegchat.app.yec.YecDbChain.statusOf()
                        + " · " + com.yuegchat.app.yec.YecDbChain.verdict()
                        + " · " + com.yuegchat.app.yec.YecLifecycleContract.statusOf()
                        + (bad ? "\n" + com.yuegchat.app.yec.YecDbChain.lastDetail() : ""),
                        YuShieldPolicy.W_BACKEND, bad));
            } catch (Throwable ignored) {}
            try {
                // 2.0.5：通话密钥与音频链路联动（两个系统联合诊断）
                out.add(new YuShieldReport.Item("YEC 通话密钥与音频链路联动",
                        com.yuegchat.app.voip.VoipCallKey.statusOf()
                        + " · " + com.yuegchat.app.voip.VoipAudioEngine.statusOf()
                        + "\n" + com.yuegchat.app.yec.YecFirstLaunchGate.get().status()
                        + " · 关键/滚动 "
                        + com.yuegchat.app.yec.YecFirstLaunchGate.get().pinnedCount()
                        + "/" + com.yuegchat.app.yec.YecFirstLaunchGate.get().rollingCount(),
                        YuShieldPolicy.W_BACKEND, false));
            } catch (Throwable ignored) {}
            try {
                // 2.0.4：H.264 编码面与通话质量协商（两系统联动的第 25 组件）
                out.add(new YuShieldReport.Item("YEC H264 与质量协商联动",
                        com.yuegchat.app.yec.YecH264Codec.statusOf()
                        + " · " + com.yuegchat.app.voip.VoipControl.statusOf()
                        + " · " + com.yuegchat.app.voip.VoipAudioEngine.statusOf()
                        + "\n" + com.yuegchat.app.yec.YecFirstLaunchGate.get().status(),
                        YuShieldPolicy.W_BACKEND, false));
            } catch (Throwable ignored) {}
            try {
                // 2.0.3：通话质量链路联动（画质分档 + 音频前处理加强，纳入防护报告）
                out.add(new YuShieldReport.Item("YEC 通话质量链路联动",
                        com.yuegchat.app.voip.VoipVideoEngine.statusOf()
                        + " · " + com.yuegchat.app.voip.VoipAudioEngine.statusOf()
                        + " · 高版本平台 " + com.yuegchat.app.core.YecPlatformCompat.status(),
                        YuShieldPolicy.W_BACKEND, false));
            } catch (Throwable ignored) {}
            try {
                // 2.0.2：首启稳定期门控与系统包更新收尾（区分「系统更新收尾」与「App 崩溃」）
                out.add(new YuShieldReport.Item("首启稳定期门控与退出证据",
                        com.yuegchat.app.yec.YecFirstLaunchGate.get().status()
                        + " · 系统退出原因：" + com.yuegchat.app.core.YecPlatformCompat.lastExit()
                        + (com.yuegchat.app.core.YecPlatformCompat.packageUpdateExit()
                                ? "（应用更新收尾，非崩溃）" : "")
                        + "\n最近时间线：" + com.yuegchat.app.yec.YecFirstLaunchGate.get().timeline(),
                        YuShieldPolicy.W_BACKEND, false));
            } catch (Throwable ignored) {}
            try {
                // 2.0.1：首启分期与本地库校验联动（「装新版本过一会退出」的可观测结论）
                out.add(new YuShieldReport.Item("首启分期与本地库校验联动",
                        com.yuegchat.app.yec.YecStartupScheduler.get().status()
                        + " · " + com.yuegchat.app.yec.YecDbGuard.status(),
                        YuShieldPolicy.W_BACKEND, false));
            } catch (Throwable ignored) {}
            try {
                // 1.0.58：内核 / 驱动面（DFRoot / DirtyFrag / KSU-LKM 越狱模式）
                com.yuegchat.app.yec.YecKernelProbe.Report kr =
                        com.yuegchat.app.yec.YecKernelProbe.report();
                out.add(new YuShieldReport.Item("内核驱动面检测（DFRoot/DirtyFrag/LKM）",
                        kr.status() + (kr.ephemeral ? " · 重启后自动回到未 root 状态" : ""),
                        YuShieldPolicy.W_BACKEND, kr.level >= 2));
            } catch (Throwable ignored) {}
            try {
                // 1.0.57：两系统检测规则版本联动 —— 对端规则落后时结论可能偏保守
                int stale = com.yuegchat.app.yec.YecDeviceShare.staleRuleCount(c);
                out.add(new YuShieldReport.Item("YEC × YU盾 检测规则联动",
                        com.yuegchat.app.yec.YecDeviceShare.ruleStatus(c)
                        + (stale > 0 ? " · 建议对方升级后重新共享环境结论" : " · 两端口径一致"),
                        YuShieldPolicy.W_BACKEND, stale > 0));
            } catch (Throwable ignored) {}
            try {
                int risky = com.yuegchat.app.yec.YecDeviceShare.riskyCount(c);
                out.add(new YuShieldReport.Item("对端设备环境共享联动",
                        com.yuegchat.app.yec.YecDeviceShare.status()
                        + " · 已知对端 " + com.yuegchat.app.yec.YecDeviceShare.knownCount(c)
                        + " / 风险对端 " + risky
                        + " / 黄色预警对端 " + com.yuegchat.app.yec.YecDeviceShare.warnCount(c)
                        + (risky > 0 ? " · 建议聊天注意，root 端高危提醒" : ""),
                        YuShieldPolicy.W_BACKEND, false));
            } catch (Throwable ignored) {}
            try {
                out.add(new YuShieldReport.Item("本地库完整性校验联动",
                        com.yuegchat.app.yec.YecDbGuard.status()
                        + " · 结论 " + com.yuegchat.app.yec.YecDbGuard.verdict(c)
                        + " · 累计异常 " + com.yuegchat.app.yec.YecDbGuard.violationCount(c) + " 次",
                        YuShieldPolicy.W_BACKEND,
                        com.yuegchat.app.yec.YecDbGuard.violated(c)));
                if (com.yuegchat.app.yec.YecDbGuard.violated(c)) {
                    out.add(new YuShieldReport.Item("本地 SQL 数据库校验不符",
                            com.yuegchat.app.yec.YecDbGuard.verdict(c)
                            + "（可能是外部篡改或本机写入未登记，可在聊天信息页重建基线）",
                            YuShieldPolicy.W_NOTICE, false));
                }
            } catch (Throwable ignored) {}
            try {
                out.add(new YuShieldReport.Item("加密视频面联动",
                        com.yuegchat.app.voip.VoipVideoEngine.statusOf()
                        + " · 当前 " + com.yuegchat.app.voip.VoipManager.get().video().status(),
                        YuShieldPolicy.W_BACKEND, false));
            } catch (Throwable ignored) {}
            try {
                out.add(new YuShieldReport.Item("高版本平台兼容联动",
                        com.yuegchat.app.core.YecPlatformCompat.status(),
                        YuShieldPolicy.W_BACKEND, false));
            } catch (Throwable ignored) {}
            // 1.0.52：UI 契约（分色/动作分发）也是两系统在界面层的结合点，写进同一份报告
            try {
                out.add(new YuShieldReport.Item("YEC UI 契约联动",
                        com.yuegchat.app.yec.YecUiContract.status()
                        + " · " + com.yuegchat.app.ui.MediaPanel.status()
                        + " · " + com.yuegchat.app.ui.ChatInfoActivity.status(),
                        YuShieldPolicy.W_BACKEND, false));
            } catch (Throwable ignored) {}
            // 后端接口预留（不计分，仅可观测）
            out.add(new YuShieldReport.Item("后端接口预留",
                    YecBackend.status() + " · " + YecBackend.NOT_ENABLED,
                    YuShieldPolicy.W_BACKEND, false));
        } catch (Throwable t) {
            try { AppLog.e("YuShield.scan", t); } catch (Throwable ignored) {}
            out.add(new YuShieldReport.Item("扫描异常", t.getClass().getSimpleName(),
                    YuShieldPolicy.W_DEBUG, true));
            s += YuShieldPolicy.W_DEBUG;
        }
        if (s > 100) s = 100;
        score = s; level = YuShieldPolicy.levelOf(s);
        if (rootHit && level < YuShieldPolicy.LEVEL_HIGH) level = YuShieldPolicy.LEVEL_HIGH;
        if (warnHit && level < YuShieldPolicy.LEVEL_NOTICE) level = YuShieldPolicy.LEVEL_NOTICE;
        envAnomaly = anomalyHit; runtimeNotice = runtimeHit;
        rootDetected = rootHit; rootDetail = rootWhy;
        rootWarning = warnHit; rootWarnDetail = warnWhy;
        synchronized (items) { items.clear(); items.addAll(out); }
        scannedAt = System.currentTimeMillis(); scanCount++;
        try {
            List<YuShieldReport.Item> snap;
            synchronized (items) { snap = new ArrayList<YuShieldReport.Item>(items); }
            lastReport = YuShieldReport.text(score, level, snap,
                    "就绪=" + YecRuntime.get().ready() + " · " + YecRuntime.get().installDetail()
                    + " · 主密钥=" + YecKeyVault.available()
                    + (rootDetected ? " · 高危环境 root"
                            : (rootWarning ? " · 黄色预警（可能有 root 环境）" : " · 环境正常")));
        } catch (Throwable ignored) {}
    }

    /**
     * 1.0.56：只用**已有结论**重算报告文本，不重新扫描、不触发后台探测。
     * 供深度 root 探测完成后把最新分级同步到 YU盾 控制台，避免递归。
     */
    public void refreshReport(final Context c) {
        try {
            List<YuShieldReport.Item> snap;
            synchronized (items) { snap = new ArrayList<YuShieldReport.Item>(items); }
            lastReport = YuShieldReport.text(score, level, snap,
                    "就绪=" + YecRuntime.get().ready() + " · " + YecRuntime.get().installDetail()
                    + " · 主密钥=" + YecKeyVault.available()
                    + (rootDetected ? " · 高危环境 root"
                            : (rootWarning ? " · 黄色预警（可能有 root 环境）" : " · 环境正常")));
        } catch (Throwable ignored) {}
    }

    public int score() { return score; }
    public int level() { return level; }
    public long scannedAt() { return scannedAt; }
    public long scanCount() { return scanCount; }
    public String report() { return lastReport; }
    public String json() {
        List<YuShieldReport.Item> snap;
        synchronized (items) { snap = new ArrayList<YuShieldReport.Item>(items); }
        return YuShieldReport.json(score, level, snap);
    }
    public int itemCount() { synchronized (items) { return items.size(); } }
    public boolean abnormal() { return envAnomaly || level >= YuShieldPolicy.LEVEL_HIGH; }
    public boolean runtimeNotice() { return runtimeNotice; }
    /** 1.0.49：是否检出 root 环境（控制台红色高危显示） */
    public boolean rooted() { return rootDetected; }
    /** 1.0.56：黄色预警（仅检出 root 管理器/残留痕迹，不代表已 root） */
    public boolean warning() { return rootWarning; }
    public String warnDetail() { return rootWarnDetail; }
    public String rootDetail() { return rootDetail; }
    public String advice(String action) { return YuShieldPolicy.advice(action, level); }

    public String status() {
        return "YU盾 " + VERSION + " · "
                + (rootWarning && !rootDetected ? YuShieldPolicy.WARN_LABEL
                        : YuShieldPolicy.levelName(level))
                + " · 风险分 " + score + "/100 · 命中 " + itemCount()
                + " 项 · 扫描 " + scanCount + " 次"
                // 1.0.50：状态后缀与 levelName 保持一致，不再「注意」却写「设备环境异常」
                + (rootDetected ? " · 高危环境 root"
                        : (rootWarning ? " · 黄色预警（设备环境可能有 root 环境）"
                                : (envAnomaly ? " · " + YuShieldPolicy.levelName(level) : "")))
                + (runtimeNotice ? " · 运行时状态提示（非环境异常）" : "");
    }

    /** 可选防截屏：只作用于调用它的 Activity，不影响其它页面 */
    public void guard(Activity a) {
        if (a == null) return;
        try {
            // 1.0.48：应用锁开启时全 App 防截屏，YU盾 不能把它清掉（安全不降级）
            boolean on = YuShieldPolicy.flagSecure(a)
                    || com.yuegchat.app.utils.AppLock.secureFlag(a);
            if (on)
                a.getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE,
                        WindowManager.LayoutParams.FLAG_SECURE);
            else a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        } catch (Throwable ignored) {}
    }

    /**
     * 1.0.50 根因修复：VERSION 形如 "YUS/1.0.58"，org.json 会把 '/' 写成 "\/"，
     * 于是 json().contains(VERSION) 恒为 false。上一版把字面量换成常量只解决了
     * 「升版过期」，没解决「转义误判」，selfTest 仍挂并连锁污染 productionCheck
     * 与一整页展示项。现在版本比较走 JSON 字段解析，其余全是常量契约，
     * 不读运行态 json()/status()/items()，彻底免疫环境、竞态与序列化差异。
     */
    public static boolean selfTest() {
        try {
            String js = YuShieldReport.json(0, 0, new ArrayList<YuShieldReport.Item>());
            org.json.JSONObject o = new org.json.JSONObject(js);
            return VERSION.equals(o.optString("version", ""))
                    && "YU盾".equals(o.optString("system", ""))
                    && YuShieldPolicy.levelOf(100) == YuShieldPolicy.LEVEL_HIGH
                    && YuShieldPolicy.levelName(YuShieldPolicy.LEVEL_ABNORMAL).contains("设备环境异常")
                    && YuShieldPolicy.levelName(YuShieldPolicy.LEVEL_HIGH).contains("高危环境 root")
                    && YuShieldPolicy.levelOf(0) == YuShieldPolicy.LEVEL_SAFE;
        } catch (Throwable t) { return false; }
    }

    /** 1.0.50：报告版本字段一致性（供自检页/控制台用，避免字符串 contains 误判） */
    public boolean versionConsistent() {
        try {
            org.json.JSONObject o = new org.json.JSONObject(json());
            return VERSION.equals(o.optString("version", ""))
                    && "YU盾".equals(o.optString("system", ""))
                    && lastReport.contains("YU盾");
        } catch (Throwable t) { return false; }
    }

}
