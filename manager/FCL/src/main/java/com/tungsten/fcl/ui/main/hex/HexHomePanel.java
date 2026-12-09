package com.tungsten.fcl.ui.main.hex;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.TextView;
import android.widget.LinearLayout;
import android.widget.Toast;

import com.mio.data.Renderer;
import com.mio.manager.RendererManager;
import com.tungsten.fcl.R;
import com.tungsten.fcl.BuildConfig;
import com.tungsten.fcl.activity.MainActivity;
import com.tungsten.fcl.game.FCLGameRepository;
import com.tungsten.fcl.setting.Profile;
import com.tungsten.fcl.setting.Profiles;
import com.tungsten.fcl.setting.VersionSetting;
import com.tungsten.fcl.ui.UIManager;
import com.tungsten.fcl.ui.main.MainUI;
import com.tungsten.fcl.ui.version.Versions;
import com.tungsten.fclcore.util.Logging;
import com.tungsten.fclcore.util.StringUtils;
import com.tungsten.fcllibrary.component.dialog.FCLAlertDialog;
import com.tungsten.fcllibrary.component.theme.ThemeEngine;

import java.util.logging.Level;

/** HCL Pro home workspace: real instance state, safe launch and reversible renderer plans. */
public class HexHomePanel {
    private static final String[] RENDERER_IDS = {
            Renderer.ID_NGGL4ES, Renderer.ID_MOBILEGLUES, Renderer.ID_ZINK
    };
    private static final int[] PRESET_NAMES = {
            R.string.hcl_home_smooth, R.string.hcl_home_balance, R.string.hcl_home_ultra
    };

    private final MainUI ui;
    private final Context context;
    private View root;
    private Context paletteContext;
    private TextView brand;
    private TextView tagline;
    private View statsCard;
    private TextView statVersion;
    private TextView statRenderer;
    private TextView statMemory;
    private TextView statJava;
    private TextView profileLabel;
    private TextView statusLabel;
    private TextView deviceMemory;
    private TextView launchButton;
    private TextView versionsButton;
    private TextView presetLabel;
    private View presetRow;
    private TextView presetSmooth;
    private TextView presetBalance;
    private TextView presetUltra;
    private TextView multiplayerButton;
    private TextView lightModeButton;
    private TextView healthButton;
    private TextView toolboxButton;
    private TextView supportButton;
    private TextView tip;
    private Profile observedProfile;
    private boolean listening;
    private boolean entered;
    private long lastLaunchAt;
    private int currentPreset = -1;
    private final Runnable refreshTask = this::refresh;
    private final Runnable versionListener = this::scheduleRefresh;
    private final Runnable profileChangeTask = () -> {
        if (listening) {
            observeSelectedProfile();
            refresh();
        }
    };
    private final Runnable profileListener = () -> {
        if (root != null) {
            root.removeCallbacks(profileChangeTask);
            root.post(profileChangeTask);
        }
    };

    public HexHomePanel(MainUI ui) {
        this.ui = ui;
        context = ui.getContext();
    }

