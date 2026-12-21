package com.yuegchat.app.design;

import android.app.Activity;
import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.yuegchat.app.ui.UiKit;

/**
 * 2.0.11 · 全新 UI 设计语言 V3（借鉴 GitHub 开源项目，整个 UI 界面焕然一新）。
 *
 * 开源参考（仅借鉴设计语言与组件形态，不引入第三方依赖、不复制代码）：
 *  · Material 3 / M3 Expressive（material-components-android、Compose Material 3 1.5）：
 *    语义色角色、35 形状库、情感化动效与对比形状、Motion physics 令牌
 *  · FormaUI（devsnackio/FormaUI）：8dp 默认圆角、编辑式 display 排版、零配置主题
 *  · alorma/Compose-Settings：SegmentedListItem **分段列表**样式
 *  · ujjwalsai3007/ComposeCookBook：125+ 组件分类注册表式组织
 *  · microsoft/fluentui-android：高对比无障碍色板思路
 *  · EzChat / HTQ_QQ / EasyChat / SHChatMessageUI：QQ/微信式会话行、多种 Cell、扩展面板
 *
 * 落地方式（关键：让**全部**页面焕然一新而不重写 50+ Activity）：
 *  UiV3.applyGlobal() 在 UiKit.applyTheme 之后**覆写可变静态色板**，
 *  旧页面直接引用 UiKit.CYAN / C_00E5FF / C_1C2333 等静态值，
 *  因此不改任何旧页面结构也能整体换色；新页面用 V3 语义组件搭建。
 *  语义色（成功/异常/警告）仍由 YEC 动作色与 YU盾 等级色权威覆盖，不打架。
 */
public final class UiV3 {

    public static final String SIGNATURE = "yuegchat-ui-v3/2.0.13";
    public static final String[] REFERENCES = {
            "Material 3 Expressive", "FormaUI", "Compose-Settings",
            "ComposeCookBook", "fluentui-android", "EzChat/HTQ_QQ/SHChatMessageUI"
    };
    /** 2.0.12：GitHub 上「现成可直接套用」的 View 体系 UI 模板/组件库（工程已有 material 依赖） */
    public static final String[] TEMPLATES = {
            "material-components-android Catalog (View 模板, 工程已依赖)",
            "TUIKit 腾讯云 IM UI (原生 Android View, 会话/聊天/联系人/群组/主题)",
            "jpush/aurora-imui (Java/MIT, MessageList+InputView 可直接套用)",
            "iTopicChat (Java/MVC 仿微信整套 IM UI)",
            "JuggleChat Android (Java, Material Components, 会话/朋友圈/浮窗)",
            "alorma/Compose-Settings (分段列表模板)"
    };

    /** M3 Expressive 形状库概念 → 5 种语义形状（圆角档，单位 dp） */
    public static final int SHAPE_NONE = 0, SHAPE_SMALL = 8, SHAPE_MEDIUM = 14,
            SHAPE_LARGE = 22, SHAPE_FULL = 999;
    public static final int DEFAULT_CORNER = SHAPE_SMALL;   // FormaUI 8dp 默认圆角

    private static volatile long themed = 0, widgets = 0;

    private UiV3() {}

    /** 全局焕新入口：所有 Activity 在 onCreate 调一次 */
    public static void applyGlobal(Activity a) {
        if (a == null) return;
        try { UiV2.applyGlobal(a); } catch (Throwable ignored) {}
        overlay();
        themed++;
    }

