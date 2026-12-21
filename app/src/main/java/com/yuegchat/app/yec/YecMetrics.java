package com.yuegchat.app.yec;

import android.content.Context;
import android.content.SharedPreferences;

/** YEC 架构 · 可观测指标（自检页与诊断展示） */
public final class YecMetrics {
    private static final YecMetrics I = new YecMetrics();
    public static YecMetrics get() { return I; }
    private volatile long events = 0, isolated = 0, guarded = 0, exitsPrevented = 0,
            installFailures = 0, silentCatches = 0, productionChecks = 0, productionFailures = 0,
            mediaImported = 0, mediaRejected = 0,
            transferPushed = 0, transferPulled = 0, transferFailed = 0,
            sendSubmitted = 0, sendDelivered = 0, sendFailed = 0,
            keyVaultFailures = 0, rustLoadFailures = 0, rustCryptoFallbacks = 0,
            envScanFailures = 0, envRiskHigh = 0, integrityViolations = 0;
    private volatile SharedPreferences sp;
    /** 1.0.49：指标按构建版本分区；升级后旧版失败留痕不再污染新版健康结论 */
    private volatile String buildVersion = "";
    /** 1.0.40：本次安装失败计数，与持久化的历史累计分开 */
    private volatile long installFailuresThisRun = 0;
    private YecMetrics() {}

    /** 1.0.40：关键失败指标持久化，App 重启不再全部丢失（分析文档工程质量第 3 条） */
    public void init(Context c) {
        if (c == null) return;
        try {
            SharedPreferences p = c.getApplicationContext()
                    .getSharedPreferences("yec_metrics_v1", Context.MODE_PRIVATE);
            sp = p;
            // 1.0.49：用 YEC 版本常量做分区键，不依赖 AGP 的 BuildConfig 生成开关
            buildVersion = Yec.VERSION;
            String seen = p.getString("build_version", "");
            boolean upgraded = !buildVersion.isEmpty() && !buildVersion.equals(seen);
            if (upgraded) {
                // 覆盖安装后：失败类「历史累计」归零，业务量累计保留；
                // 这样自检页的「安装失败 3 / 生产失败 12」不会跟着新版本一直显示。
                p.edit().putString("build_version", buildVersion)
                        .putLong("installFailures", 0L)
                        .putLong("productionFailures", 0L)
                        .putLong("keyVaultFailures", 0L)
                        .putLong("rustLoadFailures", 0L)
                        .putLong("envScanFailures", 0L)
                        .putLong("envRiskHigh", 0L)
                        .putLong("integrityViolations", 0L)
                        .putLong("sendFailed", 0L)
                        .putLong("transferFailed", 0L)
                        .apply();
            }
            installFailures = p.getLong("installFailures", 0L);
            silentCatches = p.getLong("silentCatches", 0L);
            productionFailures = p.getLong("productionFailures", 0L);
            integrityViolations = p.getLong("integrityViolations", 0L);
            mediaImported = p.getLong("mediaImported", 0L);
            mediaRejected = p.getLong("mediaRejected", 0L);
            transferPushed = p.getLong("transferPushed", 0L);
            transferPulled = p.getLong("transferPulled", 0L);
            transferFailed = p.getLong("transferFailed", 0L);
            sendSubmitted = p.getLong("sendSubmitted", 0L);
            sendDelivered = p.getLong("sendDelivered", 0L);
            sendFailed = p.getLong("sendFailed", 0L);
            keyVaultFailures = p.getLong("keyVaultFailures", 0L);
            rustLoadFailures = p.getLong("rustLoadFailures", 0L);
            rustCryptoFallbacks = p.getLong("rustCryptoFallbacks", 0L);
            envScanFailures = p.getLong("envScanFailures", 0L);
            envRiskHigh = p.getLong("envRiskHigh", 0L);
        } catch (Throwable ignored) {}
    }

    private void flush() {
        SharedPreferences p = sp;
        if (p == null) return;
        try { p.edit().putLong("installFailures", installFailures)
                .putLong("silentCatches", silentCatches)
                .putLong("productionFailures", productionFailures)
                .putLong("integrityViolations", integrityViolations)
                .putLong("mediaImported", mediaImported)
                .putLong("mediaRejected", mediaRejected)
                .putLong("transferPushed", transferPushed)
                .putLong("transferPulled", transferPulled)
                .putLong("transferFailed", transferFailed)
                .putLong("sendSubmitted", sendSubmitted)
                .putLong("sendDelivered", sendDelivered)
                .putLong("sendFailed", sendFailed)
                .putLong("keyVaultFailures", keyVaultFailures)
                .putLong("rustLoadFailures", rustLoadFailures)
                .putLong("rustCryptoFallbacks", rustCryptoFallbacks)
                .putLong("envScanFailures", envScanFailures)
                .putLong("envRiskHigh", envRiskHigh)
                .putLong("lastIsolated", isolated).apply(); }
        catch (Throwable ignored) {}
    }

