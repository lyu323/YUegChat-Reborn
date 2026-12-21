#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""单端口协议复用自检：一条 TCP 隧道同时承载网站 / 发消息 / 行协议 / 离线补发。
零依赖，直接 python3 test_single_port.py；不依赖外部已启动的服务。
"""
import json, os, signal, socket, subprocess, sys, time, urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
P, TP, DB = 47950, 47951, "/tmp/yec_single_test.db"
TOKEN = "unit-token"
ok = 0

def check(name, cond):
    global ok
    print(("✔ " if cond else "✘ ") + name)
    if cond: ok += 1

def line(sock, obj, f):
    sock.sendall((json.dumps(obj) + "\n").encode())
    return json.loads(f.readline())

def main():
    if os.path.exists(DB): os.remove(DB)
    p = subprocess.Popen([sys.executable, os.path.join(HERE, "server.py"),
                          "--http-port", str(P), "--tcp-port", str(TP),
                          "--db", DB, "--single-port", "--token", TOKEN],
                         stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    try:
        for _ in range(30):
            try:
                socket.create_connection(("127.0.0.1", P), 1).close(); break
            except OSError: time.sleep(0.15)
        # 1) 管理网站
        html = urllib.request.urlopen("http://127.0.0.1:%d/" % P, timeout=5).read().decode()
        check("网站首页可读", "YUegChat" in html or "管理" in html)
        # 2) App 远端投递（裸 Socket POST）
        s = socket.create_connection(("127.0.0.1", P), 5); s.settimeout(5)
        b = json.dumps({"from": "ygAAAAAAAAAAAA", "name": "A", "text": "YGE1:http"}).encode()
        s.sendall(b"POST /api/message HTTP/1.1\r\nHost: x\r\nContent-Type: application/json\r\n"
                  b"X-YuegChat-Token: " + TOKEN.encode() +
                  b"\r\nContent-Length: %d\r\nConnection: close\r\n\r\n" % len(b) + b)
        r = s.recv(8192).decode(); s.close()
        check("HTTP /api/message 返回 ok", '"ok":true' in r or '"ok": true' in r)
        # 3) 同端口 JSON 行协议
        s = socket.create_connection(("127.0.0.1", P), 5); s.settimeout(5)
        f = s.makefile("r", encoding="utf-8")
        check("hello 注册", line(s, {"t":"hello","id":"ygBBBBBBBBBBBB","name":"B","token":TOKEN}, f)["t"] == "hello")
        s.sendall(b'{"t":"msg","to":"","text":"YGE1:fromtcp","msgId":"single-m1"}\n')
        # hello 后服务端会广播 peers，需跳过非 ack 行
        ack = False
        for _ in range(4):
            o = json.loads(f.readline())
            if o.get("t") == "ack": ack = o.get("msgId") == "single-m1"; break
        check("msg 收到 ack", ack)
        s.close()
        # 4) 新连接上线自动补发
        s = socket.create_connection(("127.0.0.1", P), 5); s.settimeout(5)
        f = s.makefile("r", encoding="utf-8")
        s.sendall(('{"t":"hello","id":"ygCCCCCCCCCCCC","name":"C","token":"%s"}\n' % TOKEN).encode())
        lines = []
        for _ in range(4):
            try: lines.append(f.readline())
            except Exception: break
        check("上线自动补发离线消息", any("fromtcp" in x for x in lines))
        s.close()
        # 5) 独立 TCP 端口仍可用（局域网直连不受影响）
        s = socket.create_connection(("127.0.0.1", TP), 5); s.settimeout(5)
        f = s.makefile("r", encoding="utf-8")
        check("独立 TCP 端口仍可用", line(s, {"t":"ping"}, f).get("t") == "pong")
        s.close()
    finally:
        p.send_signal(signal.SIGTERM)
        try: p.wait(timeout=5)
        except Exception: p.kill()
        if os.path.exists(DB): os.remove(DB)
    print("\n单端口复用自检 %d/6 项通过 · 目标端口 %d" % (ok, P))
    return 0 if ok == 6 else 1

if __name__ == "__main__":
    sys.exit(main())
