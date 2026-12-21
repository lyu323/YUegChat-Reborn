package com.yuegchat.app.core;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import com.yuegchat.app.ui.UiKit;

import java.util.WeakHashMap;

/**
 * 全局图标标准化器：对应微信 / QQ 的「单色线性图标 + 固定图标槽 + 统一 chevron」行结构。
 *
 * 不改上百处 setText 调用点，而是在布局稳定后遍历视图树，把 TextView 文本前缀里的
 * emoji / Unicode 几何符号剥离，改用 Icons 矢量图标作为 compoundDrawable 左图标。
 * 用 compoundDrawable 而非插 ImageView，好处是不破坏 LayoutParams(weight)、gravity、
 * 点击事件与 XML 行结构；动态刷新的列表由 GlobalLayoutListener 持续覆盖。
 */
public final class IconStamp {

    private static final String NO_ICON = "yueg_no_icon";
    private static final WeakHashMap<TextView, String> DONE = new WeakHashMap<TextView, String>();
    private static final int MAX_NODES = 1400;

    private IconStamp() {}

    public static void tagNoIcon(View v) { if (v != null) v.setTag(NO_ICON); }

    /** 主题切换后强制重新着色所有已处理 TextView */
    public static void reset() { synchronized (DONE) { DONE.clear(); } }

    /**
     * 1.0.33：旧版自己注册了一个从不移除的 OnGlobalLayoutListener。
     * 每次 stamp() 里 tv.setText(rest) 都会触发 requestLayout → OnGlobalLayout →
     * 又全树 scan → 与旧版 UiEngine 的回调、玻璃叠层 invalidate 叠成正反馈，
     * 点按钮/滑动时就是持续「闪一下」。现在外观调度统一收敛到 UiEngine（唯一入口），
     * 这里只保留页面主动调用的 apply()，不再监听布局。
     */
    private static final WeakHashMap<Activity, Boolean> WATCHED = new WeakHashMap<Activity, Boolean>();

    public static void watch(final Activity a) {
        if (a == null) return;
        final View root = a.getWindow().getDecorView();
        root.post(new Runnable() { @Override public void run() {
            try { scan(root, a, new int[]{0}); } catch (Throwable t) { AppLog.e("IconStamp", t); }
        }});
    }

    /** 供页面主动调用（如刷新列表后立即标准化） */
    public static void apply(Activity a) {
        if (a == null) return;
        try { scan(a.getWindow().getDecorView(), a, new int[]{0}); } catch (Throwable ignored) {}
    }