    /** 1.0.42：媒体导入/拒绝计数（随关键失败指标一起持久化） */
    public void mediaImported() { mediaImported++; flush(); }
    public void mediaRejected() { mediaRejected++; flush(); }
    public long mediaImportedCount() { return mediaImported; }
    public long mediaRejectedCount() { return mediaRejected; }

    /** 1.0.43：媒体分块传输与统一发送调度计数 */
    public void transferPushed() { transferPushed++; flush(); }
    public void transferPulled() { transferPulled++; flush(); }
    public void transferFailed() { transferFailed++; flush(); }
    public void sendSubmitted() { sendSubmitted++; flush(); }
    public void sendDelivered() { sendDelivered++; flush(); }
    public void sendFailed() { sendFailed++; flush(); }
    public long transferPushedCount() { return transferPushed; }
    public long sendSubmittedCount() { return sendSubmitted; }

    /** 1.0.44：密钥保管失败 / Rust 安全原语降级，必须可观测（P0 禁止静默降级） */
    public void keyVaultFailure() { keyVaultFailures++; flush(); }
    public void rustLoadFailure() { rustLoadFailures++; flush(); }
    public void rustCryptoFallback() { rustCryptoFallbacks++; }
    public long keyVaultFailuresCount() { return keyVaultFailures; }
    public long rustLoadFailuresCount() { return rustLoadFailures; }
    public long rustCryptoFallbacksCount() { return rustCryptoFallbacks; }

    /** 1.0.45：设备检测与环境检测指标 */
    public void envScanFailure() { envScanFailures++; flush(); }
    public void envRiskHigh() { envRiskHigh++; flush(); }
    public long envScanFailuresCount() { return envScanFailures; }
    public long envRiskHighCount() { return envRiskHigh; }

    /** 生产环境轻量自检结论（后台线程调用，不阻塞主线程） */
    public void productionResult(boolean ok) {
        productionChecks++;
        if (!ok) { productionFailures++; flush(); }
    }
    public long productionChecks() { return productionChecks; }
    public long productionFailures() { return productionFailures; }
    public String persisted() {
        return sp == null ? "内存模式" : "已持久化 · 版本 " + buildVersion;
    }
    /** 当前构建版本分区（自检页可观测，升级后失败留痕自动清零） */
    public String versionPartition() { return buildVersion; }
    public void event() { events++; }
    public void isolated() { isolated++; }
    public void guarded() { guarded++; }
    public void exitPrevented() { exitsPrevented++; }
    /** 1.0.37：安装期组件失败 / 被吞掉的异常，一律留计数，不再静默 */
    public void installFailure() { installFailures++; installFailuresThisRun++; flush(); }
    /** 2.0.7：完整性违规独立计数，绝不冒充「组件安装失败」污染评审整改判据 */
    public void integrityViolation() { integrityViolations++; flush(); }
    public void resetRun() { installFailuresThisRun = 0; }
    public long installFailuresThisRun() { return installFailuresThisRun; }
    public long integrityViolations() { return integrityViolations; }
    public void silentCatch() { silentCatches++; }
    public String summary() {
        return "事件 " + events + " · 异常隔离 " + isolated + " · 守卫拦截 " + guarded
                + " · 阻止意外退出 " + exitsPrevented
                + " · 安装失败 " + installFailures + " · 静默兜底 " + silentCatches
                + " · 生产自检 " + productionChecks + " / 失败 " + productionFailures
                + " · 完整性违规 " + integrityViolations
                + " · 媒体 " + mediaImported + " / 拒绝 " + mediaRejected
                + " · 传输 " + transferPushed + "/" + transferPulled + " 失败 " + transferFailed
                + " · 发送 " + sendSubmitted + " / 送达 " + sendDelivered
                + " / 失败 " + sendFailed
                + " · 密钥库失败 " + keyVaultFailures
                + " · Rust 加载失败 " + rustLoadFailures
                + " / 密码学兜底 " + rustCryptoFallbacks
                + " · 环境扫描失败 " + envScanFailures + " / 高风险 " + envRiskHigh
                + " · " + persisted();
    }
    public long events() { return events; }
    public long exitsPrevented() { return exitsPrevented; }
    public long installFailures() { return installFailures; }
}
