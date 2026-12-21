package com.yuegchat.app.yec;

/**
 * 1.0.52 · YEC UI 契约层：把「颜色语义 / 动作色彩 / 状态结论」收口到一处。
 *
 * 之前各页面自己写 0xFF00E5FF，聊天顶栏 📞📹⋮、加号面板、自检行全是同一个青色，
 * 用户反馈「全是一个颜色太影响观感、很难分辨」。现在：
 *  · 通过/在线/语音 → 绿；异常/高危 → 红（与 YU盾 levelColor 同源，口径不打架）
 *  · 视频/云 → 紫；更多/红包/转账 → 橙；附件/文件 → 蓝；返回/加密 → 青
 *  · 每个动作有专属色 + 柔和圆形底，图标可辨、状态可读
 *
 * 同时作为两系统在 UI 层的结合点：所有动作分发前记 YEC 版本事件，
 * 状态文本里带 YU盾 环境结论，自检与 YU盾 报告都能查到同一份契约。
 */
public final class YecUiContract {

    public static final int OK        = 0xFF00E676;  // 通过 / 在线 / 语音通话
    public static final int FAIL      = 0xFFFF3C4D;  // 异常 / 高危
    public static final int BACK      = 0xFF00E5FF;  // 返回 / 加密链路
    public static final int VOICE     = 0xFF00E676;
    public static final int VIDEO     = 0xFF9C6BFF;  // 视频通话
    public static final int MORE      = 0xFFFFB74D;  // 更多 / 钱包动作
    public static final int ATTACH    = 0xFF297BFF;  // 附件 / 文件
    public static final int MEDIA     = 0xFF00D8C6;  // 相册 / 媒体
    public static final int CLOUD     = 0xFF7C4DFF;  // 云端 / 收藏
    public static final int NOTICE    = 0xFFFF9100;  // 提醒 / 通知

    private static volatile long actions = 0;
    private static volatile String lastAction = "无";

    private YecUiContract() {}

    /** 异常色与 YU盾 高危色同源，避免两套红 */
    public static int failColor() {
        try { return com.yuegchat.app.yushield.YuShieldPolicy.levelColor(
                com.yuegchat.app.yushield.YuShieldPolicy.LEVEL_HIGH); }
        catch (Throwable t) { return FAIL; }
    }
    public static int okColor() { return OK; }

    /** 动作 → 专属色，媒体网格与顶栏共用一张表 */
    public static int colorOf(String action) {
        if ("back".equals(action) || "encrypt".equals(action)) return BACK;
        if ("voice".equals(action)) return VOICE;
        if ("video".equals(action)) return VIDEO;
        if ("more".equals(action) || "wallet".equals(action)) return MORE;
        if ("attach".equals(action) || "file".equals(action)) return ATTACH;
        if ("media".equals(action) || "album".equals(action)) return MEDIA;
        if ("cloud".equals(action) || "favorite".equals(action)) return CLOUD;
        if ("notify".equals(action)) return NOTICE;
        if ("location".equals(action) || "card".equals(action)) return MEDIA;
        if ("forward".equals(action) || "favorite".equals(action)) return CLOUD;
        if ("share".equals(action) || "risk".equals(action) || "emoji".equals(action))
            return VIDEO;
        return BACK;
    }

    /** 柔和圆形底：把动作色压成 12% 透明度，保证深色背景下图标可辨且不刺眼 */
    public static int tintOf(String action) {
        int c = colorOf(action);
        return (0x22000000) | (c & 0x00FFFFFF);
    }

    /** 动作分发前统一记 YEC 版本事件（UI 与架构总线联动），返回累计动作数 */
    public static long noteAction(String action) {
        actions++;
        lastAction = action == null ? "?" : action;
        try { YecStore.get().commitQuiet(YecTopic.MESSAGE); } catch (Throwable ignored) {}
        return actions;
    }

    /** 2.0.9：UI 架构版本号（页面只允许通过设计令牌取色，不再写裸色值） */
    public static String designVersion() {
        try { return com.yuegchat.app.design.DesignTokens.SIGNATURE; }
        catch (Throwable t) { return ""; }
    }

    /** 2.0.9：动作色 → 语义设计令牌，两个系统在 UI 层的统一映射入口 */
    public static int semantic(String action) {
        try {
            com.yuegchat.app.design.DesignTokens.syncFromSystems();
            int c = colorOf(action);
            if (c == FAIL) return com.yuegchat.app.design.DesignTokens.DANGER;
            if (c == OK || c == VOICE) return com.yuegchat.app.design.DesignTokens.SUCCESS;
            if (c == MORE || c == NOTICE) return com.yuegchat.app.design.DesignTokens.WARNING;
            if (c == VIDEO || c == CLOUD) return com.yuegchat.app.design.DesignTokens.INFO;
            return com.yuegchat.app.design.DesignTokens.ACCENT;
        } catch (Throwable t) { return colorOf(action); }
    }

    public static String status() {
        return "YEC UI 契约 · 动作色 12 类 · 异常红与 YU盾 同源 · 累计分发 "
                + actions + " 次 / 最近 " + lastAction
                + " · " + Yec.VERSION + " / "
                + com.yuegchat.app.yushield.YuShield.VERSION
                + " · 设计系统 " + designVersion()
                + " / " + com.yuegchat.app.design.DesignSystem.SIGNATURE;
    }

    /** 自检用纯契约，不碰 UI 与持久化 */
    public static boolean selfTest() {
        return colorOf("voice") == VOICE && colorOf("video") == VIDEO
                && colorOf("more") == MORE && colorOf("attach") == ATTACH
                && colorOf("back") == BACK && colorOf("cloud") == CLOUD
                && failColor() == FAIL && okColor() == OK
                && colorOf("share") == VIDEO && colorOf("location") == MEDIA
                && colorOf("forward") == CLOUD && colorOf("card") == MEDIA
                && (tintOf("voice") & 0x00FFFFFF) == (VOICE & 0x00FFFFFF)
                && status().contains("动作色 12 类")
                && designVersion().contains("2.0.9")
                && semantic("voice") == com.yuegchat.app.design.DesignTokens.SUCCESS
                && semantic("video") == com.yuegchat.app.design.DesignTokens.INFO
                && com.yuegchat.app.design.DesignSystem.SIGNATURE.contains("2.0.9");
    }
}
