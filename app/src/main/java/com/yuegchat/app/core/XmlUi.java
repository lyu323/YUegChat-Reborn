package com.yuegchat.app.core;

import android.app.Activity;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import com.yuegchat.app.R;

/**
 * XML 布局加载层：1.0.13 起 UI 由「Java 逻辑 + XML 布局」共同承担。
 * 骨架、卡片、功能行、顶栏、底栏、空状态、气泡、弹窗全部放 res/layout，
 * Java 只负责 inflate、绑定数据与事件，不再逐控件 new。
 */
public final class XmlUi {

    private XmlUi() {}

    public static View inflate(Context c, int layout) {
        return LayoutInflater.from(c).inflate(layout, null);
    }

    public static <T extends View> T v(View root, int id) {
        @SuppressWarnings("unchecked") T t = (T) root.findViewById(id);
        return t;
    }

    public static <T extends View> T v(Activity a, int id) {
        @SuppressWarnings("unchecked") T t = (T) a.findViewById(id);
        return t;
    }

    /** 安全地把子 View 从原父容器摘下并加到目标容器 */
    public static void attach(ViewGroup parent, View child) {
        if (parent == null || child == null) return;
        try {
            if (child.getParent() instanceof ViewGroup) ((ViewGroup) child.getParent()).removeView(child);
            parent.addView(child);
        } catch (Throwable t) { AppLog.e("XmlUi.attach", t); }
    }

    public static View home(Context c) { return inflate(c, R.layout.activity_home); }
    public static View topBar(Context c) { return inflate(c, R.layout.view_top_bar); }
    public static View bottomNav(Context c) { return inflate(c, R.layout.view_bottom_nav); }
    public static View tab(Context c) { return inflate(c, R.layout.view_tab); }
    public static View row(Context c) { return inflate(c, R.layout.view_row); }
    public static View header(Context c) { return inflate(c, R.layout.view_header); }
    public static View card(Context c) { return inflate(c, R.layout.view_card); }
    public static View empty(Context c) { return inflate(c, R.layout.view_empty); }
    public static View screen(Context c) { return inflate(c, R.layout.screen_base); }
    public static View quickItem(Context c) { return inflate(c, R.layout.view_quick_item); }
    public static View bubble(Context c) { return inflate(c, R.layout.view_bubble); }
    public static View quickDialog(Context c) { return inflate(c, R.layout.dialog_quick); }
}