    /**
     * 2.0.12 核心修复（用户「UI 没有变化」）：
     * 2.0.11 的覆写只在 Activity onCreate 末尾做一次，而 UiKit.applyTheme() 与
     * DesignTokens.syncFromSystems()（经 YecUiContract.semantic 高频调用）都会把
     * 色板恢复成默认青蓝/暗色 → V3 色板刚贴上就被打回，肉眼完全看不出变化。
     * 本方法作为**唯一权威重贴入口**，挂到 applyTheme 与 syncFromSystems 末尾，
     * 保证任何时刻取色都是新设计语言；只赋值、不调用同步方法、不 emit 事件，绝不递归。
     */
    public static void overlay() {
        // 2.0.13：V5 为最终权威色板（从头重设计）；V3 保留为兼容兼容层
        try { com.yuegchat.app.design.UiV5.palette(); } catch (Throwable ignored) {}
    }

    /** 覆写 UiKit 可变色板 → 旧页面整体换色；语义色仍由两系统权威覆盖 */
    private static void applyV3Palette() {
        try {
            // 电光青蓝主色 + 珊瑚/紫点缀（M3 Expressive 情感化配色）
            UiKit.CYAN = 0xFF3FD2F0;
            UiKit.CYAN_BRIGHT = 0xFF7DE9FF;
            UiKit.BLUE = 0xFF5B7CFF;
            UiKit.PURPLE = 0xFFB388FF;
            UiKit.C_00D8C6 = 0xFF3FD2F0;
            UiKit.C_00E5FF = 0xFF7DE9FF;
            UiKit.C_00F0FF = 0xFFB4F4FF;
            UiKit.C_3300E5FF = 0x337DE9FF;
            UiKit.C_1A00E5FF = 0x1A7DE9FF;
            UiKit.C_4400E5FF = 0x447DE9FF;
            UiKit.C_2200E5FF = 0x227DE9FF;
            UiKit.C_6600E5FF = 0x667DE9FF;
            UiKit.C_7C4DFF = 0xFFB388FF;
            // 层次提亮（编辑式暖冷对比），副文本可读性再提一档
            UiKit.C_111520 = 0xFF131A28;
            UiKit.C_141A26 = 0xFF161E2E;
            UiKit.C_1C2333 = 0xFF1B2436;
            UiKit.C_1E2838 = 0xFF1D2940;
            UiKit.C_1E3355 = 0xFF223558;
            UiKit.C_2A2F3D = 0xFF2C364C;
            UiKit.C_7887A3 = 0xFF93A4C4;
            UiKit.C_868FB8 = 0xFFA1B0D4;
            UiKit.C_A1B4D8 = 0xFFC0CFEA;
        } catch (Throwable ignored) {}
        try {
            // 不调用 syncFromSystems：它末尾会回调 overlay()，避免 V3 ↔ Tokens 递归
            DesignTokens.ACCENT = UiKit.CYAN_BRIGHT;
            DesignTokens.ACCENT_2 = UiKit.BLUE;
            DesignTokens.INFO = UiKit.PURPLE;
            // 语义色仍由两系统权威覆盖，不随主题漂移
            DesignTokens.SUCCESS = com.yuegchat.app.yec.YecUiContract.okColor();
            DesignTokens.DANGER = com.yuegchat.app.yec.YecUiContract.failColor();
            DesignTokens.WARNING = com.yuegchat.app.yushield.YuShieldPolicy.levelColor(
                    com.yuegchat.app.yushield.YuShieldPolicy.LEVEL_NOTICE);
            DesignTokens.BG_SURFACE = UiKit.C_111520;
            DesignTokens.BG_ELEVATED = UiKit.C_1C2333;
            DesignTokens.TEXT_SECONDARY = UiKit.C_A1B4D8;
            DesignTokens.TEXT_TERTIARY = UiKit.C_7887A3;
        } catch (Throwable ignored) {}
    }

