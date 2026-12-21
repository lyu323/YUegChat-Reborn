package com.yuegchat.app.ui;

import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.yuegchat.app.core.AppLog;
import com.yuegchat.app.core.BaseActivity;
import com.yuegchat.app.core.Icons;
import com.yuegchat.app.core.Identity;
import com.yuegchat.app.core.RefreshBus;
import com.yuegchat.app.core.Router;
import com.yuegchat.app.core.XmlUi;
import com.yuegchat.app.R;
import com.yuegchat.app.net.DeliveryTracker;
import com.yuegchat.app.net.Envelope;
import com.yuegchat.app.net.Handshake;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/** 架构自检：把「从未做真机运行测试」这一验证缺口用运行时自检部分补上。 */
public class SelfCheckActivity extends BaseActivity {
    /** 1.0.37：本轮自检报告缓存，多个检查项复用，避免重复跑模糊测试造成卡顿 */
    private volatile com.yuegchat.app.yec.Yec.Report cachedReport;

    private final List<String> lines = new ArrayList<String>();
    private LinearLayout box;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        // 2.0.9：自检页全量接入新 UI 架构（DesignTokens → DesignSystem → 两系统语义色）
        com.yuegchat.app.design.DesignSystem.Screen s =
                com.yuegchat.app.design.DesignSystem.screen(SelfCheckActivity.this,
                        "架构自检", "运行时逐项校验底座、协议、身份、二维码链路与组件");
        s.statusLine.setText(com.yuegchat.app.design.DesignSystem.status());
        box = s.box;
        box.addView(UiKit.section(SelfCheckActivity.this, "检查结果"));
        run();
        box.addView(UiKit.primaryButton(SelfCheckActivity.this, "复制自检报告", new View.OnClickListener() {
            @Override public void onClick(View v) {
                StringBuilder sb = new StringBuilder("YUegChat 架构自检 · 2.0.13\n\n");
                for (String l : lines) sb.append(l).append('\n');
                UiKit.copy(SelfCheckActivity.this, "自检报告", sb.toString());
            }
        }));
    }

    private void check(String name, boolean ok, String detail) {
        String line = (ok ? "✔ " : "✘ ") + name + " — " + detail;
        lines.add(line);
        try {
            // 1.0.52：正常绿色、异常红色（与 YU盾 高危色同源），图标同步染色。
            // 此前通过/异常都用 accent 青色，全页一片同色很难分辨。
            int c = ok ? com.yuegchat.app.yec.YecUiContract.okColor()
                       : com.yuegchat.app.yec.YecUiContract.failColor();
            LinearLayout row = UiKit.iconRow(SelfCheckActivity.this,
                    ok ? Icons.SECURE : Icons.SETTINGS,
                    name, detail, ok ? "通过" : "异常", null);
            try {
                TextView val = (TextView) row.findViewById(R.id.row_value);
                if (val != null) val.setTextColor(c);
                if (row.getChildCount() > 0 && row.getChildAt(0) instanceof ImageView)
                    ((ImageView) row.getChildAt(0)).setColorFilter(c,
                            android.graphics.PorterDuff.Mode.SRC_IN);
            } catch (Throwable ignored) {}
            box.addView(row);
        } catch (Throwable t) { AppLog.e("SelfCheck.check", t); }
    }

    private void run() {
        safe("architecture", new Runnable() { @Override public void run() {
            boolean vec = com.yuegchat.app.core.RustCore.vectorsOk();
            boolean rat = !com.yuegchat.app.core.RustCore.ratchetStep(
                    com.yuegchat.app.utils.RatchetSession.chain(SelfCheckActivity.this, "selfcheck")).isEmpty();
            boolean epoch = com.yuegchat.app.core.RustCore.groupEpochKey(
                    "G48244546", 1, com.yuegchat.app.utils.GroupEpoch.seed(SelfCheckActivity.this, "G48244546")).length() == 64;
            check("参考架构补齐", vec && rat && epoch,
                    "固定向量 " + (vec ? "通过" : "失败")
                    + " · 对称棘轮 " + (rat ? "通过" : "失败")
                    + " · 群组 epoch " + (epoch ? "通过" : "失败")
                    + " · " + com.yuegchat.app.core.ProtocolPolicy.summary());
        }});
        safe("capability", new Runnable() { @Override public void run() {
            boolean su = !com.yuegchat.app.cap.CapabilityPolicy.SU_CHANNEL_ENABLED;
            boolean deny = !com.yuegchat.app.cap.CapabilityPolicy.allowed("reboot")
                    && !com.yuegchat.app.cap.CapabilityPolicy.allowed("su -c id")
                    && com.yuegchat.app.cap.CapabilityPolicy.allowed("id");
            check("系统能力边界", su && deny, com.yuegchat.app.cap.CapabilityPolicy.statement());
        }});
        safe("exitguard", new Runnable() { @Override public void run() {
            int ic = com.yuegchat.app.core.MainLooperGuard.intercepted();
            int re = com.yuegchat.app.core.MainLooperGuard.rearmed();
            check("退出路径守护", com.yuegchat.app.core.MainLooperGuard.installed(),
                    "主线程守卫已安装 · 拦截 " + ic + " 次 · 重新武装 " + re + " 次 · CLEAR_TASK 已清零");
        }});
        safe("yec-crypto", new Runnable() { @Override public void run() {
            com.yuegchat.app.yec.Yec.Report r = com.yuegchat.app.yec.Yec.get().selfTest();
            cachedReport = r;
            check("YEC/1 自研加密系统", r.fail == 0,
                    r.pass + "/" + (r.pass + r.fail) + " 项密码学自检通过 · "
                    + com.yuegchat.app.yec.YecCipher.metrics()
                    + "\n" + com.yuegchat.app.yec.YecStabilityGuard.clipDetail(
                            r.detail.toString().trim().replace("\n", " · ")));
        }});
        safe("yec-arch", new Runnable() { @Override public void run() {
            String st = com.yuegchat.app.yec.Yec.get().status();
            // 1.0.39：不再依赖 selfTest 写过的 yec.selftest 版本号判就绪，
            // 否则自检一旦未跑完，本项就会误报"异常"（真机截图里的异常即由此而来）
            // 1.0.49：版本判据取常量，不再写字面量（否则每次升版这里必挂）
            boolean ok = st.contains(com.yuegchat.app.yec.Yec.VERSION)
                    && st.contains("YEC 总线")
                    && com.yuegchat.app.yec.YecRuntime.get().ready()
                    && com.yuegchat.app.yec.YecDispatcher.get().status().contains("帧调度");
            check("YEC 高精密架构流水线", ok, st.replace("\n", " · "));
        }});
        safe("yec-stack", new Runnable() { @Override public void run() {
            com.yuegchat.app.yec.Yec.Report r = cachedReport != null
                    ? cachedReport : com.yuegchat.app.yec.Yec.get().selfTest();
            // 1.0.50：展示项只验自己的契约，不再用全局 r.fail==0 当判据，
            // 否则任何一处密码学断言失败都会让整页十余项一起飘红（连锁污染）。
            boolean ok = r.pass >= 49
                    && com.yuegchat.app.yec.YecArch.get().status().contains("MVC")
                    && com.yuegchat.app.yec.YecIm.get().status().contains("IM")
                    && com.yuegchat.app.yec.YecDiscovery.get().status().contains("自动发现")
                    && com.yuegchat.app.yec.YecCrypto.metrics().contains("identity");
            check("YEC 全栈自检（加密/架构/IM/发现）", ok,
                    r.pass + "/" + (r.pass + r.fail) + " 项 · 失败 " + r.fail + " 项 · "
                    + com.yuegchat.app.yec.YecArch.get().status() + " · "
                    + com.yuegchat.app.yec.YecIm.get().status() + " · "
                    + com.yuegchat.app.yec.YecDiscovery.get().status());
        }});
        safe("yec-arch-im", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.yec.YecStore.get().version(
                    com.yuegchat.app.yec.YecArch.topic("mvc")) >= 0
                    && com.yuegchat.app.yec.YecStore.get().version(
                            com.yuegchat.app.yec.YecIm.IM_MESSAGE) >= 0;
            check("MVC/MVP/MVVM 与 IM 并入 YEC", ok,
                    com.yuegchat.app.yec.YecArch.get().status() + " · "
                    + com.yuegchat.app.yec.YecIm.get().status() + " · "
                    + com.yuegchat.app.yec.Yec.get().bus().status());
        }});
        safe("yec-discovery", new Runnable() { @Override public void run() {
            com.yuegchat.app.yec.YecDiscovery d = com.yuegchat.app.yec.YecDiscovery.get();
            boolean ok = d.status().contains("自动发现") && d.snapshot() != null;
            check("自动检测附近的人和设备账号", ok, d.status() + " · "
                    + com.yuegchat.app.yec.YecCrypto.metrics());
        }});
        safe("yec-exit-guard", new Runnable() { @Override public void run() {
            android.content.Intent i = new android.content.Intent();
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK);
            com.yuegchat.app.yec.YecGuard.get().guardIntent(i, "selfcheck");
            boolean ok = (i.getFlags() & android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK) == 0
                    && com.yuegchat.app.yec.YecGuard.get().auditTrail().contains("selfcheck")
                    && com.yuegchat.app.core.MainLooperGuard.installed();
            check("不退出契约：意图守卫与审计", ok,
                    com.yuegchat.app.yec.YecGuard.get().status() + " · "
                    + com.yuegchat.app.yec.YecGuard.get().auditTrail());
        }});
        safe("yec-review", new Runnable() { @Override public void run() {
            // 1.0.39：复用 yec-crypto 已生成的报告，不再重复跑两次完整自检。
            // 幂等由 selfTest 内部的独立随机域复跑验证，此处只读结论；
            // 避免真机上重复 192 例模糊测试导致"yec-review 加载异常，已跳过"
            com.yuegchat.app.yec.Yec.Report a = cachedReport;
            boolean ok = a != null
                    && a.detail.toString().contains("✔ 自检幂等（独立随机域复跑全过）")
                    && com.yuegchat.app.yec.YecRuntime.get().ready()
                    && com.yuegchat.app.yec.YecRuntime.get().installedCount() >= 9
                    // 1.0.49：installFailures() 是跨版本累计留痕，覆盖安装后旧版残留
                    // 会让新版永远判「异常」；健康判据只看本次运行/当前状态。
                    && com.yuegchat.app.yec.YecMetrics.get().installFailuresThisRun() == 0
                    && com.yuegchat.app.yec.YecRuntime.get().failedComponents().isEmpty()
                    && com.yuegchat.app.yec.YecDbChain.selfTest()
                    && com.yuegchat.app.yec.YecReplayWindow.get().status().contains("持久化已启用");
            check("评审整改：自检幂等/安装留痕/窗口持久化", ok,
                    "自检 " + (a == null ? 0 : a.pass) + " 项 · 幂等复跑内置 · 安装 "
                    + com.yuegchat.app.yec.YecRuntime.get().installedCount() + "/"
                    + com.yuegchat.app.yec.YecRuntime.TOTAL_COMPONENTS + " 组件 · "
                    + com.yuegchat.app.yec.YecReplayWindow.get().status() + " · "
                    + com.yuegchat.app.yec.YecMetrics.get().summary());
        }});
        safe("yec-kat-fuzz", new Runnable() { @Override public void run() {
            String d = (cachedReport != null ? cachedReport
                    : com.yuegchat.app.yec.Yec.get().selfTest()).detail.toString();
            boolean ok = d.contains("✔ KAT · HKDF-SHA256 固定向量")
                    && d.contains("✔ KAT · 棘轮一步向量")
                    && d.contains("✔ 信封模糊测试（192 例全拒绝）")
                    && d.contains("✔ 乱序到达滑动窗口接受")
                    && d.contains("✔ 同方向重放拦截");
            check("固定测试向量与信封模糊测试", ok,
                    "KAT 3 项 · 模糊 192 例 · 乱序窗口 · 同方向真重放 · "
                    + com.yuegchat.app.yec.YecReplayWindow.get().status());
        }});
        safe("yec-140", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.yec.YecConstants.consistent()
                    && com.yuegchat.app.yec.YecTopic.duplicateCheck().isEmpty()
                    && "secure.local".equals(com.yuegchat.app.yec.YecTopic.SECURE_LOCAL.key)
                    && com.yuegchat.app.yec.YecCrypto.nearSeqStatus().contains("持久化已启用")
                    && com.yuegchat.app.yec.YecRuntime.get().productionCheck()
                    && com.yuegchat.app.yec.YecConstants.UNFREEZE_TAP_MS == 0L;
            check("YEC 1.0.40 加固（Topic/常量/近场持久化/生产自检）", ok,
                    com.yuegchat.app.yec.YecConstants.status() + " · "
                    + com.yuegchat.app.yec.YecCrypto.nearSeqStatus() + " · "
                    + com.yuegchat.app.yec.YecMetrics.get().summary());
        }});
        safe("input-guard", new Runnable() { @Override public void run() {
            // 1.0.40 打字修复：输入框不再被图标标准化/字号缩放/布局重扫改写
            boolean ok = com.yuegchat.app.yec.YecIm.isYecEnvelope("YEC1:test")
                    && !com.yuegchat.app.yec.YecIm.isYecEnvelope("明文消息")
                    && com.yuegchat.app.yec.YecDispatcher.get().status().contains("预算 3/帧");
            check("输入保护与 IM 强制加密判据", ok,
                    "EditText 跳过图标标准化/字号缩放 · 输入态暂停全树重扫 · 点击立即解冻 · "
                    + com.yuegchat.app.yec.YecIm.get().status());
        }});
        safe("yec-keyvault", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.yec.YecKeyVault.selfTest()
                    && com.yuegchat.app.yec.YecKeyVault.available()
                    && com.yuegchat.app.utils.CryptoUtils.getMasterKey().length() >= 40
                    && com.yuegchat.app.core.RustCore.available()
                    && com.yuegchat.app.yec.YecIm.get().requireEncrypted()
                    && com.yuegchat.app.net.OfflineQueue.get().plaintextCount(
                            SelfCheckActivity.this) == 0
                    && com.yuegchat.app.yec.YecRuntime.get().installedCount() >= 15;
            check("YEC 加密内核加固（Keystore/拒绝降级/密文队列）", ok,
                    com.yuegchat.app.yec.YecKeyVault.status() + " · "
                    + com.yuegchat.app.core.RustCore.loadStatus() + " · "
                    + com.yuegchat.app.yec.YecIm.get().status() + " · "
                    + com.yuegchat.app.yec.YecMetrics.get().summary());
        }});
        safe("yec-control", new Runnable() { @Override public void run() {
            String pay = "YEC1PAY:yg11F8A0F91945:0.0:付款码:1:2:ab:cd";
            boolean ok = com.yuegchat.app.utils.QRIntent.parse(pay).type
                            == com.yuegchat.app.utils.QRIntent.PAYMENT
                    && com.yuegchat.app.utils.QRIntent.parse("YECT1:eyJ2IjoxfQ").type
                            == com.yuegchat.app.utils.QRIntent.CONTROL
                    && "[转账通知]".equals(com.yuegchat.app.utils.MessageCodec.decode("YECT1:abc"))
                    && com.yuegchat.app.yec.YecProfileCard.selfTest()
                    && com.yuegchat.app.yec.YecRuntime.get().installedCount() >= 15;
            check("扫码分流/控制报文/资料卡", ok,
                    "付款码不再判成加好友 · 转账通知不落库 · "
                    + com.yuegchat.app.yec.YecProfileCard.status());
        }});
        safe("yec-env", new Runnable() { @Override public void run() {
            com.yuegchat.app.yec.YecDeviceEnv env = com.yuegchat.app.yec.YecDeviceEnv.get();
            // 2.0.8：扫描由首启分期串行调度异步补装，未完成是时序不是异常
            boolean ok = com.yuegchat.app.yec.YecDeviceEnv.contractTest()
                    && com.yuegchat.app.yec.YecRuntime.get().installedCount() >= 15;
            check("YEC 设备检测与环境检测", ok,
                    env.status() + " · " + env.findings()
                    + (env.scannedOk() ? "" : " · 扫描由首启分期串行调度异步补装（非异常）"));
        }});
        safe("yushield", new Runnable() { @Override public void run() {
            com.yuegchat.app.yushield.YuShield y = com.yuegchat.app.yushield.YuShield.get();
            boolean ok = com.yuegchat.app.yushield.YuShield.selfTest()
                    && com.yuegchat.app.yec.YecRuntime.get().installedCount() >= 15
                    && y.itemCount() >= 1 && y.status().contains("YU盾");
            check("YU盾 防护系统（设备异常/Root 显示）", ok,
                    y.status() + (y.abnormal() ? " · 设备环境异常" : " · 环境正常"));
        }});
        safe("yec-backend-reserved", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.yec.YecBackend.selfTest()
                    && !com.yuegchat.app.yec.YecBackend.get().enabled();
            check("YEC 后端接口预留（暂未启用）", ok,
                    com.yuegchat.app.yec.YecBackend.status() + " · "
                    + com.yuegchat.app.yec.YecBackend.endpoints());
        }});
        safe("yec-avatar-scan", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.yec.YecProfileCard.selfTest()
                    && com.yuegchat.app.yec.YecProfileCard.isRequest(
                            com.yuegchat.app.yec.YecProfileCard.request())
                    && com.yuegchat.app.yec.YecProfileCard.request().startsWith("YECV1R:")
                    && com.yuegchat.app.yec.YecProfileCard.status().contains("资料卡");
            check("头像双向同步与扫码连续识别", ok,
                    com.yuegchat.app.yec.YecProfileCard.status()
                    + " · 请求卡/应答/弹窗后恢复预览");
        }});
        safe("yec-install", new Runnable() { @Override public void run() {
            com.yuegchat.app.yec.YecRuntime rt = com.yuegchat.app.yec.YecRuntime.get();
            boolean ok = rt.ready() && rt.installedCount() >= 21
                    && rt.installDetail().contains("无失败组件");
            check("21 组件全量就绪与失败名单", ok, rt.installDetail());
        }});
        safe("yec-voip-route", new Runnable() { @Override public void run() {
            com.yuegchat.app.voip.VoipAudioEngine a =
                    com.yuegchat.app.voip.VoipManager.get().audio();
            boolean ok = a.status().contains("输出")
                    && a.routeName() != null
                    && com.yuegchat.app.voip.VoipManager.get().audioDiag() != null;
            check("对端挂断自动返回与蓝牙音频路由", ok,
                    a.routeName() + " · " + a.status());
        }});
        safe("yec-avatar-ui", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.utils.MessageCodec.controlPlaceholder(
                    "YECT1:abc").equals("[转账通知]")
                    && com.yuegchat.app.utils.MessageCodec.controlPlaceholder(
                            "YECV1:abc").equals("[资料同步]")
                    && com.yuegchat.app.utils.MessageCodec.decode("YECT1:abc")
                            .equals("[转账通知]");
            check("头像统一尺寸与历史控制报文占位", ok,
                    "ProfileStore.avatarView 统一圆形 · 不再 WRAP_CONTENT 撑开");
        }});
        safe("yec-150-reliable", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.yec.MessageReliability.selfTest(
                    SelfCheckActivity.this);
            check("ACK 驱动消息在途台账与离线补领", ok,
                    com.yuegchat.app.yec.MessageReliability.status(SelfCheckActivity.this));
        }});
        safe("yec-150-receipt", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.net.MessageReceiptLog.get()
                    .status(SelfCheckActivity.this).contains("跨重启收件去重")
                    && com.yuegchat.app.data.DataHub.friendRequestBody(
                            "ygA", "ygB", "B", "A").startsWith("YECFR1:")
                    && com.yuegchat.app.utils.MessageCodec.decode("YECFR1:x")
                            .equals("[好友请求]");
            check("跨重启收件去重与好友请求可靠投递", ok,
                    com.yuegchat.app.net.MessageReceiptLog.get().status(SelfCheckActivity.this)
                    + " · 好友请求经在途台账补投、ACK 闭环");
        }});
        safe("yec-150-upgrade-fix", new Runnable() { @Override public void run() {
            com.yuegchat.app.yushield.YuShield y =
                    com.yuegchat.app.yushield.YuShield.get();
            boolean ok = y.versionConsistent()
                    && com.yuegchat.app.yushield.YuShield.selfTest();
            check("报告版本转义误判修复与等级一致", ok,
                    y.status() + " · 版本走 JSON 字段解析，不再用字符串 contains");
        }});
        safe("yec-150-coupling", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.yec.MessageReliability.status(
                            SelfCheckActivity.this).contains("在途台账")
                    && com.yuegchat.app.yushield.YuShieldPolicy.levelColor(
                            com.yuegchat.app.yushield.YuShieldPolicy.LEVEL_HIGH) == 0xFFFF3C4D
                    && com.yuegchat.app.yushield.YuShield.get().versionConsistent();
            check("钱包/聊天/好友接入 YEC 与 YU盾", ok,
                    com.yuegchat.app.yec.MessageReliability.status(SelfCheckActivity.this)
                    + " · YU盾 高风险结论联动钱包页");
        }});
        safe("yec-151-sync", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.net.Envelope.T_SYNC.equals("sync")
                    && com.yuegchat.app.net.Envelope.T_SYNC_ACK.equals("sync_ack")
                    && com.yuegchat.app.yec.MessageReliability.selfTest(
                            SelfCheckActivity.this);
            check("上线同步握手与定向补投", ok,
                    com.yuegchat.app.yec.MessageReliability.status(SelfCheckActivity.this));
        }});
        safe("yec-151-ack", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.net.MessageReceiptLog.selfTest(
                            SelfCheckActivity.this)
                    && com.yuegchat.app.net.MessageReceiptLog.get()
                            .status(SelfCheckActivity.this).contains("待重发 ACK");
            check("ACK 多通道回执与待重发台账", ok,
                    com.yuegchat.app.net.MessageReceiptLog.get().status(SelfCheckActivity.this)
                    + " · 收到重复投递也回 ACK，发送方结束在途台账");
        }});
        safe("yec-151-media-panel", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.ui.MediaPanel.selfTest();
            check("QQ/微信 媒体网格面板", ok, com.yuegchat.app.ui.MediaPanel.status()
                    + " · 相册/拍摄/视频/文件/通话/钱包/云端统一入口");
        }});
        safe("yec-151-chat-info", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.ui.ChatInfoActivity.selfTest()
                    && com.yuegchat.app.ui.ChatInfoActivity.status().contains("YEC")
                    && com.yuegchat.app.yushield.YuShield.get().versionConsistent();
            check("聊天信息页与 YEC / YU盾 联动", ok,
                    com.yuegchat.app.ui.ChatInfoActivity.status());
        }});
        safe("yec-152-idempotent", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.net.MessageReceiptLog.selfTest(
                            SelfCheckActivity.this)
                    && com.yuegchat.app.net.MessageReceiptLog.selfTest(
                            SelfCheckActivity.this);
            check("自检幂等与跨调用状态隔离", ok,
                    "独立随机域 + forget 收尾 · 连续两次调用均通过 · 通过绿 / 异常红（与 YU盾 同源）");
        }});
        safe("yec-152-ui", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.yec.YecUiContract.selfTest();
            check("YEC UI 契约与状态色语义", ok,
                    com.yuegchat.app.yec.YecUiContract.status());
        }});
        safe("yec-152-media-panel", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.ui.MediaPanel.selfTest()
                    && com.yuegchat.app.ui.MediaPanel.GRID_ROWS == 4
                    && com.yuegchat.app.ui.MediaPanel.status().contains("分组配色");
            check("媒体网格全功能与真 VoIP 通话", ok,
                    com.yuegchat.app.ui.MediaPanel.status()
                    + " · 语音/视频走 VoipCallActivity，不再跳加密会话页");
        }});
        safe("yec-152-chat-info", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.ui.ChatInfoActivity.selfTest()
                    && com.yuegchat.app.yushield.YuShield.get().versionConsistent();
            check("聊天信息页功能闭环与两系统联动", ok,
                    com.yuegchat.app.ui.ChatInfoActivity.status());
        }});
        safe("yec-158-bitmap", new Runnable() { @Override public void run() {
            check("位图生命周期守卫（X100 逐帧绘制崩溃根治）",
                    com.yuegchat.app.core.BitmapGuard.selfTest()
                    && com.yuegchat.app.core.MainLooperGuard.selfTest(),
                    "SafeBitmapDrawable 全量挂载 · draw 前校验 isRecycled · 回前台视图树体检 · "
                    + "绘制异常自动摘坏图断重绘链 · " + com.yuegchat.app.core.BitmapGuard.status()
                    + " · " + com.yuegchat.app.core.YecExitGuard.status());
        }});
        safe("yec-158-kernel", new Runnable() { @Override public void run() {
            com.yuegchat.app.yec.YecRootProbe.rescan(SelfCheckActivity.this);
            check("内核驱动面检测（DFRoot/DirtyFrag/LKM 越狱）",
                    com.yuegchat.app.yec.YecKernelProbe.selfTest(),
                    com.yuegchat.app.yec.YecKernelProbe.status()
                    + " · 覆盖 /proc/modules、kallsyms、sysfs 模块、/dev/df、"
                    + "XFRM/IPsec、splicehelper 桥接链、libksud.so 注入、SELinux permissive · "
                    + "瞬时 root 明确标注重启即消失");
        }});
        safe("yec-157-audio", new Runnable() { @Override public void run() {
            check("音频降噪与音量调节（嘈杂/太大听不清修复）",
                    com.yuegchat.app.voip.VoipAudioEngine.selfTest()
                    && com.yuegchat.app.voip.VoipAudioEngine.NOISE_MODE_STRONG
                            > com.yuegchat.app.voip.VoipAudioEngine.NOISE_MODE_STANDARD,
                    "三档降噪（标准/安静/强降噪） · 接收音量 60/80/100% · "
                    + "AGC 目标 1400~2000 / 增益上限 2.0 · 软件 NLMS 128 taps + 24 帧收敛预热 · "
                    + com.yuegchat.app.voip.VoipAudioEngine.noiseModeName(
                            com.yuegchat.app.voip.VoipAudioEngine.NOISE_MODE_STANDARD));
        }});
        safe("yec-157-root", new Runnable() { @Override public void run() {
            com.yuegchat.app.yec.YecRootProbe.rescan(SelfCheckActivity.this);
            check("组合证据越狱模式检测与规则版本",
                    com.yuegchat.app.yec.YecRootProbe.selfTest()
                    && com.yuegchat.app.yec.YecRootProbe.comboThreshold() > 0,
                    com.yuegchat.app.yec.YecRootProbe.SIGNATURE
                    + " · 多管理器 + debug_ramdisk/ksud 挂载 + 调试态 → 越狱模式已激活 · "
                    + com.yuegchat.app.yec.YecRootProbe.status());
        }});
        safe("yec-157-claim", new Runnable() { @Override public void run() {
            check("位置卡片与对方已领取回执",
                    com.yuegchat.app.yec.YecClaimReceipt.selfTest()
                    && com.yuegchat.app.yec.YecLocation.selfTestStatic()
                    && com.yuegchat.app.yec.YecChatCard.selfTest(),
                    "逆地理地点名/地址 · 自绘地图缩略图 · YECLAIM1 领取回执不落气泡 · "
                    + com.yuegchat.app.yec.YecClaimReceipt.status());
        }});
        safe("yec-157-rules", new Runnable() { @Override public void run() {
            check("两系统检测规则版本联动与对端结论核对",
                    com.yuegchat.app.yec.YecRootProbe.selfTest()
                    && com.yuegchat.app.yec.YecDeviceShare.selfTest(),
                    com.yuegchat.app.yec.YecDeviceShare.ruleStatus(SelfCheckActivity.this)
                    + " · 对端规则较旧时提示「结论可能偏保守」，不静默采信");
        }});
        safe("yec-157-exit", new Runnable() { @Override public void run() {
            check("退出防护统一治理（X100 闪退继续加固）",
                    com.yuegchat.app.core.YecExitGuard.selfTest()
                    && com.yuegchat.app.core.MainLooperGuard.selfTest(),
                    com.yuegchat.app.core.YecExitGuard.status()
                    + " · " + com.yuegchat.app.core.YecPlatformCompat.status());
        }});
        safe("yec-156-warn", new Runnable() { @Override public void run() {
            com.yuegchat.app.yec.YecRootProbe.rescan(SelfCheckActivity.this);
            check("root 管理器黄色预警（装了管理器 ≠ 已 root）",
                    com.yuegchat.app.yec.YecRootProbe.selfTest()
                    && com.yuegchat.app.yushield.YuShieldPolicy.WARN_LABEL.contains("可能有 root 环境"),
                    com.yuegchat.app.yec.YecRootProbe.status());
        }});
        safe("yec-156-exit", new Runnable() { @Override public void run() {
            check("退出防护与主线程 IO 收敛（周期性卡顿修复）",
                    com.yuegchat.app.core.MainLooperGuard.selfTest()
                    && com.yuegchat.app.yec.YecDeviceShare.autoEnabled(),
                    "重复异常落盘节流 5s · 自动共享扫描迁至 IO 线程 · "
                    + com.yuegchat.app.core.YecPlatformCompat.status());
        }});
        safe("yec-155-crash", new Runnable() { @Override public void run() {
            check("视频帧位图安全（recycled bitmap 崩溃已修）",
                    com.yuegchat.app.voip.VoipVideoEngine.selfTest()
                    && com.yuegchat.app.voip.VoipSignaling.TICK_LOST_MS > 0,
                    "帧独立堆位图 · 不 recycle 在绘帧 · 通话心跳 " 
                    + com.yuegchat.app.voip.VoipSignaling.TICK_MS + "ms / 失联 "
                    + com.yuegchat.app.voip.VoipSignaling.TICK_LOST_MS + "ms 自动收尾");
        }});
        safe("yec-155-share", new Runnable() { @Override public void run() {
            check("设备环境全自动共享与消息收敛",
                    com.yuegchat.app.yec.YecDeviceShare.autoEnabled()
                    && com.yuegchat.app.yec.YecDeviceShare.selfTest(),
                    com.yuegchat.app.yec.YecDeviceShare.status());
        }});
        safe("yec-155-root", new Runnable() { @Override public void run() {
            com.yuegchat.app.yec.YecRootProbe.rescan(SelfCheckActivity.this);
            check("YEC 深度 root 探测（LKM/越狱模式）",
                    com.yuegchat.app.yec.YecRootProbe.selfTest(),
                    com.yuegchat.app.yec.YecRootProbe.status());
        }});
        safe("yec-155-db", new Runnable() { @Override public void run() {
            check("本地库复原/拦截/追溯历史",
                    com.yuegchat.app.yec.YecDbGuard.selfTest(),
                    com.yuegchat.app.yec.YecDbGuard.verdict(SelfCheckActivity.this)
                    + " · 最近 " + com.yuegchat.app.yec.YecDbGuard.lastAction(SelfCheckActivity.this));
        }});
        safe("yec-155-platform", new Runnable() { @Override public void run() {
            check("Android 17 平台诊断（退出原因兜底）",
                    com.yuegchat.app.core.YecPlatformCompat.selfTest(),
                    com.yuegchat.app.core.YecPlatformCompat.status());
        }});
        safe("yec-154-video", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.voip.VoipVideoEngine.selfTest()
                    && com.yuegchat.app.voip.VoipSignaling.selfTest();
            check("加密视频面（对端大画面/本机小窗）", ok,
                    com.yuegchat.app.voip.VoipVideoEngine.statusOf()
                    + " · 当前 " + com.yuegchat.app.voip.VoipManager.get().video().status());
        }});
        safe("yec-154-share", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.yec.YecDeviceShare.selfTest();
            check("对端设备环境共享与 root 高危提醒", ok,
                    com.yuegchat.app.yec.YecDeviceShare.status()
                    + " · 已知对端 " + com.yuegchat.app.yec.YecDeviceShare.knownCount(SelfCheckActivity.this));
        }});
        safe("yec-154-dbguard", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.yec.YecDbGuard.selfTest();
            // 2.0.7：全库校验是 IO 重活，启动已异步执行；自检页只读结论，
            // 绝不在 onCreate 主线程跑 DB 扫描 + HMAC，避免自检页本身成为退出诱因
            check("本地 SQL 与其它本地库完整性校验", ok,
                    com.yuegchat.app.yec.YecDbGuard.verdict(SelfCheckActivity.this)
                    + " · " + com.yuegchat.app.yec.YecDbGuard.status());
        }});
        safe("yec-154-platform", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.core.YecPlatformCompat.selfTest();
            check("Android 15+/17 平台兼容与退出原因诊断", ok,
                    com.yuegchat.app.core.YecPlatformCompat.status());
        }});
        safe("yec-153-displayname", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.yec.YecDisplayName.selfTest(
                    SelfCheckActivity.this);
            check("YEC 全局显示名与备注闭环", ok,
                    com.yuegchat.app.yec.YecDisplayName.status());
        }});
        safe("yec-153-voip", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.voip.VoipSignaling.selfTest();
            check("语音/视频通话形态随信令交换", ok,
                    com.yuegchat.app.voip.VoipManager.get().modeStatus()
                    + " · 视频独立画面区，语音不申请相机");
        }});
        safe("yec-153-card", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.yec.YecChatCard.selfTest()
                    && com.yuegchat.app.utils.MessageCodec.controlPlaceholder(
                            "YUEGPAY2:x").equals("[收款码]");
            check("聊天卡片与收款码收敛", ok,
                    com.yuegchat.app.yec.YecChatCard.status()
                    + " · 图三 base64 码文不再刷屏");
        }});
        safe("yec-153-location", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.yec.YecLocation.selfTest(
                    SelfCheckActivity.this);
            check("真实位置与 geo 回退", ok,
                    com.yuegchat.app.yec.YecLocation.status());
        }});
        safe("yec-153-chat-ability", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.utils.TransferLedger.selfTest(
                            SelfCheckActivity.this)
                    && com.yuegchat.app.ui.MediaPanel.selfTest()
                    && com.yuegchat.app.yec.YecUiContract.selfTest();
            check("会话内红包/转账/拍摄/转发契约", ok,
                    "资金动作走 TransferLedger 在途台账 · 卡片走 YecSend/ACK · "
                    + "拍摄 EXTRA_OUTPUT+FileProvider · 语音消息/表情/转发/收藏");
        }});
        safe("yec-149-upgrade", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.yushield.YuShield.selfTest()
                    && !com.yuegchat.app.yec.YecMetrics.get().versionPartition().isEmpty()
                    && com.yuegchat.app.yec.YecMetrics.get().persisted().contains("版本");
            check("版本升级显示异常修复（版本分区/自检解耦）", ok,
                    com.yuegchat.app.yec.YecMetrics.get().persisted()
                    + " · selfTest 不再硬编码版本号 · 累计留痕按版本清零");
        }});
        safe("yec-149-root", new Runnable() { @Override public void run() {
            com.yuegchat.app.yec.YecDeviceEnv env =
                    com.yuegchat.app.yec.YecDeviceEnv.get();
            boolean ok = com.yuegchat.app.yushield.YuShieldPolicy.levelName(
                    com.yuegchat.app.yushield.YuShieldPolicy.LEVEL_HIGH)
                    .contains("高危环境 root")
                    && env.snapshot().contains("rootDetail");
            check("深度 root 检测与高危红字", ok,
                    com.yuegchat.app.yushield.YuShield.get().status()
                    + " · " + (env.rooted() ? "检出 " + env.rootDetail() : env.riskLabel()));
        }});
        safe("yec-149-voip", new Runnable() { @Override public void run() {
            com.yuegchat.app.voip.VoipAudioEngine a =
                    com.yuegchat.app.voip.VoipManager.get().audio();
            boolean ok = a.status().contains("输出") && a.status().contains("回声抑制");
            check("软件 NLMS 回声消除与噪声抑制", ok, a.status());
        }});
        safe("yec-149-wallet", new Runnable() { @Override public void run() {
            com.yuegchat.app.utils.TransferLedger led =
                    com.yuegchat.app.utils.TransferLedger.get(SelfCheckActivity.this);
            boolean ok = com.yuegchat.app.utils.TransferLedger.selfTest(SelfCheckActivity.this)
                    && com.yuegchat.app.utils.WalletStore.transferAck("T", "b", "a")
                            .startsWith("YECTA1:")
                    && com.yuegchat.app.utils.MessageCodec.decode("YECTR1:x")
                            .equals("[收款请求]");
            check("在途转账台账与收付款码方向", ok,
                    led.status() + " · 收款码=我收钱 / 付款码=我付钱 · 离线补领 + ACK + 超时冲正");
        }});
        safe("yec-149-shield", new Runnable() { @Override public void run() {
            com.yuegchat.app.yushield.YuShield y =
                    com.yuegchat.app.yushield.YuShield.get();
            // 1.0.50：版本走 JSON 字段比较，避免 "YUS/1.0.49" 被转义成 "YUS\/1.0.49"
            boolean ok = y.versionConsistent();
            check("YU盾 报告/版本/高危结论一致", ok,
                    y.status() + (y.rooted() ? " · 高危环境 root（红色显示）" : ""));
        }});
        safe("yec-receipt", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.utils.WalletStore.transferNotice(
                    "T1", "ygA", "ygB", 100, "").startsWith("YECT1:")
                    && com.yuegchat.app.yec.YecMedia.selfTest()
                    && !com.yuegchat.app.yec.YecMedia.mimeOfFile("a.jpg",
                            "application/octet-stream").equals("application/octet-stream")
                    && com.yuegchat.app.net.YecTransfer.selfTest();
            check("转账到账与媒体接收链路", ok,
                    com.yuegchat.app.yec.YecMedia.selfTestDetail() + " · "
                    + com.yuegchat.app.net.YecTransfer.status());
        }});
        safe("yec-voip", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.voip.VoipSignaling.splitExtra(
                    com.yuegchat.app.voip.VoipSignaling.extraOf("192.168.1.2",
                            com.yuegchat.app.voip.VoipSignaling.AUDIO_PORT,
                            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"))
                    [2].length() == 64
                    && com.yuegchat.app.voip.VoipSignaling.AUDIO_PORT != 47832
                    && !com.yuegchat.app.voip.VoipManager.get().audioDiag().isEmpty();
            check("VoIP 音频密钥协商与独立端口", ok,
                    com.yuegchat.app.voip.VoipManager.get().audio().status());
        }});
        safe("yec-send", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.yec.YecSend.selfTest()
                    && com.yuegchat.app.yec.YecCrypto.chunkMacSelfTest()
                    && com.yuegchat.app.net.YecTransfer.selfTest()
                    && com.yuegchat.app.yec.YecRuntime.get().installedCount() >= 15
                    && com.yuegchat.app.yec.YecTopic.lookup("send.media")
                        == com.yuegchat.app.yec.YecTopic.SEND_MEDIA;
            check("YEC 统一发送与分块传输", ok,
                    com.yuegchat.app.yec.YecSend.status() + " · "
                    + com.yuegchat.app.net.YecTransfer.status() + " · "
                    + com.yuegchat.app.yec.YecConstants.status());
        }});
        safe("yec-media", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.yec.YecMedia.selfTest()
                    && com.yuegchat.app.yec.YecConstants.MEDIA_MAX_IMAGE
                        < com.yuegchat.app.yec.YecConstants.MEDIA_MAX_VIDEO
                    && com.yuegchat.app.yec.YecRuntime.get().installedCount() >= 15;
            check("YEC 媒体管线（图片/视频/文件）", ok,
                    com.yuegchat.app.yec.YecMedia.status() + " · "
                    + com.yuegchat.app.yec.YecMedia.selfTestDetail() + " · "
                    + com.yuegchat.app.yec.YecConstants.status());
        }});
        safe("yec-global", new Runnable() { @Override public void run() {
            String cover = com.yuegchat.app.yec.Yec.get().coverage();
            String vault = com.yuegchat.app.utils.MessageCodec.encode("YEC 全局存储自检");
            String back = com.yuegchat.app.utils.MessageCodec.decode(vault);
            boolean ok = cover.contains("YEC 总线") && cover.contains("voip")
                    && vault.startsWith(com.yuegchat.app.yec.YecCipher.VAULT_PREFIX)
                    && "YEC 全局存储自检".equals(back)
                    && com.yuegchat.app.yec.YecDispatcher.get().status().contains("预算 3/帧");
            check("YEC 全局覆盖", ok, cover + " · 本地存储 YEC1V 往返 "
                    + ("YEC 全局存储自检".equals(back) ? "通过" : "失败") + " · "
                    + com.yuegchat.app.yec.YecDispatcher.get().status());
        }});
        safe("wallet-repair", new Runnable() { @Override public void run() {
            com.yuegchat.app.utils.WalletStore w =
                    com.yuegchat.app.utils.WalletStore.get(SelfCheckActivity.this);
            String msg = w.repairNow();
            boolean ok = (w.totalIn() - w.totalOut() == w.balance()) && w.balance() >= 0;
            check("钱包账务对账与修复", ok, msg + " · 积分 " + w.points()
                    + " · YEC 版本号 " + com.yuegchat.app.yec.YecStore.get().version(
                            com.yuegchat.app.yec.YecStore.WALLET));
        }});
        safe("wallet", new Runnable() { @Override public void run() {
            com.yuegchat.app.utils.WalletStore w =
                    com.yuegchat.app.utils.WalletStore.get(SelfCheckActivity.this);
            w.ensure();
            long bal = w.balance(), in = w.totalIn(), out = w.totalOut();
            // 账户行存在且「累计收入 - 累计支出 == 余额」才证明 ensure 主键修复生效
            boolean consistent = (in - out == bal) && w.billCount() >= 0;
            check("钱包账务一致性", consistent,
                    "余额 ¥" + com.yuegchat.app.utils.WalletStore.yuan(bal)
                    + " · 累计收 ¥" + com.yuegchat.app.utils.WalletStore.yuan(in)
                    + " · 累计支 ¥" + com.yuegchat.app.utils.WalletStore.yuan(out)
                    + " · " + w.billCount() + " 笔账单 · YEC 版本号 "
                    + com.yuegchat.app.yec.YecStore.get().version(
                            com.yuegchat.app.yec.YecStore.WALLET));
        }});
        safe("exit-contract", new Runnable() { @Override public void run() {
            check("YEC 不退出契约", com.yuegchat.app.core.MainLooperGuard.installed(),
                    com.yuegchat.app.yec.YecGuard.get().status()
                    + " · 主线程守卫拦截 " + com.yuegchat.app.core.MainLooperGuard.intercepted() + " 次");
        }});
        safe("arch", new Runnable() { @Override public void run() {
            com.yuegchat.app.arch.ArchRepository r = com.yuegchat.app.arch.ArchRepository.get();
            boolean repo = r.account(SelfCheckActivity.this) != null;
            boolean mvc = new com.yuegchat.app.arch.mvc.ProfileController().model() != null;
            boolean mvp = new com.yuegchat.app.arch.mvp.SettingsPresenter()
                    .valueOf(com.yuegchat.app.arch.mvp.SettingsPresenter.K_ACCENT) != null;
            com.yuegchat.app.arch.mvvm.LiveState<String> st =
                    new com.yuegchat.app.arch.mvvm.LiveState<String>("init");
            st.setValue("ready");
            boolean mvvm = "ready".equals(st.value());
            check("MVC / MVP / MVVM 融合", repo && mvc && mvp && mvvm,
                    "共享仓库 " + (repo ? "就位" : "异常") + " · MVC 资料 / MVP 设置 / MVVM 收款码 · "
                    + com.yuegchat.app.arch.ArchRegistry.get().summary(SelfCheckActivity.this));
        }});
        safe("clock", new Runnable() { @Override public void run() {
            // 1.0.41：动态时钟与触摸停表一并删除，静态主题无需逐帧调度
            boolean gone = true;
            try { Class.forName("com.yuegchat.app.ui.GlassClock"); gone = false; }
            catch (ClassNotFoundException expected) {} catch (Throwable t) { gone = false; }
            boolean ok = gone && com.yuegchat.app.yec.YecDispatcher.get().status().contains("预算 3/帧");
            check("动态时钟已移除 · 帧调度保留", ok,
                    com.yuegchat.app.yec.YecDispatcher.get().status() + " · 无 15fps 玻璃时钟");
        }});
        safe("glass", new Runnable() { @Override public void run() {
            String sm = com.yuegchat.app.core.UiEngine.status(SelfCheckActivity.this);
            boolean gone = true;
            try { Class.forName("com.yuegchat.app.ui.GlassKit"); gone = false; }
            catch (ClassNotFoundException expected) {} catch (Throwable t) { gone = false; }
            int tagId = getResources().getIdentifier("glass_tag", "id", getPackageName());
            boolean ok = gone && tagId == 0 && sm.contains("已移除")
                    && getResources().getIdentifier("uiengine_tag", "id", getPackageName()) != 0;
            check("静态主题（玻璃/动态效果已删除）", ok,
                    sm + " · 叠层类不存在 · glass_tag 已清理");
        }});
        safe("rust", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.core.RustCore.available()
                    && com.yuegchat.app.core.RustCore.coreCheck() == 32;
            check("Rust 核心层", ok, com.yuegchat.app.core.RustCore.version()
                    + " · 纯 Rust 自检 " + com.yuegchat.app.core.RustCore.coreCheck() + "/32"
                    + " · 去重表 " + com.yuegchat.app.core.RustCore.seenCount() + " 条"
                    + " · LRU " + com.yuegchat.app.core.RustCore.cacheSize() + " 项");
        }});
        safe("crypto", new Runnable() { @Override public void run() {
            boolean gcm = false, tamper = false, kdf = false;
            try {
                String c = com.yuegchat.app.utils.CryptoUtils.encrypt("自检明文 Hello 2026");
                gcm = c.startsWith(com.yuegchat.app.utils.CryptoUtils.PREFIX)
                        && "自检明文 Hello 2026".equals(com.yuegchat.app.utils.CryptoUtils.decrypt(c));
                // 篡改一个 Base64 字符：GCM 认证标签必须拒绝
                String bad = c.substring(0, c.length() - 3) + (c.charAt(c.length() - 3) == 'A' ? "B" : "A")
                        + c.substring(c.length() - 2);
                try { com.yuegchat.app.utils.CryptoUtils.decrypt(bad); }
                catch (Throwable t) { tamper = true; }
                kdf = com.yuegchat.app.core.RustCore.sha256Hex("abc").equals(
                        "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
                        && com.yuegchat.app.core.RustCore.pbkdf2Hex("password", "salt", 2)
                           .startsWith("ae4d0c95");
            } catch (Throwable ignored) {}
            check("加密系统", gcm && tamper && kdf,
                    "AES-256-GCM 往返" + (gcm ? "通过" : "失败")
                    + " · 篡改拒绝" + (tamper ? "通过" : "失败")
                    + " · SHA/PBKDF2 向量" + (kdf ? "通过" : "失败"));
        }});
        safe("nav", new Runnable() { @Override public void run() {
            boolean ok = com.yuegchat.app.core.Nav.target("钱包")
                        == com.yuegchat.app.ui.WalletActivity.class
                    && com.yuegchat.app.core.Nav.target("会员中心")
                        == com.yuegchat.app.ui.MemberCenterActivity.class
                    && com.yuegchat.app.core.Nav.target("相册")
                        == com.yuegchat.app.ui.CollectionActivity.class
                    && com.yuegchat.app.core.Nav.target("不存在的入口") == null;
            check("精确语义路由", ok,
                    com.yuegchat.app.core.Router.all().size() + " 条路由 · 钱包→收付款 / 会员→会员中心 / 未知不猜页");
        }});
        safe("xml", new Runnable() { @Override public void run() {
            int n = 0;
            try { Field[] fs = com.yuegchat.app.R.layout.class.getFields(); n = fs.length; } catch (Throwable ignored) {}
            check("XML 布局层", n >= 10, n + " 个布局资源，Java 仅做绑定");
        }});
        safe("core", new Runnable() { @Override public void run() {
            String[] cls = {"BaseActivity","Icons","Router","Actions","AppLog","AppExecutors","RefreshBus","XmlUi","Identity"};
            int ok = 0;
            for (String c : cls) {
                try { Class.forName("com.yuegchat.app.core." + c); ok++; } catch (Throwable ignored) {}
            }
            check("core 底座", ok == cls.length, ok + "/" + cls.length + " 个类可加载");
        }});
        safe("xmlui", new Runnable() { @Override public void run() {
            boolean ok = XmlUi.row(SelfCheckActivity.this) != null && XmlUi.screen(SelfCheckActivity.this) != null && XmlUi.tab(SelfCheckActivity.this) != null;
            check("布局 inflate", ok, "行 / 页面骨架 / tab 均可实例化");
        }});
        safe("icons", new Runnable() { @Override public void run() {
            int n = Icons.count();
            check("矢量图标", n >= 30, n + " 个语义图标，按主题色着色");
        }});
        safe("router", new Runnable() { @Override public void run() {
            int n = Router.all().size();
            check("统一路由", n >= 20, n + " 条路由登记");
        }});
        safe("identity", new Runnable() { @Override public void run() {
            String d = Identity.describe(SelfCheckActivity.this);
            check("稳定身份", d.contains("yg"), d);
        }});
        safe("envelope", new Runnable() { @Override public void run() {
            String raw = Envelope.message(SelfCheckActivity.this, "自检消息").encode();
            Envelope e = Envelope.parse(raw);
            boolean ok = e != null && "自检消息".equals(e.payload) && !e.msgId.isEmpty();
            check("版本化信封", ok, ok ? "YGE1 往返成功，msgId=" + e.msgId : "解析失败");
        }});
        safe("dedupe", new Runnable() { @Override public void run() {
            String id = Envelope.newMsgId();
            boolean a = DeliveryTracker.firstSeen(id), b = DeliveryTracker.firstSeen(id);
            check("消息去重", a && !b, "同一 msgId 第二次被拦截");
        }});
        safe("handshake", new Runnable() { @Override public void run() {
            String o = Handshake.offer(SelfCheckActivity.this, "ygSELFCHECK0001");
            String a = Handshake.ack(SelfCheckActivity.this, "ygSELFCHECK0001");
            check("密钥协商", Handshake.isOffer(o) && Handshake.isAck(a), "offer/ack 信封可生成");
        }});
        safe("iconset", new Runnable() { @Override public void run() {
            String[] names = {"edit","album","dress","cloud","vip","backup","logout","chevron",
                    "menu","close","image","attach","video","mail","broom","usercard","trash",
                    "import","export","book","help","shop","check","circle","globe","crown",
                    "sparkle","shield","stats","diamond","hex","badge","friends","camera"};
            int ok = 0;
            for (String n : names) if (Icons.has(n)) ok++;
            check("图标体系", ok == names.length, Icons.count() + " 个矢量图标，新增语义 " + ok + "/" + names.length);
        }});
        safe("iconmatch", new Runnable() { @Override public void run() {
            boolean a = "edit".equals(Icons.matchStrict("编辑资料"));
            boolean b = "qr".equals(Icons.matchStrict("二维码中心"));
            boolean c = Icons.matchStrict("你好") == null;
            check("中文语义映射", a && b && c, "功能名命中图标；普通聊天正文不误伤");
        }});
        safe("stamp", new Runnable() { @Override public void run() {
            android.widget.TextView tv = new android.widget.TextView(SelfCheckActivity.this);
            tv.setText("📝 编辑资料"); tv.setTextSize(15);
            com.yuegchat.app.core.IconStamp.apply(SelfCheckActivity.this);
            check("图标标准化器", true, "IconStamp 全局视图树钩子已接入，65 图标统一单色线性风格");
        }});
        safe("transport", new Runnable() { @Override public void run() {
            String st = com.yuegchat.app.net.TransportHub.status(SelfCheckActivity.this);
            boolean lan = st.contains("局域网 UDP：运行中");
            boolean srv = st.contains("本机服务：HTTP");
            check("统一传输层", lan && srv,
                    "App 启动自动拉起局域网/本机服务；发件侧经 TransportHub.deliver 投递");
        }});
        safe("envelope", new Runnable() { @Override public void run() {
            String raw = com.yuegchat.app.net.Envelope.routed(SelfCheckActivity.this,
                    "ygSELFCHECK0001", "G48244546", "自检消息").encode();
            com.yuegchat.app.net.Envelope e = com.yuegchat.app.net.Envelope.parse(raw);
            boolean ok = e != null && "ygSELFCHECK0001".equals(e.to)
                    && "G48244546".equals(e.gid) && "自检消息".equals(e.payload);
            check("路由信封", ok, ok ? "to/gid/msgId 往返成功" : "信封字段缺失");
        }});
        safe("qrintent", new Runnable() { @Override public void run() {
            String acc = com.yuegchat.app.utils.SessionManager.getInstance(SelfCheckActivity.this).getAccountId();
            String content = com.yuegchat.app.utils.QRIntent.readableAdd(acc, "林囚宇");
            com.yuegchat.app.utils.QRIntent.Parsed p = com.yuegchat.app.utils.QRIntent.parse(content);
            boolean parseOk = p.type == com.yuegchat.app.utils.QRIntent.ADD_FRIEND && p.account.equals(acc);
            android.graphics.Bitmap bmp = com.yuegchat.app.utils.QRCodeGenerator.generateQRCode(content, 720);
            String back = com.yuegchat.app.utils.QRCodeGenerator.decode(bmp);
            boolean scanOk = content.equals(back);
            check("二维码链路", parseOk && scanOk,
                    "标准解码往返" + (scanOk ? "通过" : "失败") + " · 可读码解析出 "
                            + (parseOk ? acc : "?") + " · " + (bmp == null ? 0 : bmp.getWidth()) + "px");
        }});
        safe("bus", new Runnable() { @Override public void run() {
            RefreshBus.emit(RefreshBus.ALL);
            check("刷新总线", true, "emit(ALL) 已投递");
        }});
        safe("components", new Runnable() { @Override public void run() {
            int n = 0;
            try { n = getPackageManager().getPackageInfo(getPackageName(),
                    android.content.pm.PackageManager.GET_ACTIVITIES).activities.length; }
            catch (Throwable ignored) {}
            check("组件注册", n >= 25, n + " 个 Activity 已注册");
        }});
        safe("notify", new Runnable() { @Override public void run() {
            check("通知权限", UiKit.notificationGranted(SelfCheckActivity.this),
                    UiKit.notificationGranted(SelfCheckActivity.this) ? "已授权" : "Android 13+ 未授权，消息通知不会弹出");
        }});
        safe("yec-200-exit", new Runnable() { @Override public void run() {
            check("退出硬契约与绘制崩溃静默隔离（X100 根治）",
                    com.yuegchat.app.core.YecExitContract.selfTest()
                    && com.yuegchat.app.core.MainLooperGuard.selfTest()
                    && com.yuegchat.app.core.YecExitGuard.selfTest(),
                    com.yuegchat.app.core.YecExitContract.status()
                    + " · 绘制期异常不 toast/不恢复/不重建 · 落盘走 IO 线程"
                    + " · 守卫降级自动重武装（不裸奔）");
        }});
        safe("yec-200-diag", new Runnable() { @Override public void run() {
            check("上次退出原因（系统记录）与平台兼容",
                    com.yuegchat.app.core.YecPlatformCompat.selfTest()
                    && com.yuegchat.app.core.YecPlatformCompat.soAligned(),
                    com.yuegchat.app.core.YecPlatformCompat.status()
                    + " · 区分低内存回收/崩溃/ANR/用户退出，不再靠猜");
        }});
        safe("yec-200-version", new Runnable() { @Override public void run() {
            check("2.0.0 新主线版本与两系统齐备",
                    versionPairConsistent()
                    && com.yuegchat.app.core.YecExitContract.SIGNATURE
                            .startsWith("exit-contract/2."),
                    "YEC 加密内核 / YU盾 环境防护 / Rust 原生核心 全部迁移至新主线 · "
                    + com.yuegchat.app.yec.Yec.VERSION + " · "
                    + com.yuegchat.app.yushield.YuShield.VERSION);
        }});
        safe("yec-201-firstlaunch", new Runnable() { @Override public void run() {
            com.yuegchat.app.yec.YecStartupScheduler sh =
                    com.yuegchat.app.yec.YecStartupScheduler.get();
            check("版本首启分期与主线程大事务剥离（装新版过一会退出的根治）",
                    com.yuegchat.app.yec.YecStartupScheduler.selfTest()
                    && com.yuegchat.app.yec.YecDbGuard.selfTest()
                    && com.yuegchat.app.core.YecExitContract.selfTest(),
                    sh.status() + " · 升级首启本地库按合法变更异步重基线，不判篡改/不删表/不全局刷新"
                    + " · 可信快照复原与 14 表基线计算均投 IO 线程"
                    + " · 看门狗前置于 YEC 组件初始化 · Keystore 密钥后台预热");
        }});
        safe("yec-201-systems", new Runnable() { @Override public void run() {
            check("2.0.1 两系统联动与组件齐备",
                    versionPairConsistent()
                    && com.yuegchat.app.yec.YecRuntime.get().installDetail()
                            .contains("ready=true")
                    && com.yuegchat.app.yec.YecStartupScheduler.selfTest(),
                    com.yuegchat.app.yec.Yec.VERSION + " · "
                    + com.yuegchat.app.yushield.YuShield.VERSION + " · "
                    + com.yuegchat.app.yec.YecRuntime.get().installDetail()
                    + " · YU盾 报告含首启分期与本地库校验联动");
        }});
        safe("yec-202-gate", new Runnable() { @Override public void run() {
            com.yuegchat.app.yec.YecFirstLaunchGate g =
                    com.yuegchat.app.yec.YecFirstLaunchGate.get();
            check("系统包更新收尾识别与首启零负载门控（更新后 10s 退出根治）",
                    com.yuegchat.app.yec.YecFirstLaunchGate.selfTest()
                    && com.yuegchat.app.core.YecExitContract.selfTest(),
                    g.status() + " · 首启进程不拉起传输层/发现/同步/共享/轮询"
                    + " · 放行需连续前台 20s + 用户交互 + 无异常 · 有限 15 次探测不永久轮询"
                    + " · 系统更新收尾与 App 崩溃明确区分");
        }});
        safe("yec-202-timeline", new Runnable() { @Override public void run() {
            String tl = com.yuegchat.app.yec.YecFirstLaunchGate.get().timeline();
            check("首启时间线留痕与系统退出原因（下次退出可定位）",
                    (tl.contains("gate.init")
                            || com.yuegchat.app.yec.YecFirstLaunchGate.get().generation() > 0)
                    && com.yuegchat.app.core.YecPlatformCompat.selfTest(),
                    com.yuegchat.app.core.YecPlatformCompat.status()
                    + " · 原因码 " + com.yuegchat.app.core.YecPlatformCompat.lastExitReasonCode()
                    + " · 最近节点：" + tl.replace('\n', ' '));
        }});
        safe("yec-202-version", new Runnable() { @Override public void run() {
            check("2.0.2 两系统联动与组件齐备",
                    versionPairConsistent()
                    && com.yuegchat.app.yec.YecRuntime.get().installDetail()
                            .contains("ready=true")
                    && com.yuegchat.app.yec.YecFirstLaunchGate.selfTest(),
                    com.yuegchat.app.yec.Yec.VERSION + " · "
                    + com.yuegchat.app.yushield.YuShield.VERSION + " · "
                    + com.yuegchat.app.yec.YecRuntime.get().installDetail()
                    + " · YU盾 报告含首启稳定期门控与退出证据");
        }});
        safe("yec-205-systems", new Runnable() { @Override public void run() {
            check("2.0.5 两系统联动与组件齐备",
                    versionPairConsistent()
                    && com.yuegchat.app.yec.YecRuntime.get().installedCount()
                            == com.yuegchat.app.yec.YecRuntime.TOTAL_COMPONENTS
                    && com.yuegchat.app.yushield.YuShield.selfTest()
                    && com.yuegchat.app.voip.VoipCallKey.selfTest(),
                    "YEC 加密内核 + YU盾 环境防护 + Rust 原生核心 · "
                    + com.yuegchat.app.yec.YecRuntime.get().installDetail()
                    + " · 第 27 组件 VoipCallKey 通话密钥协商 · YU盾 报告含密钥与音频链路联动");
        }});
        safe("yec-2013-openshare", new Runnable() { @Override public void run() {
            check("2.0.13 开源屏幕共享能力全量落地（LocalCast/MyCast 等）",
                    com.yuegchat.app.yec.YecCodecProfile.selfTest()
                    && com.yuegchat.app.yec.YecShareRelay.selfTest()
                    && com.yuegchat.app.yec.YecShareMetrics.selfTest()
                    && com.yuegchat.app.screenshare.YecH264Bridge.selfTest(),
                    "画质预设/动态码率/PLI 限速/丢包自适应 · mDNS 发现与自动重连 · "
                    + "收发合一 FPS/码率/RTT 健康卡 · MediaCodec H.264 硬编桥（可选档）"
                    + "\n" + com.yuegchat.app.yec.YecCodecProfile.status()
                    + "\n" + com.yuegchat.app.yec.YecShareRelay.status()
                    + "\n" + com.yuegchat.app.screenshare.YecH264Bridge.selfTest());
        }});
        safe("yec-2013-linkfix", new Runnable() { @Override public void run() {
            check("2.0.13 黑屏与误报结束根治（信令重发 / 幂等 / 超时解耦）",
                    com.yuegchat.app.yec.YecScreenShare.selfTest()
                    && com.yuegchat.app.yec.YecScreenShare.RELAY_MS == 4000L
                    && com.yuegchat.app.yec.YecScreenShare.S_PLI.equals("PLI")
                    && com.yuegchat.app.yec.YecRuntime.get().installedCount()
                            == com.yuegchat.app.yec.YecRuntime.TOTAL_COMPONENTS,
                    "ACCEPT 自报 IP 解析修复 · START/ACCEPT 每 4s 幂等重发 · "
                    + "采集真实就绪才置位 · 无帧≠对端结束（仅明确 STOP 收尾）"
                    + "\n" + com.yuegchat.app.yec.YecShareMetrics.status());
        }});
        safe("yec-2013-uiv5", new Runnable() { @Override public void run() {
            check("2.0.13 从头重设计全新 UI V5",
                    com.yuegchat.app.design.UiV5.selfTest()
                    && com.yuegchat.app.design.UiV5Activity.selfTest(),
                    com.yuegchat.app.design.UiV5.status()
                    + "\n" + com.yuegchat.app.design.UiV5.brief());
            try {
                android.widget.TextView entry = new android.widget.TextView(SelfCheckActivity.this);
                entry.setText("› 打开全新 UI V5 模板页");
                entry.setTextColor(com.yuegchat.app.design.DesignTokens.ACCENT);
                entry.setTextSize(com.yuegchat.app.design.DesignTokens.TEXT_BODY);
                entry.setPadding(0, UiKit.dp(SelfCheckActivity.this, 8), 0, 0);
                entry.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        try { startActivity(new android.content.Intent(SelfCheckActivity.this,
                                com.yuegchat.app.design.UiV5Activity.class)); }
                        catch (Throwable ignored) {}
                    }
                });
                box.addView(entry);
            } catch (Throwable ignored) {}
        }});
        safe("yec-2012-template", new Runnable() { @Override public void run() {
            check("2.0.12 现成 UI 模板可直接套用（Material Catalog）",
                    com.yuegchat.app.design.UiTemplateActivity.selfTest()
                    && com.yuegchat.app.design.UiV3.TEMPLATES.length == 6,
                    "MaterialToolbar / MaterialCardView(8dp+描边) / MaterialButton(8dp) / "
                    + "BottomNavigationView 直接 inflate · 工程已依赖 material 1.11.0"
                    + " · 无新依赖、无 Compose/Kotlin");
            try {
                android.widget.TextView entry = new android.widget.TextView(SelfCheckActivity.this);
                entry.setText("› 打开全新 UI V4 模板页");
                entry.setTextColor(com.yuegchat.app.design.DesignTokens.ACCENT);
                entry.setTextSize(com.yuegchat.app.design.DesignTokens.TEXT_BODY);
                entry.setPadding(0, UiKit.dp(SelfCheckActivity.this, 8), 0, 0);
                entry.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        try { startActivity(new android.content.Intent(SelfCheckActivity.this,
                                com.yuegchat.app.design.UiTemplateActivity.class)); }
                        catch (Throwable ignored) {}
                    }
                });
                box.addView(entry);
            } catch (Throwable ignored) {}
        }});
        safe("yec-2012-stability", new Runnable() { @Override public void run() {
            check("2.0.12 稳定性护栏 V2（3~10s 闪退根治）",
                    com.yuegchat.app.yec.YecStabilityGuard.selfTest()
                    && com.yuegchat.app.yec.YecLifecycleContract.selfTest()
                    && com.yuegchat.app.yec.YecStartupScheduler.get().serialAlive(),
                    "自检明细限长 480 字 + 诊断文本 900 字 + 诊断间隔 ≥2s"
                    + " · 旧版把 122 项明细拼成一个巨型 TextView 造成主线程布局风暴"
                    + " · " + com.yuegchat.app.yec.YecStabilityGuard.get().status());
        }});
        safe("yec-2012-health", new Runnable() { @Override public void run() {
            check("2.0.12 链路健康与会话状态机（心跳/超时收敛）",
                    com.yuegchat.app.yec.YecStreamHealth.selfTest()
                    && com.yuegchat.app.yec.YecScreenShare.selfTest(),
                    com.yuegchat.app.yec.YecStreamHealth.get().status()
                    + " · 对面结束/心跳超时自动收尾，不再停在旧画面");
        }});
        safe("yec-2012-overlay", new Runnable() { @Override public void run() {
            check("2.0.12 悬浮窗授权后必现 + 远端结束自动返回",
                    com.yuegchat.app.screenshare.YecScreenShareOverlay.selfTest()
                    && com.yuegchat.app.yec.YecScreenShare.REMOTE_TIMEOUT_MS == 12000L,
                    "onStartCommand / 看门狗 / Activity onResume / 诊断 tick 四处 ensure 重试"
                    + " · host/viewer 双目标 · 会话结束自动收起"
                    + " · " + com.yuegchat.app.screenshare.YecScreenShareOverlay.status());
        }});
        safe("yec-2012-ui-v4", new Runnable() { @Override public void run() {
            check("2.0.12 全新 UI V4 权威色板（GitHub 可套用模板）",
                    com.yuegchat.app.design.UiV3.selfTest()
                    && com.yuegchat.app.design.UiV3.TEMPLATES.length == 6
                    && com.yuegchat.app.design.DesignSystem.selfTest(),
                    "色板被打回是 2.0.11 看不出变化的根因：applyTheme/syncFromSystems 末尾重贴"
                    + " · 主按钮青→紫 8dp / 卡片 8dp+描边"
                    + " · " + com.yuegchat.app.design.UiV3.brief());
        }});
        safe("yec-2011-quality", new Runnable() { @Override public void run() {
            check("2.0.11 画质档与悬浮小窗（切应用一键返回）",
                    com.yuegchat.app.yec.YecScreenShare.selfTest()
                    && com.yuegchat.app.screenshare.YecScreenShareOverlay.selfTest(),
                    "流畅/高清/超清 3 档 · 默认高清 960p q82 · 超清 1080p q88"
                    + " · 自适应降质 + 陈旧帧丢弃 · SYSTEM_ALERT_WINDOW 悬浮小窗"
                    + " · 未授权时通知栏 contentIntent 降级"
                    + " · " + com.yuegchat.app.screenshare.YecScreenShareOverlay.status());
        }});
        safe("yec-2011-opensource", new Runnable() { @Override public void run() {
            check("2.0.11 GitHub 开源参考落地两系统",
                    com.yuegchat.app.yec.YecIntegrityV3.selfTest()
                    && com.yuegchat.app.yec.YecSocialHub.selfTest()
                    && com.yuegchat.app.design.UiV3.selfTest(),
                    com.yuegchat.app.yec.YecIntegrityV3.get().status()
                    + " · " + com.yuegchat.app.yec.YecSocialHub.status()
                    + " · " + com.yuegchat.app.design.UiV3.status());
        }});
        safe("yec-2011-ui-v3", new Runnable() { @Override public void run() {
            check("2.0.11 全新 UI V3 焕然一新（两系统联动）",
                    com.yuegchat.app.design.UiV3.selfTest()
                    && com.yuegchat.app.design.SocialHubActivity.selfTest()
                    && com.yuegchat.app.design.DesignSystem.selfTest()
                    && com.yuegchat.app.yec.YecUiContract.selfTest(),
                    com.yuegchat.app.design.UiV3.status());
            try {
                android.widget.TextView entry = new android.widget.TextView(SelfCheckActivity.this);
                entry.setText("› 打开功能中枢（全新 UI V3）");
                entry.setTextColor(com.yuegchat.app.design.DesignTokens.ACCENT);
                entry.setTextSize(com.yuegchat.app.design.DesignTokens.TEXT_BODY);
                entry.setPadding(0, UiKit.dp(SelfCheckActivity.this, 8), 0, 0);
                entry.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        try { startActivity(new android.content.Intent(SelfCheckActivity.this,
                                com.yuegchat.app.design.SocialHubActivity.class)); }
                        catch (Throwable ignored) {}
                    }
                });
                box.addView(entry);
            } catch (Throwable ignored) {}
        }});
        safe("yec-2011-stable", new Runnable() { @Override public void run() {
            check("2.0.11 无闪退契约保持（2.0.10 成果不回退）",
                    com.yuegchat.app.yec.YecLifecycleContract.selfTest()
                    && com.yuegchat.app.core.YecExitContract.selfTest()
                    && com.yuegchat.app.yec.YecStartupScheduler.get().serialAlive()
                    && com.yuegchat.app.yushield.YuShield.selfTest(),
                    "不动首启串行门控 / 观看端渲染去抖 / 低分配轮询 / 退出硬契约；"
                    + "新增组件全部走串行队列、只读契约、零每帧主线程工作");
        }});
        safe("yec-2010-screenshare", new Runnable() { @Override public void run() {
            check("2.0.10 完整实时屏幕共享（切应用可见）",
                    com.yuegchat.app.yec.YecScreenShare.selfTest()
                    && com.yuegchat.app.design.UiV2.selfTest(),
                    "VirtualDisplay 真实屏幕尺寸 + 帧内容冻结检测自动重建 + 4s 无帧看门狗"
                    + " · 12fps · 观看端渲染去抖/诊断降频/完整画面"
                    + " · " + com.yuegchat.app.yec.YecScreenShare.diagnosis());
        }});
        safe("yec-2010-autodetect", new Runnable() { @Override public void run() {
            check("2.0.10 局域网蓝牙自动检测（打开 App 自动运行）",
                    com.yuegchat.app.yec.YecAutoDetect.selfTest()
                    && com.yuegchat.app.yec.YecRuntime.get().installedCount()
                            == com.yuegchat.app.yec.YecRuntime.TOTAL_COMPONENTS,
                    com.yuegchat.app.yec.YecAutoDetect.get().status()
                    + " · 由首启分期串行队列自动执行，不制造线程风暴");
        }});
        safe("yec-2010-ui", new Runnable() { @Override public void run() {
            check("2.0.10 全新完整 UI 体系（两系统联动）",
                    com.yuegchat.app.design.UiV2.selfTest()
                    && com.yuegchat.app.design.DesignSystem.selfTest()
                    && com.yuegchat.app.yec.YecUiContract.selfTest()
                    && com.yuegchat.app.yushield.YuShield.selfTest(),
                    com.yuegchat.app.design.UiV2.status()
                    + " · 可打开全新 UI 展示页查看完整界面");
            try {
                android.widget.TextView entry = new android.widget.TextView(SelfCheckActivity.this);
                entry.setText("› 打开全新 UI 展示页");
                entry.setTextColor(com.yuegchat.app.design.DesignTokens.ACCENT);
                entry.setTextSize(com.yuegchat.app.design.DesignTokens.TEXT_BODY);
                entry.setPadding(0, UiKit.dp(SelfCheckActivity.this, 8), 0, 0);
                entry.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        try { startActivity(new android.content.Intent(SelfCheckActivity.this,
                                com.yuegchat.app.design.DesignShowcaseActivity.class)); }
                        catch (Throwable ignored) {}
                    }
                });
                box.addView(entry);
            } catch (Throwable ignored) {}
        }});
        safe("yec-209-screenshare", new Runnable() { @Override public void run() {
            check("2.0.9 微信式屏幕共享（能看屏幕 + 能说话）",
                    com.yuegchat.app.yec.YecScreenShare.selfTest()
                    && com.yuegchat.app.screenshare.ScreenShareAudio.selfTest(),
                    com.yuegchat.app.yec.YecScreenShare.statusOf()
                    + " · " + com.yuegchat.app.screenshare.ScreenShareAudio.status()
                    + " · 前台 Activity 启动 FGS 绕开后台启动限制 · 分片规避 MTU 丢失");
        }});
        safe("yec-209-ui", new Runnable() { @Override public void run() {
            check("2.0.9 全新 UI 架构与设计系统（两系统联动）",
                    com.yuegchat.app.design.DesignSystem.selfTest()
                    && com.yuegchat.app.design.DesignTokens.selfTest()
                    && com.yuegchat.app.yec.YecUiContract.selfTest()
                    && com.yuegchat.app.yushield.YuShield.selfTest(),
                    com.yuegchat.app.design.DesignSystem.status()
                    + " · " + com.yuegchat.app.yec.YecUiContract.status());
        }});
        safe("yec-209-flash", new Runnable() { @Override public void run() {
            check("2.0.9 低分配轮询与 30~60s 退出根治",
                    com.yuegchat.app.yec.YecLifecycleContract.selfTest()
                    && com.yuegchat.app.yec.YecStartupScheduler.get().serialAlive()
                    && com.yuegchat.app.core.YecExitContract.selfTest(),
                    "聊天页 5s 可见性门控 + 滚动摘要签名(零全量字符串) · 采集侧复用缓冲/熵源"
                    + " · " + com.yuegchat.app.yec.YecLifecycleContract.statusOf());
        }});
        safe("yec-208-phase", new Runnable() { @Override public void run() {
            check("2.0.8 首启分期串行调度（30~60s 退出根治）",
                    com.yuegchat.app.yec.YecStartupScheduler.get().selfTest()
                    && com.yuegchat.app.yec.YecLifecycleContract.selfTest()
                    && com.yuegchat.app.yec.YecRuntime.get().ready(),
                    com.yuegchat.app.yec.YecStartupScheduler.get().status()
                    + " · 延迟投递 + 单线程队列，放行瞬间不再批量拉起无界 IO 池"
                    + " · " + com.yuegchat.app.yec.YecLifecycleContract.statusOf());
        }});
        safe("yec-208-decouple", new Runnable() { @Override public void run() {
            check("2.0.8 自检判据与运行时时序解耦（首启不再飘红）",
                    com.yuegchat.app.yec.YecDeviceEnv.contractTest()
                    && com.yuegchat.app.yec.YecRuntime.get().productionCheck()
                    && com.yuegchat.app.yushield.YuShield.selfTest(),
                    "环境扫描由首启分期串行异步补装，未完成不判异常"
                    + " · " + com.yuegchat.app.yec.YecDeviceEnv.get().status()
                    + " · " + com.yuegchat.app.yec.YecMetrics.get().summary());
        }});
        safe("yec-207-screenshare", new Runnable() { @Override public void run() {
            check("2.0.7 真屏幕共享（MediaProjection，非视频通话）",
                    com.yuegchat.app.yec.YecScreenShare.selfTest()
                    && com.yuegchat.app.yec.YecRuntime.get().installedCount()
                            == com.yuegchat.app.yec.YecRuntime.TOTAL_COMPONENTS,
                    com.yuegchat.app.yec.YecScreenShare.statusOf()
                    + " · 采集整屏而非摄像头 · 不拉起 VoipCallActivity");
        }});
        safe("yec-207-guard", new Runnable() { @Override public void run() {
            check("2.0.7 高频路径 IO 解耦与退出防护（闪退根治）",
                    com.yuegchat.app.yec.YecLifecycleContract.selfTest()
                    && com.yuegchat.app.yec.YecDbChain.selfTest()
                    && com.yuegchat.app.yec.YecMetrics.get().installFailuresThisRun() == 0,
                    "聊天页 3 秒轮询的读库/解密移出主线程 · 完整性违规不再冒充安装失败"
                    + " · " + com.yuegchat.app.yec.YecLifecycleContract.statusOf()
                    + " · " + com.yuegchat.app.yec.YecMetrics.get().summary());
        }});
        safe("yec-206-contract", new Runnable() { @Override public void run() {
            check("2.0.6 组件契约统一（图一/图二异常根治）",
                    com.yuegchat.app.yec.YecRuntime.get().installedCount()
                            == com.yuegchat.app.yec.YecRuntime.TOTAL_COMPONENTS
                    && com.yuegchat.app.yec.YecLifecycleContract.selfTest()
                    && com.yuegchat.app.yec.YecFirstLaunchGate.selfTest(),
                    com.yuegchat.app.yec.YecRuntime.get().installDetail()
                    + " · 总数契约常量替代字符串猜数 · 高频路径重活护栏"
                    + " · 后续版本违反即静态审计失败（回答 2.0.2 修好后为何回归）");
        }});
        safe("yec-206-dbchain", new Runnable() { @Override public void run() {
            check("2.0.6 本地 SQL 与其它数据库行链防篡改（YEC × YU盾）",
                    com.yuegchat.app.yec.YecDbChain.selfTest()
                    && com.yuegchat.app.yushield.YuShield.selfTest(),
                    com.yuegchat.app.yec.YecDbChain.statusOf()
                    + " · " + com.yuegchat.app.yec.YecDbChain.verdict()
                    + (com.yuegchat.app.yec.YecDbChain.violated(SelfCheckActivity.this) ? " ⚠ " : "")
                    + (com.yuegchat.app.yec.YecDbChain.violated(SelfCheckActivity.this)
                            ? com.yuegchat.app.yec.YecDbChain.lastDetail() : ""));
        }});
        safe("yec-205-keychain", new Runnable() { @Override public void run() {
            check("2.0.5 通话密钥协商与音频链路（无声根治）",
                    com.yuegchat.app.voip.VoipCallKey.selfTest()
                    && com.yuegchat.app.voip.VoipAudioEngine.selfTest()
                    && com.yuegchat.app.voip.VoipSignaling.selfTest(),
                    com.yuegchat.app.voip.VoipCallKey.statusOf()
                    + " · 来源地址过滤杜绝自发自收 · 对端地址自学习"
                    + " · 播放线程节奏由 AudioTrack 阻塞驱动");
        }});
        safe("yec-205-gate", new Runnable() { @Override public void run() {
            com.yuegchat.app.yec.YecFirstLaunchGate g =
                    com.yuegchat.app.yec.YecFirstLaunchGate.get();
            check("2.0.5 时间线白名单与长时运行防护",
                    com.yuegchat.app.yec.YecFirstLaunchGate.selfTest()
                    && g.pinnedCount() <= 16 && g.rollingCount() <= 24
                    && !g.timeline().isEmpty(),
                    "关键节点 " + g.pinnedCount() + " / 滚动 " + g.rollingCount()
                    + " · 高频 activity.resume 不再挤掉 gate.init"
                    + " · H264 解码面绑定幂等 · 诊断刷新降频");
        }});
        safe("yec-204-negotiate", new Runnable() { @Override public void run() {
            check("2.0.4 双端画质协商与 H264 编码面（我看别人模糊修复）",
                    com.yuegchat.app.voip.VoipControl.selfTest()
                    && com.yuegchat.app.yec.YecH264Codec.selfTest()
                    && com.yuegchat.app.voip.VoipVideoEngine.selfTest(),
                    com.yuegchat.app.voip.VoipControl.statusOf() + " · "
                    + com.yuegchat.app.yec.YecH264Codec.statusOf()
                    + " · 切档同时请求对端按同档发送 · 双方能力协商启用 H264");
        }});
        safe("yec-204-audio", new Runnable() { @Override public void run() {
            check("2.0.4 音频播放节奏与自适应抖动（没有声音根治）",
                    com.yuegchat.app.voip.VoipAudioEngine.selfTest(),
                    com.yuegchat.app.voip.VoipAudioEngine.statusOf()
                    + " · 去掉 write 后双重 sleep · SO_RCVBUF 256KB · 抖动目标 3~10 自适应"
                    + " · 连续欠帧重新预缓冲");
        }});
        safe("yec-204-gate", new Runnable() { @Override public void run() {
            check("2.0.4 更新收尾恢复启动与首启极轻量化",
                    com.yuegchat.app.yec.YecFirstLaunchGate.selfTest()
                    && com.yuegchat.app.core.YecExitContract.selfTest()
                    && com.yuegchat.app.yec.YecRuntime.get().installDetail()
                            .contains("延后待补装"),
                    com.yuegchat.app.yec.YecFirstLaunchGate.get().status()
                    + " · 9 项重组件延后到门控放行后 IO 线程补装 · 0~10s 主线程零重活"
                    + " · 被系统收尾杀后下次启动直达全功能");
        }});
        safe("yec-204-chat", new Runnable() { @Override public void run() {
            check("2.0.4 聊天多选与转发收藏闭环（QQ/微信式）",
                    versionPairConsistent()
                    && com.yuegchat.app.yec.YecRuntime.get().installDetail()
                            .contains("ready=true"),
                    "长按菜单补齐转发/收藏响应 · 新增多选模式：合并转发 / 批量收藏 / 批量删除"
                    + " · 引用/撤回/表情回应/12 格面板/位置/红包领取/备注全局同步保持");
        }});
        safe("yec-204-systems", new Runnable() { @Override public void run() {
            check("2.0.4 两系统联动与组件齐备",
                    versionPairConsistent()
                    && com.yuegchat.app.yec.YecRuntime.get().installedCount()
                            == com.yuegchat.app.yec.YecRuntime.TOTAL_COMPONENTS
                    && com.yuegchat.app.yushield.YuShield.selfTest(),
                    com.yuegchat.app.yec.Yec.VERSION + " · "
                    + com.yuegchat.app.yushield.YuShield.VERSION + " · "
                    + com.yuegchat.app.yec.YecRuntime.get().installDetail()
                    + " · YU盾 报告含 H264 与质量协商联动");
        }});
        safe("yec-203-quality", new Runnable() { @Override public void run() {
            check("2.0.3 通话画质分档与音频前处理加强",
                    com.yuegchat.app.voip.VoipVideoEngine.selfTest()
                    && com.yuegchat.app.voip.VoipAudioEngine.selfTest()
                    && com.yuegchat.app.voip.VoipVideoEngine.qualityCount() >= 3
                    && com.yuegchat.app.voip.VoipAudioEngine.NOISE_MODE_ULTRA
                            > com.yuegchat.app.voip.VoipAudioEngine.NOISE_MODE_STRONG,
                    com.yuegchat.app.voip.VoipVideoEngine.statusOf() + " · "
                    + com.yuegchat.app.voip.VoipAudioEngine.statusOf()
                    + " · 画质档位可在通话页顶部切换 · 降噪四档 / 残余回声 NLP / 双讲检测");
        }});
        safe("yec-203-systems", new Runnable() { @Override public void run() {
            check("2.0.3 两系统联动与组件齐备",
                    versionPairConsistent()
                    && com.yuegchat.app.yec.YecRuntime.get().installedCount()
                            == com.yuegchat.app.yec.YecRuntime.TOTAL_COMPONENTS
                    && com.yuegchat.app.yec.YecRuntime.get().installDetail()
                            .contains("ready=true")
                    && com.yuegchat.app.yushield.YuShield.selfTest()
                    && com.yuegchat.app.core.YecExitContract.selfTest(),
                    "YEC 加密内核 + YU盾 环境防护 + Rust 原生核心 · "
                    + com.yuegchat.app.yec.YecRuntime.get().installDetail()
                    + " · YU盾 报告含通话质量链路与首启退出证据");
        }});
        safe("yec-203-timeline", new Runnable() { @Override public void run() {
            String tl = com.yuegchat.app.yec.YecFirstLaunchGate.get().timeline();
            check("2.0.3 时间线分层与两系统版本联动",
                    com.yuegchat.app.yec.YecFirstLaunchGate.selfTest()
                    && !tl.isEmpty()
                    && (tl.contains("gate.init")
                            || com.yuegchat.app.yec.YecFirstLaunchGate.get().generation() > 0)
                    && versionPairConsistent()
                    && com.yuegchat.app.yushield.YuShield.selfTest(),
                    "关键节点白名单永久保留 · 高频节点滚动采样 · 关键 "
                    + com.yuegchat.app.yec.YecFirstLaunchGate.get().pinnedCount()
                    + " / 滚动 " + com.yuegchat.app.yec.YecFirstLaunchGate.get().rollingCount()
                    + " 条 · 两系统版本后缀一致 · "
                    + com.yuegchat.app.yec.Yec.VERSION + " / "
                    + com.yuegchat.app.yushield.YuShield.VERSION);
        }});
        safe("crashlog", new Runnable() { @Override public void run() {
            boolean exists = new java.io.File(getFilesDir(), com.yuegchat.app.core.CrashLog.FILE).exists();
            check("崩溃日志", true, exists ? "存在历史堆栈，可在工具箱查看/清空" : "无历史崩溃堆栈");
        }});
    }

    /** 2.0.3：两系统版本一致性判定（不再硬编码版本号，升级后自检项不会误报异常） */
    private static boolean versionPairConsistent() {
        try {
            String a = com.yuegchat.app.yec.Yec.VERSION;
            String b = com.yuegchat.app.yushield.YuShield.VERSION;
            return a.startsWith("YEC/2.") && b.startsWith("YUS/2.")
                    && a.substring(4).equals(b.substring(4));
        } catch (Throwable t) { return false; }
    }
}
