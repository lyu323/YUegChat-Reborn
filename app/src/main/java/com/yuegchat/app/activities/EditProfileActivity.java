package com.yuegchat.app.activities;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.yuegchat.app.ui.UiKit;
import com.yuegchat.app.utils.ProfileStore;
import com.yuegchat.app.utils.SessionManager;
import com.yuegchat.app.core.BaseActivity;

/** 编辑资料：名字 / 签名 / 头像真正落地到本地数据库与私有文件。 */
public class EditProfileActivity extends BaseActivity {
    private static final int PICK_IMAGE = 100;
    private String avatarPath = "";
    private ImageView avatarPreview;
    private String currentAccount;
    private EditText nameInput;
    private EditText sigInput;

    @Override
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        try { UiKit.applyImmersive(this); } catch (Throwable ignored) {}
        this.currentAccount = SessionManager.getInstance(this).getAccountId();
        int accent = UiKit.accent(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(1);
        root.setBackgroundColor(UiKit.C_0A0E17);
        root.setPadding(UiKit.dp(this, 24), UiKit.dp(this, 28), UiKit.dp(this, 24), UiKit.dp(this, 32));
        root.setGravity(1);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(UiKit.C_0A0E17);
        sv.addView(root);
        setContentView(sv);

        // 返回条
        TextView back = new TextView(this);
        back.setText("‹  返回");
        back.setTextSize(15.0f);
        back.setTextColor(accent);
        back.setPadding(0, UiKit.dp(this, 8), UiKit.dp(this, 20), UiKit.dp(this, 8));
        back.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { com.yuegchat.app.ui.UiKit.back(EditProfileActivity.this); } });
        UiKit.press(back);
        root.addView(back, new LinearLayout.LayoutParams(-1, -2));

        TextView title = new TextView(this);
        title.setText("编辑资料");
        title.setTextSize(24.0f);
        title.setTextColor(accent);
        title.setTypeface(null, 1);
        title.setGravity(17);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
        tlp.topMargin = UiKit.dp(this, 20);
        root.addView(title, tlp);

        this.avatarPreview = new ImageView(this);
        int size = UiKit.dp(this, 150);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.topMargin = UiKit.dp(this, 28);
        lp.bottomMargin = UiKit.dp(this, 16);
        lp.gravity = 17;
        this.avatarPreview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        this.avatarPreview.setClipToOutline(true);
        this.avatarPreview.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setOval(0, 0, view.getWidth(), view.getHeight());
            }
        });
        GradientDrawable gd = new GradientDrawable();
        gd.setColors(new int[]{accent, UiKit.C_7C4DFF});
        gd.setShape(1);
        this.avatarPreview.setBackground(gd);
        root.addView(this.avatarPreview, lp);

        TextView pick = new TextView(this);
        pick.setText("更换头像");
        pick.setTextColor(accent);
        pick.setGravity(17);
        pick.setTextSize(13.0f);
        pick.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 10), UiKit.dp(this, 16), UiKit.dp(this, 10));
        pick.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    Intent i = new Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
                    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivityForResult(i, PICK_IMAGE);
                } catch (Throwable t) { UiKit.toast(EditProfileActivity.this, "无法打开相册"); }
            }
        });
        UiKit.press(pick);
        root.addView(pick);

        ProfileStore.Profile p = ProfileStore.get(this, currentAccount);
        avatarPath = p.avatar;
        showAvatar();

        nameInput = makeInput("用户名字");
        nameInput.setText(p.name.isEmpty() ? ProfileStore.displayName(this, currentAccount) : p.name);
        sigInput = makeInput("个性签名");
        sigInput.setText(p.signature);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-1, -2);
        ilp.topMargin = UiKit.dp(this, 26);
        root.addView(nameInput, ilp);
        root.addView(sigInput);

        Button save = new Button(this);
        save.setText("保存");
        save.setTextColor(UiKit.C_0A0E17);
        save.setTextSize(16.0f);
        save.setTypeface(null, 1);
        save.setBackground(makeGradient());
        save.setPadding(0, UiKit.dp(this, 18), 0, UiKit.dp(this, 18));
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { doSave(); }
        });
        UiKit.press(save);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.topMargin = UiKit.dp(this, 16);
        root.addView(save, slp);

        TextView tip = new TextView(this);
        tip.setText("资料与头像只保存在本机，不上传任何服务器");
        tip.setTextColor(UiKit.C_868FB8);
        tip.setTextSize(11.0f);
        tip.setGravity(17);
        tip.setPadding(0, UiKit.dp(this, 12), 0, 0);
        root.addView(tip);
    }

    private void showAvatar() {
        Bitmap b = ProfileStore.avatarBitmap(avatarPath, 512);
        if (b != null) com.yuegchat.app.core.BitmapGuard.set(avatarPreview, b);
        else com.yuegchat.app.core.BitmapGuard.set(avatarPreview, null);
    }

    private void doSave() {
        String name = nameInput.getText().toString().trim();
        String sig = sigInput.getText().toString().trim();
        if (name.isEmpty()) { Toast.makeText(this, "用户名字不能为空", 0).show(); return; }
        boolean ok = ProfileStore.save(this, currentAccount, name, sig, avatarPath);
        if (ok) {
            setResult(RESULT_OK);
            Toast.makeText(this, "保存成功", 0).show();
            com.yuegchat.app.ui.UiKit.back(EditProfileActivity.this);
        } else Toast.makeText(this, "保存失败，请重试", 0).show();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != PICK_IMAGE || res != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        String path = ProfileStore.importAvatar(this, currentAccount, uri);
        if (path.isEmpty()) { UiKit.toast(this, "头像读取失败"); return; }
        avatarPath = path;
        showAvatar();
        UiKit.toast(this, "头像已更新，点保存生效");
    }

    private EditText makeInput(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(UiKit.C_44FFFFFF);
        e.setTextColor(Color.WHITE);
        e.setBackground(makeBg());
        e.setPadding(UiKit.dp(this, 18), UiKit.dp(this, 16), UiKit.dp(this, 18), UiKit.dp(this, 16));
        e.setSingleLine(true);
        e.setTextSize(15.0f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = UiKit.dp(this, 12);
        e.setLayoutParams(lp);
        return e;
    }

    private Drawable makeBg() {
        GradientDrawable g = new GradientDrawable();
        g.setColor(UiKit.C_1E2838);
        g.setCornerRadius(UiKit.dp(this, 16));
        g.setStroke(1, UiKit.accent(this) & 0x00FFFFFF | 0x33000000);
        return g;
    }

    private Drawable makeGradient() {
        GradientDrawable g = new GradientDrawable();
        g.setColors(new int[]{UiKit.accent(this), UiKit.BLUE});
        g.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
        g.setCornerRadius(UiKit.dp(this, 18));
        return g;
    }
}
