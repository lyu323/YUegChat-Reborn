package com.yuegchat.app.ui;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.yuegchat.app.core.AppLog;
import com.yuegchat.app.core.Icons;
import com.yuegchat.app.core.Router;
import com.yuegchat.app.core.XmlUi;
import com.yuegchat.app.R;

/**
 * 全应用统一设计系统：色板、圆角、间距、字号缩放、沉浸式状态栏。
 * 界面仍由 Java 代码绘制（与原有 UI 源码一致），这里只提供统一的构造工具，
 * 避免各 Activity 各写一套颜色和 dp。
 */
public final class UiKit {
    public static final String PREF = "yuegchat_ui";

    // 赛博暗色色板（沿用原有主色，补齐层级）
    public static final int BG = 0xFF080A14;
    public static final int BG_DEEP = 0xFF0A0E17;
    public static final int CARD = 0xFF131729;
    public static final int CARD_2 = 0xFF1C2333;
    public static final int CARD_3 = 0xFF141A26;
    public static final int DIVIDER = 0xFF1E243F;
    public static int CYAN = 0xFF00D8C6;
    public static int CYAN_BRIGHT = 0xFF00E5FF;
    public static int BLUE = 0xFF297BFF;
    public static int PURPLE = 0xFF7C4DFF;
    public static final int ORANGE = 0xFFFF9100;
    public static final int DANGER = 0xFFFF3C4D;
    public static final int SUCCESS = 0xFF00E676;
    public static final int TEXT = 0xFFF8FBFF;
    // 1.0.33 全局可读性规范：副文本此前在深色/半透明卡片上发灰发虚，整体提亮一档
    public static final int TEXT_SUB = 0xFFC4D0E6;
    public static final int TEXT_MUTED = 0xFFA3B1D0;
    public static final int TEXT_FAINT = 0xFF7A88A8;

    /** 统一视觉规范：所有页面共用一套间距/圆角/层级，避免各页自定数值导致观感不齐 */
    public static final class Tokens {
        public static final int SPACE_XS = 4, SPACE_S = 8, SPACE_M = 14, SPACE_L = 20, SPACE_XL = 28;
        public static final int RADIUS_CARD = 16, RADIUS_ROW = 14, RADIUS_BTN = 12;
        public static final int TEXT_TITLE = 20, TEXT_BODY = 14, TEXT_SUBTITLE = 12, TEXT_CAPTION = 11;
        private Tokens() {}
    }

    // ---- 统一色板：由 applyTheme 按主题色档位动态设定主色 ----
    public static int C_00D8C6 = 0xFF00D8C6;
    public static int C_00E5FF = 0xFF00E5FF;
    public static int C_00E676 = 0xFF00E676;
    public static int C_00F0FF = 0xFF00F0FF;
    public static int C_080A14 = 0xFF080A14;
    public static int C_0A0A12 = 0xFF0A0A12;
    public static int C_0A0E17 = 0xFF0A0E17;
    public static int C_0F1A2B = 0xFF0F1A2B;
    public static int C_111520 = 0xFF111520;
    public static int C_141A26 = 0xFF141A26;
    public static int C_152238 = 0xFF152238;
    public static int C_1A00D8C6 = 0x1A00D8C6;
    public static int C_1A00E5FF = 0x1A00E5FF;
    public static int C_1A00F0FF = 0x1A00F0FF;
    public static int C_1A7C4DFF = 0x1A7C4DFF;
    public static int C_1AFF2A48 = 0x1AFF2A48;
    public static int C_1C2333 = 0xFF1C2333;
    public static int C_1E2838 = 0xFF1E2838;
    public static int C_1E3355 = 0xFF1E3355;
    public static int C_2200E5FF = 0x2200E5FF;
    public static int C_22FFFFFF = 0x22FFFFFF;
    public static int C_2A2F3D = 0xFF2A2F3D;
    public static int C_3300E5FF = 0x3300E5FF;
    public static int C_33FFFFFF = 0x33FFFFFF;
    public static int C_4400E5FF = 0x4400E5FF;
    public static int C_445566 = 0xFF445566;
    public static int C_44FFFFFF = 0x44FFFFFF;
    public static int C_6600E5FF = 0x6600E5FF;
    public static int C_66FFFFFF = 0x66FFFFFF;
    public static int C_7788AA = 0xFF7788AA;
    public static int C_7887A3 = 0xFF7887A3;
    public static int C_7C4DFF = 0xFF7C4DFF;
    public static int C_868FB8 = 0xFF868FB8;
    public static int C_A1B4D8 = 0xFFA1B4D8;
    public static int C_B0D8E0 = 0xFFB0D8E0;
    public static int C_B3FFFFFF = 0xB3FFFFFF;
    public static int C_E0FFFFFF = 0xE0FFFFFF;
    public static int C_E4EDF8 = 0xFFE4EDF8;
    public static int C_E6F7FA = 0xFFE6F7FA;
    public static int C_F0FDFF = 0xFFF0FDFF;
    public static int C_FF2A48 = 0xFFFF2A48;
    public static int C_FF5252 = 0xFFFF5252;
    public static int C_FF9100 = 0xFFFF9100;
    public static int C_FFD700 = 0xFFFFD700;
    public static int C_FFFFFF = 0xFFFFFFFF;

