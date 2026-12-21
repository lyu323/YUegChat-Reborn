package com.yuegchat.app.net;

import android.content.Context;
import android.util.Base64;

import com.yuegchat.app.core.AppLog;
import com.yuegchat.app.core.RefreshBus;
import com.yuegchat.app.yec.YecConstants;
import com.yuegchat.app.yec.YecCrypto;
import com.yuegchat.app.yec.YecMedia;
import com.yuegchat.app.yec.YecMetrics;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 1.0.43 · YEC 媒体字节传输客户端（补齐 1.0.42 的「不跨设备搬运文件字节」边界）。
 *
 * 设计：不动既有纯文本信封协议，另开 HTTP 分块旁路。
 *  · 发送端：YecMedia 已把文件复制到私有目录并算出 SHA-256；push() 按 64KB 分块
 *    POST /api/media/<sha>，每块带严格递增序号 + YEC media 域 HMAC 标签，
 *    服务端逐块校验、按指纹串行拼装，末块用整文件 SHA-256 验收后落私有目录。
 *  · 接收端：收到 YECF1: 结构化消息体后，若本机无同指纹文件且能解析出对端地址，
 *    异步 GET /api/media/<sha> 拉取字节，经 YecMedia.adopt 三重校验（大小/限额/指纹）
 *    后写入 YEC1V 加密索引，并刷新消息树让媒体卡片从「在发送方本机留存」变成「点击打开」。
 *
 * 边界：旁路与文本通道同样是无认证的局域网 HTTP；分块 MAC 只做顺序与字节完整性校验，
 * 最终以消息体指纹为准。没有可达地址时只保留元数据，不阻塞聊天、不假装成功。
 */
public final class YecTransfer {

    private static final Charset ASCII = Charset.forName("US-ASCII");
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final Set<String> PULLING =
            Collections.synchronizedSet(new java.util.HashSet<String>());
    private static final Set<String> PUSHING =
            Collections.synchronizedSet(new java.util.HashSet<String>());
    /** 1.0.45：账号 → 可达 HTTP 地址（内存 + 持久化），由收/发链路自动学习。
     *  旧版只认 remote_host 与 peer 公告，真机上两者都没有时，接收侧永远拿不到
     *  地址，媒体元数据卡片停在「文件在发送方设备本机留存」，表现为「看不了」。 */
    private static final Map<String, String> ENDPOINTS =
            java.util.Collections.synchronizedMap(new LinkedHashMap<String, String>());
    private static volatile android.content.SharedPreferences endpointPrefs;

    private static volatile long pushed = 0, pulled = 0, failed = 0, chunks = 0;
    private static volatile String lastStatus = "空闲";

    private YecTransfer() {}

    public static void init(Context c) {
        PULLING.clear(); PUSHING.clear();
        try {
            endpointPrefs = c.getApplicationContext().getSharedPreferences(
                    "yec_endpoints_v1", android.content.Context.MODE_PRIVATE);
            synchronized (ENDPOINTS) {
                ENDPOINTS.clear();
                for (Map.Entry<String, ?> e : endpointPrefs.getAll().entrySet())
                    if (e.getValue() instanceof String && e.getKey().startsWith("ep|"))
                        ENDPOINTS.put(e.getKey().substring(3), (String) e.getValue());
            }
        } catch (Throwable ignored) {}
        lastStatus = "就绪 · 分块 " + (YecConstants.MEDIA_CHUNK / 1024) + "KB"
                + " · 已知地址 " + ENDPOINTS.size();
    }

    /** 记录账号的可达地址（IP 或 host:port），自动学习，供推送/拉取共用 */
    public static void rememberEndpoint(String account, String host) {
        if (account == null || account.isEmpty() || host == null) return;
        String h = host.trim();
        if (h.isEmpty() || "0.0.0.0".equals(h) || h.startsWith("127.")) return;
        synchronized (ENDPOINTS) { ENDPOINTS.put(account, h); }
        try {
            if (endpointPrefs != null) endpointPrefs.edit()
                    .putString("ep|" + account, h).apply();
        } catch (Throwable ignored) {}
    }

    /** 是否有正在进行的接收任务（供聊天卡片显示「正在接收文件」） */
    public static boolean isPulling(String sha) {
        return sha != null && PULLING.contains(sha);
    }

    public static boolean isPushing(String sha) {
        return sha != null && PUSHING.contains(sha);
    }

