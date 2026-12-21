package com.yuegchat.app.ui;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.VideoView;

import com.yuegchat.app.core.BaseActivity;
import com.yuegchat.app.yec.YecMedia;

import java.io.File;

/**
 * 1.0.45 · 应用内媒体预览（真机反馈「别人发文件/图片视频给我看不了」）。
 *
 * 旧版点媒体卡片一律 ACTION_VIEW 交给系统：mime 是 octet-stream 或本机没装
 * 对应应用时直接报「没有可打开的应用或文件已移除」。现在图片/视频/文本先由
 * 本页直接渲染私有目录里的文件，不依赖任何外部应用；其它类型才回退外部打开。
 */
public class MediaViewerActivity extends BaseActivity {

    public static final String EXTRA_PATH = "path", EXTRA_MIME = "mime", EXTRA_NAME = "name";

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        try { UiKit.applyImmersive(this); } catch (Throwable ignored) {}
        final String path = getIntent().getStringExtra(EXTRA_PATH);
        String mime = getIntent().getStringExtra(EXTRA_MIME);
        String name = getIntent().getStringExtra(EXTRA_NAME);
        if (name == null) name = "文件";
        final String kind = YecMedia.mimeOfFile(name, mime);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(UiKit.BG);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        int p = UiKit.dp(this, 16);
        box.setPadding(p, UiKit.dp(this, 20), p, UiKit.dp(this, 32));
        sv.addView(box, new ScrollView.LayoutParams(-1, -2));
        setContentView(sv);

        box.addView(UiKit.header(this, name, "应用内预览 · 不依赖外部应用",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    UiKit.back(MediaViewerActivity.this);
                } }));

        File f = path == null ? null : new File(path);
        if (f == null || !f.exists()) {
            box.addView(UiKit.text(this, "文件尚未到达本机或已被移除", 13, UiKit.DANGER));
            return;
        }
        if (kind.startsWith("image/")) {
            Bitmap bmp = decodeSampled(f, getResources().getDisplayMetrics().widthPixels);
            if (bmp != null) {
                ImageView iv = new ImageView(this);
                com.yuegchat.app.core.BitmapGuard.set(iv, bmp);
                iv.setAdjustViewBounds(true);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                box.addView(iv, new LinearLayout.LayoutParams(-1, -2));
            } else box.addView(UiKit.text(this, "图片解码失败，可尝试用其他应用打开", 12, UiKit.DANGER));
        } else if (kind.startsWith("video/")) {
            VideoView vv = new VideoView(this);
            vv.setVideoPath(f.getAbsolutePath());
            box.addView(vv, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 260)));
            try {
                vv.setMediaController(new android.widget.MediaController(this));
                vv.start();
            } catch (Throwable ignored) {}
        } else if (kind.startsWith("text/") || name.toLowerCase(java.util.Locale.US)
                .matches(".*\\.(txt|log|json|csv|md)$")) {
            TextView tv = UiKit.text(this, readText(f), 12, UiKit.TEXT);
            tv.setTextIsSelectable(true);
            box.addView(tv);
        } else {
            box.addView(UiKit.text(this, "此类型暂不支持应用内预览，可用其他应用打开", 12, UiKit.TEXT_SUB));
        }
        box.addView(UiKit.primaryButton(this, "用其他应用打开", new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!YecMedia.openPath(MediaViewerActivity.this, path, kind))
                    UiKit.toast(MediaViewerActivity.this,
                            YecMedia.lastOpenError.isEmpty() ? "打开失败" : YecMedia.lastOpenError);
            }
        }));
    }

    private static Bitmap decodeSampled(File f, int reqWidth) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            int w = o.outWidth;
            int sample = 1;
            while (w / sample > Math.max(reqWidth, 320) * 2) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            return BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
        } catch (Throwable t) { return null; }
    }

    private static String readText(File f) {
        try {
            if (f.length() > 256 * 1024) return "（文件较大，仅显示前 256KB）\n" + readPrefix(f);
            return readPrefix(f);
        } catch (Throwable t) { return "读取失败"; }
    }

    private static String readPrefix(File f) throws Exception {
        java.io.FileInputStream in = new java.io.FileInputStream(f);
        try {
            byte[] b = new byte[(int) Math.min(f.length(), 256 * 1024)];
            int n = in.read(b);
            return n <= 0 ? "" : new String(b, 0, n, "UTF-8");
        } finally { in.close(); }
    }
}
