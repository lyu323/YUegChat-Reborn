package com.yuegchat.app.ui;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.yuegchat.app.R;
import com.yuegchat.app.core.Icons;
import com.yuegchat.app.core.RustCore;

/**
 * 全应用统一弹窗组件（1.0.17 起）。
 *
 * 取代散落各页面的 AlertDialog.Builder 白底方块 / emoji 标题 / 系统灰按钮：
 *   · 霓虹暗色圆角卡片 + 顶部渐变细线（色值由 Rust 核心层 palette 提供）
 *   · 矢量图标槽 + 17sp 标题 + ✕ 关闭
 *   · 内容卡片、可选中正文、渐变分隔线
 *   · 主按钮青蓝渐变 / 次按钮描边，统一按压反馈
 * 系统弹窗主题同时由 Theme.YUegChat.Dialog.Alert 兜底，未迁移的 Builder 也统一观感。
 */
public final class CyberDialog {

    /** Dialog → 三个按钮 View，供 CyberBuilder 兼容旧 builder.create().getButton(-1) 写法 */
    private static final java.util.WeakHashMap<Dialog, View[]> BUTTONS =
            new java.util.WeakHashMap<Dialog, View[]>();

    public static View[] buttonsOf(Dialog d) {
        if (d == null) return null;
        synchronized (BUTTONS) { return BUTTONS.get(d); }
    }

    private CyberDialog() {}

    public static Dialog show(Activity a, String icon, String title, String message) {
        return show(a, icon, title, message, "知道了", null, null, null);
    }

    public static Dialog custom(Activity a, String icon, String title, View body,
                                String positive, Runnable onPositive,
                                String negative, Runnable onNegative) {
        return build(a, icon, title, null, body, positive, onPositive,
                negative, onNegative, null, null);
    }

    /** 三按钮版本：中性按钮（如「删除好友」）与正/负按钮同排 */
    public static Dialog custom3(Activity a, String icon, String title, View body,
                                 String positive, Runnable onPositive,
                                 String neutral, Runnable onNeutral,
                                 String negative, Runnable onNegative) {
        return build(a, icon, title, null, body, positive, onPositive,
                negative, onNegative, neutral, onNeutral);
    }

    /** 消息 + 表单体组合：旧 Builder 允许 setMessage + setView 同时出现 */
    public static Dialog form(Activity a, String icon, String title, String message, View body,
                              String positive, Runnable onPositive,
                              String neutral, Runnable onNeutral,
                              String negative, Runnable onNegative) {
        LinearLayout wrap = new LinearLayout(a);
        wrap.setOrientation(LinearLayout.VERTICAL);
        if (message != null && !message.isEmpty()) {
            TextView tip = UiKit.text(a, message, 12, UiKit.TEXT_SUB);
            tip.setLineSpacing(UiKit.dp(a, 3), 1f);
            tip.setPadding(0, 0, 0, UiKit.dp(a, 10));
            wrap.addView(tip);
        }
        if (body != null) wrap.addView(body);
        return custom3(a, icon, title, wrap, positive, onPositive, neutral, onNeutral,
                negative, onNegative);
    }

    public static Dialog show(Activity a, String icon, String title, String message,
                              String positive, Runnable onPositive,
                              String negative, Runnable onNegative) {
        return build(a, icon, title, message, null, positive, onPositive,
                negative, onNegative, null, null);
    }

