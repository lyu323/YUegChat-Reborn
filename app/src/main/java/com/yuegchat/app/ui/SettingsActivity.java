package com.yuegchat.app.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.yuegchat.app.R;
import com.yuegchat.app.utils.SessionManager;

import java.io.File;
import com.yuegchat.app.core.BaseActivity;

/** 设置中心：外观、功能入口、诊断信息。全中文，纯本地，不联网。 */
public class SettingsActivity extends BaseActivity implements com.yuegchat.app.arch.mvp.SettingsContract.View {

    private LinearLayout box;
    private final com.yuegchat.app.arch.mvp.SettingsPresenter presenter =
            new com.yuegchat.app.arch.mvp.SettingsPresenter();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 1.0.33：设置中心改用 MVP，View 只渲染，偏好决策全在 Presenter
        presenter.attach(this);
        com.yuegchat.app.arch.ArchRegistry.get().bind(this, presenter);
        try {
            UiKit.applyImmersive(this);
            buildUi();
        } catch (Throwable t) {
            com.yuegchat.app.core.AppLog.e("SettingsActivity onCreate", t);
            TextView tv = new TextView(this);
            tv.setText("设置页加载失败\n" + android.util.Log.getStackTraceString(t));
            tv.setTextColor(UiKit.DANGER);
            tv.setBackgroundColor(UiKit.BG);
            setContentView(tv);
        }
    }

    private void buildUi() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(UiKit.BG);
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = UiKit.dp(this, 16);
        box.setPadding(p, UiKit.dp(this, 24), p, UiKit.dp(this, 32));
        sv.addView(box, new ScrollView.LayoutParams(-1, -2));
        setContentView(sv);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setBackground(UiKit.round(UiKit.CARD_2, 16, this));
        head.setPadding(UiKit.dp(this, 18), UiKit.dp(this, 20), UiKit.dp(this, 18), UiKit.dp(this, 20));
        TextView t = UiKit.text(this, "设置中心", 22, UiKit.TEXT);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(t);
        TextView sub = UiKit.text(this, "外观 · 诊断 · 关于 · 全部本地运行，不联网", 12, UiKit.TEXT_MUTED);
        sub.setPadding(0, UiKit.dp(this, 6), 0, 0);
        head.addView(sub);
        box.addView(head);

        // ---- 外观 ----
        box.addView(UiKit.section(this, "外观"));
        box.addView(UiKit.iconRow(this, "界面字号", "影响所有页面的文字大小", scaleName(),
                new View.OnClickListener() {
                    @Override public void onClick(View v) { presenter.cycleTextScale(); }
                }));
        box.addView(UiKit.iconRow(this, "主题强调色", "主色与渐变、选中态统一换色", UiKit.accentName(this),
                new View.OnClickListener() {
                    @Override public void onClick(View v) { presenter.cycleAccent(); }
                }));
        // 1.0.41：玻璃/液态/动态特效主题已按需求全部删除，外观只保留静态项
        box.addView(UiKit.iconRow(this, com.yuegchat.app.core.Icons.SPARKLE,
                "静态主题", "玻璃/液态/动态特效已移除 · 仅强调色、字号、圆角",
                "已启用", null));
        box.addView(UiKit.iconRow(this, com.yuegchat.app.core.Icons.CHECK,
                "刷新静态外观", "一次性重扫当前页字号与图标，不叠层、不动画",
                "可用",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { presenter.repaintAll(); }
                }));
        addGap();
        box.addView(UiKit.iconRow(this, "卡片圆角风格", "紧凑 / 标准 / 圆润 / 胶囊", UiKit.radiusName(this),
                new View.OnClickListener() {
                    @Override public void onClick(View v) { presenter.cycleRadius(); }
                }));
        box.addView(UiKit.iconRow(this, "界面动效", "开屏与切换动画", boolName(UiKit.animation(this)),
                new View.OnClickListener() {
                    @Override public void onClick(View v) { presenter.toggleAnimation(); }
                }));
        box.addView(UiKit.iconRow(this, "沉浸式状态栏", "统一状态栏与导航栏配色", boolName(UiKit.immersive(this)),
                new View.OnClickListener() {
                    @Override public void onClick(View v) { presenter.toggleImmersive(); }
                }));

        // 功能入口：终端 / Shizuku / 插件已移除，保留二维码中心作为唯一快捷跳转
        box.addView(UiKit.section(this, "快捷入口"));
        LinearLayout goCard = UiKit.card(this);
        goCard.addView(UiKit.text(this, "我的二维码 / 扫一扫 / 群邀请码 / 付款码", 13, UiKit.TEXT_SUB));
        TextView go = UiKit.text(this, "›  前往二维码中心", 14, UiKit.accent(this));
        go.setPadding(0, UiKit.dp(this, 10), 0, 0);
        go.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                com.yuegchat.app.core.Router.start(SettingsActivity.this, new Intent(SettingsActivity.this, QRCenterActivity.class));
            }
        });
        goCard.addView(go);
        box.addView(goCard);

        // ---- 权限与诊断 ----
        box.addView(UiKit.section(this, "权限与诊断"));
        box.addView(UiKit.iconRow(this, "通知权限", "Android 13+ 需要运行时授权", notifyName(),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        requestNotify();
                    }
                }));
        box.addView(UiKit.iconRow(this, "本地身份", "免注册访客账号", SessionManager.getInstance(SettingsActivity.this).getAccountId(), null));
        box.addView(UiKit.iconRow(this, "本地数据库", "聊天 / 好友 / 动态均存本机", dbSize(), null));
        box.addView(UiKit.iconRow(this, "崩溃日志", "上次异常的堆栈记录", crashState(),
                new View.OnClickListener() {
                    @Override public void onClick(View v) { showCrashLog(); }
                }));
        box.addView(UiKit.iconRow(this, "安全与诊断", "加密状态 / 密钥链 / 防重放 / 异常日志", "打开",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        com.yuegchat.app.core.Nav.go(SettingsActivity.this, "安全与诊断");
                    }
                }));
        box.addView(UiKit.iconRow(this, "通道诊断", "局域网 / 蓝牙 / TCP·HTTP / 加密会话", "查看",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { showDiagnose(); }
                }));
        box.addView(UiKit.iconRow(this, "运行状态", "网络后端已关闭，数据不出本机", "离线", null));

        // ---- 关于 ----
        box.addView(UiKit.section(this, "关于"));
        LinearLayout about = UiKit.card(this);
        about.addView(UiKit.text(this, "YUegChat · 本地版", 16, UiKit.TEXT));
        TextView d = UiKit.text(this,
                "由反编译取回的核心与 UI 源码重建的全新工程。\n" +
                "聊天、朋友圈、联系人、二维码与近场通信功能完整保留；\n" +
                "邮箱注册、验证码、远程后端与域名同步已关闭。\n" +
                "核心解析/去重/色板由 Rust cdylib 经 JNI 提供。", 12, UiKit.TEXT_SUB);
        d.setPadding(0, UiKit.dp(this, 8), 0, 0);
        about.addView(d);
        box.addView(about);

        TextView back = UiKit.primaryButton(this, "返回", new View.OnClickListener() {
            @Override public void onClick(View v) { com.yuegchat.app.ui.UiKit.back(SettingsActivity.this); }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = UiKit.dp(this, 24);
        box.addView(back, lp);
        tagRows();
    }

    /** 给每个设置行的值 TextView 打上语义 tag，供 MVP Presenter 精准回推行值 */
    private void tagRows() {
        String[] keys = {"text_scale", "accent", "radius", "animation", "immersive"};
        String[] titles = {"界面字号", "主题强调色", "卡片圆角风格", "界面动效", "沉浸式状态栏"};
        try {
            for (int i = 0; i < box.getChildCount(); i++) {
                View row = box.getChildAt(i);
                if (!(row instanceof LinearLayout)) continue;
                View val = row.findViewWithTag("row_value");
                View tt = row.findViewById(com.yuegchat.app.R.id.row_title);
                if (val == null || !(tt instanceof TextView)) continue;
                String title = ((TextView) tt).getText().toString();
                for (int k = 0; k < titles.length; k++) {
                    if (titles[k].equals(title)) { val.setTag("row_value_" + keys[k]); break; }
                }
            }
        } catch (Throwable ignored) {}
    }

    /** MVP View 实现：只更新行值 / 触发重绘 / 弹提示，不做任何偏好决策 */
    @Override public void onPrefChanged(String key, String display) {
        if (key == null || display == null) return;
        // Presenter 不持有 View 引用，行值更新统一通过根视图按 tag 定位
        try {
            View tv = box == null ? null : box.findViewWithTag("row_value_" + key);
            if (tv instanceof TextView) ((TextView) tv).setText(display);
        } catch (Throwable ignored) {}
    }

    @Override public void onRepaintNeeded() {
        com.yuegchat.app.core.UiEngine.repaint(SettingsActivity.this);
    }

    @Override public void onMessage(String text) { UiKit.toast(SettingsActivity.this, text); }

    private void addGap() {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, UiKit.dp(this, 8)));
        box.addView(v);
    }

    private void showDiagnose() {
        StringBuilder sb = new StringBuilder();
        sb.append("· 本机账号：").append(com.yuegchat.app.utils.SessionManager.getInstance(this).getAccountId()).append('\n');
        sb.append("· 传输层：").append(com.yuegchat.app.net.TransportHub.status(this)).append('\n');
        sb.append("· 失败归因：").append(com.yuegchat.app.net.DeliveryTracker.reason(
                com.yuegchat.app.net.DeliveryTracker.FAILED));
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(UiKit.BG);
        TextView tv = UiKit.text(this, sb.toString(), 12, UiKit.TEXT_SUB);
        tv.setTextIsSelectable(true);
        tv.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 18), UiKit.dp(this, 16), UiKit.dp(this, 18));
        sv.addView(tv);
        com.yuegchat.app.ui.CyberDialog.custom(this,
                com.yuegchat.app.core.Icons.NETWORK, "通道诊断", sv,
                "关闭", null, null, null);
    }

    private void setRowValue(View row, String value) {
        try {
            View parent = row instanceof LinearLayout ? row : (View) row.getParent();
            View tv = parent.findViewWithTag("row_value");
            if (tv instanceof TextView) ((TextView) tv).setText(value);
        } catch (Throwable ignored) {}
    }

    private View.OnClickListener go(final Class<?> cls) {
        return new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { com.yuegchat.app.core.Router.start(SettingsActivity.this, new Intent(SettingsActivity.this, cls)); }
                catch (Throwable t) { UiKit.toast(SettingsActivity.this, "打开失败"); }
            }
        };
    }

    private String scaleName() {
        int i = UiKit.prefs(this).getInt("text_scale", 1);
        switch (i) { case 0: return "小"; case 2: return "大"; case 3: return "特大"; default: return "标准"; }
    }

    private static String boolName(boolean b) { return b ? "已开启" : "已关闭"; }

    private String notifyName() {
        if (Build.VERSION.SDK_INT < 33) return "无需申请";
        try {
            return checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                    == PackageManager.PERMISSION_GRANTED ? "已授权" : "未授权";
        } catch (Throwable t) { return "未知"; }
    }

    private void requestNotify() {
        if (Build.VERSION.SDK_INT < 33) { UiKit.toast(this, "当前系统无需申请"); return; }
        try {
            if (checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1001);
            } else UiKit.toast(this, "已授权");
        } catch (Throwable t) { UiKit.toast(this, "申请失败"); }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code == 1001) UiKit.toast(this, "通知权限：" + notifyName());
    }

    private String dbSize() {
        try {
            File f = getDatabasePath("yuegchat.db");
            if (f != null && f.exists()) return (f.length() / 1024) + " KB";
        } catch (Throwable ignored) {}
        return "首次使用后创建";
    }

    private String crashState() {
        File f = new File(getFilesDir(), "yueg_crash.txt");
        return f.exists() ? "有记录 · 点击查看" : "无记录";
    }

    private void showCrashLog() {
        File f = new File(getFilesDir(), "yueg_crash.txt");
        String s;
        if (!f.exists()) s = "暂无崩溃记录，运行状态良好。";
        else {
            try {
                java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(f));
                StringBuilder sb = new StringBuilder();
                String line;
                int n = 0;
                while ((line = r.readLine()) != null && n++ < 200) sb.append(line).append('\n');
                r.close();
                s = sb.toString();
            } catch (Throwable t) { s = "读取失败：" + t; }
        }
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(UiKit.BG);
        TextView tv = UiKit.text(this, s, 11, UiKit.TEXT_SUB);
        tv.setTextIsSelectable(true);
        tv.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 20), UiKit.dp(this, 16), UiKit.dp(this, 20));
        sv.addView(tv);
        com.yuegchat.app.ui.CyberDialog.custom(this,
                com.yuegchat.app.core.Icons.HELP, "崩溃日志", sv,
                "关闭", null, "清空", new Runnable() {
                    @Override public void run() {
                        new File(getFilesDir(), "yueg_crash.txt").delete();
                        UiKit.toast(SettingsActivity.this, "已清空");
                    }
                });
    }
}
