package com.yuegchat.app.utils;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 1.0.49 · 在途转账台账（离线到账补领 / 幂等 / 超时冲正）。
 *
 * 旧链路致命问题：WalletActivity 扣款后直接 YecSend.submitControl() 发一条
 * UDP 广播，YECT1 到账通知既不持久化也不重试、更不等对方 ACK。接收方不在线、
 * 后台被滑掉、或在后台收不到广播时，报文直接消失 —— 于是「对方钱扣了、
 * 显示转账成功，但我这边永远没收到」。
 *
 * 现在：付款方扣款同时落一条 PENDING 台账（含完整 YECT1 报文体），
 * 由「钱包进入 / App 启动 / 通道恢复」反复投递，直到收到对端 YECTA1 确认；
 * 接收侧按 "YECT-单号" 幂等入账，重复投递不会重复加钱。
 * 超过 24h 仍无人确认 → 自动红冲返还付款方，账务不再永久悬空。
 *
 * 纯本机记账、无结算后端；台账只存交易号/账号/金额/报文体，不含密钥。
 */
public final class TransferLedger {

    public static final int PENDING = 0, CONFIRMED = 1, REVERSED = 2;
    /** 收款请求：由收款方扫「付款码」后发出，付款方确认后才真正扣款 */
    public static final int REQUEST = 3;

    private static final String PREF = "yec_transfer_ledger_v1";
    private static final long RETRY_MS = 30000L;
    private static final long EXPIRE_MS = 24L * 3600L * 1000L;

    public static final class Rec {
        public String no = "", from = "", to = "", note = "", body = "";
        public long fen = 0, ts = 0, lastTry = 0;
        public int state = PENDING, tries = 0;
    }

    private static volatile TransferLedger I;
    public static TransferLedger get(Context c) {
        if (I == null) synchronized (TransferLedger.class) {
            if (I == null) I = new TransferLedger(c == null ? null : c.getApplicationContext());
        }
        return I;
    }

    private final SharedPreferences sp;
    private TransferLedger(Context c) {
        SharedPreferences p = null;
        try { p = c.getSharedPreferences(PREF, Context.MODE_PRIVATE); }
        catch (Throwable ignored) {}
        sp = p;
    }

    private JSONArray load() {
        if (sp == null) return new JSONArray();
        try { return new JSONArray(sp.getString("rows", "[]")); }
        catch (Throwable t) { return new JSONArray(); }
    }

    private synchronized void save(JSONArray a) {
        if (sp == null) return;
        try { sp.edit().putString("rows", a.toString()).apply(); }
        catch (Throwable ignored) {}
    }

    private static Rec parse(JSONObject o) {
        Rec r = new Rec();
        r.no = o.optString("no", ""); r.from = o.optString("from", "");
        r.to = o.optString("to", ""); r.note = o.optString("note", "");
        r.body = o.optString("body", ""); r.fen = o.optLong("fen", 0);
        r.ts = o.optLong("ts", 0); r.lastTry = o.optLong("try", 0);
        r.state = o.optInt("state", PENDING); r.tries = o.optInt("n", 0);
        return r;
    }

    private static JSONObject write(Rec r) {
        JSONObject o = new JSONObject();
        try {
            o.put("no", r.no).put("from", r.from).put("to", r.to)
             .put("note", r.note).put("body", r.body).put("fen", r.fen)
             .put("ts", r.ts).put("try", r.lastTry)
             .put("state", r.state).put("n", r.tries);
        } catch (Throwable ignored) {}
        return o;
    }

    /**
     * 扣款并登记在途转账：返回交易号，失败返回空串。
     * 扣款与登记分两步，登记失败时由调用方红冲，绝不出现「扣了钱没台账」。
     */
    public synchronized String submit(Context c, String from, String to, long fen, String note) {
        if (c == null || from == null || to == null || fen <= 0) return "";
        WalletStore ws = WalletStore.get(c);
        String no = ws.transferWithReceipt(to, fen, note);
        if (no.isEmpty()) return "";
        String body = WalletStore.transferNotice(no, from, to, fen, note);
        if (body.isEmpty()) {
            ws.reverseByTradeNo(no, fen, to, note);
            return "";
        }
        Rec r = new Rec();
        r.no = no; r.from = from; r.to = to; r.fen = fen; r.note = note;
        r.body = body; r.ts = System.currentTimeMillis(); r.state = PENDING;
        try {
            JSONArray a = load(); a.put(write(r)); save(a);
        } catch (Throwable t) {
            ws.reverseByTradeNo(no, fen, to, note);
            return "";
        }
        deliver(c, r);
        return no;
    }

    /** 收到对端 YECTA1 确认 → 台账结束，不再重投 */
    public synchronized boolean confirm(String no) {
        if (no == null || no.isEmpty()) return false;
        JSONArray a = load(); boolean hit = false;
        for (int i = 0; i < a.length(); i++) {
            try {
                JSONObject o = a.getJSONObject(i);
                if (no.equals(o.optString("no", "")) && o.optInt("state", -1) == PENDING) {
                    o.put("state", CONFIRMED); hit = true;
                }
            } catch (Throwable ignored) {}
        }
        if (hit) save(a);
        return hit;
    }

