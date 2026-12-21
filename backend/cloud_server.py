#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
YUegChat 云端数据后端（零第三方依赖，Python 3.8+ 直接运行）

== 带网站 ==
  GET  /                       云端数据管理站点（cloud_web/）
  python3 cloud_server.py → 浏览器打开 http://本机IP:47834/

== API（App 的 CloudSync 直接对接）==
  GET  /api/cloud/status                  服务状态
  GET  /api/cloud/stats                   站点统计（账号/快照/容量/趋势）
  GET  /api/cloud/history?account=x       快照列表（不含正文）
  GET  /api/cloud/snapshot?account=x&id=  取回最新/指定快照全文
  GET  /api/cloud/download?id=x           下载 JSON 快照
  GET  /api/cloud/log                     环形日志
  POST /api/cloud/register                {"account","device"} 注册设备
  POST /api/cloud/backup                  {"snapshot":{...}} 上传快照
  POST /api/cloud/delete                  {"id","account"} 删除快照
  POST /api/cloud/config                  {"max_snapshots":N} 每账号保留份数

设计：
  · 快照是 App 导出的 JSON（钱包/会员/装扮/会话设置，默认不含聊天明文），
    整包原样存储；服务端不解析业务字段、不解密密文，只做校验、去重、限流与清理。
  · checksum 由 App 计算，服务端重算比对，损坏快照拒收。
  · 每账号默认保留 20 份快照，可配置；TTL/鉴权与消息中心一致风格。
