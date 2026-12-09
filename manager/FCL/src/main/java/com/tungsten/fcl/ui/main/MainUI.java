package com.tungsten.fcl.ui.main;

import android.app.Activity;
import android.content.Context;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.appcompat.widget.LinearLayoutCompat;

import com.mio.skin.AnimationDialog;
import com.mio.skin.SkinRenderer;
import com.mio.skin.SkinTextureLoader;
import com.mio.skin.SkinViewer;

import static com.mio.skin.SkinAnimationsKt.restoreSkinSettings;
import static com.mio.skin.SkinAnimationsKt.saveSkinSettings;
import com.tungsten.fcl.R;
import com.tungsten.fcl.setting.Accounts;
import com.tungsten.fcl.ui.main.hex.HexHomePanel;
import com.tungsten.fcl.ui.main.hex.HexPerfMode;
import com.tungsten.fclcore.auth.Account;
import com.tungsten.fclcore.fakefx.beans.InvalidationListener;
import com.tungsten.fclcore.task.Schedulers;
import com.tungsten.fcllibrary.component.dialog.FCLAlertDialog;
import com.tungsten.fcllibrary.component.theme.ThemeEngine;
import com.tungsten.fcllibrary.component.ui.FCLCommonUI;
import com.tungsten.fcllibrary.component.view.FCLButton;
import com.tungsten.fcllibrary.component.view.FCLTextView;

public class MainUI extends FCLCommonUI implements View.OnClickListener {


    private LinearLayoutCompat announcementContainer;
    private LinearLayoutCompat announcementLayout;
    private FCLTextView title;
    private FCLTextView announcementView;
    private FCLTextView date;
    private FCLButton hide;
    private Announcement announcement = null;

    /** 皮肤模型预览视图（public 供引导遮罩以它为高亮目标） */
    public SkinViewer skinViewer;
    private SkinRenderer renderer;
    private SkinTextureLoader skinLoader;
    private HexHomePanel homePanel;
    private boolean foreground;
    private final Runnable announcementThemeListener = () -> {
        if (announcementLayout != null && announcementLayout.getBackground() != null) {
            announcementLayout.getBackground().setTint(ThemeEngine.getInstance().getTheme().getColor());
        }
    };

    /** 选中账户变化时重载皮肤（attach 时注册、detach 时注销） */
    private final InvalidationListener accountListener = o ->
            Schedulers.androidUIThread().execute(this::loadSelectedSkin);