    /** 解析可用对端地址：优先显式远端 host，再查 peer 公告表 */
    public static String hostFor(Context c, String from) {
        try {
            String h = TransportHub.prefs(c).getString("remote_host", "");
            if (h != null && !h.trim().isEmpty()) return h.trim();
        } catch (Throwable ignored) {}
        try {
            synchronized (ENDPOINTS) {
                String cached = from == null ? "" : ENDPOINTS.get(from);
                if (cached != null && !cached.isEmpty()) return cached;
            }
        } catch (Throwable ignored) {}
        try {
            String ip = PeerDirectory.get().ipOf(from);
            if (ip != null && !ip.isEmpty()) return ip;
        } catch (Throwable ignored) {}
        // 局域网发现表里若已有该账号对应的 IP，也作为兜底
        try {
            com.yuegchat.app.nearby.LanHub lan = com.yuegchat.app.nearby.LanHub.get(c);
            Map<String, String> accs = lan.peerAccounts();   // ip -> account
            if (from != null) {
                for (Map.Entry<String, String> e : accs.entrySet())
                    if (from.equals(e.getValue())) return e.getKey();
            }
        } catch (Throwable ignored) {}
        return "";
    }

    /** 1.0.45：手动重试接收（卡片点击），返回是否已启动任务 */
    public static boolean retry(final Context c, final String from, final YecMedia.Info info) {
        if (c == null || info == null || info.local) return false;
        final String host = hostFor(c, from);
        if (host.isEmpty()) {
            lastStatus = "仍无可对端地址：请在「联网服务」设置远端主机，或让对方在线后重发";
            return false;
        }
        final String sha = info.sha;
        if (!PULLING.add(sha)) return true;
        try { RefreshBus.emit(RefreshBus.MESSAGE); } catch (Throwable ignored) {}
        try {
            com.yuegchat.app.core.AppExecutors.io(new Runnable() {
                @Override public void run() {
                    try { pull(c, host, info, from); }
                    catch (Throwable t) { AppLog.e("YecTransfer.retry", t); }
                    finally {
                        PULLING.remove(sha);
                        try { RefreshBus.emit(RefreshBus.MESSAGE); } catch (Throwable ignored) {}
                    }
                }
            });
        } catch (Throwable t) { PULLING.remove(sha); return false; }
        return true;
    }

    /** 统一收件钩子：由 DataHub.incoming 调用，覆盖 LAN/BT/TCP/HTTP/扫码全部通道 */
    public static void onIncoming(final Context c, final String from, final String text) {
        if (c == null || text == null || !text.startsWith(YecMedia.PREFIX)) return;
        final YecMedia.Info info = YecMedia.decode(text);
        if (info == null) return;                 // 篡改/非法体直接忽略
        if (info.local) return;                  // 同指纹本机已有
        final String host = hostFor(c, from);
        if (host.isEmpty()) {
            lastStatus = "收到媒体元数据，但对端地址未知（仅保留卡片）";
            return;
        }
        final String sha = info.sha;
        if (!PULLING.add(sha)) return;           // 同一指纹只拉一次
        try { RefreshBus.emit(RefreshBus.MESSAGE); } catch (Throwable ignored) {}
        try {
            com.yuegchat.app.core.AppExecutors.io(new Runnable() {
                @Override public void run() {
                    try { pull(c, host, info, from); }
                    catch (Throwable t) { AppLog.e("YecTransfer.autoPull", t); }
                    finally {
                        PULLING.remove(sha);
                        // 成功/失败都要让卡片从「正在接收」回到最终状态
                        try { RefreshBus.emit(RefreshBus.MESSAGE); } catch (Throwable ignored) {}
                    }
                }
            });
        } catch (Throwable t) {
            PULLING.remove(sha);
            lastStatus = "接收任务无法启动";
            try { RefreshBus.emit(RefreshBus.MESSAGE); } catch (Throwable ignored) {}
        }
    }

