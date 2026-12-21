#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
YUegChat 局域网消息中心（零第三方依赖，Python 3.8+ 直接运行）

== 带网站 ==
  GET  /                       管理站点（web/index.html：实时速率图、设备、消息流、
                               发送控制台、日志、配置；/static/style.css、/static/app.js）
  python3 server.py → 浏览器打开 http://本机IP:47832/

== 与 App 内置协议完全一致 ==
  HTTP 47832  GET  /api/status /api/peers /api/messages?peer=x /api/health
              POST /api/message（App sendHttp 用）/api/friend /api/ack
  TCP  47833  {"t":"hello"|"msg"|"ping"|"peers"|"ack"} 行协议
  UDP  47831  由 App LanHub 直连发现，不经此服务

== 网站专用扩展接口 ==
  GET  /api/stats    运行指标（成功率/延迟/速率/加密分布）
  GET  /api/log      环形日志（不打印密文正文）
  POST /api/send     网站主动发消息 {"from","name","to","text"}
  GET|POST /api/config  查看 / 修改离线队列 TTL
  POST /api/clear    清空已投递消息（保留未投递队列）

设计原则：YGE1 信封、YG2 本地认证密文、SECURE3/SECURE2/SECURE1 端到端密文一律原样透传，
后端只按 msgId 去重、按 to 路由、按 TTL 清理，日志只记前缀与长度，绝不打印明文。
"""
import argparse
import collections
import hashlib
import json
import os
import socket
import sqlite3
import sys
import threading
import time
import urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

VERSION = "yuegchat-backend/1.1.0-web"
HTTP_PORT = 47832
TCP_PORT = 47833
ENC_PREFIXES = ("YG2:", "SECURE3:", "SECURE2:", "SECURE1:", "YGE1:", "YUEGSEC:", "YUEGPAY:")

CFG = {"token": "", "ttl": 86400, "db": "yuegchat_backend.db", "host": "0.0.0.0",
       "web": os.path.join(os.path.dirname(os.path.abspath(__file__)), "web"),
       "http_port": HTTP_PORT, "tcp_port": TCP_PORT}
DB_LOCK = threading.RLock()
CONNS = {}                      # id -> dict(out, name, ip, last_seen, lock)
CONNS_LOCK = threading.RLock()
LOG = collections.deque(maxlen=300)
LOG_LOCK = threading.Lock()
STATS = {"delivery_ok": 0, "delivery_fail": 0, "ewma_ms": 0.0, "samples": 0,
         "fanout_ms": 0.0}
START = time.time()


# ------------------------------ 日志 ------------------------------
def log(msg):
    line = "[%s] %s" % (time.strftime("%H:%M:%S"), msg)
    print(line, flush=True)
    with LOG_LOCK:
        LOG.append(line)


def summarize(text):
    """日志脱敏：只打前缀与长度，绝不打印密文/消息全文"""
    if not text:
        return "(空)"
    for p in ENC_PREFIXES:
        if text.startswith(p):
            return "%s… [%d 字, 不解密]" % (p, len(text))
    return text[:24] + ("…" if len(text) > 24 else "")


# ------------------------------ 存储层 ------------------------------
def db():
    con = sqlite3.connect(CFG["db"], check_same_thread=False, timeout=5)
    con.row_factory = sqlite3.Row
    return con


def init_db():
    with DB_LOCK:
        c = db()
        c.executescript("""
        PRAGMA journal_mode=WAL;
        CREATE TABLE IF NOT EXISTS messages(
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            msg_id TEXT UNIQUE NOT NULL,
            from_id TEXT, name TEXT, to_id TEXT DEFAULT '',
            text TEXT, crypto TEXT DEFAULT 'none',
            created_at INTEGER, ttl INTEGER DEFAULT 86400000,
            delivered INTEGER DEFAULT 0);
        CREATE INDEX IF NOT EXISTS idx_msg_to ON messages(to_id, delivered);
        CREATE TABLE IF NOT EXISTS peers(
            id TEXT PRIMARY KEY, name TEXT, ip TEXT, last_seen INTEGER);
        CREATE TABLE IF NOT EXISTS friends(
            owner TEXT, peer TEXT, name TEXT, created_at INTEGER,
            UNIQUE(owner, peer));
        CREATE TABLE IF NOT EXISTS acks(msg_id TEXT PRIMARY KEY, at INTEGER);
        """)
        c.commit()
        c.close()


def msg_id_of(text, from_id):
    if text and text.startswith("YGE1:"):
        try:
            v = json.loads(text[5:]).get("msgId", "")
            if v:
                return str(v)
        except Exception:
            pass
    return hashlib.sha256(("%s|%s" % (from_id or "", text or ""))
                          .encode("utf-8", "replace")).hexdigest()[:32]


def crypto_of(text):
    for p in ("YG2:", "SECURE3:", "SECURE2:", "SECURE1:"):
        if text and text.startswith(p):
            return p[:-1]
    return "none"


def store(from_id, name, to_id, text, msg_id=None, ttl_ms=None):
    """落库 + 去重；返回 (ok, msgId)"""
    mid = msg_id or msg_id_of(text, from_id)
    now = int(time.time() * 1000)
    ttl = int(ttl_ms if ttl_ms else CFG["ttl"] * 1000)
    with DB_LOCK:
        c = db()
        try:
            c.execute("INSERT INTO messages(msg_id,from_id,name,to_id,text,crypto,created_at,ttl,delivered)"
                      " VALUES(?,?,?,?,?,?,?,?,0)",
                      (mid, from_id or "", name or "", to_id or "", text or "",
                       crypto_of(text), now, ttl))
            c.commit()
            ok = True
        except sqlite3.IntegrityError:
            ok = False
        finally:
            c.close()
    if ok:
        log("[store] %s → %s : %s" % (from_id or "?", to_id or "广播", summarize(text)))
    return ok, mid


def messages_for(peer, limit=200, only_pending=False):
    with DB_LOCK:
        c = db()
        q = "SELECT * FROM messages WHERE (to_id='' OR to_id=?)"
        args = [peer or ""]
        if only_pending:
            q += " AND delivered=0"
        q += " ORDER BY id DESC LIMIT ?"
        args.append(max(1, min(int(limit), 500)))
        rows = [dict(r) for r in c.execute(q, args)]
        c.close()
    for m in rows:
        m["msgId"] = m["msg_id"]      # 与 App 侧 YGE1 信封字段同名
        m["ts"] = m["created_at"]
    return list(reversed(rows))


def mark_delivered(mid):
    with DB_LOCK:
        c = db()
        c.execute("UPDATE messages SET delivered=1 WHERE msg_id=?", (mid,))
        c.execute("INSERT OR REPLACE INTO acks(msg_id,at) VALUES(?,?)", (mid, int(time.time() * 1000)))
        c.commit()
        c.close()
    STATS["delivery_ok"] += 1


def upsert_peer(pid, name, ip):
    if not pid:
        return
    with DB_LOCK:
        c = db()
        c.execute("INSERT OR REPLACE INTO peers(id,name,ip,last_seen) VALUES(?,?,?,?)",
                  (pid, name or "", ip or "", int(time.time() * 1000)))
        c.commit()
        c.close()


def add_friend(owner, peer, name):
    with DB_LOCK:
        c = db()
        c.execute("INSERT OR IGNORE INTO friends(owner,peer,name,created_at) VALUES(?,?,?,?)",
                  (owner, peer, name or "", int(time.time() * 1000)))
        c.commit()
        c.close()


def peers_snapshot():
    with CONNS_LOCK:
        live = [{"id": k, "name": v["name"], "ip": v["ip"], "last_seen": v["last_seen"]}
                for k, v in CONNS.items()]
    with DB_LOCK:
        c = db()
        known = [dict(r) for r in c.execute("SELECT * FROM peers ORDER BY last_seen DESC LIMIT 100")]
        c.close()
    return {"live": live, "known": known}


def cleanup_loop():
    while True:
        time.sleep(60)
        now = int(time.time() * 1000)
        try:
            with DB_LOCK:
                c = db()
                c.execute("DELETE FROM messages WHERE created_at + ttl < ?", (now,))
                c.execute("DELETE FROM peers WHERE last_seen + 604800000 < ?", (now,))
                c.commit()
                c.close()
        except Exception as e:
            log("[cleanup] " + repr(e))


# ------------------------------ 统计层 ------------------------------
def stats_dict():
    with DB_LOCK:
        c = db()
        total = c.execute("SELECT COUNT(*) FROM messages").fetchone()[0]
        pending = c.execute("SELECT COUNT(*) FROM messages WHERE delivered=0").fetchone()[0]
        accounts = c.execute("SELECT COUNT(*) FROM peers").fetchone()[0]
        acks = c.execute("SELECT COUNT(*) FROM acks").fetchone()[0]
        enc = c.execute("SELECT COUNT(*) FROM messages WHERE crypto!='none'").fetchone()[0]
        recent = c.execute("SELECT COUNT(*) FROM messages WHERE created_at>?",
                           (int(time.time() * 1000) - 60000,)).fetchone()[0]
        enc_recent = c.execute("SELECT COUNT(*) FROM messages WHERE crypto!='none' AND created_at>?",
                               (int(time.time() * 1000) - 60000,)).fetchone()[0]
        by_crypto = [dict(r) for r in c.execute(
            "SELECT crypto, COUNT(*) n FROM messages GROUP BY crypto")]
        c.close()
    return {"ok": True, "service": VERSION, "uptime": int(time.time() - START),
            "http_port": CFG["http_port"], "tcp_port": CFG["tcp_port"],
            "auth": bool(CFG["token"]), "ttl_seconds": CFG["ttl"],
            "accounts": accounts, "tcp_connections": len(CONNS),
            "messages": total, "queue_pending": pending,
            "delivery_ok": max(acks, STATS["delivery_ok"]),
            "delivery_fail": STATS["delivery_fail"],
            "ewma_ms": round(STATS["ewma_ms"], 1),
            "rate_60s": recent, "crypto_total": enc, "crypto_recent": enc_recent,
            "crypto_breakdown": by_crypto,
            "crypto": "YG2/SECURE3/SECURE2 原样透传（后端不解密）"}


def record_fanout(took_ms, sent):
    STATS["samples"] += 1
    STATS["fanout_ms"] += took_ms
    STATS["ewma_ms"] = took_ms if STATS["samples"] == 1 else STATS["ewma_ms"] * 0.875 + took_ms * 0.125
    if sent == 0:
        STATS["delivery_fail"] += 1


# ------------------------------ 转发层 ------------------------------
def tcp_send(entry, obj):
    try:
        line = (json.dumps(obj, ensure_ascii=False) + "\n").encode("utf-8")
        with entry["lock"]:
            entry["out"].write(line)
            entry["out"].flush()
        return True
    except Exception:
        return False


def fanout(from_id, name, to_id, text, mid):
    """在线连接立即转发；离线留队列。返回送达连接数"""
    t0 = time.time()
    payload = {"t": "msg", "from": from_id, "name": name,
               "text": text, "msgId": mid, "ts": int(time.time() * 1000)}
    n = 0
    with CONNS_LOCK:
        targets = [(k, v) for k, v in CONNS.items()
                   if k != from_id and (not to_id or k == to_id)]
    for pid, entry in targets:
        if tcp_send(entry, payload):
            n += 1
        else:
            with CONNS_LOCK:
                CONNS.pop(pid, None)
    record_fanout((time.time() - t0) * 1000, n)
    return n


def broadcast_peers():
    with CONNS_LOCK:
        targets = list(CONNS.values())
    for e in targets:
        tcp_send(e, {"t": "peers", "peers": peers_snapshot()["live"]})


# ------------------------------ TCP 行协议 ------------------------------
def tcp_client(sock, addr):
    sock.settimeout(120)
    f = sock.makefile("rb")
    out = sock.makefile("wb")
    entry = {"socket": sock, "out": out, "name": "", "ip": addr[0],
             "last_seen": int(time.time() * 1000), "lock": threading.Lock()}
    pid = ""
    try:
        for raw in f:
            try:
                line = raw.decode("utf-8", "replace").strip()
                if not line:
                    continue
                o = json.loads(line)
                t = o.get("t", "")
                entry["last_seen"] = int(time.time() * 1000)
                if t == "hello":
                    if CFG["token"] and o.get("token") != CFG["token"]:
                        tcp_send(entry, {"t": "error", "msg": "token 不正确"})
                        break
                    pid = str(o.get("id", "")) or addr[0]
                    entry["name"] = o.get("name", "") or pid
                    with CONNS_LOCK:
                        old = CONNS.pop(pid, None)
                        if old:
                            try: old["socket"].close()
                            except Exception: pass
                        CONNS[pid] = entry
                    upsert_peer(pid, entry["name"], addr[0])
                    tcp_send(entry, {"t": "hello", "id": pid, "name": "YUegChat 后端",
                                     "version": VERSION, "peers": peers_snapshot()["live"]})
                    for m in messages_for(pid, only_pending=True):
                        tcp_send(entry, {"t": "msg", "from": m["from_id"], "name": m["name"],
                                         "text": m["text"], "msgId": m["msg_id"]})
                        mark_delivered(m["msg_id"])
                    broadcast_peers()
                    log("[tcp] hello %s (%s)" % (pid, addr[0]))
                elif t == "msg":
                    text, to = o.get("text", ""), o.get("to", "")
                    frm = o.get("from", "") or o.get("id", "") or pid
                    ok, mid = store(frm, o.get("name", entry["name"]), to, text,
                                    o.get("msgId") or None)
                    if ok:
                        fanout(frm, o.get("name", entry["name"]), to, text, mid)
                    tcp_send(entry, {"t": "ack", "msgId": mid, "duplicate": not ok})
                elif t == "ack":
                    mid = o.get("msgId", "")
                    if mid: mark_delivered(mid)
                elif t == "ping":
                    tcp_send(entry, {"t": "pong", "ts": int(time.time() * 1000)})
                elif t == "peers":
                    tcp_send(entry, {"t": "peers", "peers": peers_snapshot()["live"]})
            except Exception as e:
                log("[tcp] 报文异常：" + repr(e))
    except Exception:
        pass
    finally:
        with CONNS_LOCK:
            if pid and CONNS.get(pid) is entry:
                CONNS.pop(pid, None)
        try: sock.close()
        except Exception: pass
        if pid:
            log("[tcp] 断开 " + pid)
            broadcast_peers()


def tcp_server(host, port):
    srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    srv.bind((host, port))
    srv.listen(32)
    log("[tcp] 监听 %s:%d" % (host, port))
    while True:
        s, a = srv.accept()
        threading.Thread(target=tcp_client, args=(s, a), daemon=True).start()


# ------------------------------ 单端口协议复用 ------------------------------
# 内网穿透常见限制：一条隧道只能选一种协议。HTTP 本身跑在 TCP 上，但本站还需要
# TCP 47833 的 JSON 行协议（hello/msg/ping）做实时下发与离线补发。
# --single-port 在 HTTP 端口上按首字节分流：HTTP 方法 → BaseHTTPRequestHandler，
# 其它（JSON 行）→ tcp_client。于是一条 TCP 隧道映射 http_port 即可同时承载
# 「管理网站 + /api/message + 实时收件/离线补发」。
HTTP_METHOD_FIRST = frozenset(b"GHDPOTC")   # GET/HEAD/POST/PUT/DELETE/OPTIONS/TRACE/CONNECT

def single_port_server(host, port, httpd):
    # httpd 构造时已完成 bind/listen，直接复用它的监听套接字，避免二次 bind 冲突
    srv = httpd.socket
    log("[single] 协议复用监听 %s:%d（HTTP 与 JSON 行协议同端口）" % (host, port))
    while True:
        try:
            s, a = srv.accept()
        except OSError:
            break
        def route(sock=s, addr=a):
            try:
                peek = sock.recv(1, socket.MSG_PEEK)
                if peek and peek[0] in HTTP_METHOD_FIRST:
                    Handler(sock, addr, httpd)   # 自带 request 循环，处理完即返回
                else:
                    tcp_client(sock, addr)
            except Exception:
                try: sock.close()
                except Exception: pass
        threading.Thread(target=route, daemon=True).start()

# ------------------------------ 静态站点 ------------------------------
STATIC_FILES = {
    "/": ("index.html", "text/html; charset=utf-8"),
    "/index.html": ("index.html", "text/html; charset=utf-8"),
    "/static/style.css": ("style.css", "text/css; charset=utf-8"),
    "/static/app.js": ("app.js", "application/javascript; charset=utf-8"),
}


def static_response(path):
    item = STATIC_FILES.get(path)
    if not item:
        return None
    name, mime = item
    if name == "index.html":
        full = os.path.join(CFG["web"], "index.html")
    else:
        full = os.path.join(CFG["web"], name)
    try:
        with open(full, "rb") as fp:
            return fp.read(), mime
    except Exception:
        return None


# ------------------------------ HTTP 接口 ------------------------------
class Handler(BaseHTTPRequestHandler):
    server_version = VERSION
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):
        # 只记方法与路径，不记正文
        with LOG_LOCK:
            LOG.append("[%s] [http] %s" % (time.strftime("%H:%M:%S"), (fmt % args)[:160]))

    def _send(self, body, code=200, ctype="application/json; charset=utf-8"):
        if isinstance(body, str):
            body = body.encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("Connection", "close")
        self.end_headers()
        self.wfile.write(body)

    def _json(self, obj, code=200):
        self._send(json.dumps(obj, ensure_ascii=False), code)

    def _auth(self):
        return (not CFG["token"]) or self.headers.get("X-YuegChat-Token", "") == CFG["token"]

    def _body(self):
        try:
            n = int(self.headers.get("Content-Length", "0"))
            return json.loads(self.rfile.read(n).decode("utf-8")) if n else {}
        except Exception:
            return {}

    def do_GET(self):
        parts = self.path.split("?", 1)
        path = urllib.parse.unquote(parts[0])
        q = {}
        for kv in (parts[1] if len(parts) > 1 else "").split("&"):
            if "=" in kv:
                k, v = kv.split("=", 1)
                q[k] = urllib.parse.unquote(v)
        # 网站静态资源无需 token（token 只保护 API）
        sr = static_response(path)
        if sr:
            return self._send(sr[0], 200, sr[1])
        if path == "/favicon.ico":
            return self._send(b"", 204, "image/x-icon")
        if not self._auth():
            return self._json({"ok": False, "error": "token 不正确"}, 401)
        if path == "/api/health":
            return self._json({"ok": True, "version": VERSION, "uptime": int(time.time() - START)})
        if path in ("/api/status", "/api/stats"):
            return self._json(stats_dict())
        if path == "/api/peers":
            return self._json({"ok": True, **peers_snapshot()})
        if path == "/api/messages":
            return self._json({"ok": True, "peer": q.get("peer", ""),
                               "messages": messages_for(q.get("peer", ""),
                                                        q.get("limit", 200),
                                                        q.get("pending") == "1")})
        if path == "/api/log":
            # 必须先在锁内取快照：send_response 会回调 log_message 再次取 LOG_LOCK，锁内直接响应会死锁
            with LOG_LOCK:
                lines = list(LOG)
            return self._json({"ok": True, "lines": lines})
        if path == "/api/config":
            return self._json({"ok": True, "ttl": CFG["ttl"], "auth": bool(CFG["token"]),
                               "web": os.path.basename(CFG["web"]), "version": VERSION})
        return self._json({"ok": False, "error": "未知接口"}, 404)

    def do_POST(self):
        path = urllib.parse.unquote(self.path.split("?", 1)[0])
        if not self._auth():
            return self._json({"ok": False, "error": "token 不正确"}, 401)
        o = self._body()
        if path in ("/api/message", "/api/send"):
            frm, name = o.get("from", ""), o.get("name", "")
            text, to = o.get("text", ""), o.get("to", "")
            if not text:
                return self._json({"ok": False, "error": "text 不能为空"}, 400)
            ok, mid = store(frm, name, to, text, o.get("msgId") or None)
            sent = fanout(frm, name, to, text, mid) if ok else 0
            upsert_peer(frm, name, self.client_address[0])
            # App 的 sendHttp 通过检测 "ok":true 判定送达
            return self._json({"ok": True, "msgId": mid, "duplicate": not ok,
                               "forwarded": sent, "queued": not ok or sent == 0})
        if path == "/api/friend":
            add_friend(o.get("owner", "") or o.get("from", ""),
                       o.get("peer", "") or o.get("name", ""), o.get("name", ""))
            return self._json({"ok": True})
        if path == "/api/ack":
            mid = o.get("msgId", "")
            if mid: mark_delivered(mid)
            return self._json({"ok": True, "msgId": mid})
        if path == "/api/config":
            v = o.get("ttl", 0)
            try:
                v = int(v)
            except Exception:
                return self._json({"ok": False, "error": "ttl 必须是整数"}, 400)
            if v < 60 or v > 2592000:
                return self._json({"ok": False, "error": "ttl 需在 60 ~ 2592000 秒"}, 400)
            CFG["ttl"] = v
            log("[config] TTL → %d 秒" % v)
            return self._json({"ok": True, "ttl": v})
        if path == "/api/clear":
            with DB_LOCK:
                c = db()
                n = c.execute("DELETE FROM messages WHERE delivered=1").rowcount
                c.commit(); c.close()
            log("[clear] 清理已投递消息 %d 条" % n)
            return self._json({"ok": True, "removed": n})
        return self._json({"ok": False, "error": "未知接口"}, 404)


def main():
    ap = argparse.ArgumentParser(description="YUegChat 局域网消息中心（带 Web 管理站点，零依赖）")
    ap.add_argument("--host", default="0.0.0.0", help="监听地址，默认 0.0.0.0（局域网）")
    ap.add_argument("--http-port", type=int, default=HTTP_PORT)
    ap.add_argument("--tcp-port", type=int, default=TCP_PORT)
    ap.add_argument("--db", default="yuegchat_backend.db")
    ap.add_argument("--web", default=CFG["web"], help="网站静态文件目录")
    ap.add_argument("--token", default="", help="可选简单鉴权；留空=局域网内免鉴权")
    ap.add_argument("--ttl", type=int, default=86400, help="离线队列保留秒数")
    ap.add_argument("--single-port", action="store_true",
                    help="HTTP 端口同时接受 TCP 行协议（一条内网穿透隧道即可用全部功能）")
    a = ap.parse_args()
    CFG.update({"host": a.host, "db": a.db, "web": a.web, "token": a.token,
                "ttl": a.ttl, "http_port": a.http_port, "tcp_port": a.tcp_port})
    init_db()
    threading.Thread(target=cleanup_loop, daemon=True).start()
    threading.Thread(target=tcp_server, args=(a.host, a.tcp_port), daemon=True).start()
    srv = ThreadingHTTPServer((a.host, a.http_port), Handler)
    srv.daemon_threads = True
    if a.single_port:
        # 不调用 srv.serve_forever()，仅作为 Handler 的 server 上下文；
        # 由协议复用循环接管 accept，独立 tcp_port 仍保留给局域网直连。
        threading.Thread(target=single_port_server,
                         args=(a.host, a.http_port, srv), daemon=True).start()
    log("[http] 监听 %s:%d · 网站 %s · 数据库 %s · token %s"
        % (a.host, a.http_port, a.web, a.db, "已启用" if a.token else "关闭（局域网模式）"))
    log("[ready] %s 已启动 → http://%s:%d/" % (VERSION, a.host if a.host != "0.0.0.0" else "127.0.0.1", a.http_port))
    try:
        if not a.single_port:
            srv.serve_forever(poll_interval=0.5)
        else:
            while True: time.sleep(1)
    except KeyboardInterrupt:
        log("[bye] 已停止")
    finally:
        srv.server_close()


if __name__ == "__main__":
    main()
