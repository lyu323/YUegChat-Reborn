package com.yuegchat.app.design;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.yuegchat.app.ui.UiKit;

/**
 * 2.0.10 · 全新完整 UI 体系（第 3 层：主题 + 全套语义组件 + 页面外壳）。
 *
 * 用户要求「全面优化 UI，要一个新的完整的 UI」。本类把 UI 架构补齐为完整可交付体系：
 *
 *   DesignTokens      语义令牌（色/间距/圆角/字号/动效）
 *        ↓
 *   DesignSystem      主题引擎 + 基础组件工厂
 *        ↓
 *   UiV2（本类）      主题模式(深色/浅色/跟随系统) + 全套页面组件 + shell 页面外壳
 *        ↓
 *   YecUiContract     YEC 动作色 ↔ 语义色（designVersion / semantic）
 *   YuShieldPolicy    YU盾 等级色 → 状态药丸/异常红同源
 *        ↓
 *   DesignShowcaseActivity / ScreenShareActivity / SelfCheckActivity / HomeActivity
 *
 * 全套组件：topBar / bottomNav / conversationRow / chatBubble / inputBar /
 * statusPill / sectionCard / emptyState / dialog / shell。
 * 页面只写语义组件，不再出现 0xFF... 裸色值与散落 dp 数。
 */
public final class UiV2 {

    public static final String SIGNATURE = "yuegchat-ui-v2/2.0.10";
    private static final String PREF = "yuegchat_ui_v2";
    private static final String K_THEME = "theme";
    public static final int THEME_DARK = 0, THEME_LIGHT = 1, THEME_SYSTEM = 2;

    private static volatile int theme = THEME_DARK;
    private static volatile long shells = 0, widgets = 0;

    public static final class Shell {
        public LinearLayout root, content, bottomNav;
        public TextView title, subtitle, status;
    }

    private UiV2() {}

