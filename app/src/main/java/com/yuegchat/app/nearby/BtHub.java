package com.yuegchat.app.nearby;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.os.Build;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 蓝牙近场消息：经典蓝牙 RFCOMM，服务端监听 + 客户端连接，JSON 行报文。
 * 仅与已配对设备通信，不联网、不扫描周边陌生设备，权限按需申请。
 */
public final class BtHub {

    private static final String NAME = "YUegChat";
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");

    public interface Listener {
        void onLog(String s);
        void onMessage(String from, String text);
        void onChanged();
    }

    private static BtHub instance;
    private Context ctx;
    private Listener listener;
    private volatile boolean serving;
    private android.bluetooth.BluetoothServerSocket serverSocket;
    private BluetoothAdapter adapter;
    private String account, name;
    private final List<SocketEntry> sockets = new ArrayList<SocketEntry>();

    private static class SocketEntry {
        BluetoothSocket socket; OutputStream out; String peer, id;
    }

    public static synchronized BtHub get(Context c) {
        if (instance == null) instance = new BtHub();
        instance.ctx = c.getApplicationContext();
        return instance;
    }

    /** Android 12+ 蓝牙任何操作都要 BLUETOOTH_CONNECT；旧版无检查，安全异常被 catch 吞掉 → 表现为「蓝牙用不了」 */
    public boolean hasConnectPermission() {
        if (Build.VERSION.SDK_INT < 31 || ctx == null) return true;
        try { return ctx.checkSelfPermission("android.permission.BLUETOOTH_CONNECT")
                == android.content.pm.PackageManager.PERMISSION_GRANTED; }
        catch (Throwable t) { return false; }
    }

    public void setListener(Listener l) { listener = l; }
    public boolean isServing() { return serving; }
    public int connectionCount() { synchronized (sockets) { return sockets.size(); } }

    public BluetoothAdapter adapter() {
        try {
            if (adapter == null) adapter = BluetoothAdapter.getDefaultAdapter();
        } catch (Throwable ignored) {}
        return adapter;
    }

    public String stateText(Context c) {
        BluetoothAdapter a = adapter();
        if (a == null) return "本机不支持蓝牙";
        if (!a.isEnabled()) return "蓝牙未开启（请到系统设置打开）";
        if (!hasConnectPermission()) return "蓝牙已开启 / 缺 BLUETOOTH_CONNECT 权限（点上方开启授权）";
        return "蓝牙已开启 / 已配对 " + bonded().size() + " 台 / 连接 " + connectionCount() + " 个";
    }

    public List<BluetoothDevice> bonded() {
        List<BluetoothDevice> r = new ArrayList<BluetoothDevice>();
        try {
            BluetoothAdapter a = adapter();
            if (a == null || !a.isEnabled()) return r;
            Set<BluetoothDevice> s = a.getBondedDevices();
            if (s != null) r.addAll(s);
        } catch (Throwable t) { log("读取已配对设备失败：" + t.getClass().getSimpleName()); }
        return r;
    }

    public boolean startServer(String account, String name) {
        if (!hasConnectPermission()) {
            log("缺少 BLUETOOTH_CONNECT 权限（Android 12+），请先点「开启蓝牙服务 / 权限」授权");
            return false;
        }
        BluetoothAdapter a = adapter();
        if (a == null || !a.isEnabled()) { log("蓝牙未开启"); return false; }
        this.account = account; this.name = name;
        if (serving) return true;
        try {
            final android.bluetooth.BluetoothServerSocket server =
                    a.listenUsingRfcommWithServiceRecord(NAME, SPP);
            serverSocket = server;
            serving = true;
            log("蓝牙服务已启动，等待已配对设备连接");
            changed();
            new Thread(new Runnable() {
                @Override public void run() {
                    while (serving) {
                        try {
                            // 带超时 accept：stop() 关闭 serverSocket 后线程立刻退出
                            BluetoothSocket s = server.accept(2000);
                            if (s == null) continue;
                            log("蓝牙设备已连接：" + peerName(s.getRemoteDevice()));
                            attach(s);
                        } catch (Throwable t) {
                            if (!serving) break;
                        }
                    }
                    try { server.close(); } catch (Throwable ignored) {}
                }
            }, "bt-accept").start();
            return true;
        } catch (Throwable t) {
            log("蓝牙服务启动失败：" + t.getClass().getSimpleName()
                    + (Build.VERSION.SDK_INT >= 31 ? "（需 BLUETOOTH_CONNECT 权限）" : ""));
            return false;
        }
    }

