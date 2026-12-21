#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""后端自检：网站 + HTTP 接口 + TCP 行协议（零第三方依赖）"""
import json, os, socket, subprocess, sys, tempfile, time, urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
PORT, TCP = 47932, 47933
OK = [0]


def check(name, cond):
    assert cond, name
    OK[0] += 1
    print("✔ " + name)


def req(path, obj=None, raw=False):
    data = json.dumps(obj, ensure_ascii=False).encode("utf-8") if obj is not None else None
    r = urllib.request.Request("http://127.0.0.1:%d%s" % (PORT, path), data=data,
                               headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(r, timeout=5) as f:
        b = f.read().decode("utf-8")
        return b if raw else json.loads(b)


def read_until(f, t, max_lines=20):
    """跳过服务端主动推送的 peers / 离线补发消息，直到目标类型"""
    for _ in range(max_lines):
        line = f.readline()
        if not line:
            return {}
        o = json.loads(line.decode())
        if o.get("t") == t:
            return o
    return {}


def main():
    db = os.path.join(tempfile.gettempdir(), "yuegchat_backend_test.db")
    for suffix in ("", "-wal", "-shm"):
        if os.path.exists(db + suffix): os.remove(db + suffix)
    p = subprocess.Popen([sys.executable, os.path.join(HERE, "server.py"),
                          "--host", "127.0.0.1", "--http-port", str(PORT),
                          "--tcp-port", str(TCP), "--db", db, "--ttl", "600",
                          "--web", os.path.join(HERE, "web")],
                         stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    try:
        for _ in range(30):
            try:
                if req("/api/health")["ok"]: break
            except Exception:
                time.sleep(0.2)
        # ---- 网站 ----
        html = req("/", raw=True)
        check("网站首页 / 返回霓虹管理站点", "YUegChat" in html and "static/app.js" in html and "局域网消息中心" in html)
        css = req("/static/style.css", raw=True)
        check("网站样式 /static/style.css", "--cyan" in css and "--card" in css)
        js = req("/static/app.js", raw=True)
        check("网站脚本 /static/app.js", "/api/stats" in js and "/api/send" in js)
        # ---- 基础协议 ----
        st = req("/api/status")
        check("/api/status 状态可读", st["ok"] is True and st["service"].startswith("yuegchat-backend"))
        ex = req("/api/stats")
        check("/api/stats 指标完整", all(k in ex for k in
              ("rate_60s", "ewma_ms", "delivery_ok", "crypto_recent", "auth", "ttl_seconds")))
        r1 = req("/api/message", {"from": "ygAAAAAAAAAAAA", "name": "测试A",
                                  "text": "YGE1:{\"v\":1,\"msgId\":\"test-001\",\"type\":\"msg\",\"payload\":\"你好\"}"})
        check("POST /api/message 提取 YGE1 msgId", r1["ok"] is True and r1["msgId"] == "test-001")
        r2 = req("/api/message", {"from": "ygAAAAAAAAAAAA", "name": "测试A",
                                  "text": "YGE1:{\"v\":1,\"msgId\":\"test-001\",\"type\":\"msg\",\"payload\":\"你好\"}"})
        check("重复 msgId 去重", r2["duplicate"] is True)
        r3 = req("/api/message", {"from": "ygBBBBBBBBBBBB", "name": "测试B",
                                  "text": "SECURE2:YG2:AbCdEf0123456789"})
        check("SECURE2/YG2 密文原样透传", r3["ok"] is True)
        msgs = req("/api/messages?peer=ygAAAAAAAAAAAA")["messages"]
        check("/api/messages 密文标记与 msgId 可读",
              any(m["msgId"] == "test-001" for m in msgs)
              and any(m["crypto"] != "none" for m in msgs))
        r4 = req("/api/message", {"from": "ygCCCCCCCCCCCC", "name": "测试C",
                                  "text": "SECURE3:QUJDREVGMDEyMzQ1Njc4OQ=="})
        check("SECURE3 认证密文原样透传", r4["ok"] is True)
        check("POST /api/ack", req("/api/ack", {"msgId": "test-001"})["ok"] is True)
        check("POST /api/friend", req("/api/friend", {"from": "ygAAAAAAAAAAAA", "name": "测试A"})["ok"] is True)
        # ---- 网站扩展接口 ----
        check("GET /api/log 环形日志", "lines" in req("/api/log"))
        before = req("/api/stats")["messages"]
        sd = req("/api/send", {"from": "web-console", "name": "网站控制台", "to": "",
                               "text": "来自网站的一条消息"})
        check("POST /api/send 网站发消息", sd["ok"] is True and req("/api/stats")["messages"] == before + 1)
        check("POST /api/config 修改 TTL", req("/api/config", {"ttl": 900})["ok"] is True
              and req("/api/config")["ttl"] == 900)
        check("POST /api/clear 清理已投递", req("/api/clear", {})["ok"] is True)
        # ---- TCP 行协议 ----
        s = socket.create_connection(("127.0.0.1", TCP), timeout=5)
        f = s.makefile("rwb")
        f.write((json.dumps({"t": "hello", "id": "ygCCCCCCCCCCCC", "name": "测试C"}) + "\n").encode()); f.flush()
        check("TCP hello 注册", read_until(f, "hello")["t"] == "hello")
        f.write((json.dumps({"t": "msg", "from": "ygCCCCCCCCCCCC", "to": "",
                             "text": "YG2:tcp-cipher"}) + "\n").encode()); f.flush()
        ack = read_until(f, "ack")
        check("TCP msg → ack 与离线队列", ack["t"] == "ack" and bool(ack["msgId"]))
        f.write((json.dumps({"t": "ping"}) + "\n").encode()); f.flush()
        check("TCP ping/pong 心跳", read_until(f, "pong")["t"] == "pong")
        check("GET /api/peers 在线设备", req("/api/peers")["ok"] is True)
        s.close()
        print("\n后端自检 %d 项全部通过 · 网站可访问 http://127.0.0.1:%d/" % (OK[0], PORT))
    finally:
        p.terminate()
        try: p.wait(timeout=5)
        except Exception: p.kill()
        for suffix in ("", "-wal", "-shm"):
            if os.path.exists(db + suffix):
                try: os.remove(db + suffix)
                except Exception: pass
    return 0


if __name__ == "__main__":
    sys.exit(main())
