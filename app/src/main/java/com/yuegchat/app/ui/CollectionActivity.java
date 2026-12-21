package com.yuegchat.app.ui;

import android.app.Activity;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.yuegchat.app.database.DatabaseHelper;

import org.json.JSONArray;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import com.yuegchat.app.core.BaseActivity;
import com.yuegchat.app.data.DataHub;

/** 本地相册 / 收藏：展示传文件页保存的图片与文字收藏，纯本机、不联网。 */
public class CollectionActivity extends BaseActivity {

    private static final String PREF = "yuegchat_favs";
    private LinearLayout box, picsBox, filesBox, favsBox;
    private DatabaseHelper db;
    private DataHub hub;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        try { UiKit.applyImmersive(this); UiKit.applyTheme(this); } catch (Throwable ignored) {}
        db = DatabaseHelper.getInstance(this);
        hub = DataHub.get(this);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(UiKit.BG);
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = UiKit.dp(this, 16);
        box.setPadding(p, UiKit.dp(this, 24), p, UiKit.dp(this, 40));
        sv.addView(box, new ScrollView.LayoutParams(-1, -2));
        setContentView(sv);

        box.addView(UiKit.header(this, "相册与收藏",
                "本机保存的图片、文件与文字收藏",
                new View.OnClickListener() { @Override public void onClick(View v) { UiKit.back(CollectionActivity.this); } }));
        box.addView(UiKit.iconRow(this, "去传文件", "选择图片/文件保存到本机", "打开",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    UiKit.go(CollectionActivity.this, FileTransferActivity.class);
                } }));
        box.addView(UiKit.iconRow(this, "添加文字收藏", "把一段文字存进本地收藏", "添加",
                new View.OnClickListener() { @Override public void onClick(View v) { addFav(); } }));

        box.addView(UiKit.section(this, "图片"));
        picsBox = UiKit.card(this); box.addView(picsBox);
        box.addView(UiKit.section(this, "其他文件"));
        filesBox = UiKit.card(this); box.addView(filesBox);
        box.addView(UiKit.section(this, "文字收藏"));
        favsBox = UiKit.card(this); box.addView(favsBox);
        refresh();
        // 1.0.35：版本号驱动 + 帧预算合帧，替代 onResume 全量重绘
        yecAuto(com.yuegchat.app.yec.YecStore.FILE, new Runnable() { @Override public void run() { refresh(); } });
    }

    private List<String> favs() {
        List<String> r = new ArrayList<String>();
        try {
            String s = getSharedPreferences(PREF, MODE_PRIVATE).getString("list", "[]");
            JSONArray a = new JSONArray(s);
            for (int i = 0; i < a.length(); i++) r.add(a.getString(i));
        } catch (Throwable ignored) {}
        return r;
    }

    private void saveFavs(List<String> list) {
        try {
            JSONArray a = new JSONArray();
            for (String s : list) a.put(s);
            getSharedPreferences(PREF, MODE_PRIVATE).edit().putString("list", a.toString()).apply();
        } catch (Throwable ignored) {}
    }

    private void addFav() {
        final EditText e = new EditText(this);
        e.setHint("输入要收藏的文字");
        e.setTextColor(UiKit.TEXT); e.setHintTextColor(UiKit.TEXT_MUTED);
        e.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 16), UiKit.dp(this, 20), 0);
        new com.yuegchat.app.ui.CyberBuilder(this).setTitle("添加文字收藏").setView(e)
                .setPositiveButton("保存", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        String s = e.getText().toString().trim();
                        if (s.isEmpty()) return;
                        List<String> l = favs(); l.add(s); saveFavs(l);
                        UiKit.toast(CollectionActivity.this, "已收藏");
                        refresh();
                    }
                }).setNegativeButton("取消", null).show();
    }

    private void refresh() {
        if (picsBox == null || isFinishing()) return;
        picsBox.removeAllViews(); filesBox.removeAllViews(); favsBox.removeAllViews();
        Cursor c = null;
        int pics = 0, others = 0;
        try {
            c = hub.files();
            while (c != null && c.moveToNext()) {
                String name = c.getString(c.getColumnIndex("name"));
                String path = c.getString(c.getColumnIndex("path"));
                boolean image = name != null && name.toLowerCase().matches(".*\\.(jpg|jpeg|png|webp|bmp|gif)$");
                if (image && path != null && new File(path).exists()) {
                    Bitmap bmp = decodeThumb(path, 220);
                    if (bmp != null) {
                        ImageView iv = new ImageView(this);
                        com.yuegchat.app.core.BitmapGuard.set(iv, bmp);
                        int sz = UiKit.dp(this, 110);
                        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sz, sz);
                        lp.bottomMargin = UiKit.dp(this, 8);
                        picsBox.addView(iv, lp);
                        TextView n = UiKit.text(this, name, 11, UiKit.TEXT_MUTED);
                        picsBox.addView(n);
                        pics++;
                        continue;
                    }
                }
                TextView t = UiKit.text(this, "▸ " + (name == null ? "文件" : name), 12, UiKit.TEXT_SUB);
                t.setPadding(0, UiKit.dp(this, 5), 0, UiKit.dp(this, 5));
                filesBox.addView(t);
                others++;
            }
        } catch (Throwable ignored) {}
        finally { if (c != null) try { c.close(); } catch (Throwable ignored) {} }
        if (pics == 0) picsBox.addView(UiKit.text(this, "暂无图片，去「传文件」选一张", 12, UiKit.TEXT_MUTED));
        if (others == 0) filesBox.addView(UiKit.text(this, "暂无其他文件", 12, UiKit.TEXT_MUTED));

        final List<String> l = favs();
        if (l.isEmpty()) favsBox.addView(UiKit.text(this, "暂无收藏", 12, UiKit.TEXT_MUTED));
        for (int i = 0; i < l.size(); i++) {
            final int idx = i;
            TextView t = UiKit.text(this, "★ " + l.get(i) + "（长按删除）", 12, UiKit.TEXT_SUB);
            t.setPadding(0, UiKit.dp(this, 6), 0, UiKit.dp(this, 6));
            t.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View v) {
                    List<String> cur = favs();
                    if (idx < cur.size()) { cur.remove(idx); saveFavs(cur); refresh(); }
                    return true;
                }
            });
            favsBox.addView(t);
        }
    }

    private Bitmap decodeThumb(String path, int max) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, o);
            int s = 1;
            while (o.outWidth / s > max || o.outHeight / s > max) s *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = s;
            return BitmapFactory.decodeFile(path, o2);
        } catch (Throwable t) { return null; }
    }

    @Override protected void onResume() { super.onResume();  }

}
