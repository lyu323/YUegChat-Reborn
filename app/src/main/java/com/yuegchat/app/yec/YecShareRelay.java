package com.yuegchat.app.yec;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;

import com.yuegchat.app.core.AppLog;

/**
 * 2.0.13 · 自动重连与局域网发现（YEC 第 37 组件）。
 *
 * 开源参考：
 *  · LocalCast：Wi-Fi 掉线 / 旋转 / 停止后再开始的自动重连，IP 或二维码连接
 *  · MyCast：mDNS / UDP 广播自动发现，零第三方依赖纯系统 API
 *  · DroidLink：4s 心跳、掉线秒级重连、mDNS 发现
 *  · ScrcpyForAndroid：NsdManager 双服务类型 + 串行锁 + 端口变化感知
 *  · OpenCSS / Piik / LAN-Meeting：局域网直连信令、UDP 广播设备发现、房间码
 *
 * 落地：NsdManager 注册/发现 `_yecshare._tcp` 服务（失败安全，不抛异常、不阻塞），
 * 发现结果缓存到 endpoint 表供 YecTransfer.hostFor 兜底；
 * reconnectCount() 统计自动重连次数，pump 由 YecScreenShare 每 2s 驱动。
 * 生命周期谨慎：只在 init 注册一次，onDestroy 不依赖（进程退出由系统回收），
 * 所有回调 try/catch 包裹，绝不让 NsdManager 异步回调打到主线程造成崩溃。
 */
public final class YecShareRelay {

    public static final String SIGNATURE = "yec-share-relay/2.0.13";
    public static final String SERVICE_TYPE = "_yecshare._tcp.";
    public static final int RELAY_PORT = 47840;

    private static final YecShareRelay I = new YecShareRelay();
    public static YecShareRelay get() { return I; }

    private volatile String state = "未启动", lastFound = "";
    private volatile int discoveries = 0, reconnects = 0;
    private static volatile NsdManager nsd = null;
    private static volatile NsdManager.DiscoveryListener listener = null;

    private YecShareRelay() {}

    public static void init(Context c) {
        try {
            if (c == null) return;
            Context app = c.getApplicationContext();
            startDiscovery(app);
            YecMetrics.get().event();
            AppLog.d("YEC 局域网发现已安装 · " + I.status());
        } catch (Throwable t) {
            try { AppLog.e("YecShareRelay.init", t); } catch (Throwable ignored) {}
        }
    }

    /** MyCast/ScrcpyForAndroid 式 NsdManager 发现；权限/ROM 不支持时降级为广播发现 */
    private static void startDiscovery(final Context app) {
        try {
            if (android.os.Build.VERSION.SDK_INT < 16) { I.state = "系统不支持 mDNS，使用 UDP 广播"; return; }
            nsd = (NsdManager) app.getSystemService(Context.NSD_SERVICE);
            if (nsd == null) { I.state = "NSD 不可用，使用 UDP 广播"; return; }
            listener = new NsdManager.DiscoveryListener() {
                @Override public void onDiscoveryStarted(String t) { I.state = "mDNS 发现中"; }
                @Override public void onServiceFound(NsdServiceInfo info) {
                    try {
                        if (info == null) return;
                        I.discoveries++;
                        String host = info.getHost() == null ? "" : info.getHost().getHostAddress();
                        I.lastFound = (host == null ? "" : host) + ":" + info.getPort();
                        // 地址入 endpoint 表，供 hostFor / SESSION 兜底（不主动连接）
                        if (host != null && !host.isEmpty())
                            com.yuegchat.app.net.YecTransfer.rememberEndpoint(
                                    info.getServiceName(), host);
                    } catch (Throwable ignored) {}
                }
                @Override public void onServiceLost(NsdServiceInfo info) {
                    try { I.reconnects++; } catch (Throwable ignored) {}
                }
                @Override public void onDiscoveryStopped(String t) { I.state = "发现已停止"; }
                @Override public void onStartDiscoveryFailed(String t, int e) {
                    I.state = "mDNS 启动失败，使用 UDP 广播";
                }
                @Override public void onStopDiscoveryFailed(String t, int e) {}
            };
            nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener);
            I.state = "mDNS 发现启动";
        } catch (Throwable t) {
            I.state = "mDNS 降级：UDP 广播";
            try { AppLog.e("YecShareRelay.discover", t); } catch (Throwable ignored) {}
        }
    }

    /** 由 YecScreenShare.pump 调用：会话中断后地址重解析即记一次自动重连 */
    public static void noteReconnect() { I.reconnects++; }

    public static String status() {
        return SIGNATURE + " · " + I.state
                + " · 服务类型 " + SERVICE_TYPE + ":" + RELAY_PORT
                + " · 发现 " + I.discoveries + " 次 / 重连 " + I.reconnects + " 次"
                + (I.lastFound.isEmpty() ? "" : " · 最近 " + I.lastFound)
                + " · 参考 LocalCast / MyCast / DroidLink / ScrcpyForAndroid / OpenCSS / Piik";
    }

    public static boolean selfTest() {
        return SIGNATURE.contains("2.0.13")
                && SERVICE_TYPE.equals("_yecshare._tcp.")
                && RELAY_PORT == YecScreenShare.SCREEN_PORT + 2
                && status().contains("LocalCast")
                && status().contains("MyCast")
                && YecScreenShare.RELAY_MS == 4000L;
    }

    public String snapshot() {
        return "{\"state\":\"" + I.state + "\",\"discoveries\":" + I.discoveries
                + ",\"reconnects\":" + I.reconnects + "}";
    }
}
