package com.yuegchat.app.core;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;

/** 统一崩溃/异常留痕：所有兜底层写同一份文件，设置页可查看、复制、清空。 */
public final class CrashLog {
    public static final String FILE = "yueg_crash.txt";
    public static final int MAX = 96 * 1024;

    private CrashLog() {}

    public static File file(Context c) {
        return new File(c.getApplicationContext().getFilesDir(), FILE);
    }

    public static synchronized void write(Context c, String tag, Throwable ex) {
        if (c == null || ex == null) return;
        try {
            StringWriter sw = new StringWriter();
            PrintWriter pw = new PrintWriter(sw);
            pw.println("=== " + new java.util.Date() + " · " + tag + " ===");
            ex.printStackTrace(pw);
            Throwable cause = ex.getCause();
            while (cause != null && cause != ex) {
                pw.println("--- caused by ---");
                cause.printStackTrace(pw);
                cause = cause.getCause();
            }
            pw.flush();
            AndroidLog(sw.toString());
            Context a = c.getApplicationContext();
            File f = file(a);
            String old = "";
            if (f.exists() && f.length() > MAX) {
                byte[] b = new byte[(int) Math.min(f.length(), MAX / 2)];
                java.io.FileInputStream in = new java.io.FileInputStream(f);
                in.skip(Math.max(0, f.length() - b.length));
                int n = in.read(b); in.close();
                if (n > 0) old = new String(b, 0, n, "UTF-8");
                int cut = old.indexOf('\n');
                if (cut > 0) old = old.substring(cut + 1);
                old = "…（更早日志已截断）\n" + old;
            }
            FileOutputStream out = new FileOutputStream(f, f.exists() && f.length() <= MAX);
            if (!old.isEmpty()) out.write(old.getBytes("UTF-8"));
            out.write(sw.toString().getBytes("UTF-8"));
            out.flush(); out.close();
        } catch (Throwable ignored) {}
    }

    private static void AndroidLog(String s) {
        try { android.util.Log.e("YUegChat", s); } catch (Throwable ignored) {}
    }

    public static synchronized String read(Context c) {
        try {
            File f = file(c);
            if (!f.exists()) return "";
            byte[] b = new byte[(int) f.length()];
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            int n = in.read(b); in.close();
            return n > 0 ? new String(b, 0, n, "UTF-8") : "";
        } catch (Throwable t) { return ""; }
    }

    public static boolean exists(Context c) {
        try { return file(c).exists() && file(c).length() > 0; } catch (Throwable t) { return false; }
    }

    public static synchronized void clear(Context c) {
        try { File f = file(c); if (f.exists()) f.delete(); } catch (Throwable ignored) {}
    }

    /** 取最近一次异常的类名与消息，供设置页一行展示 */
    public static String summary(Context c) {
        String s = read(c);
        if (s.isEmpty()) return "无异常记录";
        String[] lines = s.split("\n");
        for (int i = lines.length - 1; i >= 0; i--) {
            String l = lines[i];
            if (l.contains("Exception") || l.contains("Error")) {
                int p = l.indexOf(':');
                String k = p > 0 ? l.substring(0, p).trim() : l.trim();
                if (k.length() > 60) k = k.substring(k.length() - 60);
                return k + (p > 0 && l.length() - p < 90 ? "：" + l.substring(p + 1).trim() : "");
            }
        }
        return "有异常记录";
    }

    /** 最近异常计数，用于设置页与通道诊断 */
    public static int count(Context c) {
        String s = read(c);
        if (s.isEmpty()) return 0;
        int n = 0, i = 0;
        while ((i = s.indexOf("=== ", i)) >= 0) { n++; i += 4; }
        return n;
    }

    public static String shortCause(Throwable ex) {
        Throwable t = ex;
        while (t.getCause() != null && t.getCause() != t) t = t.getCause();
        String m = t.getMessage();
        return t.getClass().getSimpleName() + (m == null ? "" : "：" + m);
    }
}