    /** 发送端主动把已留存文件推给对端（失败不影响文本消息已投递的元数据） */
    public static boolean push(Context c, String host, YecMedia.Info info) {
        if (c == null || host == null || host.isEmpty() || info == null
                || !info.local || info.path.isEmpty()) return false;
        if (!PUSHING.add(info.sha)) return false;
        File f = new File(info.path);
        FileInputStream in = null;
        try {
            if (!f.exists()) return false;
            long total = f.length();
            if (total <= 0 || total > YecConstants.MEDIA_MAX_VIDEO) return false;
            int count = (int) ((total + YecConstants.MEDIA_CHUNK - 1) / YecConstants.MEDIA_CHUNK);
            if (count > 4096) return false;
            in = new FileInputStream(f);
            byte[] buf = new byte[YecConstants.MEDIA_CHUNK];
            int idx = 0, n;
            while ((n = in.read(buf)) > 0) {
                byte[] chunk = new byte[n];
                System.arraycopy(buf, 0, chunk, 0, n);
                String mac = YecCrypto.chunkMac(info.sha, idx, chunk);
                if (mac.isEmpty()) throw new IllegalStateException("分块 MAC 不可用");
                Map<String, String> h = new LinkedHashMap<String, String>();
                h.put("X-YEC-Chunk", idx + "/" + count);
                h.put("X-YEC-Mac", mac);
                h.put("X-YEC-Name", Base64.encodeToString(info.name.getBytes(UTF8),
                        Base64.URL_SAFE | Base64.NO_WRAP));
                h.put("X-YEC-Mime", info.mime == null || info.mime.isEmpty()
                        ? "application/octet-stream" : info.mime);
                h.put("X-YEC-Size", String.valueOf(total));
                h.put("X-YEC-Kind", String.valueOf(info.kind));
                Resp r = request(host, "POST", "/api/media/" + info.sha, h, chunk);
                if (!r.okJson()) {
                    // 网络抖动重试同块（序号不变，服务端只接受严格递增序号）
                    boolean retried = false;
                    for (int k = 0; k < YecConstants.MEDIA_CHUNK_MAX_RETRY; k++) {
                        r = request(host, "POST", "/api/media/" + info.sha, h, chunk);
                        if (r.okJson()) { retried = true; break; }
                    }
                    if (!retried) throw new IllegalStateException("第 " + idx + " 块被拒绝：" + r.text());
                }
                chunks++; idx++;
            }
            pushed++;
            lastStatus = "已推送 " + info.name + " · " + idx + " 块 / " + (total / 1024) + " KB";
            try { YecMetrics.get().transferPushed(); } catch (Throwable ignored) {}
            return true;
        } catch (Throwable t) {
            failed++;
            lastStatus = "推送失败：" + t.getClass().getSimpleName();
            try { AppLog.e("YecTransfer.push", t); } catch (Throwable ignored) {}
            try { YecMetrics.get().transferFailed(); } catch (Throwable ignored) {}
            return false;
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
            PUSHING.remove(info.sha);
        }
    }

    /** 接收端按指纹拉取字节并落盘 */
    public static boolean pull(Context c, String host, YecMedia.Info info, String from) {
        if (c == null || host == null || host.isEmpty() || info == null) return false;
        File tmp = null;
        try {
            tmp = YecMedia.tempFile(c, info.sha);
            if (tmp.exists()) tmp.delete();
            Resp head = request(host, "GET", "/api/media/" + info.sha,
                    new LinkedHashMap<String, String>(), null, tmp);
            if (head.code != 200 || head.contentLength <= 0 || !tmp.exists())
                throw new IllegalStateException("对端无此文件或连接失败");
            if (tmp.length() != head.contentLength)
                throw new IllegalStateException("接收字节不完整");
            YecMedia.adopt(c, tmp, info.name, info.mime, info.sha,
                    info.size, info.kind);
            pulled++;
            lastStatus = "已接收 " + info.name + " · " + (info.size / 1024) + " KB";
            try { YecMetrics.get().transferPulled(); } catch (Throwable ignored) {}
            try { RefreshBus.emit(RefreshBus.MESSAGE); } catch (Throwable ignored) {}
            try { RefreshBus.emit(RefreshBus.FILE); } catch (Throwable ignored) {}
            return true;
        } catch (Throwable t) {
            failed++;
            lastStatus = "接收失败：" + (t.getMessage() == null
                    ? t.getClass().getSimpleName() : t.getMessage());
            try { AppLog.e("YecTransfer.pull", t); } catch (Throwable ignored) {}
            try { YecMetrics.get().transferFailed(); } catch (Throwable ignored) {}
            if (tmp != null) try { tmp.delete(); } catch (Throwable ignored) {}
            return false;
        }
    }

    /** 极简 HTTP 客户端：字节安全头部解析 + 可选流式落盘 */
    private static final class Resp {
        int code = 0, contentLength = -1;
        byte[] body;
        String text() { return body == null ? "" : new String(body, UTF8); }
        boolean okJson() {
            if (code != 200) return false;
            try { return new JSONObject(text()).optBoolean("ok", false); }
            catch (Throwable t) { return false; }
        }
    }