    public MainUI(Context context, int id) {
        super(context, id);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        announcementContainer = findViewById(R.id.announcement_container);
        announcementLayout = findViewById(R.id.announcement_layout);
        title = findViewById(R.id.title);
        announcementView = findViewById(R.id.announcement);
        date = findViewById(R.id.date);
        hide = findViewById(R.id.hide);
        hide.setOnClickListener(this);

        skinViewer = findViewById(R.id.skin_viewer);
        renderer = new SkinRenderer(getContext());
        skinViewer.setRenderer(renderer, 5f);
        skinLoader = new SkinTextureLoader(renderer);
        // 恢复上次选择的动画与 3D 皮肤层开关
        restoreSkinSettings(getContext(), renderer);
        // 双指点击模型弹出皮肤模型设置窗口
        skinViewer.setOnTwoFingerTap(() -> {
            Context context = getContext();
            if (context instanceof Activity && !((Activity) context).isDestroyed() && !((Activity) context).isFinishing()) {
                new AnimationDialog(context, renderer.getAnimation(), renderer.getOverlayEnabled(), animation -> {
                    renderer.playAnimation(animation);
                    saveSkinSettings(context, renderer);
                }, enabled -> {
                    renderer.setOverlayEnabled(enabled);
                    saveSkinSettings(context, renderer);
                }).show();
            }
        });
        // 社区版不拉官方公告，首页交给 HexHomePanel 仪表盘
        homePanel = new HexHomePanel(this);
        homePanel.bind();
        getContentView().addOnLayoutChangeListener((view, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) -> updateSkinPreview());

        // 皮肤渲染随页面挂载/回收恢复与暂停（替代原 onStart/onStop 生命周期）
        getContentView().addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(@NonNull View v) {
                if (announcementLayout != null) {
                    ThemeEngine.getInstance().registerEvent(announcementLayout, announcementThemeListener);
                }
                if (skinViewer != null) {
                    ThemeEngine.getInstance().registerEvent(skinViewer, MainUI.this::updateSkinPreview);
                }
                if (skinLoader != null) {
                    // detach 期间选中的账户可能已切换（监听已注销），重新对齐一次
                    Accounts.selectedAccountProperty().addListener(accountListener);
                    loadSelectedSkin();
                }
            }

            @Override
            public void onViewDetachedFromWindow(@NonNull View v) {
                if (announcementLayout != null) {
                    ThemeEngine.getInstance().unregisterEvent(announcementLayout);
                }
                Accounts.selectedAccountProperty().removeListener(accountListener);
                if (skinLoader != null) {
                    skinLoader.release();
                }
                if (skinViewer != null) {
                    ThemeEngine.getInstance().unregisterEvent(skinViewer);
                    skinViewer.onPause();
                    skinViewer.setVisibility(View.GONE);
                }
            }
        });
    }

    @Override
    public void onPause() {
        super.onPause();
        foreground = false;
        if (skinLoader != null) skinLoader.release();
        if (skinViewer != null) {
            skinViewer.onPause();
            skinViewer.setVisibility(View.GONE);
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        foreground = true;
        loadSelectedSkin();
        refreshPreview();
    }

    public void refreshPreview() {
        if (homePanel != null) homePanel.refresh();
        updateSkinPreview();
    }

    private void loadSelectedSkin() {
        if (skinLoader != null && foreground && getContentView().isAttachedToWindow()) {
            skinLoader.load(Accounts.getSelectedAccount(), false);
        }
    }

    /** Leave room for readable actions on narrow windows and when accessibility fonts are large. */
    private void updateSkinPreview() {
        if (skinViewer == null) return;
        float density = getContext().getResources().getDisplayMetrics().density;
        boolean roomy = getContentView().getWidth() / density >= 600
                && getContext().getResources().getConfiguration().fontScale <= 1.25f;
        boolean show = foreground && isShowing() && roomy && !HexPerfMode.isLightMode(getContext())
                && !ThemeEngine.getInstance().getTheme().isCloseSkinModel();
        if (show) {
            if (skinViewer.getVisibility() != View.VISIBLE) {
                skinViewer.setVisibility(View.VISIBLE);
                skinViewer.onResume();
            }
        } else if (skinViewer.getVisibility() != View.GONE) {
            skinViewer.onPause();
            skinViewer.setVisibility(View.GONE);
        }
    }


    private void hideAnnouncement() {
        announcementContainer.setVisibility(View.GONE);
        if (announcement != null) {
            announcement.hide(getContext());
        }
    }

    public void refreshSkin(Account account) {
        Schedulers.androidUIThread().execute(() -> {
            if (skinLoader != null && foreground && getContentView().isAttachedToWindow()) {
                skinLoader.load(account, true);
            }
        });
    }

    @Override
    public void onClick(View view) {
        if (view == hide) {
            if (announcement != null && announcement.isSignificant()) {
                FCLAlertDialog.Builder builder = new FCLAlertDialog.Builder(getContext());
                builder.setAlertLevel(FCLAlertDialog.AlertLevel.ALERT);
                builder.setCancelable(false);
                builder.setMessage(getContext().getString(R.string.announcement_significant));
                builder.setPositiveButton(this::hideAnnouncement);
                builder.setNegativeButton(null);
                builder.create().show();
            } else {
                hideAnnouncement();
            }
        }
    }
}
