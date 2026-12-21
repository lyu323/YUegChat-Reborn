package com.yuegchat.app.ui;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;

import com.yuegchat.app.R;
import com.yuegchat.app.core.Actions;
import com.yuegchat.app.core.AppLog;
import com.yuegchat.app.core.Icons;
import com.yuegchat.app.core.XmlUi;
import com.yuegchat.app.ui.UiKit;

import java.util.WeakHashMap;

/**
 * 「快捷功能」右上角下拉菜单（1.0.26）。
 *
 * 版式沿用图一的锚定下拉卡片，但配色与层级改回图二：霓虹暗色圆角卡片、
 * 青紫渐变顶线、青色矢量图标、亮字标题、灰色副标题、青色 chevron。
 * 9 项动作与 Actions 动作表（labels/subs/icons）同源，功能一个不少。
 *
 * 稳定性修复：旧版用单个静态 current 持有 PopupWindow，A 页面销毁时 dismiss()
 * 会误关 B 页面的菜单，且 showAsDropDown 在窗口 token 失效时抛
 * BadTokenException / "unable to add window" → 表现为「点一下就退出」。
 * 现在按 Activity 弱引用绑定，显示前校验窗口 token，页面销毁只收自己那一个。
 */
public final class QuickMenuDialog {

    private static final WeakHashMap<Activity, PopupWindow> CURRENT =
            new WeakHashMap<Activity, PopupWindow>();

    private QuickMenuDialog() {}

    public static void show(final Activity a, View anchor) {
        if (a == null || a.isFinishing()) return;
        if (Build.VERSION.SDK_INT >= 17 && a.isDestroyed()) return;
        try {
            if (a.getWindow() == null || a.getWindow().getDecorView().getWindowToken() == null) return;
        } catch (Throwable t) { return; }
        try { dismiss(a); } catch (Throwable ignored) {}
        try {
            View root = LayoutInflater.from(a).inflate(R.layout.popup_quick_menu, null);
            // 1.0.28：顶线渐变跟随主题（旧版是写死的青紫，换配色后割裂）
            try {
                View line = root.findViewById(R.id.popup_top_line);
                if (line != null) line.setBackground(UiKit.gradient(
                        UiKit.accent(a), UiKit.PURPLE, 0, a));
            } catch (Throwable ignored) {}
            LinearLayout box = XmlUi.v(root, R.id.popup_items);
            final String[] labels = Actions.labels();
            final String[] subs = Actions.subs();
            final String[] icons = Actions.icons();
            final int ink = UiKit.accent(a);
            final int faint = UiKit.C_868FB8;
            int dp24 = UiKit.dp(a, 20), dp14 = UiKit.dp(a, 12);

            for (int i = 0; i < labels.length; i++) {
                final int idx = i;
                LinearLayout row = (LinearLayout) LayoutInflater.from(a)
                        .inflate(R.layout.view_quick_menu_item, null);
                ImageView ic = XmlUi.v(row, R.id.menu_icon);
                try {
                    ic.setImageDrawable(com.yuegchat.app.core.BitmapGuard.drawable(
                            a.getResources(), Icons.bitmap(icons[i], ink, dp24)));
                } catch (Throwable ignored) {}
                ((TextView) XmlUi.v(row, R.id.menu_title)).setText(labels[i]);
                if (i < subs.length) ((TextView) XmlUi.v(row, R.id.menu_sub)).setText(subs[i]);
                ImageView chev = XmlUi.v(row, R.id.menu_chevron);
                try {
                    chev.setImageDrawable(com.yuegchat.app.core.BitmapGuard.drawable(
                            a.getResources(), Icons.bitmap(Icons.CHEVRON, ink, dp14)));
                } catch (Throwable ignored) {}
                try { UiKit.press(row); } catch (Throwable ignored) {}
                row.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        dismiss(a);
                        // 动作分发自带 try/catch、连点防护与 Router 兜底
                        Actions.run(a, idx);
                    }
                });
                box.addView(row);
                if (i < labels.length - 1) {
                    View sep = new View(a);
                    sep.setBackgroundColor(UiKit.C_1E2838);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, UiKit.dp(a, 1)));
                    lp.leftMargin = UiKit.dp(a, 13); lp.rightMargin = UiKit.dp(a, 13);
                    box.addView(sep, lp);
                }
            }

            // 1.0.41：玻璃/动态主题已删除，菜单保持静态底色，不再叠任何磨砂层

            final PopupWindow pw = new PopupWindow(root,
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
            pw.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            pw.setOutsideTouchable(true);
            pw.setFocusable(true);
            try { pw.setElevation(UiKit.dp(a, 10)); } catch (Throwable ignored) {}
            try { pw.setAnimationStyle(android.R.style.Animation_Dialog); } catch (Throwable ignored) {}
            pw.setOnDismissListener(new PopupWindow.OnDismissListener() {
                @Override public void onDismiss() {
                    synchronized (CURRENT) { if (CURRENT.get(a) == pw) CURRENT.remove(a); }
                }
            });

            int w = a.getResources().getDisplayMetrics().widthPixels;
            // 1.0.28：宽度收到 0.64 屏 / 252dp，配合行高压缩，不再「沾满屏幕」
            int width = Math.min((int) (w * 0.64f), UiKit.dp(a, 252));
            try { pw.setWidth(width); } catch (Throwable ignored) {}

            int xOff = anchor == null ? -UiKit.dp(a, 12) : -UiKit.dp(a, 6);
            int yOff = anchor == null ? UiKit.dp(a, 48) : UiKit.dp(a, 4);
            synchronized (CURRENT) { CURRENT.put(a, pw); }
            boolean shown = false;
            try {
                // 锚点未 attach 时降级为 decor 锚定，避免 token 失效异常
                boolean attached = anchor != null
                        && (Build.VERSION.SDK_INT < 19 || anchor.isAttachedToWindow())
                        && anchor.getWindowToken() != null;
                if (attached) {
                    pw.showAsDropDown(anchor, xOff, yOff, Gravity.END);
                } else {
                    pw.showAtLocation(a.getWindow().getDecorView(), Gravity.TOP | Gravity.END,
                            xOff, yOff);
                }
                shown = true;
            } catch (Throwable t) {
                AppLog.e("QuickMenuDialog.show", t);
                try {
                    if (!pw.isShowing()) pw.showAtLocation(a.getWindow().getDecorView(),
                            Gravity.TOP | Gravity.END, UiKit.dp(a, 8), UiKit.dp(a, 96));
                    shown = true;
                } catch (Throwable t2) {
                    AppLog.e("QuickMenuDialog.fallback", t2);
                    try { UiKit.toast(a, "菜单打开失败，请重试"); } catch (Throwable ignored) {}
                }
            }
            if (!shown) dismiss(a);
        } catch (Throwable t) {
            AppLog.e("QuickMenuDialog", t);
            try { UiKit.toast(a, "菜单打开失败，请重试"); } catch (Throwable ignored) {}
        }
    }

    /** 只收掉指定页面的菜单，不影响其他页面（旧版全局 dismiss 是「莫名退出」的诱因之一） */
    public static void dismiss(Activity a) {
        if (a == null) return;
        PopupWindow p;
        synchronized (CURRENT) { p = CURRENT.remove(a); }
        if (p != null) { try { p.dismiss(); } catch (Throwable ignored) {} }
    }
}
