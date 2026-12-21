package com.yuegchat.app.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.yuegchat.app.core.Icons;

/**
 * AlertDialog.Builder 的霓虹兼容层（1.0.20）。
 *
 * 旧版 30+ 处页面直接用系统 AlertDialog.Builder：白底方块、emoji 标题、系统灰按钮，
 * 与全 App 的暗色霓虹风格割裂；系统主题只能兜底颜色，兜不住形状、图标槽与按压反馈。
 * 本类保持 Builder 的链式方法签名不变，show()/create() 转交 CyberDialog 统一渲染，
 * 于是各页面无需重写业务逻辑即可获得一致观感，也避免逐个迁移引入回归。
 *
 * 附带 UI 细节：setView 里的 EditText 自动套暗色圆角输入框（白字 + 青色 hint），
 * 否则在暗色卡片上会看不清；条目自带 emoji 时列表不再叠 ▸ 前缀。
 */
public final class CyberBuilder {

    private final Activity a;
    private CharSequence title, message;
    private View body;
    private CharSequence[] items;
    private DialogInterface.OnClickListener itemListener;
    private CharSequence positive, negative, neutral;
    private DialogInterface.OnClickListener positiveListener, negativeListener, neutralListener;
    private boolean cancelable = true;

    public CyberBuilder(Activity a) { this.a = a; }

    public CyberBuilder setTitle(CharSequence t) { title = t; return this; }
    public CyberBuilder setTitle(int resId) { try { title = a.getString(resId); } catch (Throwable ignored) {} return this; }
    public CyberBuilder setMessage(CharSequence m) { message = m; return this; }
    public CyberBuilder setCancelable(boolean c) { cancelable = c; return this; }

    public CyberBuilder setView(View v) {
        body = v;
        styleForm(v);
        return this;
    }

    public CyberBuilder setItems(CharSequence[] arr, DialogInterface.OnClickListener l) {
        items = arr; itemListener = l; return this;
    }

    public CyberBuilder setPositiveButton(CharSequence t, DialogInterface.OnClickListener l) {
        positive = t; positiveListener = l; return this;
    }
    public CyberBuilder setNegativeButton(CharSequence t, DialogInterface.OnClickListener l) {
        negative = t; negativeListener = l; return this;
    }
    public CyberBuilder setNeutralButton(CharSequence t, DialogInterface.OnClickListener l) {
        neutral = t; neutralListener = l; return this;
    }

    public CyberAlert show() { return create(); }

    /** 兼容旧 builder.create().getButton(-1) 写法：真实渲染仍由 CyberDialog 完成 */
    public static final class CyberAlert extends Dialog {
        private final Dialog delegate;
        CyberAlert(Activity a, Dialog d) {
            super(a == null ? com.yuegchat.app.App.app() : a);
            delegate = d;
        }
        public View getButton(int which) {
            View[] b = CyberDialog.buttonsOf(delegate);
            int i = which == -1 ? 0 : (which == -2 ? 1 : 2);
            if (b != null && b[i] != null) return b[i];
            return new View(delegate == null ? getContext() : delegate.getContext());
        }
        @Override public void show() { /* delegate 已显示，避免二次 show 重绘 */ }
        @Override public void dismiss() { try { delegate.dismiss(); } catch (Throwable ignored) {} }
    }

    public CyberAlert create() {
        if (a == null || a.isFinishing())
            return new CyberAlert(a, new Dialog(a == null ? com.yuegchat.app.App.app() : a));
        final String t = title == null ? "" : title.toString();
        final String icon = Icons.match(t);
        final Runnable pos = wrap(positiveListener, -1);
        final Runnable neg = wrap(negativeListener, -2);
        final Runnable neu = wrap(neutralListener, -3);
        final Dialog d;
        if (items != null) {
            Runnable[] acts = new Runnable[items.length];
            for (int i = 0; i < acts.length; i++) acts[i] = wrap(itemListener, i);
            d = CyberDialog.list(a, icon, t, items, acts);
        } else if (body != null && message != null && message.length() > 0) {
            d = CyberDialog.form(a, icon, t, message.toString(), body,
                    str(positive), pos, str(neutral), neu, str(negative), neg);
        } else if (body != null) {
            d = CyberDialog.custom3(a, icon, t, body,
                    str(positive), pos, str(neutral), neu, str(negative), neg);
        } else {
            d = CyberDialog.show(a, icon, t, message == null ? "" : message.toString(),
                    str(positive), pos, str(negative) == null ? "关闭" : str(negative), neg);
        }
        try { d.setCancelable(cancelable); } catch (Throwable ignored) {}
        return new CyberAlert(a, d);
    }

    private static String str(CharSequence s) { return s == null ? null : s.toString(); }

    private static Runnable wrap(final DialogInterface.OnClickListener l, final int which) {
        if (l == null) return null;
        return new Runnable() {
            @Override public void run() {
                try { l.onClick(null, which); }
                catch (Throwable t) { com.yuegchat.app.core.AppLog.e("CyberBuilder.click", t); }
            }
        };
    }

    /** 表单体里的 EditText 统一暗色输入框；不动已显式设色的 TextView */
    private void styleForm(View v) {
        if (v == null) return;
        if (v instanceof EditText) {
            EditText e = (EditText) v;
            e.setTextColor(UiKit.TEXT);
            e.setHintTextColor(UiKit.TEXT_MUTED);
            e.setBackground(UiKit.round(UiKit.C_1C2333, 10, a));
            int p = UiKit.dp(a, 12);
            e.setPadding(p, UiKit.dp(a, 10), p, UiKit.dp(a, 10));
            if (e.getLayoutParams() instanceof LinearLayout.LayoutParams) {
                ((LinearLayout.LayoutParams) e.getLayoutParams()).bottomMargin = UiKit.dp(a, 8);
            } else if (e.getLayoutParams() == null) {
                e.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
            }
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View c = g.getChildAt(i);
                if (c instanceof TextView && !(c instanceof EditText)) {
                    // 系统默认深灰字在暗底上不可读，只提亮这一类
                    int col = ((TextView) c).getCurrentTextColor();
                    if ((col & 0xFF000000) != 0 && (col & 0x00FFFFFF) < 0x00666666)
                        ((TextView) c).setTextColor(UiKit.TEXT_SUB);
                }
                styleForm(c);
            }
        }
    }
}