    public void bind() {
        root = ui.getContentView();
        if (root == null) return;
        brand = root.findViewById(R.id.hex_brand);
        tagline = root.findViewById(R.id.hex_tagline);
        statsCard = root.findViewById(R.id.hex_stats_card);
        statVersion = root.findViewById(R.id.hex_stat_version);
        statRenderer = root.findViewById(R.id.hex_stat_renderer);
        statMemory = root.findViewById(R.id.hex_stat_memory);
        statJava = root.findViewById(R.id.hex_stat_java);
        profileLabel = root.findViewById(R.id.hcl_home_profile);
        statusLabel = root.findViewById(R.id.hcl_home_status);
        deviceMemory = root.findViewById(R.id.hcl_home_device_memory);
        launchButton = root.findViewById(R.id.hcl_home_launch);
        versionsButton = root.findViewById(R.id.hcl_home_versions);
        presetLabel = root.findViewById(R.id.hex_preset_label);
        presetRow = root.findViewById(R.id.hex_preset_row);
        presetSmooth = root.findViewById(R.id.hex_preset_smooth);
        presetBalance = root.findViewById(R.id.hex_preset_balance);
        presetUltra = root.findViewById(R.id.hex_preset_ultra);
        multiplayerButton = root.findViewById(R.id.hex_mp_btn);
        lightModeButton = root.findViewById(R.id.hex_light_mode);
        healthButton = root.findViewById(R.id.hex_health_btn);
        toolboxButton = root.findViewById(R.id.hex_toolbox_btn);
        supportButton = root.findViewById(R.id.hex_support_btn);
        tip = root.findViewById(R.id.hex_tip);
        TextView release = root.findViewById(R.id.hcl_home_release);
        release.setText("v" + BuildConfig.VERSION_NAME);
        release.setContentDescription(context.getString(R.string.hcl_home_release_description, BuildConfig.VERSION_NAME));
        TextView diagnostics = root.findViewById(R.id.hex_diagnostics_btn);
        TextView gamePerformance = root.findViewById(R.id.hcl_game_performance);
        action(gamePerformance, () ->
                openTool(() -> com.huijui.hcl.launch.GamePerformanceDialog.show(context)));
        action(diagnostics, () ->
                openTool(() -> new com.huijui.hcl.launch.LaunchDiagnosticsDialog(context).show()));
        if (statVersion == null || launchButton == null) return;

        action(launchButton, this::launchSelected);
        action(versionsButton, () -> openPage(7));
        action(presetSmooth, () -> confirmPreset(0));
        action(presetBalance, () -> confirmPreset(1));
        action(presetUltra, () -> confirmPreset(2));
        action(multiplayerButton, this::openMultiplayerHall);
        action(lightModeButton, this::toggleLightMode);
        action(healthButton, () -> openTool(() -> HexHealthDialog.show(context)));
        action(toolboxButton, () -> openTool(() -> HexToolboxDialog.show(context)));
        action(supportButton, () -> openTool(() -> HexSupportDialog.show(context)));
        root.findViewById(R.id.hex_home).addOnLayoutChangeListener((view, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) -> adaptActionRows());
        // No perpetual brand animation. One short entrance respects reduced-motion and light mode.
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View view) {
                startListening();
                refresh();
                if (!entered) {
                    entered = true;
                    playEnterAnimation();
                }
            }