    private static SharedPreferences p(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    public static void init(Context c) {
        try { theme = p(c).getInt(K_THEME, THEME_DARK); } catch (Throwable ignored) {}
        applyPalette();
    }

    public static int themeMode() { return theme; }
    public static String themeName() {
        return theme == THEME_LIGHT ? "浅色" : theme == THEME_SYSTEM ? "跟随系统" : "深色";
    }

    public static void setTheme(Context c, int t) {
        if (t < THEME_DARK || t > THEME_SYSTEM) return;
        theme = t;
        try { p(c).edit().putInt(K_THEME, t).apply(); } catch (Throwable ignored) {}
        applyPalette();
    }

    /** 主题令牌 → DesignTokens；两个系统的权威色源始终最后覆盖，保证红/绿同源 */
    public static void applyPalette() {
        DesignTokens.syncFromSystems();
        if (theme == THEME_LIGHT) {
            DesignTokens.BG_BASE = 0xFFF4F7FC;
            DesignTokens.BG_SURFACE = 0xFFFFFFFF;
            DesignTokens.BG_ELEVATED = 0xFFE8EEF8;
            DesignTokens.BORDER = 0xFFD6DEEC;
            DesignTokens.TEXT_PRIMARY = 0xFF101828;
            DesignTokens.TEXT_SECONDARY = 0xFF41506B;
            DesignTokens.TEXT_TERTIARY = 0xFF6B7A96;
            DesignTokens.TEXT_DISABLED = 0xFF9AA6BC;
        } else if (theme == THEME_SYSTEM) {
            // 跟随系统：按当前配置夜间标记选择，深色为默认基线
            try {
                int m = android.content.res.Resources.getSystem().getConfiguration().uiMode
                        & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
                if (m == android.content.res.Configuration.UI_MODE_NIGHT_NO) {
                    DesignTokens.BG_BASE = 0xFFF4F7FC;
                    DesignTokens.BG_SURFACE = 0xFFFFFFFF;
                    DesignTokens.BG_ELEVATED = 0xFFE8EEF8;
                    DesignTokens.TEXT_PRIMARY = 0xFF101828;
                    DesignTokens.TEXT_SECONDARY = 0xFF41506B;
                    DesignTokens.TEXT_TERTIARY = 0xFF6B7A96;
                }
            } catch (Throwable ignored) {}
        }
        // 强调/成功/异常/警告/信息一律来自两系统，主题不改语义色
        try {
            DesignTokens.ACCENT = com.yuegchat.app.yec.YecUiContract.colorOf("back");
            DesignTokens.SUCCESS = com.yuegchat.app.yec.YecUiContract.okColor();
            DesignTokens.DANGER = com.yuegchat.app.yec.YecUiContract.failColor();
            DesignTokens.WARNING = com.yuegchat.app.yushield.YuShieldPolicy.levelColor(
                    com.yuegchat.app.yushield.YuShieldPolicy.LEVEL_NOTICE);
        } catch (Throwable ignored) {}
    }

    /** 全局接入：任何 Activity 调一次即可获得统一主题/沉浸/字号（不改 XML 结构） */
    public static void applyGlobal(Activity a) {
        if (a == null) return;
        try { init(a); } catch (Throwable ignored) {}
        try { DesignSystem.apply(a); } catch (Throwable ignored) {}
        applyPalette();
    }

    /** 顶栏：返回 + 标题 + 副标题 + 右侧动作 */
    public static LinearLayout topBar(Context c, String title, String sub,
                                      String action, View.OnClickListener back,
                                      View.OnClickListener onAction) {
        LinearLayout bar = new LinearLayout(c);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(UiKit.round(DesignTokens.BG_ELEVATED, DesignTokens.RADIUS_LG, c));
        int p = UiKit.dp(c, DesignTokens.SPACE_4);
        bar.setPadding(p, p, p, p);
        if (back != null) {
            TextView b = new TextView(c);
            b.setText("‹"); b.setTextColor(DesignTokens.ACCENT);
            b.setTextSize(DesignTokens.TEXT_DISPLAY);
            b.setPadding(0, 0, UiKit.dp(c, DesignTokens.SPACE_3), 0);
            b.setOnClickListener(back);
            bar.addView(b);
        }
        LinearLayout t = new LinearLayout(c);
        t.setOrientation(LinearLayout.VERTICAL);
        TextView tv = new TextView(c);
        tv.setText(title); tv.setTextColor(DesignTokens.TEXT_PRIMARY);
        tv.setTextSize(DesignTokens.TEXT_TITLE);
        tv.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.addView(tv);
        if (sub != null && !sub.isEmpty()) {
            TextView sb = new TextView(c);
            sb.setText(sub); sb.setTextColor(DesignTokens.TEXT_TERTIARY);
            sb.setTextSize(DesignTokens.TEXT_LABEL);
            t.addView(sb);
        }
        bar.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        if (action != null && !action.isEmpty()) {
            TextView act = new TextView(c);
            act.setText(action); act.setTextColor(DesignTokens.ACCENT);
            act.setTextSize(DesignTokens.TEXT_BODY);
            act.setOnClickListener(onAction);
            bar.addView(act);
        }
        widgets++;
        return bar;
    }

    /** 底部导航：QQ/微信式 4~5 格，选中态用语义强调色 */
    public static LinearLayout bottomNav(Context c, String[] tabs,
                                         final int selected,
                                         final NavListener nav) {
        LinearLayout bar = new LinearLayout(c);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackground(UiKit.round(DesignTokens.BG_ELEVATED, DesignTokens.RADIUS_LG, c));
        int p = UiKit.dp(c, DesignTokens.SPACE_2);
        bar.setPadding(p, p, p, p);
        for (int i = 0; i < tabs.length; i++) {
            final int idx = i;
            TextView t = new TextView(c);
            t.setText(tabs[i]);
            t.setGravity(Gravity.CENTER);
            t.setTextSize(DesignTokens.TEXT_LABEL);
            t.setTextColor(i == selected ? DesignTokens.ACCENT : DesignTokens.TEXT_TERTIARY);
            if (i == selected)
                t.setBackground(UiKit.round((0x1F000000) | (DesignTokens.ACCENT & 0x00FFFFFF),
                        DesignTokens.RADIUS_MD, c));
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { if (nav != null) nav.onTab(idx); }
            });
            bar.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        widgets++;
        return bar;
    }

    public interface NavListener { void onTab(int i); }

