package com.yuegchat.app.design;

import com.yuegchat.app.ui.UiKit;

/**
 * 2.0.9 · UI 设计令牌（Design Tokens）—— 全新 UI 架构的第 1 层。
 *
 * 旧 UiKit 有 60+ 个 `C_XXXXXX` 十六进制常量与散落各页的字号/间距魔法数，
 * 视觉语义（这是背景？边框？危险？）只能靠人记。本层把它们收口成**语义令牌**：
 * 页面只写 `DesignTokens.SURFACE` / `DesignTokens.DANGER`，不再出现裸色值。
 *
 * 与两个系统的结合：
 *  · ACCENT / SUCCESS / DANGER 由 DesignSystem.applyTheme 从 YecUiContract 动作色、
 *    YuShieldPolicy 等级色同步，保证「通过绿 / 异常红」全局同源
 *  · 所有字号受 UiKit.textScale 缩放，圆角受 UiKit.radiusScale 缩放
 */
public final class DesignTokens {

    public static final String SIGNATURE = "yuegchat-design/2.0.9";

    // ---- 语义色板（默认深色基线，主题切换时由 DesignSystem 覆写可变项）----
    public static int BG_BASE      = 0xFF080A14;
    public static int BG_SURFACE  = 0xFF111520;
    public static int BG_ELEVATED = 0xFF1C2333;
    public static int BORDER      = 0xFF1E243F;
    public static int DIVIDER     = 0x22FFFFFF;

    public static int TEXT_PRIMARY   = 0xFFF8FBFF;
    public static int TEXT_SECONDARY = 0xFFC4D0E6;
    public static int TEXT_TERTIARY  = 0xFFA3B1D0;
    public static int TEXT_DISABLED  = 0xFF7A88A8;

    public static int ACCENT   = 0xFF00E5FF;
    public static int ACCENT_2 = 0xFF297BFF;
    public static int SUCCESS  = 0xFF00E676;
    public static int WARNING  = 0xFFFFB74D;
    public static int DANGER   = 0xFFFF3C4D;
    public static int INFO     = 0xFF9C6BFF;

    // ---- 间距（4dp 栅格）----
    public static final int SPACE_1 = 4, SPACE_2 = 8, SPACE_3 = 12,
            SPACE_4 = 16, SPACE_5 = 20, SPACE_6 = 28, SPACE_7 = 36;

    // ---- 圆角 ----
    public static final int RADIUS_SM = 8, RADIUS_MD = 12,
            RADIUS_LG = 16, RADIUS_XL = 22, RADIUS_PILL = 999;

    // ---- 字号层级 ----
    public static final int TEXT_DISPLAY = 26, TEXT_TITLE = 20, TEXT_SUBTITLE = 16,
            TEXT_BODY = 14, TEXT_LABEL = 12, TEXT_CAPTION = 11;

    // ---- 动效 ----
    public static final int DURATION_FAST = 120, DURATION_NORMAL = 220, DURATION_SLOW = 360;

    // ---- 组件尺寸 ----
    public static final int BUTTON_H = 52, ROW_MIN_H = 56, ICON_SIZE = 22;

    private DesignTokens() {}

    /** 由两个系统的权威色源刷新语义色（YEC 动作色 + YU盾 等级色） */
    public static void syncFromSystems() {
        try {
            ACCENT = com.yuegchat.app.yec.YecUiContract.colorOf("back");
            ACCENT_2 = com.yuegchat.app.yec.YecUiContract.colorOf("file");
            SUCCESS = com.yuegchat.app.yec.YecUiContract.okColor();
            DANGER = com.yuegchat.app.yec.YecUiContract.failColor();
            WARNING = com.yuegchat.app.yushield.YuShieldPolicy.levelColor(
                    com.yuegchat.app.yushield.YuShieldPolicy.LEVEL_NOTICE);
            INFO = com.yuegchat.app.yec.YecUiContract.colorOf("video");
        } catch (Throwable ignored) {}
        BG_BASE = UiKit.C_080A14;
        BG_SURFACE = UiKit.C_111520;
        BG_ELEVATED = UiKit.C_1C2333;
        TEXT_PRIMARY = UiKit.TEXT;
        TEXT_SECONDARY = UiKit.TEXT_SUB;
        TEXT_TERTIARY = UiKit.TEXT_MUTED;
        BORDER = UiKit.DIVIDER;
        // 2.0.12：V3 为唯一权威色板，任何同步之后都重贴（不递归、不 emit）
        try { com.yuegchat.app.design.UiV3.overlay(); } catch (Throwable ignored) {}
    }

    public static String status() {
        return SIGNATURE + " · 语义色 12 类 / 间距 7 级 / 圆角 5 级 / 字号 6 级"
                + " · 强调 " + Integer.toHexString(ACCENT)
                + " · 异常 " + Integer.toHexString(DANGER);
    }

    public static boolean selfTest() {
        return SIGNATURE.contains("2.0.9")
                && SPACE_1 == 4 && SPACE_4 == 16
                && RADIUS_SM < RADIUS_MD && RADIUS_MD < RADIUS_LG
                && TEXT_DISPLAY > TEXT_TITLE && TEXT_TITLE > TEXT_BODY
                && SUCCESS != DANGER && ACCENT != DANGER
                && status().contains("语义色 12 类");
    }
}