    private static Resp request(String host, String method, String path,
                                Map<String, String> headers, byte[] body) {
        return request(host, method, path, headers, body, null);
    }

    private static Resp request(String host, String method, String path,
                                Map<String, String> headers, byte[] body, File sink) {
        Resp resp = new Resp();
        Socket s = null;
        try {
            String h = host.trim();
            int port = LocalNetworkServer.HTTP_PORT;
            int c = h.lastIndexOf(':');
            if (c > 0) { try { port = Integer.parseInt(h.substring(c + 1)); h = h.substring(0, c); } catch (Throwable ignored) {} }
            h = h.replace("http://", "").replace("https://", "").replace("/", "");
            s = new Socket();
            s.connect(new InetSocketAddress(h, port), 5000);
            s.setSoTimeout((int) YecConstants.MEDIA_TRANSFER_TIMEOUT_MS);
            StringBuilder req = new StringBuilder(method + " " + path + " HTTP/1.1\r\nHost: " + h + "\r\n");
            for (Map.Entry<String, String> e : headers.entrySet())
                req.append(e.getKey()).append(": ").append(e.getValue()).append("\r\n");
            req.append("Content-Length: ").append(body == null ? 0 : body.length).append("\r\n");
            req.append("Connection: close\r\n\r\n");
            OutputStream o = s.getOutputStream();
            o.write(req.toString().getBytes(ASCII));
            if (body != null) o.write(body);
            o.flush();

            BufferedInputStream bin = new BufferedInputStream(s.getInputStream());
            List<String> hs = new ArrayList<String>();
            java.io.ByteArrayOutputStream lb = new java.io.ByteArrayOutputStream();
            while (true) {
                int c2 = bin.read();
                if (c2 < 0) break;
                if (c2 == '\n') {
                    byte[] raw = lb.toByteArray(); int n = raw.length;
                    if (n > 0 && raw[n - 1] == '\r') n--;
                    String l = new String(raw, 0, n, ASCII);
                    lb.reset();
                    if (l.isEmpty()) break;
                    hs.add(l);
                    if (hs.size() > 64) break;
                } else lb.write(c2);
            }
            if (!hs.isEmpty()) {
                String[] parts = hs.get(0).split(" ");
                if (parts.length > 1) { try { resp.code = Integer.parseInt(parts[1]); } catch (Throwable ignored) {} }
            }
            for (String l : hs) {
                String lo = l.toLowerCase(java.util.Locale.ROOT);
                if (lo.startsWith("content-length:")) {
                    try { resp.contentLength = Integer.parseInt(l.substring(15).trim()); }
                    catch (Throwable ignored) {}
                }
            }
            int expect = resp.contentLength;
            if (sink == null) {
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                byte[] b = new byte[8192]; int n, got = 0;
                while ((expect < 0 || got < expect) && (n = bin.read(b)) > 0) {
                    bos.write(b, 0, n); got += n;
                }
                resp.body = bos.toByteArray();
            } else {
                FileOutputStream out = new FileOutputStream(sink);
                byte[] b = new byte[32768]; int n, got = 0;
                while (got < expect && (n = bin.read(b, 0, (int) Math.min(b.length, expect - got))) > 0) {
                    out.write(b, 0, n); got += n;
                }
                out.flush(); out.close();
            }
        } catch (Throwable t) {
            resp.code = 0;
        } finally { if (s != null) try { s.close(); } catch (Throwable ignored) {} }
        return resp;
    }

    public static String status() {
        return "YEC 媒体传输 · 推送 " + pushed + " / 接收 " + pulled + " / 失败 " + failed
                + " · 分块 " + chunks + " @ " + (YecConstants.MEDIA_CHUNK / 1024) + "KB"
                + " · 已知地址 " + ENDPOINTS.size()
                + " · 进行中 收" + PULLING.size() + "/发" + PUSHING.size()
                + " · " + lastStatus;
    }

    public static long pushed() { return pushed; }
    public static long pulled() { return pulled; }
    public static long failed() { return failed; }

    /** 自检用：不联网，验常量/MAC 契约/状态机 */
    public static boolean selfTest() {
        try {
            String sha = "0123456789abcdef0123456789abcdef";
            return YecConstants.consistent()
                    && YecConstants.MEDIA_CHUNK == 64 * 1024
                    && YecCrypto.chunkMacSelfTest()
                    && !isPulling(sha) && !isPushing(sha)
                    && !status().isEmpty();
        } catch (Throwable t) { return false; }
    }
}
