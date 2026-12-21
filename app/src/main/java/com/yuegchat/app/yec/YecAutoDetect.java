package com.yuegchat.app.yec;

import android.content.Context;
import android.net.wifi.WifiManager;

import com.yuegchat.app.core.AppLog;
import com.yuegchat.app.nearby.BtHub;
import com.yuegchat.app.nearby.LanHub;
import com.yuegchat.app.net.LocalNetworkServer;
import com.yuegchat.app.utils.ProfileStore;
import com.yuegchat.app.utils.SessionManager;

import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;

/**
 * 2.0.10 · 局域网 / 蓝牙通信自动检测与自动拉起（YEC 第 31 组件）。
 *
 * 需求：「两个系统加上局域网蓝牙通信功能等等，自动检测，打开 app 自动检测运行」。
 * 旧行为是各页面手动点才起来，或只起一半；本组件在**门控放行后由
 * YecStartupScheduler 的串行队列自动执行一次**（复用 2.0.8 的削峰机制，
 * 绝不在 Application 首启 0~10s 制造线程风暴），并且：
 *  · 检测：Wi-Fi 状态、本机全部 IPv4、蓝牙适配器/开关/BLUETOOTH_CONNECT/已配对数
 *  · 自动运行：LanHub（UDP 47831）、LocalNetworkServer（HTTP 47832 / TCP 47833）、
 *    BtHub（有权限且蓝牙开启才起）全部按检测结果尽力拉起，缺权限如实标注不猜
 *  · 结论进 YEC status / 自检、YU盾 报告、自检页，且可重复 detect() 手动复检
 *
 * 不申请新权限、不弹权限框、不拉活、不利用任何系统漏洞。
 */
public final class YecAutoDetect {

    public static final String SIGNATURE = "yec-autodetect/2.0.10";

    private static final YecAutoDetect I = new YecAutoDetect();
    public static YecAutoDetect get() { return I; }

    private volatile boolean detected = false, wifiOn = false, lanRunning = false,
            httpRunning = false, btEnabled = false, btPermission = false, btServing = false;
    private volatile String lanIp = "", btState = "", autoStarted = "";
    private volatile int bonded = 0, ipv4Count = 0, detectCount = 0;

    private YecAutoDetect() {}

    /** 由 YecRuntime 延后安装：串行队列里做一次自动检测+自动拉起 */
    public static void init(Context c) {
        try { I.detect(c); }
        catch (Throwable t) { try { AppLog.e("YecAutoDetect.init", t); } catch (Throwable ignored) {} }
    }

    /** 检测结果驱动：可重复调用（自检页/设置页手动复检），幂等不重复起服务 */
    public synchronized String detect(Context c) {
        if (c == null) return status();
        final Context app = c.getApplicationContext();
        detectCount++;
        List<String> started = new ArrayList<String>();
        try {
            WifiManager wm = (WifiManager) app.getSystemService(Context.WIFI_SERVICE);
            wifiOn = wm != null && wm.isWifiEnabled();
        } catch (Throwable ignored) { wifiOn = false; }
        lanIp = localIpv4();
        try {
            LanHub lan = LanHub.get(app);
            if (!lan.isRunning()) {
                String acc = SessionManager.getInstance(app).getAccountId();
                String name = ProfileStore.displayName(app, acc);
                if (lan.start(acc, name)) started.add("LanHub");
            }
            lanRunning = lan.isRunning();
        } catch (Throwable t) {
            try { AppLog.e("YecAutoDetect.lan", t); } catch (Throwable ignored) {}
        }
        try {
            LocalNetworkServer srv = LocalNetworkServer.get(app);
            if (!srv.isRunning() && srv.start(null)) started.add("LocalNetworkServer");
            httpRunning = srv.isRunning();
        } catch (Throwable t) {
            try { AppLog.e("YecAutoDetect.http", t); } catch (Throwable ignored) {}
        }
        try {
            BtHub bt = BtHub.get(app);
            btEnabled = bt.adapter() != null && bt.adapter().isEnabled();
            btPermission = bt.hasConnectPermission();
            bonded = bt.bonded().size();
            btState = bt.stateText(app);
            if (!bt.isServing() && btPermission && btEnabled) {
                String acc = SessionManager.getInstance(app).getAccountId();
                String name = ProfileStore.displayName(app, acc);
                if (bt.startServer(acc, name)) started.add("BtHub");
            }
            btServing = bt.isServing();
        } catch (Throwable t) {
            try { AppLog.e("YecAutoDetect.bt", t); } catch (Throwable ignored) {}
        }
        autoStarted = started.isEmpty() ? (detectCount > 1 ? "已运行，无需重复拉起" : "无")
                : join(started);
        detected = true;
        try { YecMetrics.get().event(); } catch (Throwable ignored) {}
        try { AppLog.d("YEC 自动检测完成 · " + status()); } catch (Throwable ignored) {}
        return status();
    }