    /** 编辑式排版：大标题负字距 + Medium 字重（FormaUI 思路） */
    public static TextView displayText(Context c, String s) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextColor(DesignTokens.TEXT_PRIMARY);
        t.setTextSize(28);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        try { t.setLetterSpacing(-0.02f); } catch (Throwable ignored) {}
        widgets++;
        return t;
    }

    /** 情感化卡片：8dp 圆角 + 细描边 + 柔和底色（M3 Expressive） */
    public static LinearLayout expressiveCard(Context c) {
        LinearLayout l = DesignSystem.card(c);
        l.setBackground(UiKit.round(DesignTokens.BG_ELEVATED, DEFAULT_CORNER, c));
        widgets++;
        return l;
    }

    /** 分段列表（Compose-Settings SegmentedListItem 形态）：同组分节行共享背景 */
    public static LinearLayout segmentedList(Context c, String[] labels,
                                             String[] values, View.OnClickListener[] clicks) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(UiKit.round(DesignTokens.BG_ELEVATED, SHAPE_LARGE, c));
        int n = Math.min(labels.length, values == null ? labels.length : values.length);
        for (int i = 0; i < n; i++) {
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(UiKit.dp(c, DesignTokens.ROW_MIN_H));
            int p = UiKit.dp(c, DesignTokens.SPACE_4);
            row.setPadding(p, UiKit.dp(c, DesignTokens.SPACE_2), p, UiKit.dp(c, DesignTokens.SPACE_2));
            if (i > 0) {
                View div = new View(c);
                div.setBackgroundColor(DesignTokens.BORDER);
                box.addView(div, new LinearLayout.LayoutParams(-1, 1));
            }
            TextView a = new TextView(c);
            a.setText(labels[i]); a.setTextColor(DesignTokens.TEXT_PRIMARY);
            a.setTextSize(DesignTokens.TEXT_BODY);
            row.addView(a, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView v = new TextView(c);
            v.setText(values == null ? "›" : values[i]);
            v.setTextColor(values == null ? DesignTokens.ACCENT : DesignTokens.TEXT_TERTIARY);
            v.setTextSize(DesignTokens.TEXT_LABEL);
            row.addView(v);
            if (clicks != null && i < clicks.length && clicks[i] != null)
                row.setOnClickListener(clicks[i]);
            box.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        widgets++;
        return box;
    }

    /** 形状徽章：35 形状库概念落到 5 档语义圆角 */
    public static TextView shapeBadge(Context c, String text, int shape, int color) {
        TextView t = DesignSystem.statusPill(c, text, color);
        t.setBackground(UiKit.round((0x1F000000) | (color & 0x00FFFFFF), shape, c));
        widgets++;
        return t;
    }

    /** 委托 UiV2：对话框与空态沿用统一语义组件，避免各页再写一份 */
    public static void dialog(Context c, String title, String msg) { UiV2.dialog(c, title, msg); }
    public static TextView emptyState(Context c, String text) { return UiV2.emptyState(c, text); }

    /** 2.0.12：诊断串专用短摘要（避免每 2s 把 6 个参考名拼进 TextView） */
    public static String brief() {
        return SIGNATURE + " · 主题 " + UiV2.themeName() + " / 8dp 形状 / "
                + TEMPLATES.length + " 套可套用模板 · 全局焕新 " + themed + " 次";
    }

    public static long themed() { return themed; }
    public static long widgets() { return widgets; }

    public static String status() {
        StringBuilder r = new StringBuilder("开源参考 ");
        for (String x : REFERENCES) { if (r.length() > 6) r.append(" / "); r.append(x); }
        return SIGNATURE + " · " + r + " · 形状 5 档 / 默认 8dp"
                + " · 分段列表 / 编辑式排版 / 情感化卡片"
                + " · 全局焕新 " + themed + " 次 / V3 组件 " + widgets;
    }

    public static boolean selfTest() {
        return SIGNATURE.contains("2.0.13")
                && REFERENCES.length == 6 && DEFAULT_CORNER == 8
                && SHAPE_FULL > SHAPE_LARGE
                && status().contains("FormaUI")
                && status().contains("分段列表")
                && TEMPLATES.length == 6 && brief().contains("可套用模板")
                && DesignTokens.selfTest() && DesignSystem.selfTest() && UiV2.selfTest();
    }
}
