#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""云端数据后端自检：网站 + 快照上传/去重校验/历史/取回/下载/删除/配置/日志"""
import json, os, subprocess, sys, tempfile, time, urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
PORT = 47934
OK = [0]


def check(name, cond):
    assert cond, name
    OK[0] += 1
    print("✔ " + name)


def req(path, obj=None, raw=False):
    data = json.dumps(obj, ensure_ascii=False).encode("utf-8") if obj is not None else None
    r = urllib.request.Request("http://127.0.0.1:%d%s" % (PORT, path), data=data,
                               headers={"Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(r, timeout=6) as f:
            s = f.read().decode("utf-8")
            return s if raw else json.loads(s)
    except urllib.error.HTTPError as e:
        s = e.read().decode("utf-8")
        return s if raw else json.loads(s)


def snapshot(ts, balance=1234):
    return {"v": 1, "app": "YUegChat/1.0.21", "account": "ygTESTCLOUD001",
            "device": "自检设备", "ts": ts, "checksum": "ab12cd34",
            "profile": {"name": "测试用户", "signature": "云端同步", "avatar": ""},
            "appearance": {"accent": 2, "radius": 1, "text_scale": 1},
            "wallet": {"balance": balance, "points": 320, "totalIn": 5000, "totalOut": 3766, "bills": []},
            "member": {"level": 3, "exp": 210, "vipType": "月度会员", "expireAt": ts + 2592000000, "lastSign": ts},
            "chatSettings": [{"peer": "ygFRIEND", "pinned": 1, "muted": 0, "draft": "", "unread": 0}],
            "messages": [], "includeMessages": False}


def main():
    db = os.path.join(tempfile.gettempdir(), "yuegchat_cloud_test.db")
    for suf in ("", "-wal", "-shm"):
        if os.path.exists(db + suf): os.remove(db + suf)
    p = subprocess.Popen([sys.executable, os.path.join(HERE, "cloud_server.py"),
                          "--host", "127.0.0.1", "--http-port", str(PORT),
                          "--db", db, "--web", os.path.join(HERE, "cloud_web"),
                          "--max-snapshots", "3"],
                         stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    try:
        for _ in range(30):
            try:
                if req("/api/cloud/status")["ok"]: break
            except Exception: time.sleep(0.2)
        # 网站
        html = req("/", raw=True)
        check("网站首页 / 云端数据中心", "云端数据中心" in html and "static/app.js" in html and "快照列表" in html)
        check("网站样式 /static/style.css", "--cyan" in req("/static/style.css", raw=True))
        check("网站脚本 /static/app.js", "/api/cloud/history" in req("/static/app.js", raw=True))
        # 状态与注册
        st = req("/api/cloud/status")
        check("GET /api/cloud/status", st["ok"] is True and st["service"].startswith("yuegchat-cloud"))
        check("GET /api/cloud/stats", all(k in req("/api/cloud/stats") for k in
              ("snapshots", "accounts", "bytes", "trend", "by_account", "max_snapshots")))
        check("POST /api/cloud/register", req("/api/cloud/register",
              {"account": "ygTESTCLOUD001", "device": "自检设备"})["ok"] is True)
        # 上传
        t0 = int(time.time() * 1000)
        up = req("/api/cloud/backup", {"snapshot": snapshot(t0)})
        check("POST /api/cloud/backup 上传快照", up["ok"] is True and "sha256" in up and up["size"] > 0)
        check("坏 checksum 拒收", req("/api/cloud/backup",
              {"snapshot": dict(snapshot(t0 + 1), checksum="zzzz!!!")})["ok"] is False)
        check("缺 account 拒收", req("/api/cloud/backup",
              {"snapshot": dict(snapshot(t0 + 2), account="")})["ok"] is False)
        # 历史与取回
        h = req("/api/cloud/history?account=ygTESTCLOUD001")
        check("GET /api/cloud/history", h["ok"] is True and h["count"] == 1)
        d = req("/api/cloud/snapshot?account=ygTESTCLOUD001")
        check("GET /api/cloud/snapshot 内容一致", d["snapshot"]["wallet"]["balance"] == 1234
              and d["snapshot"]["member"]["vipType"] == "月度会员")
        dl = req("/api/cloud/download?id=" + str(up["id"]), raw=True)
        check("GET /api/cloud/download 原样 JSON", "ygTESTCLOUD001" in dl and '"balance":1234' in dl)
        # 保留策略
        for i in range(4): req("/api/cloud/backup", {"snapshot": snapshot(t0 + 1000 + i, 2000 + i)})
        h2 = req("/api/cloud/history?account=ygTESTCLOUD001")
        check("每账号保留 3 份自动清理", h2["count"] == 3)
        # 配置与日志
        check("POST /api/cloud/config", req("/api/cloud/config", {"max_snapshots": 5})["ok"] is True)
        check("GET /api/cloud/log 环形日志", "lines" in req("/api/cloud/log"))
        # 删除
        rid = h2["items"][0]["id"]
        check("POST /api/cloud/delete", req("/api/cloud/delete",
              {"id": str(rid), "account": "ygTESTCLOUD001"})["removed"] == 1)
        print("\n云端后端自检 %d 项全部通过 · 网站 http://127.0.0.1:%d/" % (OK[0], PORT))
    finally:
        p.terminate()
        try: p.wait(timeout=5)
        except Exception: p.kill()
        for suf in ("", "-wal", "-shm"):
            if os.path.exists(db + suf):
                try: os.remove(db + suf)
                except Exception: pass
    return 0


if __name__ == "__main__": sys.exit(main())
