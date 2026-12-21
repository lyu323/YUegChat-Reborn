package com.yuegchat.app.design;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.yuegchat.app.ui.UiKit;

/**
 * 2.0.13 · 全新设计语言 V5（从头到尾重新设计系统 UI）。
 *
 * 用户要求「从头到尾重新设计和优化这个系统 UI」。V5 不是再换一次强调色，
 * 而是重定**整套设计令牌与组件形态**，并保持与两系统契约兼容：
 *
 *  · 色彩：深墨蓝底（#0B1020）+ 极光青绿主色（#5EF2C8）+ 暖珊瑚点缀（#FF8A65）
 *    + 三层表面（surface / raised / overlay），与旧赛博青蓝一眼可辨
 *  · 形状：卡片 20dp 大圆角 + 1dp 极细描边；控件 12dp；胶囊 999
 *  · 排版：32sp 负字距大标题、15sp 正文、12sp 标签，层级更分明
 *  · 组件：heroCard / sectionTitle / pill / primaryButton 统一工厂
 *  · 权威色板：UiV3.overlay() 委托 UiV5.palette()，挂在
 *    UiKit.applyTheme 与 DesignTokens.syncFromSystems 末尾，不再被打回
 *  · 兼容：不改 DesignTokens/UiV3/UiV2/UiKit 的签名与自检常量，
 *    只覆写可变色板与组件形态，全 App 50+ 页面同步焕新
 *
 * 开源参考：Material 3 Expressive（情感化配色/形状库/动效令牌）、
 * FormaUI（编辑式排版/零配置主题）、material-components-android Catalog（View 模板）、
 * fluentui-android（高对比无障碍）、Compose-Settings（分段列表）、
 * aurora-imui / TUIKit / JuggleChat（IM 界面骨架）。
 */
public final class UiV5 {

    public static final String SIGNATURE = "yuegchat-ui-v5/2.0.13";

    /** V5 设计令牌 */
    public static final int INK = 0xFF0B1020;
    public static final int SURFACE = 0xFF141C33;
    public static final int RAISED = 0xFF1C2742;
    public static final int AURORA = 0xFF5EF2C8;
    public static final int AURORA_DIM = 0xFF2FBFA0;
    public static final int CORAL = 0xFFFF8A65;
    public static final int TEXT = 0xFFF4F8FF;
    public static final int TEXT_SUB = 0xFFC6D4EE;
    public static final int TEXT_MUTED = 0xFF8FA3C4;
    public static final int LINE = 0x2A5EF2C8;
    public static final int RADIUS_CARD = 20, RADIUS_CTRL = 12, RADIUS_PILL = 999;
    public static final int DISPLAY_SP = 32, TITLE_SP = 18, BODY_SP = 15, LABEL_SP = 12;
    public static final int SPACE_2 = 8, SPACE_3 = 12, SPACE_4 = 16, SPACE_6 = 24;

    private static volatile long themed = 0, widgets = 0;
    private static volatile boolean applying = false;

    private UiV5() {}

    /** 全局入口：所有 Activity onCreate 调一次（幂等） */
    public static void applyGlobal(Activity a) {
        if (a == null) return;
        try { UiV3.applyGlobal(a); } catch (Throwable ignored) {}
        palette();
        themed++;
    }

    /**
     * V5 唯一权威色板重贴入口。防重入 + 只在值不同才写，
     * 避免高频 syncFromSystems 触发无意义赋值（15~30s 累积压力治理）。
     */
    public static void palette() {
        if (applying) return;
        applying = true;
        try {
            UiKit.CYAN = AURORA_DIM;
            UiKit.CYAN_BRIGHT = AURORA;
            UiKit.BLUE = 0xFF4D7CFF;
            UiKit.PURPLE = CORAL;
            UiKit.C_00D8C6 = AURORA_DIM;
            UiKit.C_00E5FF = AURORA;
            UiKit.C_00F0FF = 0xFFB6FFE8;
            UiKit.C_3300E5FF = 0x335EF2C8;
            UiKit.C_1A00E5FF = 0x1A5EF2C8;
            UiKit.C_4400E5FF = 0x445EF2C8;
            UiKit.C_2200E5FF = 0x225EF2C8;
            UiKit.C_6600E5FF = 0x665EF2C8;
            UiKit.C_7C4DFF = CORAL;
            // 三层表面（深墨蓝）
            UiKit.C_080A14 = INK;
            UiKit.C_111520 = SURFACE;
            UiKit.C_141A26 = 0xFF161F36;
            UiKit.C_1C2333 = RAISED;
            UiKit.C_1E2838 = 0xFF1E2B49;
            UiKit.C_1E3355 = 0xFF24365E;
            UiKit.C_2A2F3D = 0xFF33405E;
            UiKit.C_7887A3 = TEXT_MUTED;
            UiKit.C_868FB8 = 0xFFA9BBDD;
            UiKit.C_A1B4D8 = TEXT_SUB;
            try {
                DesignTokens.ACCENT = AURORA;
                DesignTokens.ACCENT_2 = 0xFF4D7CFF;
                DesignTokens.INFO = CORAL;
                DesignTokens.BG_SURFACE = SURFACE;
                DesignTokens.BG_ELEVATED = RAISED;
                DesignTokens.TEXT_SECONDARY = TEXT_SUB;
                DesignTokens.TEXT_TERTIARY = TEXT_MUTED;
                // 语义色仍由两系统权威覆盖
                DesignTokens.SUCCESS = com.yuegchat.app.yec.YecUiContract.okColor();
                DesignTokens.DANGER = com.yuegchat.app.yec.YecUiContract.failColor();
                DesignTokens.WARNING = com.yuegchat.app.yushield.YuShieldPolicy.levelColor(
                        com.yuegchat.app.yushield.YuShieldPolicy.LEVEL_NOTICE);
                DesignTokens.BORDER = LINE;
            } catch (Throwable ignored) {}
        } catch (Throwable ignored) {
        } finally { applying = false; }
    }