    /** 逐项回调版本：每个条目独立 Runnable，避免 idx 与条目错位 */
    public static Dialog list(Activity a, String icon, String title,
                              CharSequence[] items, final Runnable[] actions) {
        LinearLayout body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        final Dialog[] holder = new Dialog[1];
        for (int i = 0; i < items.length; i++) {
            final Runnable act = (actions != null && i < actions.length) ? actions[i] : null;
            String label = items[i] == null ? "" : items[i].toString();
            char c0 = label.isEmpty() ? '\0' : label.charAt(0);
            boolean plain = Character.isLetterOrDigit(c0) || (c0 >= 0x4E00 && c0 <= 0x9FFF);
            TextView row = UiKit.text(a, (plain ? "▸  " : "") + label, 15, UiKit.TEXT);
            row.setPadding(UiKit.dp(a, 14), UiKit.dp(a, 13), UiKit.dp(a, 14), UiKit.dp(a, 13));
            row.setBackground(UiKit.round(UiKit.C_1C2333, 12, a));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = UiKit.dp(a, 8);
            row.setLayoutParams(lp);
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    try { if (holder[0] != null) holder[0].dismiss(); } catch (Throwable ignored) {}
                    if (act != null) act.run();
                }
            });
            UiKit.press(row);
            body.addView(row);
        }
        holder[0] = custom(a, icon, title, body, null, null, "取消", null);
        return holder[0];
    }

    private static Dialog build(final Activity a, String icon, String title, String message,
                                View body, String positive, final Runnable onPositive,
                                String negative, final Runnable onNegative,
                                String neutral, final Runnable onNeutral) {
        final Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        int accent = RustCore.accent();

        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.dialog_card);

        // 顶部渐变细线
        View line = new View(a);
        GradientDrawable lg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{accent, 0xFF7C4DFF});
        lg.setCornerRadius(UiKit.dp(a, 2));
        line.setBackground(lg);
        card.addView(line, new LinearLayout.LayoutParams(-1, UiKit.dp(a, 3)));

        // 标题行：矢量图标槽 + 标题 + 关闭
        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(UiKit.dp(a, 20), UiKit.dp(a, 16), UiKit.dp(a, 16), UiKit.dp(a, 12));
        if (icon != null && Icons.has(icon)) head.addView(Icons.view(a, icon, 22, accent));
        TextView tv = UiKit.text(a, title == null ? "" : title, 17, UiKit.TEXT);
        tv.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1f);
        tlp.leftMargin = UiKit.dp(a, 10);
        tv.setLayoutParams(tlp);
        head.addView(tv);
        TextView close = UiKit.text(a, "✕", 16, accent);
        close.setPadding(UiKit.dp(a, 10), UiKit.dp(a, 4), UiKit.dp(a, 4), UiKit.dp(a, 4));
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { try { d.dismiss(); } catch (Throwable ignored) {} }
        });
        UiKit.press(close);
        head.addView(close);
        card.addView(head);

        View div = new View(a);
        GradientDrawable dg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0x0000E5FF, 0x6600E5FF, 0x0000E5FF});
        div.setBackground(dg);
        card.addView(div, new LinearLayout.LayoutParams(-1, UiKit.dp(a, 1)));

        if (body != null) {
            LinearLayout wrap = new LinearLayout(a);
            wrap.setOrientation(LinearLayout.VERTICAL);
            wrap.setPadding(UiKit.dp(a, 20), UiKit.dp(a, 16), UiKit.dp(a, 20), UiKit.dp(a, 8));
            wrap.addView(body);
            card.addView(wrap, new LinearLayout.LayoutParams(-1, -2));
        } else {
            TextView msg = UiKit.text(a, message == null ? "" : message, 14, UiKit.TEXT_SUB);
            msg.setTextIsSelectable(true);
            msg.setLineSpacing(UiKit.dp(a, 3), 1f);
            msg.setPadding(UiKit.dp(a, 22), UiKit.dp(a, 18), UiKit.dp(a, 22), UiKit.dp(a, 18));
            card.addView(msg, new LinearLayout.LayoutParams(-1, -2));
        }

        // 按钮行
        View[] btnRefs = new View[3];   // 0=positive 1=negative 2=neutral
        LinearLayout btns = new LinearLayout(a);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.END);
        btns.setPadding(UiKit.dp(a, 18), UiKit.dp(a, 6), UiKit.dp(a, 18), UiKit.dp(a, 18));
        if (neutral != null) { btnRefs[2] = button(a, neutral, false, new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { d.dismiss(); } catch (Throwable ignored) {}
                if (onNeutral != null) onNeutral.run();
            }
        }); btns.addView(btnRefs[2]); }
        if (negative != null) { btnRefs[1] = button(a, negative, false, new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { d.dismiss(); } catch (Throwable ignored) {}
                if (onNegative != null) onNegative.run();
            }
        }); btns.addView(btnRefs[1]); }
        if (positive != null) { btnRefs[0] = button(a, positive, true, new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { d.dismiss(); } catch (Throwable ignored) {}
                if (onPositive != null) onPositive.run();
            }
        }); btns.addView(btnRefs[0]); }
        card.addView(btns, new LinearLayout.LayoutParams(-1, -2));
        synchronized (BUTTONS) { BUTTONS.put(d, btnRefs); }

        d.setContentView(card);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setDimAmount(0.72f);
            int width = (int) (a.getResources().getDisplayMetrics().widthPixels * 0.88);
            w.setLayout(width, LinearLayout.LayoutParams.WRAP_CONTENT);
        }
        // 生命周期守卫：页面已结束/销毁时 show() 会抛 BadTokenException，是旧版偶发闪退来源
        if (a.isFinishing()) return d;
        if (android.os.Build.VERSION.SDK_INT >= 17 && a.isDestroyed()) return d;
        try {
            d.setCanceledOnTouchOutside(false);
            d.show();
        } catch (Throwable t) { com.yuegchat.app.core.AppLog.e("CyberDialog", t); }
        return d;
    }

    private static TextView button(Activity a, String label, boolean primary, View.OnClickListener click) {
        TextView b = UiKit.text(a, label, 14, primary ? 0xFF0A0E17 : UiKit.C_00E5FF);
        b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER);
        b.setPadding(UiKit.dp(a, 22), UiKit.dp(a, 11), UiKit.dp(a, 22), UiKit.dp(a, 11));
        if (primary) b.setBackground(UiKit.gradient(UiKit.C_00E5FF, UiKit.BLUE, 14, a));
        else b.setBackgroundResource(R.drawable.dialog_btn_outline);
        b.setOnClickListener(click);
        UiKit.press(b);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = UiKit.dp(a, 8);
        b.setLayoutParams(lp);
        return b;
    }
}