    /** 按主题色档位刷新主色，设置中心切换后调用（随后 recreate 当前页） */
    public static final int ACCENT_COUNT = 10;
    public static final int RADIUS_COUNT = 4;

    /** 页面 onResume 用：偏好未变化时什么都不做，变化时才同步色板（幂等、不清空无关缓存） */
    public static void applyThemeIfNeeded(Context c) {
        int a = prefs(c).getInt("accent", 0) % ACCENT_COUNT;
        int r = prefs(c).getInt("radius", 1) % RADIUS_COUNT;
        if (a != lastAccent || r != lastRadius) applyTheme(c);
    }

    private static volatile int lastAccent = -1;
    private static volatile int lastRadius = -1;

    /** 幂等主题同步：只有强调色/圆角档位真的变化才清缓存并重扫图标。
     *  1.0.30：旧版每次 onResume 都无条件 clearCache + IconStamp.reset，
     *  从二级页返回时整棵视图树的图标被重新 stamp 一遍 —— 就是「部分界面闪一下」的根因。 */
    public static void applyTheme(Context c) {
        int a = prefs(c).getInt("accent", 0) % ACCENT_COUNT;
        int r = prefs(c).getInt("radius", 1) % RADIUS_COUNT;
        boolean changed = (a != lastAccent || r != lastRadius);
        if (changed) {
            com.yuegchat.app.core.Icons.clearCache();
            com.yuegchat.app.core.IconStamp.reset();
            lastAccent = a; lastRadius = r;
        }
        // 先恢复默认青蓝色板
        CYAN = 0xFF00D8C6; CYAN_BRIGHT = 0xFF00E5FF; BLUE = 0xFF297BFF; PURPLE = 0xFF7C4DFF;
        C_00D8C6 = 0xFF00D8C6;
        C_00E5FF = 0xFF00E5FF;
        C_00E676 = 0xFF00E676;
        C_00F0FF = 0xFF00F0FF;
        C_080A14 = 0xFF080A14;
        C_0A0A12 = 0xFF0A0A12;
        C_0A0E17 = 0xFF0A0E17;
        C_0F1A2B = 0xFF0F1A2B;
        C_111520 = 0xFF111520;
        C_141A26 = 0xFF141A26;
        C_152238 = 0xFF152238;
        C_1A00D8C6 = 0x1A00D8C6;
        C_1A00E5FF = 0x1A00E5FF;
        C_1A00F0FF = 0x1A00F0FF;
        C_1A7C4DFF = 0x1A7C4DFF;
        C_1AFF2A48 = 0x1AFF2A48;
        C_1C2333 = 0xFF1C2333;
        C_1E2838 = 0xFF1E2838;
        C_1E3355 = 0xFF1E3355;
        C_2200E5FF = 0x2200E5FF;
        C_22FFFFFF = 0x22FFFFFF;
        C_2A2F3D = 0xFF2A2F3D;
        C_3300E5FF = 0x3300E5FF;
        C_33FFFFFF = 0x33FFFFFF;
        C_4400E5FF = 0x4400E5FF;
        C_445566 = 0xFF445566;
        C_44FFFFFF = 0x44FFFFFF;
        C_6600E5FF = 0x6600E5FF;
        C_66FFFFFF = 0x66FFFFFF;
        C_7788AA = 0xFF7788AA;
        C_7887A3 = 0xFF7887A3;
        C_7C4DFF = 0xFF7C4DFF;
        C_868FB8 = 0xFF868FB8;
        C_A1B4D8 = 0xFFA1B4D8;
        C_B0D8E0 = 0xFFB0D8E0;
        C_B3FFFFFF = 0xB3FFFFFF;
        C_E0FFFFFF = 0xE0FFFFFF;
        C_E4EDF8 = 0xFFE4EDF8;
        C_E6F7FA = 0xFFE6F7FA;
        C_F0FDFF = 0xFFF0FDFF;
        C_FF2A48 = 0xFFFF2A48;
        C_FF5252 = 0xFFFF5252;
        C_FF9100 = 0xFFFF9100;
        C_FFD700 = 0xFFFFD700;
        C_FFFFFF = 0xFFFFFFFF;
        if (a == 1) { // 霓虹紫
            C_00E5FF = 0xFFB388FF;
            C_00F0FF = 0xFFC9A7FF;
            C_00D8C6 = 0xFFA56EFF;
            C_3300E5FF = 0x33B388FF;
            C_1A00E5FF = 0x1AB388FF;
            C_4400E5FF = 0x44B388FF;
            C_2200E5FF = 0x22B388FF;
            C_7C4DFF = 0xFFFF9100;
            C_6600E5FF = 0x66B388FF;
        } else if (a == 2) { // 荧光绿
            C_00E5FF = 0xFF69F0AE;
            C_00F0FF = 0xFFB9F6CA;
            C_00D8C6 = 0xFF00E676;
            C_3300E5FF = 0x3369F0AE;
            C_1A00E5FF = 0x1A69F0AE;
            C_4400E5FF = 0x4469F0AE;
            C_2200E5FF = 0x2269F0AE;
            C_7C4DFF = 0xFF00B0FF;
            C_6600E5FF = 0x6669F0AE;
        } else if (a >= 3) {
            // 1.0.28：色板数据化，新增 4 套配色无需再堆 if/else
            int[] mains = {0xFFFF80AB, 0xFFFFB74D, 0xFF40C4FF, 0xFFDCE775,
                           0xFFF48FB1, 0xFF9575CD, 0xFFFF8A80};
            int[] brights = {0xFFFFB2C6, 0xFFFFD54F, 0xFF80D8FF, 0xFFF0F4C3,
                             0xFFFFCDD2, 0xFFD1C4E9, 0xFFFFCDD2};
            int[] dims = {0xFFFF4081, 0xFFFF9100, 0xFF00B0FF, 0xFFCDDC39,
                          0xFFEC407A, 0xFF7E57C2, 0xFFFF5252};
            int[] grads = {0xFFFF9100, 0xFFFF5252, 0xFF7C4DFF, 0xFF7C4DFF,
                           0xFFFF9100, 0xFF40C4FF, 0xFFFF9100};
            int k = Math.min(a - 3, mains.length - 1);
            int main = mains[k], bright = brights[k], dim = dims[k], grad = grads[k];
            C_00E5FF = main; C_00F0FF = bright; C_00D8C6 = dim;
            C_3300E5FF = (0x33000000) | (main & 0xFFFFFF);
            C_1A00E5FF = (0x1A000000) | (main & 0xFFFFFF);
            C_4400E5FF = (0x44000000) | (main & 0xFFFFFF);
            C_2200E5FF = (0x22000000) | (main & 0xFFFFFF);
            C_6600E5FF = (0x66000000) | (main & 0xFFFFFF);
            C_7C4DFF = grad;
        }
        CYAN = C_00D8C6; CYAN_BRIGHT = C_00E5FF; PURPLE = C_7C4DFF;
        BLUE = (a == 1) ? 0xFFFF9100 : ((a == 3 || a == 9) ? 0xFFFF5252 : 0xFF297BFF);
        try { Icons.clearCache(); } catch (Throwable ignored) {}
        // 2.0.12：主题刷新后重贴 V3 色板，再广播（监听者拿到的是新设计语言）
        try { com.yuegchat.app.design.UiV3.overlay(); } catch (Throwable ignored) {}
        // 1.0.41：玻璃叠层与动态效果已删除，静态主题只需刷新色板与图标缓存
        com.yuegchat.app.core.RefreshBus.emit(com.yuegchat.app.core.RefreshBus.THEME);
    }

