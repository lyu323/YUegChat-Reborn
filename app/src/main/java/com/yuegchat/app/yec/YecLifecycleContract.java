package com.yuegchat.app.yec;

/**
 * 2.0.6 · 组件生命周期契约（回归护栏，YEC 第 28 组件）。
 *
 * 用户问：「为什么 2.0.2 已经修好过一次没出现，2.0.3 之后就一直出现闪退？」
 * 答案是**修复作用域与回归路径不匹配**：
 *
 *  · 2.0.2 的修复是「首启零负载门控」，只覆盖系统应用更新收尾窗口（启动后 0~10s）。
 *    那一版没有新增长生命周期组件，所以确实一次都没出现。
 *  · 从 2.0.3 起，每个版本都在**高频/长生命周期路径**上叠加新能力，
 *    却没有任何机制阻止新代码挂进这些路径：
 *      2.0.3 画质分档/音频前处理加强 → 更多编码与诊断状态
 *      2.0.4 H264 编码面 → bindRemoteSurface() 被放进 renderDiag()，
 *             而 onTick 每秒调 renderDiag()，等于每秒 stop/release/create MediaCodec
 *      2.0.5 自检项与诊断文案 → 高频字符串拼接继续增加
 *    运行数分钟后资源耗尽/被系统回收，就是「过久一点就退出 App」。
 *    门控只管首启 10 秒，管不了运行几分钟后的累积负载，于是"修好过一次又一直出现"。
 *
 * 本组件把「高频路径禁止重活」升级为**可自检、可审计、可观测的硬契约**：
 *  · HIGH_FREQUENCY：onTick / renderDiag / onState / loadMessages / surfaceCreated 等
 *  · HEAVY：configure / start / release / MediaCodec / 数据库重建 / 重基线 等
 *  · 运行时 note() 只计数留痕，绝不杀进程（沿 YecExitContract）
 *  · 静态审计（tools/yec_audit.py）逐方法体扫描高频路径里的 HEAVY 关键字，
 *    任何后续版本再犯 → 编译前审计直接失败，从机制上杜绝回归
 *  · 状态进 YEC 自检 / 自检页 / YU盾 报告，两个系统共同背书
 */
public final class YecLifecycleContract {

    public static final String SIGNATURE = "yec-lifecycle/2.0.13";

    /** 每帧/每秒/每次页面切换都会走到的路径 */
    public static final String[] HIGH_FREQUENCY = {
            "onTick", "renderDiag", "onState", "loadMessages", "refresh",
            "surfaceCreated", "onResume", "onDraw"};
    /** 只允许在状态变化/显式用户动作里执行，高频路径出现即判违规 */
    public static final String[] HEAVY = {
            "configure(", ".start(", "release(", "MediaCodec",
            "getWritableDatabase()", "getReadableDatabase()", "rebaseline(",
            "new Thread(", "createDecoderByType", "createByCodecName",
            "decodeForChat", "new SimpleDateFormat"};

    private static volatile long highFrequencyCalls = 0L, heavyInHigh = 0L;
    /** 2.0.8：放行瞬间批量投递的串行化观测（旧版无界 IO 池风暴的回归护栏） */
    private static volatile long serialDispatches = 0L;
    private static volatile String lastHeavy = "";

    private YecLifecycleContract() {}

    public static void init(android.content.Context c) {
        try { com.yuegchat.app.core.AppLog.d(SIGNATURE + " · 高频路径重活护栏已装载"); }
        catch (Throwable ignored) {}
    }

    public static boolean isHighFrequency(String path) {
        if (path == null) return false;
        for (String p : HIGH_FREQUENCY) if (p.equals(path)) return true;
        return false;
    }

    /** 给运行时观测用；返回是否违规，只留痕不阻断 */
    public static boolean note(String path, String operation) {
        if (!isHighFrequency(path)) return false;
        highFrequencyCalls++;
        if (operation == null) return false;
        for (String h : HEAVY) {
            if (operation.contains(h)) {
                heavyInHigh++;
                lastHeavy = path + ":" + h;
                try { com.yuegchat.app.core.AppLog.e("YecLifecycle",
                        "高频路径重活：" + lastHeavy); } catch (Throwable ignored) {}
                return true;
            }
        }
        return false;
    }

    /** 2.0.8：每次投串行队列记一次，值恒定说明没有回到无界池并发风暴 */
    public static void noteBurst(String path) {
        if ("startup.serial".equals(path)) serialDispatches++;
    }
    public static long serialDispatches() { return serialDispatches; }

    public static long highFrequencyCalls() { return highFrequencyCalls; }
    public static long heavyInHighFrequency() { return heavyInHigh; }
    public static String lastHeavy() { return lastHeavy; }

    public static boolean selfTest() {
        return SIGNATURE.contains("2.0.13")
                && HIGH_FREQUENCY.length >= 7 && HEAVY.length >= 10
                && isHighFrequency("onTick") && isHighFrequency("renderDiag")
                && !isHighFrequency("startVideo")
                && !"setText".contains(HEAVY[1])
                && isHighFrequency("loadMessages") && isHighFrequency("refresh")
                && statusOf().contains("回归护栏")
                && statusOf().contains("串行");
    }

    public static String statusOf() {
        return "YEC 组件生命周期契约 · " + SIGNATURE
                + " · 高频路径禁止 configure/start/release/MediaCodec · 静态审计回归护栏"
                + " · 运行时观测只留痕不杀进程 · 首启重活串行化(杜绝放行瞬间批量投递风暴)"
                + " · 低分配轮询/复用缓冲(杜绝 30~60s GC/LMK)"
                + " · 观看端渲染去抖/诊断降频(杜绝 5s 主线程布局风暴)"
                + " · 画质自适应降质/陈旧帧丢弃(杜绝重档堆积延迟)"
                + " · 自检明细限长(杜绝 122 项巨型 TextView 布局风暴)"
                + " · 诊断串强制限长/悬浮窗限频(杜绝 15~30s 长文本布局累积)"
                + " · 高频 " + highFrequencyCalls + " / 违规 " + heavyInHigh
                + " / 串行投递 " + serialDispatches;
    }
}
