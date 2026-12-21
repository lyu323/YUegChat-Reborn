package com.yuegchat.app.utils;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import com.yuegchat.app.database.DatabaseHelper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * 本地资料读写：修复「编辑资料保存成功但名字/头像不变」。
 *
 * 根因：本地访客账号 teg00000000 是 SessionManager 凭空给的，users 表里根本没有这一行，
 * 而旧版 updateUserProfile() 只做 UPDATE，影响 0 行 → 保存永远无效；
 * 且头像存的是 content:// URI（无持久授权），进程重启后 setImageURI 直接失效。
 *
 * 方案：资料以 users 行为准，缺行时自动 INSERT（email/password_hash 用本地占位满足 NOT NULL），
 * 头像统一复制进 files/avatars/ 私有目录存绝对路径，配合 SessionManager 的 username 同步。
 */
public final class ProfileStore {

    private ProfileStore() {}

    public static class Profile {
        public String name = "", signature = "", avatar = "";
        public boolean exists;
    }

    public static Profile get(Context c, String account) {
        Profile p = new Profile();
        Cursor cur = null;
        try {
            cur = DatabaseHelper.getInstance(c).getUserByAccount(account);
            if (cur != null && cur.moveToFirst()) {
                p.exists = true;
                p.name = col(cur, DatabaseHelper.COL_USERNAME);
                p.signature = col(cur, DatabaseHelper.COL_SIGNATURE);
                p.avatar = col(cur, DatabaseHelper.COL_AVATAR_PATH);
            }
        } catch (Throwable ignored) {
        } finally { if (cur != null) try { cur.close(); } catch (Throwable ignored) {} }
        if (p.name == null) p.name = "";
        if (p.signature == null) p.signature = "";
        if (p.avatar == null) p.avatar = "";
        if (p.avatar.isEmpty() || !new File(p.avatar).exists()) p.avatar = "";
        return p;
    }

    /**
     * 1.0.48 · 统一头像视图：有头像 / 默认球都严格用同一尺寸、同一圆形裁切。
     * 真机「头像别扭」根因：聊天页与会话行在 addView 后又用
     * LayoutParams(-2,-2)（WRAP_CONTENT）覆盖了固定尺寸，有头像时 ImageView
     * 直接按 Bitmap 原始像素撑开（96px+），无头像的默认球却还是 32dp，
     * 于是同一列表里头像大小悬殊、气泡贴边。
     */
    public static android.view.View avatarView(android.content.Context c, String account, int px) {
        Profile p = get(c, account);
        Bitmap bmp = p.avatar.isEmpty() ? null : avatarBitmap(p.avatar, Math.max(px, 96));
        android.view.View v;
        if (bmp != null) {
            android.widget.ImageView iv = new android.widget.ImageView(c);
            iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            com.yuegchat.app.core.BitmapGuard.set(iv, bmp);
            v = iv;
        } else {
            android.view.View def = new android.view.View(c);
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            g.setColors(new int[]{0xFF00C2FF, 0xFF3B5BFF});
            def.setBackground(g);
            v = def;
        }
        v.setLayoutParams(new android.widget.LinearLayout.LayoutParams(px, px));
        if (android.os.Build.VERSION.SDK_INT >= 21) {
            v.setClipToOutline(true);
            v.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(android.view.View view, android.graphics.Outline o) {
                    o.setOval(0, 0, view.getWidth(), view.getHeight());
                }
            });
        }
        return v;
    }

    private static String col(Cursor c, String name) {
        try {
            int i = c.getColumnIndex(name);
            return i < 0 || c.isNull(i) ? "" : c.getString(i);
        } catch (Throwable t) { return ""; }
    }

    /** 显示名：优先资料名，其次 SessionManager 用户名，最后本地访客 */
    public static String displayName(Context c, String account) {
        Profile p = get(c, account);
        if (!p.name.isEmpty()) return p.name;
        String me = SessionManager.getInstance(c).getAccountId();
        if (account != null && !account.equals(me)) {
            // 未加好友/未知对端不再显示成"本地访客"，直接给可读的账号短码
            return account.length() > 14 ? account.substring(0, 8) + "…" : account;
        }
        String u = SessionManager.getInstance(c).getUsername();
        if (u != null && !u.isEmpty() && !"YUegChat".equals(u)) return u;
        return "本地访客";
    }

    public static String signature(Context c, String account) {
        String s = get(c, account).signature;
        return s.isEmpty() ? "这个人很懒，什么都没写" : s;
    }

    public static boolean save(Context c, String account, String name, String signature, String avatarPath) {
        boolean ok = DatabaseHelper.getInstance(c).updateUserProfile(
                account, name, signature, avatarPath == null ? "" : avatarPath);
        if (ok) SessionManager.getInstance(c).updateUsername(name);
        return ok;
    }

    /** 把相册选中的图片复制成 App 私有文件，返回绝对路径；失败返回 "" */
    public static String importAvatar(Context c, String account, Uri uri) {
        if (uri == null) return "";
        InputStream in = null;
        FileOutputStream out = null;
        try {
            try { c.getContentResolver().takePersistableUriPermission(uri, 1); } catch (Throwable ignored) {}
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            in = c.getContentResolver().openInputStream(uri);
            if (in == null) return "";
            BitmapFactory.decodeStream(in, null, opts);
            in.close(); in = null;
            int sample = 1;
            while (opts.outWidth / sample > 720 || opts.outHeight / sample > 720) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            in = c.getContentResolver().openInputStream(uri);
            Bitmap bmp = BitmapFactory.decodeStream(in, null, o2);
            if (bmp == null) return "";
            File dir = new File(c.getFilesDir(), "avatars");
            dir.mkdirs();
            File f = new File(dir, account.replaceAll("[^A-Za-z0-9_]", "_") + ".jpg");
            out = new FileOutputStream(f);
            bmp.compress(Bitmap.CompressFormat.JPEG, 88, out);
            out.flush();
            bmp.recycle();
            return f.getAbsolutePath();
        } catch (Throwable t) {
            com.yuegchat.app.core.AppLog.e("importAvatar", t);
            return "";
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
            if (out != null) try { out.close(); } catch (Throwable ignored) {}
        }
    }

    /** 头像解码缓存：避免每次刷新页面重复 decodeFile（主线程掉帧主要来源之一） */
    private static final android.util.LruCache<String, Bitmap> AVATAR_CACHE =
            new android.util.LruCache<String, Bitmap>(12 * 1024 * 1024) {
                @Override protected int sizeOf(String k, Bitmap v) {
                    return v == null ? 0 : v.getByteCount();
                }
            };

    public static Bitmap avatarBitmap(String path, int maxPx) {
        if (path == null || path.isEmpty() || !new File(path).exists()) return null;
        String key = path + "@" + maxPx + "@" + new File(path).lastModified();
        Bitmap cached = AVATAR_CACHE.get(key);
        if (cached != null && !cached.isRecycled()) return cached;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, o);
            int s = 1;
            while (o.outWidth / s > maxPx || o.outHeight / s > maxPx) s *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = s;
            Bitmap bmp = BitmapFactory.decodeFile(path, o2);
            if (bmp != null) AVATAR_CACHE.put(key, bmp);
            return bmp;
        } catch (Throwable t) { return null; }
    }
}