    private UiKit() {}

    public static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    public static int dp(Context c, int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics());
    }

    /** 字号档位：0 小 / 1 标准 / 2 大 / 3 特大 */
    public static float textScale(Context c) {
        int i = prefs(c).getInt("text_scale", 1);
        switch (i) {
            case 0: return 0.90f;
            case 2: return 1.12f;
            case 3: return 1.25f;
            default: return 1.0f;
        }
    }

    /** 主题强调色档位：0 青蓝 / 1 紫 / 2 绿 / 3 樱粉 / 4 琥珀 / 5 冰蓝 */
    public static int accent(Context c) {
        int i = prefs(c).getInt("accent", 0) % ACCENT_COUNT;
        switch (i) {
            case 1: return 0xFFA56EFF;
            case 2: return SUCCESS;
            case 3: return 0xFFFF4081;
            case 4: return 0xFFFF9100;
            case 5: return 0xFF00B0FF;
            case 6: return 0xFFCDDC39;
            case 7: return 0xFFF48FB1;
            case 8: return 0xFF7E57C2;
            case 9: return 0xFFFF5252;
            default: return 0xFF00D8C6;
        }
    }

    public static int accentBright(Context c) {
        int i = prefs(c).getInt("accent", 0) % ACCENT_COUNT;
        switch (i) {
            case 1: return 0xFF9C7BFF;
            case 2: return 0xFF69F0AE;
            case 3: return 0xFFFF80AB;
            case 4: return 0xFFFFB74D;
            case 5: return 0xFF40C4FF;
            case 6: return 0xFFE6EE9C;
            case 7: return 0xFFFFCDD2;
            case 8: return 0xFFB39DDB;
            case 9: return 0xFFFF8A80;
            default: return CYAN_BRIGHT;
        }
    }

    public static String accentName(Context c) {
        int i = prefs(c).getInt("accent", 0) % ACCENT_COUNT;
        switch (i) {
            case 1: return "霓虹紫";
            case 2: return "荧光绿";
            case 3: return "樱花粉";
            case 4: return "琥珀橙";
            case 5: return "冰川蓝";
            case 6: return "青柠黄";
            case 7: return "玫瑰金";
            case 8: return "深空紫";
            case 9: return "烈焰红";
            default: return "赛博青蓝";
        }
    }

    public static String radiusName(Context c) {
        int i = prefs(c).getInt("radius", 1) % RADIUS_COUNT;
        switch (i) { case 0: return "紧凑"; case 2: return "圆润"; case 3: return "胶囊"; default: return "标准"; }
    }

    public static float radiusScale(Context c) {
        int i = prefs(c).getInt("radius", 1) % RADIUS_COUNT;
        switch (i) { case 0: return 0.55f; case 2: return 1.45f; case 3: return 2.0f; default: return 1.0f; }
    }

    public static String textScaleName(Context c) {
        int i = prefs(c).getInt("text_scale", 1);
        switch (i) { case 0: return "小"; case 2: return "大"; case 3: return "特大"; default: return "标准"; }
    }

    public static boolean immersive(Context c) {
        return prefs(c).getBoolean("immersive", true);
    }

    public static boolean animation(Context c) {
        return prefs(c).getBoolean("animation", true);
    }

    /** 统一状态栏 / 导航栏配色，避免各页面深浅不一 */
    public static void applyImmersive(Activity a) {
        if (!immersive(a)) return;
        try {
            Window w = a.getWindow();
            if (Build.VERSION.SDK_INT >= 21) {
                w.setStatusBarColor(BG_DEEP);
                w.setNavigationBarColor(BG_DEEP);
            }
            if (Build.VERSION.SDK_INT >= 23) {
                View v = w.getDecorView();
                // 深色背景用亮色状态栏图标
                v.setSystemUiVisibility(v.getSystemUiVisibility() & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
            }
        } catch (Throwable ignored) {}
    }

    /**
     * 递归把字号档位应用到整棵视图树（1.0.28 幂等重写）。
     *
     * 旧实现 t.setTextSize(t.getTextSize() * s) 是累乘：全局外观引擎每 220ms 布局回调
     * 调一次就再乘一次，点几下字号指数级放大到占满屏幕；且 s==1.0 时直接 return，
     * 调回「小/标准」也恢复不了，只能杀进程重开 —— 就是用户反馈的那个问题。
     *
     * 现在用 tag 保存「原始字号 + 上次应用值」，每次基于原始值计算目标值，
     * 只在偏差超过阈值时才 setTextSize（避免无谓触发 layout 形成正反馈）；
     * 标准档 s=1.0 会把字号恢复到原始值。外部代码主动改字号时自动重设基准。
     */
    public static void applyTextScale(Context c, View root) {
        if (root == null) return;
        float s = textScale(c);
        try { scaleTree(root, s, new int[]{0}); } catch (Throwable ignored) {}
    }

    private static void scaleTree(View v, float s, int[] budget) {
        if (v == null || budget[0]++ > 1600) return;
        // 1.0.40 打字修复：输入期间不对 EditText 调 setTextSize —— 软键盘弹出
        // 触发 OnGlobalLayout 风暴时反复改字号会重建输入法连接、丢合成文本与光标。
        if (v instanceof TextView && !(v instanceof android.widget.EditText)) {
            TextView t = (TextView) v;
            float cur = t.getTextSize();
            float base = cur, last = cur;
            Object tag = t.getTag(R.id.uiengine_tag);
            if (tag instanceof float[]) { base = ((float[]) tag)[0]; last = ((float[]) tag)[1]; }
            // 页面代码自己改过字号（非本引擎所为）→ 以当前值反推新基准
            if (Math.abs(cur - last) > 1.5f) base = cur / (s == 0f ? 1f : s);
            float target = base * s;
            if (Math.abs(cur - target) > 0.5f) t.setTextSize(TypedValue.COMPLEX_UNIT_PX, target);
            // 只有基准/目标变化时才写 tag，避免每次 220ms 扫描为整树 TextView 造新数组
            if (!(tag instanceof float[])
                    || ((float[]) tag)[0] != base || ((float[]) tag)[1] != target) {
                t.setTag(R.id.uiengine_tag, new float[]{base, target});
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) scaleTree(g.getChildAt(i), s, budget);
        }
    }

    public static GradientDrawable round(int color, int radiusDp, Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, (int) (radiusDp * radiusScale(c))));
        return d;
    }

    public static GradientDrawable stroke(int strokeColor, int widthDp, int radiusDp, Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(Color.TRANSPARENT);
        d.setCornerRadius(dp(c, (int) (radiusDp * radiusScale(c))));
        d.setStroke(dp(c, widthDp), strokeColor);
        return d;
    }

    public static GradientDrawable gradient(int c1, int c2, int radiusDp, Context c) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{c1, c2});
        d.setCornerRadius(dp(c, (int) (radiusDp * radiusScale(c))));
        return d;
    }

    /** 统一卡片容器 */
    /** 统一卡片容器：布局由 res/layout/view_card.xml 定义 */
    public static LinearLayout card(Context c) {
        LinearLayout l = (LinearLayout) XmlUi.card(c);
        // 1.0.41：纯静态底色，不再叠加任何玻璃/磨砂/特效层
        // 2.0.13 V5：20dp 大圆角 + 1dp 极光细描边
        GradientDrawable bg = round(C_1C2333, 20, c);
        try { bg.setStroke(dp(c, 1), (CYAN_BRIGHT & 0x00FFFFFF) | 0x2A000000); }
        catch (Throwable ignored) {}
        l.setBackground(bg);
        int pad = dp(c, Tokens.SPACE_M);
        l.setPadding(pad, pad, pad, pad);
        return l;
    }

    public static TextView text(Context c, String s, int sizeSp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sizeSp);
        t.setTextColor(color);
        return t;
    }

    public static TextView title(Context c, String s) {
        TextView t = text(c, s, 16, TEXT);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    public static TextView caption(Context c, String s) {
        return text(c, s, 12, TEXT_MUTED);
    }

    /** 分组小标题 */
    public static TextView section(Context c, String s) {
        TextView t = text(c, "▍ " + s, 12, accent(c));
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(c, 18), 0, dp(c, 8));
        return t;
    }

    /** 细分割线 */
    public static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(DIVIDER);
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
        return v;
    }

    /** XML 版分割线 drawable */
    public static View xmlDivider(Context c) {
        View v = new View(c);
        try { v.setBackground(c.getResources().getDrawable(R.drawable.bg_divider)); }
        catch (Throwable ignored) { v.setBackgroundColor(DIVIDER); }
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 1)));
        return v;
    }

    /** 统一设置行：XML 布局 view_row.xml + Java 绑定，不再逐控件 new */
    public static LinearLayout row(Context c, String title, String sub, String value,
                                   View.OnClickListener click) {
        LinearLayout l = (LinearLayout) XmlUi.row(c);
        TextView tt = XmlUi.v(l, R.id.row_title);
        tt.setText(title);
        TextView st = XmlUi.v(l, R.id.row_sub);
        if (sub != null && sub.length() > 0) st.setText(sub); else st.setVisibility(View.GONE);
        TextView vt = XmlUi.v(l, R.id.row_value);
        if (value != null) { vt.setText(value); vt.setTextColor(accent(c)); }
        else vt.setVisibility(View.GONE);
        TextView arrow = XmlUi.v(l, R.id.row_arrow);
        arrow.setTextColor(accent(c));
        if (click == null) arrow.setVisibility(View.GONE);
        else { l.setOnClickListener(click); press(l); }
        return l;
    }

    /** 与 row 同签名的图标行重载：图标按标题语义自动推断，便于全 App 统一接入 */
    public static LinearLayout iconRow(Context c, String title, String sub, String value,
                                       View.OnClickListener click) {
        return iconRow(c, Icons.of(title), title, sub, value, click);
    }

    /** 统一图标行：左侧矢量图标徽标 + 标题 + 副标题 + 右侧值，全 App 图标口径一致 */
    public static LinearLayout iconRow(Context c, String icon, String title, String sub,
                                       String value, View.OnClickListener click) {
        LinearLayout l = row(c, title, sub, value, click);
        String name = (icon != null && Icons.has(icon)) ? icon : Icons.of(title);
        ImageView iv = Icons.view(c, name, 20);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(c, 20), dp(c, 20));
        lp.rightMargin = dp(c, 12);
        iv.setLayoutParams(lp);
        l.addView(iv, 0);
        return l;
    }

    /** 统一主按钮 */
    public static TextView primaryButton(Context c, String s, View.OnClickListener click) {
        TextView t = text(c, s, 15, com.yuegchat.app.design.UiV5.INK);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        // 2.0.13 V5：极光青绿 → 深蓝渐变 + 12dp 控件圆角（从头重设计形态）
        try { t.setBackground(gradient(CYAN_BRIGHT, BLUE, 12, c)); }
        catch (Throwable ignored) { t.setBackgroundResource(R.drawable.bg_button); }
        t.setPadding(dp(c, Tokens.SPACE_M + 2), dp(c, 13), dp(c, Tokens.SPACE_M + 2), dp(c, 13));
        if (click != null) { t.setOnClickListener(click); press(t); }
        return t;
    }

    /**
     * 统一按压反馈（1.0.35 去闪再修）。
     * 1.0.33 版改的是 background drawable 的 alpha；旧版 UiEngine 会把背景换成
     * LayerDrawable（旧版玻璃叠层），一旦在按下期间发生 overlay/reconfigure，saved 恢复的
     * 就是已被替换的旧 drawable，或把 alpha 残留在整层玻璃上 → 卡片忽明忽暗，
     * 正是「部分功能一闪一闪」的隐藏源。现在只改 View 自身 alpha（不碰 drawable、
     * 不触发 layout），UP/CANCEL 精确回到 1，且不做任何动画。
     */
    public static void press(final View v) {
        if (v == null) return;
        try {
            v.setOnTouchListener(new View.OnTouchListener() {
                public boolean onTouch(View x, android.view.MotionEvent e) {
                    int a = e.getActionMasked();
                    if (a == android.view.MotionEvent.ACTION_DOWN) x.setAlpha(0.86f);
                    else if (a == android.view.MotionEvent.ACTION_UP
                            || a == android.view.MotionEvent.ACTION_CANCEL) x.setAlpha(1f);
                    return false;
                }
            });
        } catch (Throwable ignored) {}
    }

    /**
     * 局部刷新某一行的右侧值，替代整页 recreate()。
     * 主题/圆角/字号切换时由 UiEngine.repaint 生效，这里只同步文字，不再重建 Activity。
     */
    public static boolean updateRowValue(View root, String title, String value) {
        if (root == null || title == null) return false;
        try {
            if (root instanceof android.view.ViewGroup) {
                android.view.ViewGroup g = (android.view.ViewGroup) root;
                for (int i = 0; i < g.getChildCount(); i++) {
                    View child = g.getChildAt(i);
                    View tv = child.findViewById(R.id.row_title);
                    if (tv instanceof TextView && title.equals(((TextView) tv).getText().toString())) {
                        View vv = child.findViewById(R.id.row_value);
                        if (vv instanceof TextView) {
                            ((TextView) vv).setText(value);
                            ((TextView) vv).setTextColor(accent(child.getContext()));
                            return true;
                        }
                    }
                    if (updateRowValue(child, title, value)) return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    /** 统一空状态占位：XML 布局 view_empty.xml */
    public static LinearLayout empty(Context c, String icon, String title, String sub) {
        LinearLayout l = (LinearLayout) XmlUi.empty(c);
        ImageView iv = XmlUi.v(l, R.id.empty_icon);
        if (icon != null && Icons.has(icon))
            iv.setImageDrawable(com.yuegchat.app.core.BitmapGuard.drawable(
                    c.getResources(), Icons.bitmap(icon, TEXT_FAINT, dp(c, 34))));
        else { iv.setVisibility(View.GONE); }
        TextView t = XmlUi.v(l, R.id.empty_title); t.setText(title);
        TextView d = XmlUi.v(l, R.id.empty_sub); d.setText(sub);
        return l;
    }

    /** 统一页面顶栏：XML 布局 view_header.xml + 矢量图标 */
    public static LinearLayout header(Context c, String title, String sub, View.OnClickListener back) {
        LinearLayout h = (LinearLayout) XmlUi.header(c);
        LinearLayout backBox = XmlUi.v(h, R.id.header_back);
        ImageView bi = XmlUi.v(h, R.id.header_back_icon);
        bi.setImageDrawable(com.yuegchat.app.core.BitmapGuard.drawable(
                c.getResources(), Icons.bitmap(Icons.BACK, accent(c), dp(c, 16))));
        TextView t = XmlUi.v(h, R.id.header_title); t.setText(title);
        TextView sd = XmlUi.v(h, R.id.header_sub);
        if (sub != null && sub.length() > 0) sd.setText(sub); else sd.setVisibility(View.GONE);
        ImageView hi = XmlUi.v(h, R.id.header_icon);
        String ic = Icons.of(title);
        if (!Icons.TOOLBOX.equals(ic))
            hi.setImageDrawable(com.yuegchat.app.core.BitmapGuard.drawable(
                    c.getResources(), Icons.bitmap(ic, accent(c), dp(c, 22))));
        else hi.setVisibility(View.GONE);
        if (back != null) { backBox.setOnClickListener(back); press(backBox); }
        return h;
    }

    /** 统一页面骨架：ScrollView + 竖向内容容器 + 统一顶栏，调用方 setContentView(s.scroll) */
    public static class Screen {
        public android.widget.ScrollView scroll;
        public LinearLayout box;
    }

    public static Screen screen(final Activity a, String title, String sub) {
        Screen s = new Screen();
        s.scroll = (android.widget.ScrollView) XmlUi.screen(a);
        s.box = XmlUi.v(s.scroll, R.id.screen_box);
        s.box.addView(header(a, title, sub, new View.OnClickListener() {
            @Override public void onClick(View v) { Router.back(a); }
        }));
        a.setContentView(s.scroll);
        return s;
    }

    /** 复制文本到剪贴板（系统服务，不联网） */
    public static void copy(Context c, String label, String s) {
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                    c.getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText(label, s));
            toast(c, "已复制：" + label);
        } catch (Throwable t) { toast(c, "复制失败"); }
    }

    /**
     * 统一返回：无论从哪里进来（快捷菜单 / 通知 / 崩溃恢复），都回到主页而不是退出 App。
    /**
     * 统一返回（1.0.34 收口到 YEC 不退出契约）。
     * 旧实现：task root 时先 Router.home() 再无条件 a.finish()；
     * 若 a 本身就是主页（或刚被 Router.start 之后仍是 root），home 成功返回后
     * 直接 finish 掉栈里最后一个 Activity → 「点某个功能就回到桌面」反复修不好的真凶。
     * 现在一律由 YecGuard.safeBack 判定，主页/根页面只 moveTaskToBack，永不 finish。
     */
    public static void back(Activity a) {
        if (a == null) { try { a = com.yuegchat.app.App.foreground(); } catch (Throwable ignored) {} }
        com.yuegchat.app.yec.YecGuard.get().safeBack(a);
    }

    /** 统一页面跳转：带动效偏好 */
    public static void go(Activity a, Class<?> cls) { Router.go(a, cls); }

    /** Android 13+ 通知权限 */
    public static boolean notificationGranted(Context c) {
        if (Build.VERSION.SDK_INT < 33) return true;
        try { return c.checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED; }
        catch (Throwable t) { return false; }
    }

    public static void toast(Context c, String s) {
        try { Toast.makeText(c.getApplicationContext(), s, Toast.LENGTH_SHORT).show(); }
        catch (Throwable ignored) {}
    }
}