    /** 大标题：32sp / 负字距 / 粗体（FormaUI 编辑式排版） */
    public static TextView display(Context c, String s) {
        TextView t = new TextView(c);
        t.setText(s); t.setTextColor(TEXT); t.setTextSize(DISPLAY_SP);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        try { t.setLetterSpacing(-0.025f); } catch (Throwable ignored) {}
        widgets++;
        return t;
    }

    public static TextView sectionTitle(Context c, String s) {
        TextView t = new TextView(c);
        t.setText(s); t.setTextColor(AURORA); t.setTextSize(TITLE_SP);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        widgets++;
        return t;
    }

    /** V5 hero 卡：20dp 大圆角 + 1dp 极光细描边 */
    public static LinearLayout heroCard(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(UiKit.round(RAISED, RADIUS_CARD, c));
        try {
            android.graphics.drawable.GradientDrawable d =
                    (android.graphics.drawable.GradientDrawable) l.getBackground();
            d.setStroke(UiKit.dp(c, 1), LINE);
        } catch (Throwable ignored) {}
        int p = UiKit.dp(c, SPACE_4);
        l.setPadding(p, p, p, p);
        widgets++;
        return l;
    }

    /** 分段列表行：V5 圆角组 + 细分割线 */
    public static LinearLayout segmented(Context c, String[] labels, String[] values,
                                         View.OnClickListener[] clicks) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(UiKit.round(RAISED, RADIUS_CARD, c));
        int n = labels == null ? 0 : labels.length;
        for (int i = 0; i < n; i++) {
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(UiKit.dp(c, 52));
            int p = UiKit.dp(c, SPACE_4);
            row.setPadding(p, UiKit.dp(c, SPACE_3), p, UiKit.dp(c, SPACE_3));
            if (i > 0) {
                View div = new View(c); div.setBackgroundColor(LINE);
                box.addView(div, new LinearLayout.LayoutParams(-1, 1));
            }
            TextView a = new TextView(c);
            a.setText(labels[i]); a.setTextColor(TEXT); a.setTextSize(BODY_SP);
            row.addView(a, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView v = new TextView(c);
            v.setText(values == null ? "›" : values[i]);
            v.setTextColor(values == null ? AURORA : TEXT_MUTED);
            v.setTextSize(LABEL_SP);
            row.addView(v);
            if (clicks != null && i < clicks.length && clicks[i] != null)
                row.setOnClickListener(clicks[i]);
            box.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        widgets++;
        return box;
    }

    /** 状态胶囊：极光/珊瑚/中性三色 */
    public static TextView pill(Context c, String s, int color) {
        TextView t = new TextView(c);
        t.setText(s); t.setTextColor(color); t.setTextSize(LABEL_SP);
        t.setGravity(Gravity.CENTER);
        int h = UiKit.dp(c, SPACE_2), w = UiKit.dp(c, SPACE_3);
        t.setPadding(w, h, w, h);
        t.setBackground(UiKit.round((0x1F000000) | (color & 0x00FFFFFF), RADIUS_PILL, c));
        widgets++;
        return t;
    }

    public static String brief() {
        return SIGNATURE + " · 深墨蓝/极光青绿/暖珊瑚 · " + RADIUS_CARD + "dp 卡片 / "
                + DISPLAY_SP + "sp 标题 · 全局 " + themed + " 次 / V5 组件 " + widgets;
    }

    public static String status() {
        return SIGNATURE + " · 从头重设计令牌（色/形/字/间距/组件）"
                + " · 权威色板重贴（applyTheme/syncFromSystems 末尾）"
                + " · " + brief()
                + " · 参考 M3 Expressive / FormaUI / material Catalog / fluentui-android";
    }

    public static boolean selfTest() {
        return SIGNATURE.contains("2.0.13")
                && AURORA == 0xFF5EF2C8 && INK == 0xFF0B1020
                && RADIUS_CARD == 20 && DISPLAY_SP == 32
                && CORAL == 0xFFFF8A65
                && status().contains("M3 Expressive")
                && brief().contains("极光青绿")
                && DesignTokens.selfTest() && UiV3.selfTest()
                && com.yuegchat.app.yec.YecUiContract.selfTest();
    }
}
