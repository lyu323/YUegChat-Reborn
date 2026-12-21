package com.yuegchat.app.ui;

import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.yuegchat.app.R;
import com.yuegchat.app.activities.QRLoginActivity;
import com.yuegchat.app.activities.ScanQRActivity;
import com.yuegchat.app.core.BaseActivity;
import com.yuegchat.app.core.Icons;
import com.yuegchat.app.core.Router;
import com.yuegchat.app.data.DataHub;
import com.yuegchat.app.utils.ProfileStore;
import com.yuegchat.app.utils.QRCodeGenerator;
import com.yuegchat.app.utils.QRIntent;
import com.yuegchat.app.utils.SessionManager;

/**
 * 我的二维码 / 二维码中心（1.0.31 融合版）：
 * 微信「添加我为朋友」白卡 + 可折叠分组 + 换样式/保存图片；
 * QQ 卡片头（头像·名字·账号·扫一扫加我为好友）+ 换风格 + 底部三操作。
 * 二维码本体始终 ZXing 标准纯黑白 + 4 模块静区，换风格只改卡框装饰，保证任意扫码器可识别。
 */
public class QRCenterActivity extends BaseActivity {

    private LinearLayout qrSlot, contentBody, moreBody, faceBody;
    private TextView caption, contentView, verifyView, styleName, arrowAdd, arrowMore, arrowFace;
    private LinearLayout whiteCard;
    private String account, currentContent = "", currentTitle = "";
    private int qrStyle = 0;
    private static final int STYLE_COUNT = 4;

    private static final String[] STYLE_NAMES = {"经典霓虹", "极夜深蓝", "青柠流光", "玫瑰金"};
    private static final int[] STYLE_FRAME = {0xFF00D8C6, 0xFF297BFF, 0xFFB4FF3A, 0xFFFF7BA9};
    private static final int[] STYLE_CARD_BG = {0xFF141A26, 0xFF0D1730, 0xFF14231A, 0xFF251521};

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        account = SessionManager.getInstance(this).getAccountId();
        qrStyle = UiKit.prefs(this).getInt("qr_style", 0) % STYLE_COUNT;

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(UiKit.BG);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = UiKit.dp(this, 14);
        box.setPadding(p, UiKit.dp(this, 18), p, UiKit.dp(this, 28));
        sv.addView(box, new ScrollView.LayoutParams(-1, -2));
        setContentView(sv);

