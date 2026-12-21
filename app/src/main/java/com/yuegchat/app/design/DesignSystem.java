package com.yuegchat.app.design;

import android.app.Activity;
import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.yuegchat.app.ui.UiKit;

/**
 * 2.0.9 · 统一 UI 架构 / 设计系统引擎（第 2 层：主题 + 组件工厂）。
 *
 * 重新设计的分层（旧架构是「50+ Activity 各自直接调 UiKit 的裸色值与 dp 数」）：
 *
 *   DesignTokens      语义令牌（色/间距/圆角/字号/动效）
 *        ↓
 *   DesignSystem      主题引擎 + 语义化组件工厂（本类）
 *        ↓
 *   YecUiContract     YEC 动作色 ↔ 设计令牌的映射与分发留痕
 *        ↓
 *   YuShieldPolicy    YU盾 风险等级色 → 状态药丸/异常红同源
 *        ↓
 *   页面             只写「screen / card / statusPill / action」，不再出现 0xFF... 魔法数
 *
 * 兼容策略：不推翻现有 UiKit（50+ 页面仍可用），新架构作为**统一上层**逐步接管；
 * 关键页面（屏幕共享、架构自检、YU盾）已全量接入。
 */
public final class DesignSystem {

    public static final String SIGNATURE = "yuegchat-ui-arch/2.0.9";
    private static volatile long screens = 0, components = 0;

    public static final class Screen {
        public ScrollView scroll;
        public LinearLayout box;
        public TextView statusLine;
    }

    private DesignSystem() {}

    /** 统一页面入口：主题/沉浸/字号/语义色一次到位 */
    public static void apply(Activity a) {
        if (a == null) return;
        try { UiKit.applyImmersive(a); } catch (Throwable ignored) {}
        try { UiKit.applyThemeIfNeeded(a); } catch (Throwable ignored) {}
        DesignTokens.syncFromSystems();
    }