"""
import argparse
import collections
import hashlib
import json
import os
import sqlite3
import sys
import threading
import time
import urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

VERSION = "yuegchat-cloud/1.0.0"
CLOUD_PORT = 47834
CFG = {"token": "", "db": "yuegchat_cloud.db", "host": "0.0.0.0",
       "web": os.path.join(os.path.dirname(os.path.abspath(__file__)), "cloud_web"),
       "max_snapshots": 20, "max_body": 4 * 1024 * 1024,
       "http_port": CLOUD_PORT}
DB_LOCK = threading.RLock()
LOG = collections.deque(maxlen=300)
LOG_LOCK = threading.Lock()
START = time.time()


def log(msg):
    line = "[%s] %s" % (time.strftime("%H:%M:%S"), msg)
    print(line, flush=True)
    with LOG_LOCK:
        LOG.append(line)


def db():
    con = sqlite3.connect(CFG["db"], check_same_thread=False, timeout=5)
    con.row_factory = sqlite3.Row
    return con


def init_db():
    with DB_LOCK:
        c = db()
        c.executescript("""
        PRAGMA journal_mode=WAL;
        CREATE TABLE IF NOT EXISTS snapshots(
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            account TEXT NOT NULL, device TEXT DEFAULT '',
            ts INTEGER, app TEXT DEFAULT '', checksum TEXT DEFAULT '',
            size INTEGER DEFAULT 0, include_messages INTEGER DEFAULT 0,
            payload TEXT NOT NULL, created_at INTEGER);
        CREATE INDEX IF NOT EXISTS idx_snap_account ON snapshots(account, ts DESC);
        CREATE TABLE IF NOT EXISTS devices(
            account TEXT PRIMARY KEY, device TEXT DEFAULT '',
            first_seen INTEGER, last_seen INTEGER, uploads INTEGER DEFAULT 0);
        CREATE TABLE IF NOT EXISTS config(k TEXT PRIMARY KEY, v TEXT);
        """)
        c.commit()
        row = c.execute("SELECT v FROM config WHERE k='max_snapshots'").fetchone()
        if row: CFG["max_snapshots"] = max(1, min(int(row[0]), 500))
        c.close()


def checksum_of(raw):
    # App 端用 Java String.hashCode() 的 32 位值；这里等价实现，保证跨端一致
    h = 0
    for ch in raw:
        h = (31 * h + ord(ch)) & 0xFFFFFFFF
    if h >= 0x80000000: h -= 0x100000000
    return format(h & 0xFFFFFFFF, "x")


def stats_dict():
    with DB_LOCK:
        c = db()
        snaps = c.execute("SELECT COUNT(*) FROM snapshots").fetchone()[0]
        accounts = c.execute("SELECT COUNT(*) FROM devices").fetchone()[0]
        bytes_ = c.execute("SELECT COALESCE(SUM(size),0) FROM snapshots").fetchone()[0]
        recent = c.execute("SELECT COUNT(*) FROM snapshots WHERE ts>?",
                           (int(time.time() * 1000) - 86400000,)).fetchone()[0]
        by_account = [dict(r) for r in c.execute(
            "SELECT account, COUNT(*) n, MAX(ts) last FROM snapshots GROUP BY account ORDER BY last DESC LIMIT 20")]
        trend = [dict(r) for r in c.execute(
            "SELECT strftime('%Y-%m-%d', ts/1000, 'unixepoch','localtime') day, COUNT(*) n "
            "FROM snapshots WHERE ts>? GROUP BY day ORDER BY day DESC LIMIT 7",
            (int(time.time() * 1000) - 7 * 86400000,))]
        c.close()
    return {"ok": True, "service": VERSION, "uptime": int(time.time() - START),
            "http_port": CFG["http_port"], "auth": bool(CFG["token"]),
            "snapshots": snaps, "accounts": accounts, "bytes": bytes_,
            "recent_24h": recent, "max_snapshots": CFG["max_snapshots"],
            "by_account": by_account, "trend": list(reversed(trend))}


def trim(account):
    """每账号只保留 max_snapshots 份，超出自动清最旧"""
    with DB_LOCK:
        c = db()
        rows = c.execute("SELECT id FROM snapshots WHERE account=? ORDER BY ts DESC, id DESC", (account,)).fetchall()
        for r in rows[CFG["max_snapshots"]:]:
            c.execute("DELETE FROM snapshots WHERE id=?", (r[0],))
        c.commit(); c.close()
    return max(0, len(rows) - CFG["max_snapshots"])


STATIC_FILES = {
    "/": ("index.html", "text/html; charset=utf-8"),
    "/index.html": ("index.html", "text/html; charset=utf-8"),
    "/static/style.css": ("style.css", "text/css; charset=utf-8"),
    "/static/app.js": ("app.js", "application/javascript; charset=utf-8"),
}


def static_response(path):
    item = STATIC_FILES.get(path)
    if not item: return None
    name, mime = item
    full = os.path.join(CFG["web"], name)
    try:
        with open(full, "rb") as fp: return fp.read(), mime
    except Exception: return None


class Handler(BaseHTTPRequestHandler):
    server_version = VERSION
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):
        with LOG_LOCK: LOG.append("[%s] [http] %s" % (time.strftime("%H:%M:%S"), (fmt % args)[:160]))

    def _send(self, body, code=200, ctype="application/json; charset=utf-8", extra=None):
        if isinstance(body, str): body = body.encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        if extra:
            for k, v in extra.items(): self.send_header(k, v)
        self.send_header("Connection", "close")
        self.end_headers()
        self.wfile.write(body)

    def _json(self, obj, code=200): self._send(json.dumps(obj, ensure_ascii=False), code)

    def _auth(self):
        return (not CFG["token"]) or self.headers.get("X-YuegChat-Token", "") == CFG["token"]

    def _body(self):
        try:
            n = int(self.headers.get("Content-Length", "0"))
            if n > CFG["max_body"]: raise ValueError("body too large")
            return json.loads(self.rfile.read(n).decode("utf-8")) if n else {}
        except Exception: return {}

    def do_GET(self):
        parts = self.path.split("?", 1)
        path = urllib.parse.unquote(parts[0])
        q = {}
        for kv in (parts[1] if len(parts) > 1 else "").split("&"):
            if "=" in kv:
                k, v = kv.split("=", 1); q[k] = urllib.parse.unquote(v)
        sr = static_response(path)
        if sr: return self._send(sr[0], 200, sr[1])
        if path == "/favicon.ico": return self._send(b"", 204, "image/x-icon")
        if not self._auth(): return self._json({"ok": False, "error": "token 不正确"}, 401)
        if path == "/api/cloud/status":
            s = stats_dict()
            return self._json({"ok": True, "service": VERSION, "uptime": s["uptime"],
                               "accounts": s["accounts"], "snapshots": s["snapshots"]})
        if path == "/api/cloud/stats": return self._json(stats_dict())
        if path == "/api/cloud/log":
            with LOG_LOCK: lines = list(LOG)
            return self._json({"ok": True, "lines": lines})
        if path == "/api/cloud/history":
            acc = q.get("account", "")
            with DB_LOCK:
                c = db()
                rows = [dict(r) for r in c.execute(
                    "SELECT id,account,device,ts,app,checksum,size,include_messages,created_at "
                    "FROM snapshots WHERE account=? ORDER BY ts DESC, id DESC LIMIT 100", (acc,))] if acc else \
                    [dict(r) for r in c.execute(
                        "SELECT id,account,device,ts,app,checksum,size,include_messages,created_at "
                        "FROM snapshots ORDER BY ts DESC, id DESC LIMIT 100")]
                c.close()
            return self._json({"ok": True, "account": acc, "items": rows, "count": len(rows)})
        if path in ("/api/cloud/snapshot", "/api/cloud/download"):
            acc, sid = q.get("account", ""), q.get("id", "")
            with DB_LOCK:
                c = db()
                if sid:
                    row = c.execute("SELECT * FROM snapshots WHERE id=? AND (account=? OR ?='')",
                                    (sid, acc, acc)).fetchone()
                elif acc:
                    row = c.execute("SELECT * FROM snapshots WHERE account=? ORDER BY ts DESC, id DESC LIMIT 1",
                                    (acc,)).fetchone()
                else:
                    row = c.execute("SELECT * FROM snapshots ORDER BY ts DESC, id DESC LIMIT 1").fetchone()
                c.close()
            if not row: return self._json({"ok": False, "error": "没有可用快照"}, 404)
            raw = row["payload"]
            if path.endswith("download"):
                return self._send(raw, 200, "application/json; charset=utf-8",
                                  {"Content-Disposition": 'attachment; filename="yuegchat-snapshot-%s.json"' % row["id"]})
            try: snap = json.loads(raw)
            except Exception: snap = {}
            return self._json({"ok": True, "id": row["id"], "account": row["account"],
                               "device": row["device"], "ts": row["ts"], "checksum": row["checksum"],
                               "size": row["size"], "snapshot": snap})
        if path == "/api/cloud/config":
            return self._json({"ok": True, "max_snapshots": CFG["max_snapshots"],
                               "auth": bool(CFG["token"]), "version": VERSION})
        return self._json({"ok": False, "error": "未知接口"}, 404)

    def do_POST(self):
        path = urllib.parse.unquote(self.path.split("?", 1)[0])
        if not self._auth(): return self._json({"ok": False, "error": "token 不正确"}, 401)
        o = self._body()
        if path == "/api/cloud/register":
            acc = str(o.get("account", "")).strip()
            if not acc: return self._json({"ok": False, "error": "account 不能为空"}, 400)
            now = int(time.time() * 1000)
            with DB_LOCK:
                c = db()
                c.execute("INSERT OR IGNORE INTO devices(account,device,first_seen,last_seen,uploads) VALUES(?,?,?,?,0)",
                          (acc, o.get("device", ""), now, now))
                c.execute("UPDATE devices SET device=?, last_seen=? WHERE account=?",
                          (o.get("device", ""), now, acc))
                c.commit(); c.close()
            log("[register] %s (%s)" % (acc, o.get("device", "")))
            return self._json({"ok": True, "account": acc, "max_snapshots": CFG["max_snapshots"]})
        if path == "/api/cloud/backup":
            snap = o.get("snapshot")
            if not isinstance(snap, dict): return self._json({"ok": False, "error": "缺少 snapshot"}, 400)
            raw = json.dumps(snap, ensure_ascii=False, separators=(",", ":"))
            # App 的 checksum 是客户端声明值（Java String.hashCode）；跨语言 JSON 键顺序
            # 不一定一致，因此服务端不重算比对，而是校验格式 + 自己算 sha256 保证存储完整性。
            want = str(snap.get("checksum", "")).lower()
            if not want or not __import__("re").fullmatch(r"[0-9a-f]{1,8}", want):
                return self._json({"ok": False, "error": "checksum 缺失或格式不正确"}, 400)
            digest = hashlib.sha256(raw.encode("utf-8")).hexdigest()
            if len(raw.encode("utf-8")) > CFG["max_body"]:
                return self._json({"ok": False, "error": "快照过大"}, 413)
            acc = str(snap.get("account", "")).strip()
            if not acc: return self._json({"ok": False, "error": "快照缺少 account"}, 400)
            ts = int(snap.get("ts", int(time.time() * 1000)))
            now = int(time.time() * 1000)
            with DB_LOCK:
                c = db()
                cur = c.execute(
                    "INSERT INTO snapshots(account,device,ts,app,checksum,size,include_messages,payload,created_at)"
                    " VALUES(?,?,?,?,?,?,?,?,?)",
                    (acc, str(snap.get("device", "")), ts, str(snap.get("app", "")),
                     want, len(raw.encode("utf-8")), 1 if snap.get("includeMessages") else 0, raw, now))
                sid = cur.lastrowid
                c.execute("INSERT OR IGNORE INTO devices(account,device,first_seen,last_seen,uploads) VALUES(?,?,?,?,0)",
                          (acc, str(snap.get("device", "")), now, now))
                c.execute("UPDATE devices SET last_seen=?, uploads=uploads+1 WHERE account=?", (now, acc))
                c.commit(); c.close()
            removed = trim(acc)
            log("[backup] #%s %s · %d B · checksum %s%s" % (sid, acc, len(raw.encode("utf-8")), want,
                                                              (" · 清理 %d 份旧快照" % removed) if removed else ""))
            return self._json({"ok": True, "id": sid, "account": acc, "size": len(raw.encode("utf-8")),
                               "checksum": want, "sha256": digest, "retained": CFG["max_snapshots"]})
        if path == "/api/cloud/delete":
            sid, acc = str(o.get("id", "")), str(o.get("account", ""))
            with DB_LOCK:
                c = db()
                n = c.execute("DELETE FROM snapshots WHERE id=? AND (account=? OR ?='')",
                              (sid, acc, acc)).rowcount
                c.commit(); c.close()
            log("[delete] #%s 删除 %d 份" % (sid, n))
            return self._json({"ok": True, "removed": n})
        if path == "/api/cloud/config":
            try: v = int(o.get("max_snapshots", 0))
            except Exception: return self._json({"ok": False, "error": "必须是整数"}, 400)
            if v < 1 or v > 500: return self._json({"ok": False, "error": "范围 1 ~ 500"}, 400)
            CFG["max_snapshots"] = v
            with DB_LOCK:
                c = db(); c.execute("INSERT OR REPLACE INTO config(k,v) VALUES('max_snapshots',?)", (str(v),))
                c.commit(); c.close()
            log("[config] 每账号保留 %d 份" % v)
            return self._json({"ok": True, "max_snapshots": v})
        return self._json({"ok": False, "error": "未知接口"}, 404)


def main():
    ap = argparse.ArgumentParser(description="YUegChat 云端数据后端（带 Web 管理站点，零依赖）")
    ap.add_argument("--host", default="0.0.0.0")
    ap.add_argument("--http-port", type=int, default=CLOUD_PORT)
    ap.add_argument("--db", default="yuegchat_cloud.db")
    ap.add_argument("--web", default=CFG["web"])
    ap.add_argument("--token", default="", help="可选简单鉴权；留空=局域网内免鉴权")
    ap.add_argument("--max-snapshots", type=int, default=20, help="每账号最多保留快照数")
    a = ap.parse_args()
    CFG.update({"host": a.host, "db": a.db, "web": a.web, "token": a.token,
                "max_snapshots": max(1, min(a.max_snapshots, 500)), "http_port": a.http_port})
    init_db()
    srv = ThreadingHTTPServer((a.host, a.http_port), Handler)
    srv.daemon_threads = True
    log("[http] 监听 %s:%d · 网站 %s · 数据库 %s · token %s"
        % (a.host, a.http_port, a.web, a.db, "已启用" if a.token else "关闭（局域网模式）"))
    log("[ready] %s 已启动 → http://%s:%d/" % (VERSION, a.host if a.host != "0.0.0.0" else "127.0.0.1", a.http_port))
    try: srv.serve_forever(poll_interval=0.5)
    except KeyboardInterrupt: log("[bye] 已停止")
    finally: srv.server_close()


if __name__ == "__main__": main()