        // 顶部：微信式标题 + QQ 式「恢复默认」
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(UiKit.dp(this, 4), UiKit.dp(this, 6), UiKit.dp(this, 4), UiKit.dp(this, 12));
        TextView back = UiKit.text(this, "‹", 26, UiKit.accent(this));
        back.setPadding(0, 0, UiKit.dp(this, 14), 0);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { UiKit.back(QRCenterActivity.this); }
        });
        head.addView(back);
        TextView title = UiKit.text(this, "我的二维码", 19, UiKit.TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView reset = UiKit.text(this, "恢复默认", 13, UiKit.TEXT_SUB);
        reset.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 6), 0, UiKit.dp(this, 6));
        reset.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { setStyle(0); UiKit.toast(QRCenterActivity.this, "已恢复默认样式"); }
        });
        UiKit.press(reset);
        head.addView(reset);
        box.addView(head);

        // ---------- 分组一：添加我为朋友（微信白卡 + QQ 卡片头） ----------
        arrowAdd = addGroup(box, "添加我为朋友", new View.OnClickListener() {
            @Override public void onClick(View v) { toggle(contentBody, arrowAdd); }
        });
        contentBody = new LinearLayout(this);
        contentBody.setOrientation(LinearLayout.VERTICAL);
        box.addView(contentBody);
        buildMyCard();

        // ---------- 分组二：更多二维码服务 ----------
        arrowMore = addGroup(box, "更多二维码服务", new View.OnClickListener() {
            @Override public void onClick(View v) { toggle(moreBody, arrowMore); }
        });
        moreBody = new LinearLayout(this);
        moreBody.setOrientation(LinearLayout.VERTICAL);
        box.addView(moreBody);
        buildMore();

        // ---------- 分组三：面对面 ----------
        arrowFace = addGroup(box, "面对面", new View.OnClickListener() {
            @Override public void onClick(View v) { toggle(faceBody, arrowFace); }
        });
        faceBody = new LinearLayout(this);
        faceBody.setOrientation(LinearLayout.VERTICAL);
        faceBody.setVisibility(View.GONE);
        box.addView(faceBody);
        buildFace();

        // ---------- 底部三操作（QQ 式：分享 / 扫一扫 / 换风格） ----------
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
        alp.topMargin = UiKit.dp(this, 18);
        actions.addView(actionItem(Icons.SHARE, "分享", new View.OnClickListener() {
            @Override public void onClick(View v) { shareContent(); }
        }), itemLp());
        actions.addView(actionItem(Icons.SCAN, "扫一扫", new View.OnClickListener() {
            @Override public void onClick(View v) { openScan(false); }
        }), itemLp());
        actions.addView(actionItem(Icons.GLASS, "换风格", new View.OnClickListener() {
            @Override public void onClick(View v) { setStyle((qrStyle + 1) % STYLE_COUNT); }
        }), itemLp());
        box.addView(actions, alp);

        LinearLayout note = UiKit.card(this);
        note.addView(UiKit.text(this,
                "· 二维码本体为 ZXing 标准码（UTF-8 / M 级纠错 / 4 模块静区 / 纯黑白），换风格只改卡框装饰\n"
              + "· 微信/浏览器扫出中文可读文本属正常；执行加好友/入群请用本 App「扫一扫」\n"
              + "· 生成后自动做标准解码器往返校验，保存为 PNG 无损原图；付款码不联网、不结算",
                11, UiKit.TEXT_SUB));
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
        nlp.topMargin = UiKit.dp(this, 14);
        box.addView(note, nlp);

        show("加好友码", QRIntent.readableAdd(account, ProfileStore.displayName(this, account)));
    }

    // ---------- 微信式可折叠分组标题 ----------
    private TextView addGroup(LinearLayout box, String label, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(UiKit.dp(this, 6), UiKit.dp(this, 16), UiKit.dp(this, 6), UiKit.dp(this, 8));
        TextView t = UiKit.text(this, label, 14, UiKit.accent(this));
        t.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView arrow = UiKit.text(this, "⌃", 16, UiKit.TEXT_MUTED);
        row.addView(arrow);
        row.setOnClickListener(click);
        UiKit.press(row);
        box.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return arrow;
    }

    private void toggle(LinearLayout body, TextView arrow) {
        boolean show = body.getVisibility() != View.VISIBLE;
        body.setVisibility(show ? View.VISIBLE : View.GONE);
        arrow.setText(show ? "⌃" : "⌄");
    }

    private LinearLayout.LayoutParams itemLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.leftMargin = UiKit.dp(this, 4); lp.rightMargin = UiKit.dp(this, 4);
        return lp;
    }

    /** QQ 式底部操作：矢量图标在上、文字在下 */
    private LinearLayout actionItem(String icon, String label, View.OnClickListener click) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER_HORIZONTAL);
        l.setBackground(UiKit.round(STYLE_CARD_BG[qrStyle], 14, this));
        l.setPadding(UiKit.dp(this, 8), UiKit.dp(this, 14), UiKit.dp(this, 8), UiKit.dp(this, 12));
        ImageView iv = Icons.view(this, Icons.has(icon) ? icon : Icons.QR, 22, STYLE_FRAME[qrStyle]);
        l.addView(iv);
        TextView t = UiKit.text(this, label, 12, UiKit.TEXT_SUB);
        t.setPadding(0, UiKit.dp(this, 6), 0, 0);
        l.addView(t);
        l.setTag("qr_action");
        l.setContentDescription(Icons.has(icon) ? icon : Icons.QR);
        l.setOnClickListener(click);
        UiKit.press(l);
        return l;
    }

    /** 微信「添加我为朋友」白卡 + QQ 头像/名字/账号头 */
    private void buildMyCard() {
        whiteCard = new LinearLayout(this);
        whiteCard.setOrientation(LinearLayout.VERTICAL);
        whiteCard.setGravity(Gravity.CENTER_HORIZONTAL);
        whiteCard.setBackground(UiKit.round(0xFFFFFFFF, 18, this));
        whiteCard.setPadding(UiKit.dp(this, 18), UiKit.dp(this, 18), UiKit.dp(this, 18), UiKit.dp(this, 16));
        // 1.0.41：玻璃叠层已删除，白卡保持纯白不透明底以确保黑白对比度

        LinearLayout idRow = new LinearLayout(this);
        idRow.setOrientation(LinearLayout.HORIZONTAL);
        idRow.setGravity(Gravity.CENTER_VERTICAL);
        idRow.setPadding(0, 0, 0, UiKit.dp(this, 14));
        ImageView avatar = new ImageView(this);
        int av = UiKit.dp(this, 46);
        Bitmap ab = null;
        try {
            ProfileStore.Profile pr = ProfileStore.get(this, account);
            if (pr != null) ab = ProfileStore.avatarBitmap(pr.avatar, av * 2);
        } catch (Throwable ignored) {}
        if (ab != null) com.yuegchat.app.core.BitmapGuard.set(avatar, ab);
        else avatar.setImageDrawable(com.yuegchat.app.core.BitmapGuard.drawable(getResources(),
                Icons.bitmap(Icons.PROFILE, 0xFF2A3550, av)));
        GradientDrawable ring = UiKit.stroke(STYLE_FRAME[qrStyle], 2, 23, this);
        avatar.setBackground(ring);
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        idRow.addView(avatar, new LinearLayout.LayoutParams(av, av));
        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        names.setPadding(UiKit.dp(this, 12), 0, 0, 0);
        TextView name = UiKit.text(this, ProfileStore.displayName(this, account), 16, 0xFF101828);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        names.addView(name);
        TextView acc = UiKit.text(this, "账号 " + shortAccount(account), 11, 0xFF7A8499);
        acc.setSingleLine(true);
        acc.setPadding(0, UiKit.dp(this, 3), 0, 0);
        names.addView(acc);
        idRow.addView(names, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView hint = UiKit.text(this, "扫一扫\n加我为好友", 11, 0xFF5A6478);
        hint.setGravity(Gravity.END);
        idRow.addView(hint);
        whiteCard.addView(idRow, new LinearLayout.LayoutParams(-1, -2));

        qrSlot = new LinearLayout(this);
        qrSlot.setOrientation(LinearLayout.VERTICAL);
        qrSlot.setGravity(Gravity.CENTER_HORIZONTAL);
        whiteCard.addView(qrSlot, new LinearLayout.LayoutParams(-1, -2));

        TextView tip = UiKit.text(this, "扫二维码，添加我为朋友。", 12, 0xFF8A93A6);
        tip.setGravity(Gravity.CENTER_HORIZONTAL);
        tip.setPadding(0, UiKit.dp(this, 14), 0, 0);
        whiteCard.addView(tip);

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.topMargin = UiKit.dp(this, 12);
        btns.addView(cardTextBtn("换个样式", new View.OnClickListener() {
            @Override public void onClick(View v) { setStyle((qrStyle + 1) % STYLE_COUNT); }
        }));
        btns.addView(cardTextBtn("保存图片", new View.OnClickListener() {
            @Override public void onClick(View v) { saveQr(); }
        }));
        whiteCard.addView(btns, blp);

        contentBody.addView(whiteCard, new LinearLayout.LayoutParams(-1, -2));

        // 白卡下方的状态/内容摘要（暗色区，跟随主题）
        verifyView = UiKit.text(this, "", 11, UiKit.SUCCESS);
        verifyView.setPadding(UiKit.dp(this, 4), UiKit.dp(this, 10), 0, 0);
        contentBody.addView(verifyView);
        caption = UiKit.text(this, "", 13, UiKit.TEXT);
        caption.setSingleLine(true);
        caption.setEllipsize(TextUtils.TruncateAt.END);
        caption.setPadding(UiKit.dp(this, 4), UiKit.dp(this, 6), 0, 0);
        contentBody.addView(caption);
        styleName = UiKit.text(this, "", 11, UiKit.accent(this));
        styleName.setPadding(UiKit.dp(this, 4), UiKit.dp(this, 2), 0, 0);
        contentBody.addView(styleName);
        contentView = UiKit.text(this, "", 11, UiKit.TEXT_MUTED);
        contentView.setMaxLines(2);
        contentView.setEllipsize(TextUtils.TruncateAt.END);
        contentView.setTextIsSelectable(true);
        contentView.setPadding(UiKit.dp(this, 4), UiKit.dp(this, 6), 0, 0);
        contentBody.addView(contentView);
    }

    private TextView cardTextBtn(String label, View.OnClickListener click) {
        TextView t = UiKit.text(this, label, 13, 0xFF2A6BE0);
        t.setGravity(Gravity.CENTER);
        t.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 8), UiKit.dp(this, 20), UiKit.dp(this, 8));
        t.setOnClickListener(click);
        UiKit.press(t);
        return t;
    }

    /** 更多二维码服务：chip 网格 + 扫码入口行 */
    private void buildMore() {
        final String login = "YUEGCHAT:" + account + ":" + System.currentTimeMillis();
        final String invite = "yuegchat://add?account=" + account;
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        chipRow(grid,
                chip("扫码登录码", new View.OnClickListener() {
                    @Override public void onClick(View v) { show("扫码登录码", login); } }),
                chip("邀请码", new View.OnClickListener() {
                    @Override public void onClick(View v) { show("邀请码", invite); } }));
        chipRow(grid,
                chip("群邀请码", new View.OnClickListener() {
                    @Override public void onClick(View v) { showGroupInvite(); } }),
                chip("付款码", new View.OnClickListener() {
                    @Override public void onClick(View v) { UiKit.go(QRCenterActivity.this, PayCodeActivity.class); } }));
        chipRow(grid,
                chip("自定义文本", new View.OnClickListener() {
                    @Override public void onClick(View v) { askCustom(); } }),
                chip("加密会话密钥", new View.OnClickListener() {
                    @Override public void onClick(View v) { UiKit.go(QRCenterActivity.this, SecureCallActivity.class); } }));
        moreBody.addView(grid);
        moreBody.addView(UiKit.iconRow(this, "从相册识别二维码", "选择图片用内置解码器识别", "打开",
                new View.OnClickListener() { @Override public void onClick(View v) { openScan(true); } }));
        moreBody.addView(UiKit.iconRow(this, "扫码登录页", "在其他设备展示登录码", "打开",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    UiKit.go(QRCenterActivity.this, QRLoginActivity.class);
                } }));
    }

    /** 面对面分组：映射到已有收付款 / 文件传输页面 */
    private void buildFace() {
        faceBody.addView(UiKit.iconRow(this, "面对面收照片和文件", "扫二维码后在本机收发文件", "打开",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    UiKit.go(QRCenterActivity.this, FileTransferActivity.class);
                } }));
        faceBody.addView(UiKit.iconRow(this, "面对面收款", "生成离线收款信息码（不结算）", "打开",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    UiKit.go(QRCenterActivity.this, PayCodeActivity.class);
                } }));
    }

    private TextView chip(String label, View.OnClickListener click) {
        TextView t = UiKit.text(this, label, 12, UiKit.accent(this));
        t.setBackground(UiKit.stroke(STYLE_FRAME[qrStyle], 1, 11, this));
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setPadding(UiKit.dp(this, 8), UiKit.dp(this, 10), UiKit.dp(this, 8), UiKit.dp(this, 10));
        t.setTag("qr_chip");
        t.setOnClickListener(click);
        UiKit.press(t);
        return t;
    }

    private void chipRow(LinearLayout grid, TextView a, TextView b) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.rightMargin = UiKit.dp(this, 4);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, -2, 1f);
        lp2.leftMargin = UiKit.dp(this, 4);
        r.addView(a, lp); r.addView(b, lp2);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.topMargin = UiKit.dp(this, 8);
        grid.addView(r, rlp);
    }

    /** 换风格：只改卡框描边/底色/图标/按钮色，二维码像素保持标准纯黑白 */
    private void setStyle(int s) {
        qrStyle = ((s % STYLE_COUNT) + STYLE_COUNT) % STYLE_COUNT;
        UiKit.prefs(this).edit().putInt("qr_style", qrStyle).apply();
        int frame = STYLE_FRAME[qrStyle];
        try { whiteCard.setBackground(UiKit.round(0xFFFFFFFF, 18, this)); } catch (Throwable ignored) {}
        // 头像环 / chip 描边 / 底部操作块跟随新风格
        try {
            View idRow = whiteCard.getChildAt(0);
            if (idRow instanceof LinearLayout && ((LinearLayout) idRow).getChildCount() > 0)
                ((LinearLayout) idRow).getChildAt(0).setBackground(UiKit.stroke(frame, 2, 23, this));
        } catch (Throwable ignored) {}
        try { applyChipTints(moreBody, frame); } catch (Throwable ignored) {}
        try { applyActionTints(frame); } catch (Throwable ignored) {}
        styleName.setText("当前风格 · " + STYLE_NAMES[qrStyle]);
        UiKit.toast(this, "已切换「" + STYLE_NAMES[qrStyle] + "」（二维码本体不变，仍可扫）");
    }

    private void applyChipTints(View v, int frame) {
        if (v instanceof TextView && "qr_chip".equals(v.getTag())) {
            ((TextView) v).setBackground(UiKit.stroke(frame, 1, 11, this));
        }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) applyChipTints(g.getChildAt(i), frame);
        }
    }

    private void applyActionTints(int frame) {
        View root = getWindow() != null ? getWindow().getDecorView() : null;
        if (root == null) return;
        tintActionBlocks(root, frame);
    }

    private void tintActionBlocks(View v, int frame) {
        if (v instanceof LinearLayout && "qr_action".equals(v.getTag())) {
            LinearLayout l = (LinearLayout) v;
            if (l.getChildCount() == 2 && l.getChildAt(0) instanceof ImageView) {
                try {
                    CharSequence ic = l.getContentDescription();
                    ((ImageView) l.getChildAt(0)).setImageDrawable(
                            com.yuegchat.app.core.BitmapGuard.drawable(getResources(),
                                    Icons.bitmap(ic == null ? Icons.QR : ic.toString(),
                                            frame, UiKit.dp(this, 22))));
                } catch (Throwable ignored) {}
                try { l.setBackground(UiKit.round(STYLE_CARD_BG[qrStyle], 14, this)); } catch (Throwable ignored) {}
            }
        }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) tintActionBlocks(g.getChildAt(i), frame);
        }
    }

    private String shortAccount(String a) {
        if (a == null) return "";
        return a.length() > 12 ? a.substring(0, 12) + "…" : a;
    }

    private void openScan(boolean gallery) {
        // 1.0.33：不再先跳「启动扫码」中转页
        if (!gallery) {
            Router.start(this, new android.content.Intent(this,
                    com.yuegchat.app.activities.CameraScanActivity.class));
            return;
        }
        try {
            android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_GET_CONTENT);
            i.setType("image/*");
            startActivityForResult(android.content.Intent.createChooser(i, "选择二维码图片"), 9101);
        } catch (Throwable t) { UiKit.toast(this, "无法打开相册"); }
    }

    /** 相册识别结果：本页内解码并统一交给 QRIntent，不再整页跳转 */
    @Override protected void onActivityResult(int req, int res, android.content.Intent data) {
        super.onActivityResult(req, res, data);
        if (req != 9101 || res != RESULT_OK || data == null || data.getData() == null) return;
        try {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            java.io.InputStream probe = getContentResolver().openInputStream(data.getData());
            android.graphics.BitmapFactory.decodeStream(probe, null, o);
            if (probe != null) probe.close();
            int sample = 1;
            while (o.outWidth / sample > 1600 || o.outHeight / sample > 1600) sample *= 2;
            android.graphics.BitmapFactory.Options o2 = new android.graphics.BitmapFactory.Options();
            o2.inSampleSize = sample;
            java.io.InputStream in = getContentResolver().openInputStream(data.getData());
            android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeStream(in, null, o2);
            if (in != null) in.close();
            String out = bmp == null ? null : QRCodeGenerator.decode(bmp);
            if (bmp != null) bmp.recycle();
            if (out == null || out.isEmpty()) UiKit.toast(this, "图片里没有识别到二维码");
            else show("相册识别结果", out);
        } catch (Throwable t) { UiKit.toast(this, "读取图片失败"); }
    }

    private void shareContent() {
        try {
            android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(android.content.Intent.EXTRA_TEXT, currentContent);
            i.putExtra(android.content.Intent.EXTRA_SUBJECT, "YUegChat " + currentTitle);
            Router.start(this, android.content.Intent.createChooser(i, "分享二维码内容"));
        } catch (Throwable t) { UiKit.toast(this, "分享失败，可用「保存图片」后从相册分享"); }
    }

    /** 保存当前二维码到系统相册：PNG 无损 */
    private void saveQr() {
        try {
            Bitmap bmp = QRCodeGenerator.generateQRCode(currentContent,
                    (int) (getResources().getDisplayMetrics().widthPixels * 0.72));
            if (bmp == null) { UiKit.toast(this, "二维码生成失败，无法保存"); return; }
            String fn = "YUegChat_QR_" + System.currentTimeMillis() + ".png";
            android.content.ContentValues cv = new android.content.ContentValues();
            cv.put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, fn);
            cv.put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png");
            if (android.os.Build.VERSION.SDK_INT >= 29)
                cv.put(android.provider.MediaStore.Images.Media.RELATIVE_PATH,
                        android.os.Environment.DIRECTORY_PICTURES + "/YUegChat");
            android.net.Uri uri = getContentResolver().insert(
                    android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
            if (uri == null) { UiKit.toast(this, "保存失败：无法创建相册条目"); return; }
            java.io.OutputStream os = getContentResolver().openOutputStream(uri);
            if (os == null) { UiKit.toast(this, "保存失败：无法写入"); return; }
            bmp.compress(Bitmap.CompressFormat.PNG, 100, os);
            os.flush(); os.close();
            UiKit.toast(this, "已保存 PNG 无损原图到相册/Pictures/YUegChat");
        } catch (Throwable t) { UiKit.toast(this, "保存失败：" + t.getClass().getSimpleName()); }
    }

    private void showGroupInvite() {
        try {
            android.database.Cursor c = DataHub.get(this).groups();
            String gid = "";
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex("group_id");
                if (i < 0) i = c.getColumnIndex("gid");
                if (i >= 0) gid = c.getString(i);
                c.close();
            }
            if (gid == null || gid.isEmpty()) {
                UiKit.toast(this, "本机还没有群，请先在消息页创建本地群聊");
                return;
            }
            show("群邀请码", QRIntent.readableGroup(gid));
        } catch (Throwable t) { UiKit.toast(this, "读取群列表失败"); }
    }

    /** 只换二维码图像与状态，不重建整张卡片（避免点类型时白卡闪一下） */
    private void show(String title, String content) {
        currentContent = content;
        currentTitle = title;
        if (qrSlot == null) return;
        qrSlot.removeAllViews();
        try {
            int size = (int) (getResources().getDisplayMetrics().widthPixels * 0.58);
            Bitmap bmp = QRCodeGenerator.generateQRCode(content, size);
            if (bmp == null) throw new IllegalStateException("编码器返回空");
            String back = QRCodeGenerator.decode(bmp);
            boolean ok = content.equals(back);
            verifyView.setText(ok ? "✔ 标准解码器校验通过 · 任意扫码器可识别"
                    : "⚠ 内容过长或过密，建议缩短后重试");
            verifyView.setTextColor(ok ? UiKit.SUCCESS : UiKit.DANGER);
            ImageView iv = new ImageView(this);
            com.yuegchat.app.core.BitmapGuard.set(iv, bmp);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            qrSlot.addView(iv, new LinearLayout.LayoutParams(size, size));
        } catch (Throwable t) {
            verifyView.setText("✘ 二维码生成失败：" + t.getClass().getSimpleName());
            verifyView.setTextColor(UiKit.DANGER);
            qrSlot.addView(UiKit.text(this, "生成失败：" + t, 12, UiKit.DANGER));
        }
        caption.setText(title + " · " + ProfileStore.displayName(this, account));
        styleName.setText("当前风格 · " + STYLE_NAMES[qrStyle]);
        contentView.setText(content);
    }

    private void askCustom() {
        final EditText e = new EditText(this);
        e.setHint("输入要编码的文字");
        e.setInputType(InputType.TYPE_CLASS_TEXT);
        e.setTextColor(UiKit.TEXT);
        e.setHintTextColor(UiKit.TEXT_MUTED);
        e.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 16), UiKit.dp(this, 20), 0);
        new CyberBuilder(this).setTitle("自定义文本码").setView(e)
                .setPositiveButton("生成", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        String s = e.getText().toString().trim();
                        if (s.isEmpty()) { UiKit.toast(QRCenterActivity.this, "内容不能为空"); return; }
                        show("自定义文本码", s);
                    }
                }).setNegativeButton("取消", null).show();
    }
}