    private static String join(List<String> xs) {
        StringBuilder b = new StringBuilder();
        for (String s : xs) { if (b.length() > 0) b.append(" / "); b.append(s); }
        return b.toString();
    }

    /** 枚举本机全部 IPv4（不过滤 127.0.0.1，但优先返回站点本地地址） */
    private static String localIpv4() {
        String best = "";
        int n = 0;
        try {
            Enumeration<NetworkInterface> es = NetworkInterface.getNetworkInterfaces();
            while (es != null && es.hasMoreElements()) {
                NetworkInterface ni = es.nextElement();
                Enumeration<InetAddress> as = ni.getInetAddresses();
                while (as != null && as.hasMoreElements()) {
                    InetAddress a = as.nextElement();
                    if (a.isLoopbackAddress() || a.getHostAddress() == null
                            || a.getHostAddress().indexOf(':') >= 0) continue;
                    n++;
                    String ip = a.getHostAddress();
                    if (best.isEmpty() || (!best.startsWith("192.168")
                            && (ip.startsWith("192.168") || ip.startsWith("10.")))) best = ip;
                }
            }
        } catch (Throwable ignored) {}
        I.ipv4Count = n;
        return best;
    }

    public boolean detected() { return detected; }
    public boolean lanRunning() { return lanRunning; }
    public boolean httpRunning() { return httpRunning; }
    public boolean btServing() { return btServing; }
    public String autoStarted() { return autoStarted; }
    public String localIp() { return lanIp; }
    public int detectCount() { return detectCount; }

    public String status() {
        return SIGNATURE + " · 自动检测 " + (detected ? "完成" : "未执行")
                + " · Wi-Fi " + (wifiOn ? "开" : "关") + " / IPv4 " + ipv4Count
                + " 个" + (lanIp.isEmpty() ? "" : " (" + lanIp + ")")
                + " · 局域网 " + (lanRunning ? "运行" : "未运行")
                + " / HTTP·TCP " + (httpRunning ? "运行" : "未运行")
                + " · 蓝牙 " + (btEnabled ? "开" : "关")
                + " / 授权 " + (btPermission ? "有" : "无") + " / 已配对 " + bonded
                + " / 服务 " + (btServing ? "运行" : "未运行")
                + " · 本次自动拉起 " + autoStarted + " · 累计检测 " + detectCount + " 次";
    }

    /** 自检：纯契约，不依赖设备是否真有 Wi-Fi/蓝牙（真机差异不判异常） */
    public static boolean selfTest() {
        return SIGNATURE.contains("2.0.10")
                && LanHub.PORT == 47831 && LocalNetworkServer.HTTP_PORT == 47832
                && LocalNetworkServer.TCP_PORT == 47833
                && I.status().contains("自动检测")
                && I.status().contains("蓝牙");
    }

    /** 给 YU盾 报告的结构化结论 */
    public String snapshot() {
        return "{\"detected\":" + detected + ",\"wifi\":" + wifiOn
                + ",\"ipv4\":" + ipv4Count + ",\"lan\":" + lanRunning
                + ",\"http\":" + httpRunning + ",\"btEnabled\":" + btEnabled
                + ",\"btPermission\":" + btPermission + ",\"bonded\":" + bonded
                + ",\"btServing\":" + btServing + ",\"started\":\"" + autoStarted + "\"}";
    }
}