            @Override
            public void onViewDetachedFromWindow(View view) {
                stopListening();
                for (View child : animatedViews()) {
                    if (child == null) continue;
                    child.animate().cancel();
                    child.setAlpha(1f);
                    child.setTranslationY(0f);
                }
            }
        });
        applyTheme();
        if (root.isAttachedToWindow()) startListening();
        refresh();
    }

    private void action(TextView view, Runnable action) {
        if (view == null) return;
        view.setOnClickListener(v -> {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
            action.run();
        });
    }

    private void startListening() {
        if (listening) return;
        listening = true;
        ThemeEngine.getInstance().registerEvent(root, this::applyTheme);
        Profiles.addSelectedProfileListener(profileListener);
        observeSelectedProfile();
    }

    private void observeSelectedProfile() {
        Profile selected = Profiles.getSelectedProfile();
        if (observedProfile == selected) return;
        if (observedProfile != null) observedProfile.removeSelectedVersionListener(versionListener);
        observedProfile = selected;
        if (observedProfile != null) observedProfile.addSelectedVersionListener(versionListener);
    }

    private void stopListening() {
        if (!listening) return;
        listening = false;
        ThemeEngine.getInstance().unregisterEvent(root);
        Profiles.removeSelectedProfileListener(profileListener);
        if (observedProfile != null) observedProfile.removeSelectedVersionListener(versionListener);
        observedProfile = null;
        root.removeCallbacks(refreshTask);
        root.removeCallbacks(profileChangeTask);
    }

    private void scheduleRefresh() {
        if (root == null || !root.isAttachedToWindow()) return;
        root.removeCallbacks(refreshTask);
        root.post(refreshTask);
    }

    private View[] animatedViews() {
        return new View[]{brand, tagline, statsCard, presetLabel, presetRow, multiplayerButton};
    }

    private void playEnterAnimation() {
        if (HexPerfMode.isLightMode(context) || !ValueAnimator.areAnimatorsEnabled()) return;
        View[] views = animatedViews();
        for (int i = 0; i < views.length; i++) {
            View view = views[i];
            if (view == null) continue;
            view.animate().cancel();
            view.setAlpha(0f);
            view.setTranslationY(8f * context.getResources().getDisplayMetrics().density);
            view.animate().alpha(1f).translationY(0f).setStartDelay(18L * i)
                    .setDuration(180L).setInterpolator(new DecelerateInterpolator()).start();
        }
    }

    /** Called on entry and from MainUI.onResume; no polling, disk scans or renderer work. */
    public void refresh() {
        if (root == null || statVersion == null) return;
        if (Looper.myLooper() != Looper.getMainLooper()) {
            scheduleRefresh();
            return;
        }
        refreshPerfModeLabel();
        Profile profile = Profiles.getSelectedProfile();
        String versionId = profile == null ? null : profile.getSelectedVersion();
        FCLGameRepository repository = profile == null ? null : profile.getRepository();
        boolean loaded = repository != null && repository.isLoaded();
        boolean selected = loaded && versionId != null && repository.hasVersion(versionId);
        profileLabel.setText(context.getString(R.string.hcl_home_profile,
                profile == null ? context.getString(R.string.hcl_home_unavailable) : profile.getName()));
        statVersion.setText(selected ? versionId : context.getString(loaded
                ? R.string.hcl_home_no_version : R.string.hcl_home_loading));
        statusLabel.setText(selected ? R.string.hcl_home_ready
                : loaded ? R.string.hcl_home_not_ready : R.string.hcl_home_loading_status);
        statusLabel.setSelected(selected);
        statusLabel.setTextColor(homeColor(selected ? R.color.hcl_home_success_text : R.color.hcl_home_secondary));
        launchButton.setEnabled(loaded);
        launchButton.setText(selected ? R.string.hcl_home_play : R.string.hcl_home_download);
        launchButton.setAlpha(loaded ? 1f : 0.5f);
        launchButton.setContentDescription(selected
                ? context.getString(R.string.hcl_home_play_description, versionId) : launchButton.getText());
        presetSmooth.setEnabled(selected);
        presetBalance.setEnabled(selected);
        presetUltra.setEnabled(selected);
        adaptActionRows();
        ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
        if (manager != null) manager.getMemoryInfo(memory);
        deviceMemory.setText(context.getString(R.string.hcl_home_device_memory,
                memory.totalMem / 1048576L, memory.availMem / 1048576L));
        if (!selected) {
            statRenderer.setText(context.getString(R.string.hcl_home_renderer, "—"));
            statMemory.setText(context.getString(R.string.hcl_home_memory, "—"));
            statJava.setText(context.getString(R.string.hcl_home_java, "—"));
            highlightPreset(-1);
            return;
        }
        try {
            VersionSetting setting = repository.getVersionSetting(versionId);
            String override = profile.getEffectiveRendererOverride(versionId);
            String rendererId = override != null ? override : setting.getRenderer();
            Renderer renderer = RendererManager.findRenderer(rendererId);
            String rendererName = renderer == null ? context.getString(R.string.hcl_home_unknown_renderer) : renderer.getName();
            String backend = com.huijui.hcl.core.render.RenderBackendPolicy.normalizePreference(setting.getGraphicsBackend());
            rendererName = context.getString(backend.equals("opengl") ? R.string.hcl_render_compatibility
                    : backend.equals("vulkan") ? R.string.hcl_render_vulkan : R.string.hcl_render_auto)
                    + " · " + rendererName;
            int scope = override != null ? R.string.hcl_home_override
                    : setting.isUsesGlobal() ? R.string.hcl_home_global : R.string.hcl_home_local;
            statRenderer.setText(context.getString(R.string.hcl_home_renderer, context.getString(scope, rendererName)));
            String allocation;
            boolean customHeap = setting.isAutoMemory() && StringUtils.tokenize(setting.getJavaArgs())
                    .stream().anyMatch(arg -> arg.startsWith("-Xmx"));
            if (customHeap) allocation = context.getString(R.string.hcl_home_custom_memory);
            else if (setting.isAutoMemory()) allocation = context.getString(R.string.hcl_home_auto_memory);
            else allocation = context.getString(R.string.hcl_home_fixed_memory, setting.getMaxMemory());
            statMemory.setText(context.getString(R.string.hcl_home_memory, allocation));
            statJava.setText(context.getString(R.string.hcl_home_java, setting.getJava()));
            int preset = backend.equals("opengl") ? 0 : backend.equals("vulkan") ? 2 : 1;
            highlightPreset(preset);
        } catch (RuntimeException e) {
            Logging.LOG.log(Level.WARNING, "HCL Pro: unable to read home instance", e);
            statRenderer.setText(context.getString(R.string.hcl_home_renderer,
                    context.getString(R.string.hcl_home_unavailable)));
            statMemory.setText(context.getString(R.string.hcl_home_memory, "—"));
            statJava.setText(context.getString(R.string.hcl_home_java, "—"));
            highlightPreset(-1);
        }
    }

    private void highlightPreset(int level) {
        currentPreset = level;
        TextView[] buttons = {presetSmooth, presetBalance, presetUltra};
        for (int i = 0; i < buttons.length; i++) {
            TextView button = buttons[i];
            if (button == null) continue;
            boolean selected = i == level;
            button.setSelected(selected);
            button.setBackground(homeDrawable(selected ? R.drawable.bg_hcl_home_selected : R.drawable.bg_hcl_home_action));
            button.setTextColor(selected ? 0xFFFFFFFF : homeColor(R.color.hcl_home_text));
            button.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            button.setContentDescription(selected
                    ? context.getString(R.string.hcl_home_selected_description, button.getText()) : button.getText());
            button.setAlpha(button.isEnabled() ? 1f : 0.5f);
        }
    }

    /** A per-instance backend plan retains a snapshot of all currently effective JVM/game settings. */
    private void confirmPreset(int level) {
        Profile profile = Profiles.getSelectedProfile();
        String versionId = profile == null ? null : profile.getSelectedVersion();
        if (versionId == null || !profile.getRepository().isLoaded()
                || !profile.getRepository().hasVersion(versionId)) {
            toast(R.string.hcl_home_select_first);
            return;
        }
        Renderer renderer = RendererManager.findRenderer(RENDERER_IDS[level]);
        if (renderer == null) {
            toast(R.string.hcl_home_renderer_missing);
            return;
        }
        new FCLAlertDialog.Builder(context)
                .setTitle(context.getString(R.string.hcl_home_apply_title, context.getString(PRESET_NAMES[level])))
                .setMessage(context.getString(R.string.hcl_home_apply_body, versionId, renderer.getName()))
                .setPositiveButton(context.getString(R.string.hcl_home_apply), () -> {
                    try {
                        if (!profile.getRepository().hasVersion(versionId)) {
                            toast(R.string.hcl_home_select_first);
                            return;
                        }
                        VersionSetting local = profile.getRepository().specializeRenderingSettings(versionId);
                        if (local == null) { toast(R.string.hcl_home_apply_failed); return; }
                        local.setGraphicsBackend(level == 0 ? "opengl" : level == 2 ? "vulkan" : "auto");
                        profile.getRepository().saveVersionSetting(versionId);
                        profile.setRendererOverride(versionId, RENDERER_IDS[level]);
                        refresh();
                        toast(R.string.hcl_home_applied);
                    } catch (RuntimeException e) {
                        Logging.LOG.log(Level.WARNING, "HCL Pro: unable to apply renderer plan", e);
                        toast(R.string.hcl_home_apply_failed);
                    }
                }).setNegativeButton(null).create().show();
    }

    private void launchSelected() {
        Profile profile = Profiles.getSelectedProfile();
        String versionId = profile == null ? null : profile.getSelectedVersion();
        if (versionId == null || !profile.getRepository().hasVersion(versionId)) {
            openPage(2);
            return;
        }
        if (!acceptLaunchClick()) return;
        try {
            Versions.launch(context, profile, versionId);
        } catch (RuntimeException e) {
            Logging.LOG.log(Level.WARNING, "HCL Pro: home launch failed", e);
            toast(R.string.hcl_home_launch_failed);
        }
    }

    private boolean acceptLaunchClick() {
        long now = SystemClock.elapsedRealtime();
        if (lastLaunchAt != 0 && now - lastLaunchAt < 1500L) return false;
        lastLaunchAt = now;
        return true;
    }

    private void toggleLightMode() {
        boolean target = !HexPerfMode.isLightMode(context);
        HexPerfMode.setLightMode(context, target);
        refreshPerfModeLabel();
        try {
            ui.refreshPreview();
            MainActivity activity = MainActivity.getInstance();
            if (activity != null) activity.setupLiveBackground();
        } catch (RuntimeException e) {
            Logging.LOG.log(Level.WARNING, "HCL Pro: applying visual mode", e);
        }
        toast(target ? R.string.hcl_home_light_enabled : R.string.hcl_home_light_disabled);
    }

    private void refreshPerfModeLabel() {
        if (lightModeButton == null) return;
        boolean on = HexPerfMode.isLightMode(context);
        lightModeButton.setText(on ? R.string.hcl_home_light_on : R.string.hcl_home_light_off);
        lightModeButton.setSelected(on);
        lightModeButton.setBackground(homeDrawable(on ? R.drawable.bg_hcl_home_selected : R.drawable.bg_hcl_home_action));
        lightModeButton.setTextColor(on ? 0xFFFFFFFF : homeColor(R.color.hcl_home_text));
        lightModeButton.setContentDescription(context.getString(on
                ? R.string.hcl_home_light_on_description : R.string.hcl_home_light_off_description));
    }

    /** ThemeEngine may change uiMode without reinflating this native View hierarchy. */
    private void applyTheme() {
        Configuration configuration = new Configuration(context.getResources().getConfiguration());
        configuration.uiMode = (configuration.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                | (ThemeEngine.isNightMode(context) ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
        paletteContext = context.createConfigurationContext(configuration);
        repaintHome(root.findViewById(R.id.hex_home));
        statusLabel.setBackground(homeDrawable(R.drawable.bg_hcl_home_badge));
        root.findViewById(R.id.hcl_home_release).setBackground(homeDrawable(R.drawable.bg_hcl_home_badge));
        refresh();
        adaptActionRows();
    }

    private int homeColor(int resource) {
        return (paletteContext == null ? context : paletteContext).getColor(resource);
    }

    private android.graphics.drawable.Drawable homeDrawable(int resource) {
        return (paletteContext == null ? context : paletteContext).getDrawable(resource);
    }

    private void repaintHome(View view) {
        Object tag = view.getTag();
        if ("home:workspace".equals(tag)) view.setBackground(homeDrawable(R.drawable.bg_hcl_home_workspace));
        if ("home:surface".equals(tag)) view.setBackground(homeDrawable(R.drawable.bg_hcl_home_surface));
        if ("home:divider".equals(tag)) view.setBackgroundColor(homeColor(R.color.hcl_home_border));
        if (view instanceof TextView) {
            TextView text = (TextView) view;
            text.setTextColor(homeColor("home:secondary".equals(tag) ? R.color.hcl_home_secondary
                    : "home:accent".equals(tag) ? R.color.hcl_home_accent : R.color.hcl_home_text));
            if (view instanceof android.widget.Button) {
                text.setBackground(homeDrawable(view == launchButton ? R.drawable.bg_hcl_home_primary : R.drawable.bg_hcl_home_action));
                if (view == launchButton) text.setTextColor(0xFFFFFFFF);
                if (view == multiplayerButton) text.setTextColor(homeColor(R.color.hcl_home_accent));
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) repaintHome(group.getChildAt(i));
        }
    }

    /** Measure actual translated labels and scaled fonts before choosing a horizontal row. */
    private void adaptActionRows() {
        if (root == null) return;
        int[] rows = {R.id.hcl_home_launch_row, R.id.hex_preset_row, R.id.hex_tool_row, R.id.hex_bottom_row};
        int gap = Math.round(8 * context.getResources().getDisplayMetrics().density);
        for (int rowId : rows) {
            LinearLayout row = root.findViewById(rowId);
            int width = row.getWidth() - row.getPaddingLeft() - row.getPaddingRight();
            if (width <= 0) continue;
            int count = row.getChildCount();
            float minimum = 0;
            for (int i = 0; i < count; i++) {
                TextView child = (TextView) row.getChildAt(i);
                minimum = Math.max(minimum, child.getPaint().measureText(child.getText().toString())
                        + child.getPaddingLeft() + child.getPaddingRight() + gap);
            }
            boolean vertical = minimum * count + gap * (count - 1) > width;
            int orientation = vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL;
            if (row.getOrientation() == orientation) continue;
            row.setOrientation(orientation);
            for (int i = 0; i < count; i++) {
                View child = row.getChildAt(i);
                LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) child.getLayoutParams();
                params.width = vertical ? ViewGroup.LayoutParams.MATCH_PARENT : 0;
                params.height = vertical ? ViewGroup.LayoutParams.WRAP_CONTENT : ViewGroup.LayoutParams.MATCH_PARENT;
                params.weight = vertical ? 0 : 1;
                params.setMarginEnd(!vertical && i < count - 1 ? gap : 0);
                params.topMargin = vertical && i > 0 ? gap : 0;
                child.setLayoutParams(params);
            }
        }
    }

    private void openTool(Runnable open) {
        try {
            open.run();
        } catch (RuntimeException e) {
            Logging.LOG.log(Level.WARNING, "HCL Pro: opening home tool", e);
            toast(R.string.hcl_home_action_failed);
        }
    }

    private void openMultiplayerHall() {
        openTool(() -> new MultiplayerHallDialog(context, Profiles.getSelectedVersion(),
                new MultiplayerHallDialog.Callback() {
                    @Override
                    public void onJoinRequested(String address) {
                        joinServer(address);
                    }

                    @Override
                    public void onOpenMultiplayerSettings() {
                        openPage(4);
                    }
                }).show());
    }

    private void joinServer(String address) {
        Profile profile = Profiles.getSelectedProfile();
        String versionId = profile == null ? null : profile.getSelectedVersion();
        if (versionId == null || !profile.getRepository().isLoaded()
                || !profile.getRepository().hasVersion(versionId)) {
            toast(R.string.hcl_home_select_first);
            return;
        }
        ServerPing.Address target = ServerPing.parseAddress(address);
        if (target.host.isEmpty()) {
            toast(R.string.hcl_home_address_invalid);
            return;
        }
        if (!acceptLaunchClick()) return;
        try {
            // A one-launch override avoids persisting a server into the user's game settings.
            String normalized = target.address();
            Versions.launch(context, profile, versionId, helper -> helper.setServerAddressOverride(normalized));
            toast(context.getString(R.string.hcl_home_connecting, normalized));
        } catch (RuntimeException e) {
            Logging.LOG.log(Level.WARNING, "HCL Pro: joining server", e);
            toast(R.string.hcl_home_launch_failed);
        }
    }

    private void openPage(int page) {
        openTool(() -> {
            MainActivity activity = MainActivity.getInstance();
            if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
            UIManager manager = activity.getUiManager();
            manager.switchUI(manager.getUI(page));
        });
    }

    private void toast(int resource) {
        toast(context.getString(resource));
    }

    private void toast(String message) {
        if (context instanceof Activity) {
            Activity activity = (Activity) context;
            if (activity.isFinishing() || activity.isDestroyed()) return;
        }
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
    }

    public int getCurrentPreset() {
        return currentPreset;
    }
}