    private static void scan(View v, Activity a, int[] budget) {
        if (v == null || budget[0]++ > MAX_NODES) return;
        if (v instanceof TextView && !(v instanceof EditText)) stamp((TextView) v, a);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) scan(g.getChildAt(i), a, budget);
        }
    }

    private static void stamp(TextView tv, Activity a) {
        if (tv == null || NO_ICON.equals(tv.getTag())) return;
        // 1.0.40 打字修复：EditText 继承 TextView，旧版会对其 setText(rest) +
        // setCompoundDrawables，直接破坏输入法合成态（composing text）、光标与
        // 已输入内容，表现为「打字输入不了 / 输入丢字」。输入框一律不参与图标标准化。
        if (tv instanceof EditText) return;
        if (tv.isFocused()) return;
        CharSequence cs = tv.getText();
        if (cs == null) return;
        String raw = cs.toString();
        String prev = DONE.get(tv);
        if (prev != null && prev.equals(raw)) return;   // 已处理且文本未变
        DONE.put(tv, raw);
        if (raw.isEmpty()) return;

        String symbol = leadingSymbol(raw);
        if (symbol == null) return;
        String rest = raw.substring(symbol.length()).trim();
        String icon;

        if (rest.isEmpty()) {
            // 单个符号：行尾 chevron、菜单、徽章、状态符号
            if (symbol.equals("›") || symbol.equals("▸")) icon = Icons.CHEVRON;
            else if (symbol.equals("☰")) icon = Icons.MENU;
            else if (symbol.equals("✕") || symbol.equals("×")) icon = Icons.CLOSE;
            else if (symbol.equals("＋") || symbol.equals("+")) icon = Icons.ADD;
            else if (symbol.equals("🔍") || symbol.equals("⌕")) icon = Icons.SEARCH;
            else if (symbol.equals("♛") || symbol.equals("👑")) icon = Icons.VIP;
            else if (symbol.equals("⚙") || symbol.equals("⚙️")) icon = Icons.SETTINGS;
            else if (symbol.equals("✎") || symbol.equals("📝")) icon = Icons.EDIT;
            else if (symbol.equals("⬡")) icon = Icons.HEX;
            else if (symbol.equals("◈") || symbol.equals("🔷") || symbol.equals("💠")) icon = Icons.DIAMOND;
            else if (symbol.equals("☆") || symbol.equals("⭐")) icon = Icons.COLLECTION;
            else if (symbol.equals("▤") || symbol.equals("📁")) icon = Icons.FILE;
            else if (symbol.equals("▣")) icon = Icons.QR;
            else if (symbol.equals("▷")) icon = Icons.TERMINAL;
            else if (symbol.equals("⚿") || symbol.equals("🔒")) icon = Icons.SHIELD;
            else if (symbol.equals("◇")) icon = Icons.SPARKLE;
            else if (symbol.equals("✅") || symbol.equals("☑")) icon = Icons.CHECK;
            else if (symbol.equals("⬇") || symbol.equals("📥")) icon = Icons.IMPORT;
            else if (symbol.equals("📤")) icon = Icons.EXPORT;
            else if (symbol.equals("❓")) icon = Icons.HELP;
            else if (symbol.equals("📛")) icon = Icons.BADGE;
            else if (symbol.equals("🔶") || symbol.equals("🔹")) icon = Icons.DIAMOND;
            else if (symbol.equals("👤")) icon = Icons.USERCARD;
            else if (symbol.equals("🧩")) icon = Icons.PLUGIN;
            else if (symbol.equals("👥")) icon = Icons.GROUP;
            else if (symbol.equals("📞")) icon = Icons.PHONE;
            else if (symbol.equals("📹")) icon = Icons.VIDEO;
            else if (symbol.equals("📎")) icon = Icons.ATTACH;
            else if (symbol.equals("📷")) icon = Icons.CAMERA;
            else if (symbol.equals("🚪")) icon = Icons.LOGOUT;
            else { DONE.put(tv, raw); return; }
        } else {
            // 符号 + 文案：只有命中已知功能语义才改，避免误伤用户消息正文
            icon = Icons.matchStrict(rest);
            if (icon == null) { DONE.put(tv, raw); return; }
        }

        int color = iconColor(tv, a, symbol);
        float sp = tv.getTextSize() / a.getResources().getDisplayMetrics().scaledDensity;
        int dp = (int) (sp * 1.05f);
        if (dp < 16) dp = 16; if (dp > 30) dp = 30;
        int px = UiKit.dp(a, dp);
        Drawable d = com.yuegchat.app.core.BitmapGuard.drawable(a.getResources(), Icons.bitmap(icon, color, px));
        d.setBounds(0, 0, px, px);
        try {
            DONE.put(tv, rest);   // 先登记处理后的文本，setText 触发的布局回调不会二次 stamp
            tv.setText(rest);
            tv.setCompoundDrawables(d, null, null, null);
            tv.setCompoundDrawablePadding(UiKit.dp(a, rest.isEmpty() ? 0 : 10));
        } catch (Throwable t) { AppLog.e("IconStamp.stamp", t); }
    }

    /** 保留原有色彩层级：白字→主题色，有彩色→沿用该色；徽章按色板分色 */
    private static int iconColor(TextView tv, Activity a, String symbol) {
        int tc = tv.getCurrentTextColor();
        int rgb = tc & 0x00FFFFFF;
        if (rgb == 0x00F8FBFF || rgb == 0x00FFFFFF || rgb == 0x00E4EDF8
                || rgb == 0x00F0FDFF || rgb == 0x00B3C0D8) return UiKit.accent(a);
        if (rgb == 0x00FFD700 && (symbol.equals("VIP") || symbol.equals("👑"))) return UiKit.C_FFD700;
        // 彩色 emoji 徽章 → 统一色板分色，不再由 ROM 决定颜色
        if (symbol.equals("🔷")) return UiKit.BLUE;
        if (symbol.equals("🔶")) return UiKit.ORANGE;
        if (symbol.equals("💠")) return UiKit.accent(a);
        if (symbol.equals("🔹")) return UiKit.PURPLE;
        if (symbol.equals("📛")) return UiKit.DANGER;
        if (tc == Color.TRANSPARENT || (tc >>> 24) < 0x80) return UiKit.accent(a);
        return tc;
    }

    /** 取出作为图标使用的前导符号（emoji / 几何 / 箭头 / 装饰符） */
    private static String leadingSymbol(String s) {
        int i = 0;
        int cp = s.codePointAt(0);
        int n = Character.charCount(cp);
        if (isIconCodePoint(cp)) i = n;
        else return null;
        // 变体选择符 U+FE0F / 零宽连接符序列
        while (i < s.length()) {
            int c = s.codePointAt(i);
            if (c == 0xFE0F || c == 0xFE0E || c == 0x200D) { i += Character.charCount(c); continue; }
            if (c == 0x20 || c == 0xA0) { i += Character.charCount(c); continue; }
            if (isIconCodePoint(c) && i < 6) { i += Character.charCount(c); continue; }
            break;
        }
        return s.substring(0, i);
    }

    private static boolean isIconCodePoint(int c) {
        if (c >= 0x1F000 && c <= 0x1FAFF) return true;            // emoji
        if (c >= 0x2190 && c <= 0x2BFF) return true;              // 箭头/几何/装饰/杂项符号
        if (c >= 0x2600 && c <= 0x27BF) return true;              // 杂项符号/dingbat
        if (c == 0xFE0F || c == 0x20E3) return true;
        if (c == 0xFF0B || c == 0xFF0B) return true;              // 全角 ＋（顶栏入口）
        if (c >= 0x2300 && c <= 0x23FF) return true;              // ⌕ 等技术符号
        return false;
    }
}