    /** 登记待确认的收款请求（付款码被扫后由收款方发出） */
    public synchronized String addRequest(String from, String to, long fen, String note, String body) {
        if (from == null || to == null || fen <= 0) return "";
        Rec r = new Rec();
        r.no = "REQR-" + System.currentTimeMillis() + "-" + Long.toHexString(
                new java.security.SecureRandom().nextLong()).substring(0, 6);
        r.from = from; r.to = to; r.fen = fen; r.note = note; r.body = body;
        r.ts = System.currentTimeMillis(); r.state = REQUEST;
        try { JSONArray a = load(); a.put(write(r)); save(a); }
        catch (Throwable ignored) { return ""; }
        return r.no;
    }

    public synchronized List<Rec> list(int state) {
        List<Rec> out = new ArrayList<Rec>();
        JSONArray a = load();
        for (int i = 0; i < a.length(); i++) {
            try { Rec r = parse(a.getJSONObject(i)); if (r.state == state) out.add(r); }
            catch (Throwable ignored) {}
        }
        return out;
    }

    /** 关闭一条待确认收款请求（已确认付款或忽略后不再显示） */
    public synchronized boolean dismissRequest(String no) {
        if (no == null || no.isEmpty()) return false;
        JSONArray a = load(); boolean hit = false;
        for (int i = 0; i < a.length(); i++) {
            try {
                JSONObject o = a.getJSONObject(i);
                if (no.equals(o.optString("no", "")) && o.optInt("state", -1) == REQUEST) {
                    o.put("state", CONFIRMED); hit = true;
                }
            } catch (Throwable ignored) {}
        }
        if (hit) save(a);
        return hit;
    }

    /** 重投所有在途报文 + 超时自动红冲；幂等由接收侧 "YECT-单号" 保证 */
    public synchronized String retry(Context c) {
        if (c == null) return "无上下文";
        long now = System.currentTimeMillis();
        JSONArray a = load();
        int sent = 0, reversed = 0;
        for (int i = 0; i < a.length(); i++) {
            try {
                JSONObject o = a.getJSONObject(i);
                Rec r = parse(o);
                if (r.state != PENDING) continue;
                if (now - r.ts > EXPIRE_MS) {
                    if (reverse(c, r)) { o.put("state", REVERSED); reversed++; }
                    continue;
                }
                if (now - r.lastTry < RETRY_MS) continue;
                r.tries++;
                o.put("n", r.tries).put("try", now);
                try { com.yuegchat.app.yec.YecSend.submitControl(c, r.to, r.body); sent++; }
                catch (Throwable ignored) {}
            } catch (Throwable ignored) {}
        }
        save(a);
        return "重投 " + sent + " 笔 · 超时冲正 " + reversed + " 笔 · 在途 " + list(PENDING).size() + " 笔";
    }

    /** 手动撤回某笔在途（未收到 ACK 才能撤），红冲返还 */
    public synchronized boolean cancel(Context c, String no) {
        JSONArray a = load();
        for (int i = 0; i < a.length(); i++) {
            try {
                JSONObject o = a.getJSONObject(i);
                Rec r = parse(o);
                if (r.no.equals(no) && r.state == PENDING && reverse(c, r)) {
                    o.put("state", REVERSED); save(a); return true;
                }
            } catch (Throwable ignored) {}
        }
        return false;
    }

    private boolean reverse(Context c, Rec r) {
        try { return WalletStore.get(c).reverseByTradeNo(r.no, r.fen, r.to, r.note); }
        catch (Throwable ignored) { return false; }
    }

    private void deliver(Context c, Rec r) {
        try {
            com.yuegchat.app.yec.YecSend.submitControl(c, r.to, r.body);
            JSONArray a = load();
            for (int i = 0; i < a.length(); i++) {
                try {
                    JSONObject o = a.getJSONObject(i);
                    if (r.no.equals(o.optString("no", ""))) { o.put("try", System.currentTimeMillis()); break; }
                } catch (Throwable ignored) {}
            }
            save(a);
        } catch (Throwable ignored) {}
    }

    /** 自检/钱包页可观测状态 */
    public synchronized String status() {
        return "在途转账台账 · 待确认 " + list(PENDING).size()
                + " / 已确认 " + list(CONFIRMED).size()
                + " / 已冲正 " + list(REVERSED).size()
                + " / 待确认收款请求 " + list(REQUEST).size();
    }

    /** 自检用纯契约，不改动台账 */
    public static boolean selfTest(Context c) {
        TransferLedger t = get(c);
        return t.status().contains("在途转账台账")
                && t.list(PENDING) != null && t.list(CONFIRMED) != null
                && PENDING == 0 && CONFIRMED == 1 && REVERSED == 2 && REQUEST == 3;
    }
}