    public void connect(final BluetoothDevice device) {
        if (device == null) return;
        if (!hasConnectPermission()) {
            log("缺少 BLUETOOTH_CONNECT 权限，无法连接蓝牙设备");
            return;
        }
        final BluetoothAdapter a = adapter();
        if (a == null) return;
        try { a.cancelDiscovery(); } catch (Throwable ignored) {}
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    log("正在连接 " + peerName(device) + "…");
                    BluetoothSocket s = device.createRfcommSocketToServiceRecord(SPP);
                    s.connect();
                    log("已连接 " + peerName(device));
                    attach(s);
                } catch (Throwable t) {
                    log("连接失败：" + t.getClass().getSimpleName()
                            + "（需双方都开着本 App 并已配对）");
                }
            }
        }, "bt-connect").start();
    }

    private void attach(final BluetoothSocket s) {
        final SocketEntry e = new SocketEntry();
        e.socket = s;
        try {
            BluetoothDevice d = s.getRemoteDevice();
            e.peer = peerName(d);
            e.id = "bt:" + (d == null ? e.peer : d.getAddress());
        } catch (Throwable t) {
            e.peer = "蓝牙设备";
            e.id = "bt:" + System.currentTimeMillis();
        }
        try { e.out = s.getOutputStream(); } catch (Throwable t) { e.out = null; }
        synchronized (sockets) {
            // 同一设备重复连接：先踢掉旧连接，避免幽灵 socket 占着写通道
            java.util.Iterator<SocketEntry> it = sockets.iterator();
            while (it.hasNext()) {
                SocketEntry old = it.next();
                if (e.id.equals(old.id)) {
                    try { old.socket.close(); } catch (Throwable ignored) {}
                    it.remove();
                }
            }
            sockets.add(e);
        }
        changed();
        // 1.0.36：连接建立立即交换设备账号身份（YEC1I 信封），自动检测无需手动点设备
        try {
            JSONObject ident = new JSONObject().put("t", "ident").put("id", account)
                    .put("name", name).put("ident",
                            com.yuegchat.app.yec.YecDiscovery.selfIdentity(ctx, account, name));
            if (e.out != null) {
                byte[] ib = (ident.toString() + "\n").getBytes("UTF-8");
                synchronized (e) { e.out.write(ib); e.out.flush(); }
            }
        } catch (Throwable ignored) {}
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream(), "UTF-8"));
                    String line;
                    while ((line = r.readLine()) != null) {
                        try {
                            JSONObject j = new JSONObject(line);
                            String text = j.optString("text", "");
                            String remote = j.optString("id", "");
                            if ("ident".equals(j.optString("t", ""))) {
                                // 对方设备账号 + 身份信封 → 登记到 YEC 自动发现目录
                                if (!remote.isEmpty()) {
                                    e.peer = j.optString("name", e.peer);
                                    e.id = "bt:" + remote;
                                    try { com.yuegchat.app.yec.YecDiscovery.get().register(ctx,
                                            remote, e.peer, com.yuegchat.app.yec.YecIm.CH_BT,
                                            e.socket.getRemoteDevice() == null ? "" :
                                                    e.socket.getRemoteDevice().getAddress(),
                                            j.optString("ident", "")); } catch (Throwable ignored) {}
                                    changed();
                                }
                                continue;
                            }
                            String plain = text;
                            if (text.startsWith(com.yuegchat.app.yec.YecCipher.NEAR_PREFIX)) {
                                String[] opened = com.yuegchat.app.yec.YecCrypto.nearOpen(
                                        com.yuegchat.app.yec.YecDiscovery.deviceMaster(ctx), remote, text);
                                if (opened == null) { log("拒绝未通过 YEC 认证的蓝牙报文"); continue; }
                                plain = opened[1];
                            }
                            if (plain == null || plain.trim().isEmpty()) continue;
                            persist(e.id, e.peer, plain, remote);
                            msg(e.peer, plain);
                        } catch (Throwable ignored) { persist(e.id, e.peer, line, ""); msg(e.peer, line); }
                    }
                } catch (Throwable ignored) {}
                synchronized (sockets) { sockets.remove(e); }
                try {
                    String acc = e.id.startsWith("bt:") ? e.id.substring(3) : "";
                    if (!acc.isEmpty() && !acc.contains(":")) com.yuegchat.app.yec.YecDiscovery.get()
                            .unregister(acc, com.yuegchat.app.yec.YecIm.CH_BT);
                } catch (Throwable ignored) {}
                try { s.close(); } catch (Throwable ignored) {}
                log("蓝牙连接已断开：" + e.peer);
                changed();
            }
        }, "bt-read").start();
    }

    /** 向所有已建立的连接发送一条文本（局域网/蓝牙双通道由 NearbyActivity 选择） */
    public int send(String text) {
        String body;
        try {
            body = new JSONObject().put("id", account).put("name", name)
                    .put("text", text).put("ts", System.currentTimeMillis()).toString() + "\n";
        } catch (Throwable t) { return 0; }
        int n = 0;
        // 快照后再做 IO：写阻塞不再锁住 sockets，避免 UI 线程 connectionCount() 卡死
        java.util.List<SocketEntry> copy;
        synchronized (sockets) { copy = new ArrayList<SocketEntry>(sockets); }
        byte[] b;
        try { b = body.getBytes("UTF-8"); } catch (Throwable t) { return 0; }
        for (SocketEntry e : copy) {
            try {
                if (e.out == null) continue;
                synchronized (e) { e.out.write(b); e.out.flush(); }
                n++;
            } catch (Throwable ignored) {}
        }
        return n;
    }

    public void stop() {
        serving = false;
        // 先关监听口，accept(2000) 立即抛异常退出，不残留 RFCOMM 占用
        try { if (serverSocket != null) serverSocket.close(); } catch (Throwable ignored) {}
        serverSocket = null;
        synchronized (sockets) {
            for (SocketEntry e : sockets) try { e.socket.close(); } catch (Throwable ignored) {}
            sockets.clear();
        }
        changed();
        log("蓝牙服务已停止");
    }

    private String peerName(BluetoothDevice d) {
        try { String n = d.getName(); return n == null || n.isEmpty() ? "蓝牙设备" : n; }
        catch (Throwable t) { return "蓝牙设备"; }
    }

    /** 蓝牙消息落进本机聊天库，页面返回后仍可见、不静默丢失 */
    private void persist(String id, String nm, String text, String remote) {
        if (text == null || text.trim().isEmpty()) return;
        String who = (remote != null && !remote.isEmpty() && !remote.equals(account))
                ? remote : id;
        com.yuegchat.app.yec.YecIm.get().inbound(ctx, com.yuegchat.app.yec.YecIm.CH_BT,
                who, nm, text);
    }

    private void log(String s) { if (listener != null) listener.onLog(s); }
    private void msg(String from, String text) { if (listener != null) listener.onMessage(from, text); }
    private void changed() { if (listener != null) listener.onChanged(); }
}
