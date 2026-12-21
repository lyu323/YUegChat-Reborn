package com.yuegchat.app.ui;

import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.yuegchat.app.core.BaseActivity;
import com.yuegchat.app.core.CrashLog;
import com.yuegchat.app.core.MainLooperGuard;
import com.yuegchat.app.core.RefreshBus;
import com.yuegchat.app.core.RustCore;
import com.yuegchat.app.utils.CryptoUtils;
import com.yuegchat.app.utils.SecureSession;
import com.yuegchat.app.utils.SessionManager;

/** 安全与诊断中心（1.0.22）：加密状态、密钥链、防重放、异常拦截、日志与自检。 */
public class SecurityCenterActivity extends BaseActivity implements RefreshBus.Client {

    private LinearLayout box;
    private TextView tvCore, tvSeal, tvCrash, tvKeys;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        try { UiKit.applyImmersive(this); UiKit.applyTheme(this); } catch (Throwable ignored) {}
        UiKit.Screen s = UiKit.screen(this, "安全与诊断",
                "加密状态 · 密钥链 · 防重放 · 异常拦截与日志");
        box = s.box;
        RefreshBus.register(this);
        com.yuegchat.app.utils.AppLock.guard(this);
        build();
    }

    @Override protected void onDestroy() { RefreshBus.unregister(this); super.onDestroy(); }

    private void build() {
        box.addView(UiKit.section(this, "加密系统"));
        LinearLayout core = UiKit.card(this);
        core.setOrientation(LinearLayout.VERTICAL);
        tvCore = UiKit.text(this, "", 12, UiKit.TEXT_SUB);
        core.addView(tvCore);
        box.addView(core);

        box.addView(UiKit.iconRow(this, "设备主密钥", "随机 32 字节，仅存本机；HKDF-SHA256 每消息派生",
                fingerprint(), null));
        box.addView(UiKit.iconRow(this, "X25519 密钥协商", "只交换公钥 · ECDH + HKDF 派生会话密钥 · SAS 比对",
                com.yuegchat.app.utils.YuegKeyExchange.publicHex(this).length() == 64 ? "已就绪" : "核心未加载",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    com.yuegchat.app.core.Nav.go(SecurityCenterActivity.this, "密钥协商");
                } }));
        box.addView(UiKit.iconRow(this, "端到端会话", "SECURE3 上下文绑定 + 5 分钟防重放窗口",
                SecureSession.count(this) + " 个会话", null));
        box.addView(UiKit.iconRow(this, "轮换会话密钥", "HKDF 密钥链推进；双方各点一次后密钥一致",
                "轮换", new View.OnClickListener() {
                    @Override public void onClick(View v) { rotate(); }
                }));

        box.addView(UiKit.section(this, "运行时防护"));
        LinearLayout seal = UiKit.card(this);
        seal.setOrientation(LinearLayout.VERTICAL);
        tvSeal = UiKit.text(this, "", 12, UiKit.TEXT_SUB);
        seal.addView(tvSeal);
        box.addView(seal);

        box.addView(UiKit.section(this, "应用锁"));
        box.addView(UiKit.iconRow(this, "应用锁口令", "PBKDF2 保护钱包/密钥/备份页，FLAG_SECURE 防截屏",
                com.yuegchat.app.utils.AppLock.enabled(this) ? "已启用" : "未启用",
                new View.OnClickListener() { @Override public void onClick(View v) { lockDialog(); } }));

        box.addView(UiKit.section(this, "异常与日志"));
        LinearLayout crash = UiKit.card(this);
        crash.setOrientation(LinearLayout.VERTICAL);
        tvCrash = UiKit.text(this, "", 12, UiKit.TEXT_SUB);
        crash.addView(tvCrash);
        box.addView(crash);
        LinearLayout ops = new LinearLayout(this);
        ops.setOrientation(LinearLayout.HORIZONTAL);
        ops.addView(opBtn("查看日志", new View.OnClickListener() {
            @Override public void onClick(View v) { showLog(); }
        }));
        ops.addView(opBtn("复制日志", new View.OnClickListener() {
            @Override public void onClick(View v) {
                String s = CrashLog.read(SecurityCenterActivity.this);
                UiKit.copy(SecurityCenterActivity.this, "崩溃日志",
                        s.isEmpty() ? "暂无异常记录" : s);
            }
        }));
        ops.addView(opBtn("清空", new View.OnClickListener() {
            @Override public void onClick(View v) {
                CrashLog.clear(SecurityCenterActivity.this);
                UiKit.toast(SecurityCenterActivity.this, "已清空异常记录");
                refresh();
            }
        }));
        box.addView(ops);
        tvKeys = UiKit.text(this, "", 11, UiKit.TEXT_MUTED);
        box.addView(tvKeys);

        box.addView(UiKit.iconRow(this, "YU盾 控制台", "设备与环境防护 · Root/异常显示 · 防护报告", "打开",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    com.yuegchat.app.core.Nav.go(SecurityCenterActivity.this, "YU盾");
                }}));
        box.addView(UiKit.section(this, "工具入口"));
        box.addView(UiKit.iconRow(this, "架构自检", "纯 Rust 核心自检与 dex 断言", "打开",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    com.yuegchat.app.core.Nav.go(SecurityCenterActivity.this, "架构自检");
                } }));
        box.addView(UiKit.iconRow(this, "通道诊断", "局域网 / 蓝牙 / TCP·HTTP / 加密会话", "打开",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    com.yuegchat.app.core.Nav.go(SecurityCenterActivity.this, "通信中心");
                } }));
        box.addView(UiKit.iconRow(this, "加密通话", "会话密钥二维码 / 指纹 / 收发密文", "打开",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    com.yuegchat.app.core.Nav.go(SecurityCenterActivity.this, "加密通话");
                } }));

        LinearLayout note = UiKit.card(this);
        note.addView(UiKit.text(this,
                "· 密文与信封一律原样透传，后端 / 云端只存快照不解密\n"
              + "· 主线程消息循环守卫与后台线程隔离，单个功能异常不再让 App 退出\n"
              + "· 所有异常留痕在 yueg_crash.txt，可查看、复制、清空", 11, UiKit.TEXT_SUB));
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
        nlp.topMargin = UiKit.dp(this, 12);
        box.addView(note, nlp);
        refresh();
    }

    private View opBtn(String label, View.OnClickListener click) {
        TextView t = UiKit.text(this, label, 12, UiKit.C_00E5FF);
        t.setGravity(android.view.Gravity.CENTER);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setBackground(UiKit.round(UiKit.C_1C2333, 10, this));
        t.setPadding(UiKit.dp(this, 6), UiKit.dp(this, 12), UiKit.dp(this, 6), UiKit.dp(this, 12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.setMargins(UiKit.dp(this, 3), UiKit.dp(this, 8), UiKit.dp(this, 3), UiKit.dp(this, 4));
        t.setLayoutParams(lp);
        t.setOnClickListener(click);
        UiKit.press(t);
        return t;
    }

    private String fingerprint() {
        try {
            String h = RustCore.sha256Hex(CryptoUtils.getMasterKey());
            return h.length() >= 16 ? h.substring(0, 16).toUpperCase(java.util.Locale.US) : "未就绪";
        } catch (Throwable t) { return "未就绪"; }
    }

    private void rotate() {
        final String peer = SecureSession.lastPeer(this);
        if (peer.isEmpty()) { UiKit.toast(this, "请先在「加密通话」选择会话对象"); return; }
        com.yuegchat.app.ui.CyberDialog.show(this, com.yuegchat.app.core.Icons.SECURE,
                "轮换 " + peer + " 的会话密钥",
                "新密钥 = HKDF(当前密钥)，需通信双方各轮换一次才能继续互读。\n"
                        + "旧密文仍用旧密钥可读，历史消息不会丢失。",
                "确认轮换", new Runnable() {
                    @Override public void run() {
                        String fp = SecureSession.rotate(SecurityCenterActivity.this, peer);
                        UiKit.toast(SecurityCenterActivity.this,
                                fp.isEmpty() ? "轮换失败（会话密钥未建立或核心层不可用）"
                                        : "已轮换，新指纹 " + fp);
                        refresh();
                    }
                }, "取消", null);
    }

    private void showLog() {
        String s = CrashLog.read(this);
        com.yuegchat.app.ui.CyberDialog.show(this, com.yuegchat.app.core.Icons.SHIELD,
                "异常日志（最近）", s.isEmpty() ? "暂无异常记录，运行状态良好。"
                        : (s.length() > 4000 ? s.substring(s.length() - 4000) : s),
                "知道了", null, "清空", new Runnable() {
                    @Override public void run() {
                        CrashLog.clear(SecurityCenterActivity.this);
                        UiKit.toast(SecurityCenterActivity.this, "已清空");
                        refresh();
                    }
                });
    }

    private void lockDialog() {
        final android.widget.EditText pin = new android.widget.EditText(this);
        pin.setHint("4~12 位数字口令");
        pin.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        pin.setTextColor(UiKit.TEXT); pin.setHintTextColor(UiKit.TEXT_MUTED);
        pin.setBackground(UiKit.round(UiKit.C_1C2333, 10, this));
        pin.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 10), UiKit.dp(this, 12), UiKit.dp(this, 10));
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 12), UiKit.dp(this, 20), 0);
        l.addView(pin);
        final boolean on = com.yuegchat.app.utils.AppLock.enabled(this);
        new com.yuegchat.app.ui.CyberBuilder(this).setTitle(on ? "关闭应用锁" : "启用应用锁")
                .setMessage(on ? "输入当前口令以关闭" : "设置 4~12 位数字口令；启用后全 App 防截屏")
                .setView(l)
                .setPositiveButton(on ? "关闭" : "启用", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        String p = pin.getText().toString().trim();
                        boolean ok = on ? com.yuegchat.app.utils.AppLock.disable(SecurityCenterActivity.this, p)
                                : com.yuegchat.app.utils.AppLock.setup(SecurityCenterActivity.this, p);
                        UiKit.toast(SecurityCenterActivity.this, ok ? (on ? "应用锁已关闭" : "应用锁已启用") : "口令无效或格式错误");
                        softRefresh();
                    }
                }).setNegativeButton("取消", null).show();
    }

    /** 1.0.35：应用锁状态变化只同步行值，不整页重建 */
    private void softRefresh() {
        try {
            UiKit.updateRowValue(getWindow().getDecorView(), "应用锁口令",
                    com.yuegchat.app.utils.AppLock.enabled(this) ? "已启用" : "未启用");
            refresh();
            com.yuegchat.app.yec.YecStore.get().commit(
                    com.yuegchat.app.yec.YecStore.SECURE_LOCAL);
        } catch (Throwable ignored) {}
    }

    private void refresh() {
        if (isFinishing()) return;
        int check = RustCore.coreCheck();
        tvCore.setText("· 本地存储：AES-256-GCM + HKDF-SHA256（YG2）\n"
                + "· 端到端：SECURE3（AAD 绑定双方与时间 + 5 分钟防重放）\n"
                + "· 兼容：SECURE2 / SECURE1 / 旧 CBC / 明文自动识别\n"
                + "· X25519 ECDH：RFC 7748 纯 Rust 实现，公钥交换 + SAS 防中间人\n"
                + "· Rust 核心：" + (RustCore.available() ? "已加载" : "未加载（Java 兜底）")
                + " · 自检 " + check + "/28");
        tvSeal.setText("· 主线程循环守卫：" + (MainLooperGuard.installed() ? "已启用" : "未启用")
                + " · 已拦截异常 " + MainLooperGuard.intercepted() + " 次\n"
                + "· 防重放窗口：256 槽 · 已拒绝 " + RustCore.sealRejected() + " 个包\n"
                + "· 后台线程异常：隔离记录，不结束进程\n"
                + "· 投递统计：" + RustCore.deliverySummary() + "\n"
                + "· " + com.yuegchat.app.core.StartupGuard.describe().replace("\n", " · "));
        tvCrash.setText("· 异常记录：" + CrashLog.count(this) + " 条 · " + CrashLog.summary(this) + "\n"
                + "· 日志文件：yueg_crash.txt（本机 files 目录，不上传）");
        String me = SessionManager.getInstance(this).getAccountId();
        tvKeys.setText("· 本机账号 " + me + " · 会话密钥 " + SecureSession.count(this) + " 把\n"
                + "· 本机 X25519 公钥 " + (com.yuegchat.app.utils.YuegKeyExchange.publicHex(this).length() >= 12
                    ? com.yuegchat.app.utils.YuegKeyExchange.publicHex(this).substring(0, 12) + "…" : "—")
                + " · 应用锁 " + (com.yuegchat.app.utils.AppLock.enabled(this) ? "已启用" : "未启用"));
    }

    @Override public void onRefresh(int type) { if (type == RefreshBus.ALL) refresh(); }
}
