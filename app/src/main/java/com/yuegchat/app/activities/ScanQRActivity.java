package com.yuegchat.app.activities;

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.DialogInterface;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yuegchat.app.database.DatabaseHelper;
import com.yuegchat.app.utils.SessionManager;
import com.yuegchat.app.ui.UiKit;
import com.yuegchat.app.core.BaseActivity;

public class ScanQRActivity extends BaseActivity {
    private static final int SCAN_REQUEST = 49374;
    private static final int GALLERY_REQUEST = 49375;
    private LinearLayout mainLayout;
    private EditText manualInput;

    @Override // androidx.fragment.app.FragmentActivity, androidx.activity.ComponentActivity, androidx.core.app.ComponentActivity, android.app.Activity
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        ScrollView scrollView = new ScrollView(this);
        LinearLayout linearLayout = new LinearLayout(this);
        this.mainLayout = linearLayout;
        linearLayout.setOrientation(1);
        this.mainLayout.setBackgroundColor(UiKit.C_0A0E17);
        this.mainLayout.setPadding(dp(30), dp(60), dp(30), dp(30));
        this.mainLayout.setGravity(1);
        scrollView.addView(this.mainLayout);
        setContentView(scrollView);
        addTitle("📷 扫描二维码");
        addSpace(16);
        LinearLayout linearLayout2 = new LinearLayout(this);
        int dp = dp(220);
        linearLayout2.setLayoutParams(new LinearLayout.LayoutParams(dp, dp));
        linearLayout2.setGravity(17);
        GradientDrawable gradientDrawable = new GradientDrawable();
        gradientDrawable.setStroke(dp(3), UiKit.C_00E5FF);
        gradientDrawable.setColor(0);
        gradientDrawable.setCornerRadius(dp(20));
        linearLayout2.setBackground(gradientDrawable);
        TextView textView = new TextView(this);
        textView.setText("📷");
        textView.setTextSize(60.0f);
        textView.setGravity(17);
        linearLayout2.addView(textView);
        this.mainLayout.addView(linearLayout2);
        addSpace(20);
        Button makeGradientBtn = makeGradientBtn("启动扫码");
        makeGradientBtn.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.ScanQRActivity$$ExternalSyntheticLambda2
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                ScanQRActivity.this.m113lambda$onCreate$0$comyuegchatappactivitiesScanQRActivity(view);
            }
        });
        this.mainLayout.addView(makeGradientBtn);
        addDivider();
        addSpace(12);
        TextView textView2 = new TextView(this);
        textView2.setText("✍️ 手动输入扫描结果");
        textView2.setTextColor(UiKit.C_B3FFFFFF);
        textView2.setTextSize(14.0f);
        textView2.setTypeface(null, 1);
        this.mainLayout.addView(textView2);
        addSpace(8);
        EditText editText = new EditText(this);
        this.manualInput = editText;
        editText.setHint("粘贴扫描结果或输入账号");
        this.manualInput.setHintTextColor(UiKit.C_44FFFFFF);
        this.manualInput.setTextColor(-1);
        this.manualInput.setBackground(roundBg());
        this.manualInput.setPadding(dp(20), dp(20), dp(20), dp(20));
        this.manualInput.setMinLines(2);
        this.manualInput.setTextSize(14.0f);
        this.manualInput.setGravity(48);
        this.mainLayout.addView(this.manualInput);
        addSpace(12);
        Button makeGradientBtn2 = makeGradientBtn("处理结果");
        makeGradientBtn2.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.ScanQRActivity$$ExternalSyntheticLambda3
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                ScanQRActivity.this.m114lambda$onCreate$1$comyuegchatappactivitiesScanQRActivity(view);
            }
        });
        this.mainLayout.addView(makeGradientBtn2);
        addSpace(10);
        Button gallery = new Button(this);
        gallery.setText("从相册识别二维码");
        gallery.setTextColor(UiKit.C_00E5FF);
        gallery.setBackgroundColor(0);
        gallery.setTextSize(14.0f);
        gallery.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pickFromGallery(); }
        });
        this.mainLayout.addView(gallery);
        addSpace(8);
        TextView textView3 = new TextView(this);
        textView3.setText("内置相机解码（任意标准 QR 码）· 支持相册识别\n微信/浏览器扫出的中文说明属正常，执行动作请用本 App\n格式：\n• YUEGCHAT_ADD:账号 → 添加好友\n• yuegchat://add?account=账号 → 添加好友\n• yuegchat://group?gid=群号 → 加入群聊\n• YUEGCHAT:账号:票据 → 扫码登录\n• YUEGSEC:账号:密钥 → 导入加密会话\n• yg/teg 开头的账号 ID、群号 G 开头也直接识别");
        textView3.setTextColor(UiKit.C_44FFFFFF);
        textView3.setTextSize(11.0f);
        textView3.setPadding(0, dp(8), 0, 0);
        this.mainLayout.addView(textView3);
        Button button = new Button(this);
        button.setText("返回");
        button.setTextColor(UiKit.C_00E5FF);
        button.setBackgroundColor(0);
        button.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.ScanQRActivity$$ExternalSyntheticLambda4
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                ScanQRActivity.this.m115lambda$onCreate$2$comyuegchatappactivitiesScanQRActivity(view);
            }
        });
        this.mainLayout.addView(button, mt(dp(16)));
        try {
            if (getIntent().getBooleanExtra("pick_gallery", false)) pickFromGallery();
            else if (getIntent().getBooleanExtra("auto_scan", false)) launchScanner();
        } catch (Throwable ignored) {}
    }

    /** 从相册选图，用 ZXing core 解码，不依赖外部扫码 App */
    private void pickFromGallery() {
        try {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType("image/*");
            startActivityForResult(Intent.createChooser(i, "选择二维码图片"), GALLERY_REQUEST);
        } catch (Throwable t) { Toast.makeText(this, "无法打开相册", 0).show(); }
    }

    /** 相册识别：复用 ZXing 标准解码器，带 TRY_HARDER / PURE_BARCODE / 旋转兜底 */
    private String decodeBitmap(Bitmap bmp) {
        return com.yuegchat.app.utils.QRCodeGenerator.decode(bmp);
    }

    /* renamed from: lambda$onCreate$0$com-yuegchat-app-activities-ScanQRActivity, reason: not valid java name */
    public /* synthetic */ void m113lambda$onCreate$0$comyuegchatappactivitiesScanQRActivity(View view) {
        launchScanner();
    }

    /* renamed from: lambda$onCreate$1$com-yuegchat-app-activities-ScanQRActivity, reason: not valid java name */
    public /* synthetic */ void m114lambda$onCreate$1$comyuegchatappactivitiesScanQRActivity(View view) {
        processResult(this.manualInput.getText().toString().trim());
    }

    /* renamed from: lambda$onCreate$2$com-yuegchat-app-activities-ScanQRActivity, reason: not valid java name */
    public /* synthetic */ void m115lambda$onCreate$2$comyuegchatappactivitiesScanQRActivity(View view) {
        com.yuegchat.app.ui.UiKit.back(ScanQRActivity.this);
    }

    /** 启动 App 内置相机扫码（ZXing core 解码），不再依赖外部扫码应用 */
    private void launchScanner() {
        // 1.0.31：旧版请求权限后不等回调就直接打开相机，权限弹窗还在就启动预览，
        // 表现为「扫一扫黑屏/没反应」。现在未授权只申请，授权回调里再启动。
        if (android.os.Build.VERSION.SDK_INT >= 23
                && checkSelfPermission("android.permission.CAMERA") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.CAMERA"}, 4100);
            return;
        }
        try {
            startActivityForResult(new Intent(this, CameraScanActivity.class), SCAN_REQUEST);
        } catch (Throwable t) {
            new com.yuegchat.app.ui.CyberBuilder(this).setTitle("相机扫码不可用")
                    .setMessage("无法打开内置相机：" + t.getClass().getSimpleName()
                            + "\n可使用下方「手动输入扫描结果」。")
                    .setPositiveButton("知道了", null).show();
        }
    }

    /* renamed from: lambda$launchScanner$3$com-yuegchat-app-activities-ScanQRActivity, reason: not valid java name */
    public /* synthetic */ void m112x908ca07d(DialogInterface dialogInterface, int i) {
        try {
            com.yuegchat.app.core.Router.start(ScanQRActivity.this, new Intent("android.intent.action.VIEW", Uri.parse("market://details?id=com.google.zxing.client.android")));
        } catch (Exception unused) {
            Toast.makeText(this, "请手动搜索安装 ZXing Barcode Scanner", 1).show();
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code == 4100 && res.length > 0
                && res[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            try { startActivityForResult(new Intent(this, CameraScanActivity.class), SCAN_REQUEST); }
            catch (Throwable ignored) {}
        } else if (code == 4100) {
            android.widget.Toast.makeText(this, "相机权限被拒绝，可用「手动输入」或「从相册识别」", 0).show();
        }
    }

    @Override // androidx.fragment.app.FragmentActivity, androidx.activity.ComponentActivity, android.app.Activity
    protected void onActivityResult(int i, int i2, Intent intent) {
        String stringExtra;
        super.onActivityResult(i, i2, intent);
        if (i2 != -1 || intent == null) return;
        if (i == GALLERY_REQUEST) {
            android.net.Uri uri = intent.getData();
            if (uri == null) return;
            String out = null;
            try {
                android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                java.io.InputStream probe = getContentResolver().openInputStream(uri);
                android.graphics.BitmapFactory.decodeStream(probe, null, o);
                if (probe != null) probe.close();
                int sample = 1;
                while (o.outWidth / sample > 1600 || o.outHeight / sample > 1600) sample *= 2;
                android.graphics.BitmapFactory.Options o2 = new android.graphics.BitmapFactory.Options();
                o2.inSampleSize = sample;
                java.io.InputStream in = getContentResolver().openInputStream(uri);
                Bitmap bmp = BitmapFactory.decodeStream(in, null, o2);
                if (in != null) in.close();
                out = decodeBitmap(bmp);
                if (bmp != null) bmp.recycle();
            } catch (Throwable t) {
                Toast.makeText(this, "读取图片失败：" + t.getClass().getSimpleName(), 1).show();
            }
            if (out == null || out.isEmpty()) {
                Toast.makeText(this, "图片里没有识别到二维码，可换清晰原图再试", 1).show();
            } else {
                this.manualInput.setText(out);
                processResult(out);
            }
            return;
        }
        if (i != SCAN_REQUEST) return;
        stringExtra = intent.getStringExtra("SCAN_RESULT");
        if (stringExtra == null) stringExtra = intent.getStringExtra(CameraScanActivity.EXTRA_RESULT);
        if (stringExtra == null) {
            return;
        }
        this.manualInput.setText(stringExtra);
        processResult(stringExtra);
    }

    /** 统一走 QRIntent：兼容 yg 账号、可读混合码、群邀请、密钥协商与纯文本 */
    private void processResult(String raw) {
        if (TextUtils.isEmpty(raw)) {
            Toast.makeText(this, "请输入或扫描内容", 0).show();
            return;
        }
        com.yuegchat.app.utils.QRIntent.Parsed p =
                com.yuegchat.app.utils.QRIntent.parse(raw.trim());
        com.yuegchat.app.utils.QRIntent.apply(this, p);
    }

    private void addFriend(final String str) {
        if (TextUtils.isEmpty(str)) {
            Toast.makeText(this, "无效的账号", 0).show();
            return;
        }
        final String accountId = SessionManager.getInstance(this).getAccountId();
        if (str.equals(accountId)) {
            Toast.makeText(this, "不能添加自己", 0).show();
            return;
        }
        final DatabaseHelper databaseHelper = DatabaseHelper.getInstance(this);
        if (!databaseHelper.accountExists(str)) {
            Toast.makeText(this, "账号 " + str + " 不存在", 0).show();
            return;
        }
        Cursor userByAccount = databaseHelper.getUserByAccount(str);
        final String string = userByAccount.moveToFirst() ? userByAccount.getString(userByAccount.getColumnIndex(DatabaseHelper.COL_USERNAME)) : str;
        userByAccount.close();
        new com.yuegchat.app.ui.CyberBuilder(this).setTitle("添加好友").setMessage("确定添加 " + string + " (" + str + ") 为好友吗？").setPositiveButton("确认", new DialogInterface.OnClickListener() { // from class: com.yuegchat.app.activities.ScanQRActivity$$ExternalSyntheticLambda1
            @Override // android.content.DialogInterface.OnClickListener
            public final void onClick(DialogInterface dialogInterface, int i) {
                ScanQRActivity.this.m111lambda$addFriend$4$comyuegchatappactivitiesScanQRActivity(databaseHelper, accountId, str, string, dialogInterface, i);
            }
        }).setNegativeButton("取消", (DialogInterface.OnClickListener) null).show();
    }

    /* renamed from: lambda$addFriend$4$com-yuegchat-app-activities-ScanQRActivity, reason: not valid java name */
    public /* synthetic */ void m111lambda$addFriend$4$comyuegchatappactivitiesScanQRActivity(DatabaseHelper databaseHelper, String str, String str2, String str3, DialogInterface dialogInterface, int i) {
        if (databaseHelper.addFriendRequest(str, str2, str3)) {
            Toast.makeText(this, "添加成功！", 0).show();
            com.yuegchat.app.ui.UiKit.back(ScanQRActivity.this);
        } else {
            Toast.makeText(this, "添加失败，可能已经是好友", 0).show();
        }
    }

    private void addTitle(String str) {
        TextView textView = new TextView(this);
        textView.setText(str);
        textView.setTextSize(24.0f);
        textView.setTextColor(UiKit.C_00E5FF);
        textView.setTypeface(null, 1);
        textView.setGravity(17);
        this.mainLayout.addView(textView);
    }

    private void addSpace(int i) {
        View view = new View(this);
        view.setLayoutParams(new LinearLayout.LayoutParams(1, i));
        this.mainLayout.addView(view);
    }

    private void addDivider() {
        View view = new View(this);
        view.setBackgroundColor(UiKit.C_22FFFFFF);
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, 1);
        layoutParams.setMargins(0, dp(20), 0, dp(4));
        view.setLayoutParams(layoutParams);
        this.mainLayout.addView(view);
    }

    private Button makeGradientBtn(String str) {
        Button button = new Button(this);
        button.setText(str);
        button.setTextColor(UiKit.C_0A0E17);
        button.setTextSize(15.0f);
        button.setTypeface(null, 1);
        button.setBackground(grad());
        button.setPadding(0, dp(24), 0, dp(24));
        return button;
    }

    private Drawable roundBg() {
        GradientDrawable gradientDrawable = new GradientDrawable();
        gradientDrawable.setColor(UiKit.C_1E2838);
        gradientDrawable.setCornerRadius(dp(16));
        gradientDrawable.setStroke(1, UiKit.C_3300E5FF);
        return gradientDrawable;
    }

    private Drawable grad() {
        GradientDrawable gradientDrawable = new GradientDrawable();
        gradientDrawable.setColors(new int[]{UiKit.C_00E5FF, UiKit.C_7C4DFF});
        gradientDrawable.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
        gradientDrawable.setCornerRadius(dp(28));
        return gradientDrawable;
    }

    private LinearLayout.LayoutParams mt(int i) {
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.topMargin = i;
        return layoutParams;
    }

    private int dp(int i) {
        return (int) (i * getResources().getDisplayMetrics().density);
    }
}