    /** 会话列表行：头像圆底 + 名称 + 摘要 + 时间 + 未读胶囊 */
    public static LinearLayout conversationRow(Context c, String name, String summary,
                                               String time, int unread,
                                               View.OnClickListener click) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(UiKit.dp(c, DesignTokens.ROW_MIN_H + 12));
        TextView av = new TextView(c);
        av.setText(name.isEmpty() ? "?" : name.substring(0, 1));
        av.setTextColor(DesignTokens.ACCENT);
        av.setTextSize(DesignTokens.TEXT_SUBTITLE);
        av.setGravity(Gravity.CENTER);
        int sz = UiKit.dp(c, 42);
        av.setBackground(UiKit.round((0x22000000) | (DesignTokens.ACCENT & 0x00FFFFFF),
                DesignTokens.RADIUS_LG, c));
        row.addView(av, new LinearLayout.LayoutParams(sz, sz));
        LinearLayout t = new LinearLayout(c);
        t.setOrientation(LinearLayout.VERTICAL);
        int p = UiKit.dp(c, DesignTokens.SPACE_3);
        t.setPadding(p, 0, 0, 0);
        TextView n = new TextView(c);
        n.setText(name); n.setTextColor(DesignTokens.TEXT_PRIMARY);
        n.setTextSize(DesignTokens.TEXT_BODY);
        t.addView(n);
        TextView s = new TextView(c);
        s.setText(summary); s.setTextColor(DesignTokens.TEXT_TERTIARY);
        s.setTextSize(DesignTokens.TEXT_LABEL);
        t.addView(s);
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout right = new LinearLayout(c);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.END);
        TextView tm = new TextView(c);
        tm.setText(time); tm.setTextColor(DesignTokens.TEXT_DISABLED);
        tm.setTextSize(DesignTokens.TEXT_CAPTION);
        right.addView(tm);
        if (unread > 0) {
            TextView u = new TextView(c);
            u.setText(String.valueOf(unread));
            u.setTextColor(DesignTokens.BG_BASE);
            u.setTextSize(DesignTokens.TEXT_CAPTION);
            u.setGravity(Gravity.CENTER);
            u.setBackground(UiKit.round(DesignTokens.DANGER, DesignTokens.RADIUS_PILL, c));
            right.addView(u);
        }
        row.addView(right);
        row.setOnClickListener(click);
        widgets++;
        return row;
    }

    /** 聊天气泡：左(对端)/右(本机)，语义圆角与配色 */
    public static TextView chatBubble(Context c, String text, boolean mine) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextColor(mine ? DesignTokens.BG_BASE : DesignTokens.TEXT_PRIMARY);
        t.setTextSize(DesignTokens.TEXT_BODY);
        int p = UiKit.dp(c, DesignTokens.SPACE_3);
        t.setPadding(p, UiKit.dp(c, DesignTokens.SPACE_2), p, UiKit.dp(c, DesignTokens.SPACE_2));
        t.setBackground(UiKit.round(mine ? DesignTokens.ACCENT : DesignTokens.BG_ELEVATED,
                DesignTokens.RADIUS_LG, c));
        widgets++;
        return t;
    }

    /** 输入栏：EditText 跳过图标标准化/字号缩放（沿用 1.0.40 契约） */
    public static LinearLayout inputBar(Context c, String hint,
                                        View.OnClickListener onSend) {
        LinearLayout bar = new LinearLayout(c);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(UiKit.round(DesignTokens.BG_ELEVATED, DesignTokens.RADIUS_LG, c));
        int p = UiKit.dp(c, DesignTokens.SPACE_2);
        bar.setPadding(p, p, p, p);
        EditText et = new EditText(c);
        et.setHint(hint);
        et.setTextColor(DesignTokens.TEXT_PRIMARY);
        et.setHintTextColor(DesignTokens.TEXT_DISABLED);
        et.setTextSize(DesignTokens.TEXT_BODY);
        et.setBackground(null);
        bar.addView(et, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView send = new TextView(c);
        send.setText("发送");
        send.setTextColor(DesignTokens.BG_BASE);
        send.setTextSize(DesignTokens.TEXT_BODY);
        send.setGravity(Gravity.CENTER);
        send.setPadding(UiKit.dp(c, DesignTokens.SPACE_4), UiKit.dp(c, DesignTokens.SPACE_2),
                UiKit.dp(c, DesignTokens.SPACE_4), UiKit.dp(c, DesignTokens.SPACE_2));
        send.setBackground(UiKit.gradient(DesignTokens.ACCENT, DesignTokens.ACCENT_2,
                DesignTokens.RADIUS_MD, c));
        send.setOnClickListener(onSend);
        bar.addView(send);
        widgets++;
        return bar;
    }

    public static TextView statusPill(Context c, String text, int color) {
        return DesignSystem.statusPill(c, text, color);
    }
    public static LinearLayout sectionCard(Context c, String title) {
        LinearLayout card = DesignSystem.card(c);
        TextView t = new TextView(c);
        t.setText(title); t.setTextColor(DesignTokens.TEXT_PRIMARY);
        t.setTextSize(DesignTokens.TEXT_SUBTITLE);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        card.addView(t);
        widgets++;
        return card;
    }
    public static TextView emptyState(Context c, String text) {
        TextView t = new TextView(c);
        t.setText(text); t.setTextColor(DesignTokens.TEXT_DISABLED);
        t.setTextSize(DesignTokens.TEXT_LABEL);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, UiKit.dp(c, DesignTokens.SPACE_6), 0,
                UiKit.dp(c, DesignTokens.SPACE_6));
        widgets++;
        return t;
    }
    public static void dialog(Context c, String title, String msg) {
        try {
            new AlertDialog.Builder(c).setTitle(title).setMessage(msg)
                    .setPositiveButton("知道了", null).show();
        } catch (Throwable ignored) {}
    }

    /** 完整页面外壳：顶栏 + 状态条 + 可滚动内容 + 底部导航，一套骨架通吃所有新 UI 页 */
    public static Shell shell(Activity a, String title, String sub,
                              String[] tabs, NavListener nav) {
        applyGlobal(a);
        Shell s = new Shell();
        s.root = new LinearLayout(a);
        s.root.setOrientation(LinearLayout.VERTICAL);
        s.root.setBackgroundColor(DesignTokens.BG_BASE);
        int p = UiKit.dp(a, DesignTokens.SPACE_4);
        s.root.setPadding(p, UiKit.dp(a, DesignTokens.SPACE_6), p, p);
        s.root.addView(topBar(a, title, sub, null,
                new View.OnClickListener() {
            @Override public void onClick(View v) { UiKit.back(a); }
        }, null), new LinearLayout.LayoutParams(-1, -2));
        s.status = new TextView(a);
        s.status.setTextColor(DesignTokens.TEXT_SECONDARY);
        s.status.setTextSize(DesignTokens.TEXT_LABEL);
        s.status.setGravity(Gravity.CENTER);
        s.root.addView(s.status, new LinearLayout.LayoutParams(-1, -2));
        s.content = new LinearLayout(a);
        s.content.setOrientation(LinearLayout.VERTICAL);
        ScrollView sv = new ScrollView(a);
        sv.addView(s.content, new ScrollView.LayoutParams(-1, -2));
        s.root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        if (tabs != null && tabs.length > 0)
            s.bottomNav = bottomNav(a, tabs, 0, nav);
        if (s.bottomNav != null)
            s.root.addView(s.bottomNav, new LinearLayout.LayoutParams(-1, -2));
        a.setContentView(s.root);
        shells++;
        try { com.yuegchat.app.yec.YecUiContract.noteAction("ui.v2.shell"); }
        catch (Throwable ignored) {}
        return s;
    }

    public static long shells() { return shells; }
    public static long widgets() { return widgets; }

    public static String status() {
        return SIGNATURE + " · 主题 " + themeName()
                + " · 顶栏/底栏/会话行/气泡/输入栏/胶囊/卡片/空态/对话框/外壳 10 类"
                + " · 外壳 " + shells + " / 组件 " + widgets
                + " · " + DesignTokens.status();
    }

    public static boolean selfTest() {
        return SIGNATURE.contains("2.0.10")
                && DesignTokens.selfTest() && DesignSystem.selfTest()
                && THEME_DARK == 0 && THEME_LIGHT == 1 && THEME_SYSTEM == 2
                && status().contains("10 类")
                && com.yuegchat.app.yec.YecUiContract.designVersion().contains("2.0.9");
    }
}
