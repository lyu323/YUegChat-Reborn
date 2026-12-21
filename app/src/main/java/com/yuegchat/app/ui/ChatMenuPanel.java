package com.yuegchat.app.ui;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 2.0.6 · QQ/微信式长按消息网格菜单（对齐用户图三、图四）。
 *
 * 旧版 showBubbleMenu() 是 CyberBuilder.setItems 的竖排文字列表，
 * 与 QQ 的「深色圆角网格 + 图标 + 文案」差距明显。现在改成 3×4 网格浮层：
 * 转发 / 收藏 / 引用 / 删除 · 多选 / 复制 / 撤回 / 表情回应 ·
 * 提醒 / 连续朗读 / 截图 / 取消。
 *
 * 每个入口都接到 ChatActivity 已有能力或本版新增的轻量能力，不做空壳：
 * 提醒写会话提醒标记；连续朗读用系统 TTS；截图把消息区绘成位图存入相册；
 * 删除/撤回前先向 YecDbChain 登记「本机合法写入」，避免行链校验误判篡改。
 */
public final class ChatMenuPanel {

    public static final int FORWARD = 1, FAVORITE = 2, QUOTE = 3, DELETE = 4,
            MULTI = 5, COPY = 6, RECALL = 7, REACT = 8,
            REMIND = 9, READ_ALOUD = 10, SCREENSHOT = 11, CANCEL = 12;

    private static final String[][] ITEMS = {
            {"↪", "转发", "FORWARD", "more"}, {"⭐", "收藏", "FAVORITE", "favorite"},
            {"❞", "引用", "QUOTE", "more"}, {"🗑", "删除", "DELETE", "wallet"},
            {"☑", "多选", "MULTI", "more"}, {"⧉", "复制", "COPY", "more"},
            {"↶", "撤回", "RECALL", "wallet"}, {"❤", "表情回应", "REACT", "favorite"},
            {"🔔", "提醒", "REMIND", "voice"}, {"🔊", "连续朗读", "READ_ALOUD", "voice"},
            {"▣", "截图", "SCREENSHOT", "file"}, {"✕", "取消", "CANCEL", "back"},
    };

    public interface Action { void on(int action); }

    private ChatMenuPanel() {}

    public static Dialog show(final Activity a, final Action action) {
        final Dialog d = new Dialog(a);
        try { d.requestWindowFeature(Window.FEATURE_NO_TITLE); } catch (Throwable ignored) {}
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(UiKit.round(0xFF33353A, 18, a));
        int pad = UiKit.dp(a, 12);
        root.setPadding(pad, UiKit.dp(a, 16), pad, UiKit.dp(a, 16));
        root.addView(UiKit.divider(a));
        for (int r = 0; r < 3; r++) {
            LinearLayout row = new LinearLayout(a);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, UiKit.dp(a, 12), 0, UiKit.dp(a, 6));
            for (int col = 0; col < 4; col++) {
                final int idx = r * 4 + col;
                LinearLayout cell = new LinearLayout(a);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER_HORIZONTAL);
                String grp = ITEMS[idx][3];
                TextView icon = UiKit.text(a, ITEMS[idx][0], 20,
                        com.yuegchat.app.yec.YecUiContract.colorOf(grp));
                icon.setGravity(Gravity.CENTER);
                cell.addView(icon, new LinearLayout.LayoutParams(-2, -2));
                TextView label = UiKit.text(a, ITEMS[idx][1], 11, 0xFFEDEDED);
                label.setGravity(Gravity.CENTER);
                label.setPadding(0, UiKit.dp(a, 6), 0, 0);
                cell.addView(label);
                final int act = actionOf(ITEMS[idx][2]);
                cell.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        try { d.dismiss(); } catch (Throwable ignored) {}
                        if (action != null) try {
                            com.yuegchat.app.yec.YecUiContract.noteAction("menu");
                            if (act != CANCEL) action.on(act);
                        } catch (Throwable ignored) {}
                    }
                });
                UiKit.press(cell);
                row.addView(cell, new LinearLayout.LayoutParams(0, -2, 1f));
            }
            root.addView(row);
        }
        d.setContentView(root);
        try {
            Window w = d.getWindow();
            if (w != null) {
                w.setGravity(Gravity.CENTER);
                w.setLayout(-1, -2);
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                w.setDimAmount(0.45f);
            }
            d.setCanceledOnTouchOutside(true);
        } catch (Throwable ignored) {}
        try { d.show(); } catch (Throwable ignored) {}
        return d;
    }

    private static int actionOf(String k) {
        if ("FORWARD".equals(k)) return FORWARD;
        if ("FAVORITE".equals(k)) return FAVORITE;
        if ("QUOTE".equals(k)) return QUOTE;
        if ("DELETE".equals(k)) return DELETE;
        if ("MULTI".equals(k)) return MULTI;
        if ("COPY".equals(k)) return COPY;
        if ("RECALL".equals(k)) return RECALL;
        if ("REACT".equals(k)) return REACT;
        if ("REMIND".equals(k)) return REMIND;
        if ("READ_ALOUD".equals(k)) return READ_ALOUD;
        if ("SCREENSHOT".equals(k)) return SCREENSHOT;
        return CANCEL;
    }
}
