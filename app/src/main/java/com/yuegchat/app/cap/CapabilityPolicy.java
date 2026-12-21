package com.yuegchat.app.cap;

/**
 * 系统能力边界（1.0.25）：「Root / 系统能力」参考方向的合规落地。
 *
 * 用户已明确删除终端 / Shizuku / 插件功能，因此这里**不恢复任何 su 或系统状态写入
 * 代码**，只把参考项目里值得学的边界规则固定成策略常量与自检依据：
 *
 * · Shizuku 官方原理（app_process + binder 送给应用进程）说明为何反复 su 会拖慢并
 *   触发部分 root 管理器重启 → 本 App 保持 su 通道默认关闭
 * · KernelSU App Profile 的「按应用细粒度授权」→ 本 App 不申请任何 root 授权
 * · DirtyFragX / DirtyFrag 的 GPL-2.0-only 与 GPL-3.0-only 不可混用 → 见 LICENSE-NOTICE.md
 *
 * 危险命令黑名单用于任何未来的 shell 入口做前置检查，当前无调用方。
 */
public final class CapabilityPolicy {

    public static final boolean SU_CHANNEL_ENABLED = false;
    public static final boolean SYSTEM_STATE_WRITE_ALLOWED = false;

    private static final String[] DANGEROUS = {
            "reboot", "setprop", "stop adbd", "start adbd", "insmod", "rmmod",
            "su -c", "mount -o remount", "dd if=", "killall", "am force-stop"
    };

    private CapabilityPolicy() {}

    /** 任何 shell 输入的前置守卫：只读白名单之外一律拒绝 */
    public static boolean allowed(String cmd) {
        if (cmd == null || cmd.trim().isEmpty()) return false;
        String s = cmd.toLowerCase(java.util.Locale.US);
        for (String d : DANGEROUS) if (s.contains(d)) return false;
        return s.startsWith("id") || s.startsWith("echo") || s.startsWith("getprop")
                || s.startsWith("uname") || s.startsWith("whoami");
    }

    public static String statement() {
        return "su 通道关闭 · 系统状态写入禁止 · 危险命令黑名单 " + DANGEROUS.length
                + " 条 · 不申请 root 授权 · 不并入 GPL/AGPL 代码";
    }
}
