package com.tungsten.fcl.ui.main.hex;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.Toast;

import com.tungsten.fcl.R;

/**
 * 「支持 HCL」弹窗：微信赞助码 + QQ 好友码。
 *
 * <p>纯展示型弹窗，不发起任何支付行为；赞助完全自愿。
 * QQ 号可一键复制。</p>
 */
public class HexSupportDialog extends Dialog {

    /** 作者 QQ（同时显示在首页入口上） */
    public static final String QQ_NUMBER = "1767544328";

    /** 在线赞助页 */
    public static final String DONATE_SITE = "https://huijui123neo.github.io/donate-site/";

    private final Context context;

    public HexSupportDialog(Context context) {
        super(context);
        this.context = context;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setContentView(R.layout.dialog_hex_support);
        setCanceledOnTouchOutside(true);

        Window window = getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            WindowManager.LayoutParams params = window.getAttributes();
            params.width = (int) (context.getResources().getDisplayMetrics().widthPixels * 0.92f);
            params.height = WindowManager.LayoutParams.WRAP_CONTENT;
            params.gravity = Gravity.CENTER;
            window.setAttributes(params);
        }

        View donate = findViewById(R.id.support_donate_site);
        if (donate != null) {
            donate.setOnClickListener(v -> openDonateSite());
        }
        View copy = findViewById(R.id.support_copy_qq);
        View close = findViewById(R.id.support_close);
        if (copy != null) {
            copy.setOnClickListener(v -> copyQq());
        }
        if (close != null) {
            close.setOnClickListener(v -> dismiss());
        }
        // 点二维码也能复制 QQ，方便直接搜号加好友
        View qq = findViewById(R.id.support_qq);
        if (qq != null) {
            qq.setOnClickListener(v -> copyQq());
        }
    }

    private void openDonateSite() {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(DONATE_SITE));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        } catch (Throwable t) {
            Toast.makeText(context, "没有可用的浏览器，请手动访问：" + DONATE_SITE, Toast.LENGTH_LONG).show();
        }
    }

    private void copyQq() {
        try {
            ClipboardManager manager = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (manager != null) {
                manager.setPrimaryClip(ClipData.newPlainText("HCL QQ", QQ_NUMBER));
            }
            Toast.makeText(context, "QQ 号已复制：" + QQ_NUMBER, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
            Toast.makeText(context, "复制失败，请手输 QQ：" + QQ_NUMBER, Toast.LENGTH_SHORT).show();
        }
    }

    public static void show(Context context) {
        new HexSupportDialog(context).show();
    }
}