    /** 语义化屏幕：滚动容器 + 新头部 + 状态条 + 内容盒 */
    public static Screen screen(final Activity a, String title, String sub) {
        apply(a);
        Screen s = new Screen();
        s.scroll = new ScrollView(a);
        s.scroll.setBackgroundColor(DesignTokens.BG_BASE);
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(UiKit.dp(a, DesignTokens.SPACE_4), UiKit.dp(a, DesignTokens.SPACE_6),
                UiKit.dp(a, DesignTokens.SPACE_4), UiKit.dp(a, DesignTokens.SPACE_6));
        s.scroll.addView(root, new ScrollView.LayoutParams(-1, -1));

        // 头部：返回动作（BACK 语义色）+ 标题 + 副标题
        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setBackground(UiKit.round(DesignTokens.BG_ELEVATED,
                DesignTokens.RADIUS_XL, a));
        int pad = UiKit.dp(a, DesignTokens.SPACE_5);
        head.setPadding(pad, pad, pad, pad);
        TextView back = new TextView(a);
        back.setText("‹ 返回");
        back.setTextColor(DesignTokens.ACCENT);
        back.setTextSize(DesignTokens.TEXT_BODY);
        back.setPadding(0, 0, 0, UiKit.dp(a, DesignTokens.SPACE_2));
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { UiKit.back(a); }
        });
        head.addView(back);
        TextView tv = new TextView(a);
        tv.setText(title);
        tv.setTextColor(DesignTokens.TEXT_PRIMARY);
        tv.setTextSize(DesignTokens.TEXT_TITLE);
        tv.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        head.addView(tv);
        if (sub != null && !sub.isEmpty()) {
            TextView sb = new TextView(a);
            sb.setText(sub);
            sb.setTextColor(DesignTokens.TEXT_TERTIARY);
            sb.setTextSize(DesignTokens.TEXT_LABEL);
            sb.setPadding(0, UiKit.dp(a, DesignTokens.SPACE_1), 0, 0);
            head.addView(sb);
        }
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, -2);
        hp.bottomMargin = UiKit.dp(a, DesignTokens.SPACE_4);
        root.addView(head, hp);

        s.statusLine = new TextView(a);
        s.statusLine.setTextColor(DesignTokens.TEXT_SECONDARY);
        s.statusLine.setTextSize(DesignTokens.TEXT_LABEL);
        s.statusLine.setGravity(Gravity.CENTER);
        root.addView(s.statusLine, new LinearLayout.LayoutParams(-1, -2));

        s.box = new LinearLayout(a);
        s.box.setOrientation(LinearLayout.VERTICAL);
        root.addView(s.box, new LinearLayout.LayoutParams(-1, -2));
        a.setContentView(s.scroll);
        screens++;
        components += 4;
        try { com.yuegchat.app.yec.YecUiContract.noteAction("ui.screen"); }
        catch (Throwable ignored) {}
        return s;
    }

    /** 语义卡片：圆角 + 细边框 + 统一内距 */
    public static LinearLayout card(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(UiKit.stroke(DesignTokens.BORDER, 1, DesignTokens.RADIUS_LG, c));
        int p = UiKit.dp(c, DesignTokens.SPACE_4);
        l.setPadding(p, p, p, p);
        components++;
        return l;
    }

    /** 状态药丸：颜色来自 YU盾 等级色 / YEC 动作色，语义一致 */
    public static TextView statusPill(Context c, String text, int color) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextColor(color);
        t.setTextSize(DesignTokens.TEXT_LABEL);
        t.setGravity(Gravity.CENTER);
        t.setPadding(UiKit.dp(c, DesignTokens.SPACE_3), UiKit.dp(c, DesignTokens.SPACE_2),
                UiKit.dp(c, DesignTokens.SPACE_3), UiKit.dp(c, DesignTokens.SPACE_2));
        t.setBackground(UiKit.round((0x1F000000) | (color & 0x00FFFFFF),
                DesignTokens.RADIUS_PILL, c));
        components++;
        return t;
    }

    /** 主操作按钮：强调色渐变，统一高度与圆角 */
    public static TextView primaryButton(Context c, String text, View.OnClickListener click) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextColor(DesignTokens.BG_BASE);
        t.setTextSize(DesignTokens.TEXT_SUBTITLE);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setHeight(UiKit.dp(c, DesignTokens.BUTTON_H));
        t.setBackground(UiKit.gradient(DesignTokens.ACCENT, DesignTokens.ACCENT_2,
                DesignTokens.RADIUS_MD, c));
        t.setOnClickListener(click);
        components++;
        return t;
    }

    /** 语义行：图标底 + 标题 + 详情 + 状态值 */
    public static LinearLayout row(Context c, String title, String detail,
                                  String value, int valueColor) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setMinimumHeight(UiKit.dp(c, DesignTokens.ROW_MIN_H));
        l.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView a = new TextView(c);
        a.setText(title); a.setTextColor(DesignTokens.TEXT_PRIMARY);
        a.setTextSize(DesignTokens.TEXT_BODY);
        texts.addView(a);
        if (detail != null && !detail.isEmpty()) {
            TextView b = new TextView(c);
            b.setText(detail); b.setTextColor(DesignTokens.TEXT_TERTIARY);
            b.setTextSize(DesignTokens.TEXT_LABEL);
            texts.addView(b);
        }
        l.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
        if (value != null && !value.isEmpty()) {
            TextView v = new TextView(c);
            v.setText(value); v.setTextColor(valueColor);
            v.setTextSize(DesignTokens.TEXT_LABEL);
            l.addView(v);
        }
        components++;
        return l;
    }

    public static long screens() { return screens; }
    public static long components() { return components; }

    public static String status() {
        return SIGNATURE + " · DesignTokens + 主题引擎 + 语义组件工厂"
                + " · 屏幕 " + screens + " / 组件 " + components
                + " · " + DesignTokens.status();
    }

    public static boolean selfTest() {
        return SIGNATURE.contains("2.0.9")
                && DesignTokens.selfTest()
                && com.yuegchat.app.yec.YecUiContract.designVersion()
                        .contains("2.0.9")
                && com.yuegchat.app.yushield.YuShieldPolicy.levelColor(
                        com.yuegchat.app.yushield.YuShieldPolicy.LEVEL_HIGH)
                        == DesignTokens.DANGER
                && status().contains("语义组件工厂");
    }
}
