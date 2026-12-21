package com.yuegchat.app.yushield;

import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.yuegchat.app.core.BaseActivity;
import com.yuegchat.app.ui.UiKit;

/**
 * 1.0.47 · YU盾 控制台：等级、风险分、命中清单、防护开关、报告复制。
 * 纯 Java + UiKit 静态外观，与现有页面同一套视觉与刷新契约。
 */
public class YuShieldActivity extends BaseActivity {

    private LinearLayout box;
    private TextView summary, findings;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        try { UiKit.applyImmersive(this); UiKit.applyTheme(this); } catch (Throwable ignored) {}
        YuShield.get().guard(this);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(UiKit.BG);
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = UiKit.dp(this, 16);
        box.setPadding(p, UiKit.dp(this, 24), p, UiKit.dp(this, 40));
        sv.addView(box, new ScrollView.LayoutParams(-1, -2));
        setContentView(sv);
        box.addView(UiKit.header(this, "YU盾",
                "设备与环境防护 · 与 YEC 加密内核联动 · 只检测不提权",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    UiKit.back(YuShieldActivity.this);
                }}));
        refresh();
    }

    @Override protected void onResume() {
        super.onResume();
        // 1.0.48：onResume 重新扫描（此时 YecRuntime 已完成安装，ready 为真实值），
        // 并按开关重新应用 FLAG_SECURE，避免「显示已关闭、系统却禁止截屏」。
        YuShield.get().guard(this);
        if (YuShieldPolicy.autoScan(this)) YuShield.get().scan(this);
        refresh();
    }

    /** 读实际窗口标志，避免开关文案与系统限制不一致 */
    private boolean actualFlagSecure() {
        try {
            return (getWindow().getAttributes().flags
                    & android.view.WindowManager.LayoutParams.FLAG_SECURE) != 0;
        } catch (Throwable ignored) { return YuShieldPolicy.flagSecure(this); }
    }

    private void refresh() {
        if (box == null) return;
        // 头部固定，其余每次差异重建（本页低频操作，无闪烁风险）
        while (box.getChildCount() > 1) box.removeViewAt(1);
        YuShield y = YuShield.get();
        LinearLayout card = UiKit.card(this);
        summary = UiKit.text(this, y.status(), 15, UiKit.TEXT);
        summary.setPadding(0, UiKit.dp(this, 6), 0, UiKit.dp(this, 6));
        card.addView(summary);
        // 1.0.49：检出 root 环境 → 红色字体明确「高危环境 root」，不再显示成「安全」
        if (y.rooted()) {
            TextView danger = UiKit.text(this, "高危环境 root", 18,
                    com.yuegchat.app.yushield.YuShieldPolicy.levelColor(
                            com.yuegchat.app.yushield.YuShieldPolicy.LEVEL_HIGH));
            danger.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            danger.setPadding(0, UiKit.dp(this, 8), 0, UiKit.dp(this, 4));
            card.addView(danger);
            TextView why = UiKit.text(this, "检出 " + y.rootDetail(), 11,
                    com.yuegchat.app.yushield.YuShieldPolicy.levelColor(
                            com.yuegchat.app.yushield.YuShieldPolicy.LEVEL_HIGH));
            card.addView(why);
            summary.setTextColor(com.yuegchat.app.yushield.YuShieldPolicy.levelColor(
                    com.yuegchat.app.yushield.YuShieldPolicy.LEVEL_HIGH));
        }
        // 1.0.56：仅检出 root 管理器 → 黄色预警「设备环境可能有 root 环境」，不写红色高危
        if (y.warning() && !y.rooted()) {
            TextView warn = UiKit.text(this, "黄色预警", 18,
                    com.yuegchat.app.yushield.YuShieldPolicy.warnColor());
            warn.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            warn.setPadding(0, UiKit.dp(this, 8), 0, UiKit.dp(this, 4));
            card.addView(warn);
            TextView why = UiKit.text(this,
                    com.yuegchat.app.yushield.YuShieldPolicy.WARN_LABEL
                            + "（仅检出 root 管理应用/残留痕迹，未检出已提权强证据）\n"
                            + y.warnDetail(), 11,
                    com.yuegchat.app.yushield.YuShieldPolicy.warnColor());
            card.addView(why);
            summary.setTextColor(com.yuegchat.app.yushield.YuShieldPolicy.warnColor());
        }
        findings = UiKit.text(this, y.report(), 12, UiKit.TEXT_SUB);
        card.addView(findings);
        box.addView(card);

        box.addView(UiKit.section(this, "防护操作"));
        box.addView(UiKit.iconRow(this, "重新检测设备环境", "读取 YEC 环境检测与加密内核状态",
                "检测", new View.OnClickListener() { @Override public void onClick(View v) {
                    YuShield.get().scan(YuShieldActivity.this);
                    refresh();
                    UiKit.toast(YuShieldActivity.this, "检测完成");
                }}));
        box.addView(UiKit.iconRow(this, "防截屏（FLAG_SECURE）", "敏感页面禁止截屏与录屏",
                (actualFlagSecure()
                        ? (com.yuegchat.app.utils.AppLock.secureFlag(this) ? "应用锁强制开启" : "已开启")
                        : "已关闭"),
                new View.OnClickListener() { @Override public void onClick(View v) {
                    if (com.yuegchat.app.utils.AppLock.secureFlag(YuShieldActivity.this)) {
                        UiKit.toast(YuShieldActivity.this, "应用锁已启用全局防截屏，本页保持开启");
                        return;
                    }
                    boolean on = !YuShieldPolicy.flagSecure(YuShieldActivity.this);
                    YuShieldPolicy.setFlagSecure(YuShieldActivity.this, on);
                    YuShield.get().guard(YuShieldActivity.this);
                    refresh();
                }}));
        box.addView(UiKit.iconRow(this, "进入时自动检测", "每次打开 YU盾 控制台刷新环境结论",
                YuShieldPolicy.autoScan(this) ? "已开启" : "已关闭",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    YuShieldPolicy.setAutoScan(YuShieldActivity.this,
                            !YuShieldPolicy.autoScan(YuShieldActivity.this));
                    refresh();
                }}));
        box.addView(UiKit.primaryButton(this, "复制防护报告", new View.OnClickListener() {
            @Override public void onClick(View v) {
                UiKit.copy(YuShieldActivity.this, "YU盾报告", YuShield.get().report());
            }
        }));
        LinearLayout note = UiKit.card(this);
        note.addView(UiKit.text(this,
                "· 检出 root 环境时以红色字体明确显示「高危环境 root」\n"
              + "· 启发式检测有误报也可能被绕过，只做提示与留痕，不阻断业务、不提权\n"
              + "· 后端接口已预留在 YEC（YecBackendApi），本版暂未启用\n"
              + "· 报告只在本机生成，不上传设备标识、账号或密钥", 11, UiKit.TEXT_SUB));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = UiKit.dp(this, 14);
        box.addView(note, lp);
    }
}
