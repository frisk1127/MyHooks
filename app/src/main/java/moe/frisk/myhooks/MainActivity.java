package moe.frisk.myhooks;

import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;

import java.util.ArrayList;
import java.util.List;

import moe.frisk.myhooks.extlink.ExternalLinkAppsActivity;
import moe.frisk.myhooks.extlink.ExternalLinkConfig;
import moe.frisk.myhooks.fullscreen.FullscreenAppsActivity;
import moe.frisk.myhooks.fullscreen.FullscreenConfig;
import moe.frisk.myhooks.refresh.VideoAppsActivity;
import moe.frisk.myhooks.refresh.VideoRefreshConfig;
import moe.frisk.myhooks.ui.ModuleActivity;
import moe.frisk.myhooks.unreal.UnrealGraphicsGroup;
import moe.frisk.myhooks.unreal.UnrealSettingsActivity;

public class MainActivity extends ModuleActivity {
    private static final int MATCH = LinearLayout.LayoutParams.MATCH_PARENT;
    private static final int WRAP = LinearLayout.LayoutParams.WRAP_CONTENT;
    private static final String STATE_GROUP_DIALOG = "group_dialog";
    private static final String STATE_TAB = "active_tab";
    private static final String UI_PREFS = "ui_state";
    private static final int TAB_SYSTEM = 0;
    private static final int TAB_APPS = 1;

    private TextView refreshSummary;
    private TextView fullscreenSummary;
    private TextView extLinkSummary;
    private TextView statusBadge;
    private LinearLayout statusInfo;
    private String version;
    private final Runnable updateStatus = this::updateStatus;
    private HookGroup openGroup;
    private ScrollView systemPage;
    private ScrollView appsPage;
    private ViewPager2 pager;
    private PillTab systemTab;
    private PillTab appsTab;
    private int activeTab = TAB_SYSTEM;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(color(com.google.android.material.R.attr.colorSurface));

        LinearLayout mainColumn = column();
        LinearLayout topBar = header();
        mainColumn.addView(topBar, MATCH, WRAP);

        List<AppHook> system = new ArrayList<>();
        List<AppHook> apps = new ArrayList<>();
        for (AppHook hook : HookRegistry.HOOKS) {
            (hook.isSystemHook() ? system : apps).add(hook);
        }

        systemPage = buildGroupPage(system);
        appsPage = buildGroupPage(apps);

        SharedPreferences uiPrefs = HookPreferences.localPreferences(this, UI_PREFS);
        int savedTab = state != null ? state.getInt(STATE_TAB, TAB_SYSTEM)
            : uiPrefs.getInt(STATE_TAB, TAB_SYSTEM);
        activeTab = savedTab == TAB_APPS ? TAB_APPS : TAB_SYSTEM;

        pager = new ViewPager2(this);
        pager.setOffscreenPageLimit(1);
        pager.setAdapter(new RecyclerView.Adapter<PageHolder>() {
            @Override public int getItemCount() { return 2; }
            @Override public int getItemViewType(int position) { return position; }
            @Override public PageHolder onCreateViewHolder(android.view.ViewGroup parent, int viewType) {
                ScrollView page = viewType == TAB_APPS ? appsPage : systemPage;
                page.setLayoutParams(new RecyclerView.LayoutParams(MATCH, MATCH));
                return new PageHolder(page);
            }
            @Override public void onBindViewHolder(PageHolder holder, int position) {}
        });
        pager.setCurrentItem(activeTab, false);
        pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override public void onPageSelected(int position) {
                if (activeTab == position) return;
                updateTabUi(position, true);
                uiPrefs.edit().putInt(STATE_TAB, position).apply();
            }
        });
        mainColumn.addView(pager, new LinearLayout.LayoutParams(MATCH, 0, 1));
        root.addView(mainColumn, MATCH, MATCH);

        LinearLayout floatingBar = buildFloatingNav(uiPrefs);
        FrameLayout.LayoutParams barParams = new FrameLayout.LayoutParams(WRAP, WRAP,
            Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        barParams.bottomMargin = dp(16);
        root.addView(floatingBar, barParams);

        updateTabUi(activeTab, false);

        int insetTypes = WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout();
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets safe = insets.getInsets(insetTypes);
            mainColumn.setPadding(safe.left, safe.top, safe.right, 0);
            int listBottom = dp(96) + safe.bottom;
            systemPage.setPadding(0, 0, 0, listBottom);
            appsPage.setPadding(0, 0, 0, listBottom);
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) floatingBar.getLayoutParams();
            lp.bottomMargin = dp(16) + safe.bottom;
            floatingBar.setLayoutParams(lp);
            return insets;
        });
        setContentView(root);
        ViewCompat.requestApplyInsets(root);

        if (state != null) {
            String groupKey = state.getString(STATE_GROUP_DIALOG);
            for (AppHook hook : HookRegistry.HOOKS) {
                if (hook instanceof HookGroup && hook.getKey().equals(groupKey)) showGroupDialog((HookGroup) hook);
            }
        }
    }

    private LinearLayout buildFloatingNav(SharedPreferences uiPrefs) {
        LinearLayout bar = row();
        bar.setPadding(dp(6), dp(6), dp(6), dp(6));
        bar.setElevation(dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color(com.google.android.material.R.attr.colorSurfaceContainerHigh));
        bg.setCornerRadius(dp(32));
        bg.setStroke(dp(1), ColorUtils.setAlphaComponent(
            color(com.google.android.material.R.attr.colorOutlineVariant), 90));
        bar.setBackground(bg);

        systemTab = buildPillTab(R.drawable.ic_nav_system, getString(R.string.group_system), () -> {
            if (activeTab == TAB_SYSTEM) {
                systemPage.smoothScrollTo(0, 0);
            } else {
                selectTab(TAB_SYSTEM, true);
                uiPrefs.edit().putInt(STATE_TAB, TAB_SYSTEM).apply();
            }
        });
        appsTab = buildPillTab(R.drawable.ic_nav_apps, getString(R.string.group_apps), () -> {
            if (activeTab == TAB_APPS) {
                appsPage.smoothScrollTo(0, 0);
            } else {
                selectTab(TAB_APPS, true);
                uiPrefs.edit().putInt(STATE_TAB, TAB_APPS).apply();
            }
        });

        LinearLayout.LayoutParams first = new LinearLayout.LayoutParams(WRAP, dp(48));
        first.setMarginEnd(dp(4));
        bar.addView(systemTab.root, first);
        bar.addView(appsTab.root, new LinearLayout.LayoutParams(WRAP, dp(48)));
        return bar;
    }

    private PillTab buildPillTab(int iconRes, String title, Runnable onClick) {
        LinearLayout pill = row();
        pill.setGravity(Gravity.CENTER);
        pill.setMinimumWidth(dp(116));
        pill.setPadding(dp(20), 0, dp(20), 0);
        pill.setFocusable(true);
        pill.setClickable(true);
        pill.setOnClickListener(v -> onClick.run());

        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(20), dp(20));
        iconParams.setMarginEnd(dp(8));
        pill.addView(icon, iconParams);

        TextView text = label(title, 14, true);
        text.setSingleLine(true);
        pill.addView(text, WRAP, WRAP);
        return new PillTab(pill, icon, text);
    }

    private void selectTab(int tab, boolean animate) {
        updateTabUi(tab, animate);
        if (pager != null && pager.getCurrentItem() != tab) {
            pager.setCurrentItem(tab, animate);
        }
    }

    private void updateTabUi(int tab, boolean animate) {
        activeTab = tab;
        boolean showApps = tab == TAB_APPS;
        stylePill(systemTab, !showApps, animate && !showApps);
        stylePill(appsTab, showApps, animate && showApps);
    }

    private void stylePill(PillTab tab, boolean selected, boolean animate) {
        int bgColor = selected
            ? color(com.google.android.material.R.attr.colorSecondaryContainer)
            : Color.TRANSPARENT;
        int fgColor = color(selected
            ? com.google.android.material.R.attr.colorOnSecondaryContainer
            : com.google.android.material.R.attr.colorOnSurfaceVariant);
        int rippleColor = ColorUtils.setAlphaComponent(
            color(com.google.android.material.R.attr.colorOnSurface), 28);

        GradientDrawable content = new GradientDrawable();
        content.setColor(bgColor);
        content.setCornerRadius(dp(24));
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(24));
        tab.root.setBackground(new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask));
        tab.icon.setColorFilter(fgColor);
        tab.label.setTextColor(fgColor);
        tab.label.setTypeface(Typeface.create(selected ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        if (animate) {
            tab.root.setScaleX(0.95f);
            tab.root.setScaleY(0.95f);
            tab.root.animate().scaleX(1f).scaleY(1f).setDuration(180)
                .setInterpolator(new DecelerateInterpolator()).start();
        }
    }

    private ScrollView buildGroupPage(List<AppHook> hooks) {
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        LinearLayout container = column();
        container.setPadding(dp(16), dp(4), dp(16), dp(16));
        scroll.addView(container, MATCH, WRAP);

        int count = hooks.size();
        for (int i = 0; i < count; i++) {
            float top = i == 0 ? dp(20) : dp(6);
            float bottom = i == count - 1 ? dp(20) : dp(6);
            LinearLayout item = hookRow(hooks.get(i), false, top, bottom);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
            if (i > 0) lp.topMargin = dp(3);
            container.addView(item, lp);
        }
        return scroll;
    }

    private Drawable segmentedCardBackground(float topRadius, float bottomRadius) {
        float[] radii = new float[]{
            topRadius, topRadius, topRadius, topRadius,
            bottomRadius, bottomRadius, bottomRadius, bottomRadius
        };
        GradientDrawable content = new GradientDrawable();
        content.setColor(color(com.google.android.material.R.attr.colorSurfaceContainer));
        content.setCornerRadii(radii);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadii(radii);
        int rippleColor = ColorUtils.setAlphaComponent(
            color(com.google.android.material.R.attr.colorOnSurface), 26);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt(STATE_TAB, activeTab);
        if (openGroup != null) state.putString(STATE_GROUP_DIALOG, openGroup.getKey());
    }

    @Override protected void onStart() {
        super.onStart();
        ModuleApplication app = (ModuleApplication) getApplication();
        app.observe(updateStatus);
        app.onSettingsOpened();
    }

    @Override protected void onStop() {
        ((ModuleApplication) getApplication()).stopObserving(updateStatus);
        super.onStop();
    }

    @Override protected void onResume() {
        super.onResume();
        if (refreshSummary != null) {
            refreshSummary.setText(getString(R.string.refresh_manage_summary, VideoRefreshConfig.selectedCount(this)));
        }
        if (fullscreenSummary != null) {
            fullscreenSummary.setText(getString(R.string.refresh_manage_summary, FullscreenConfig.selectedCount(this)));
        }
        if (extLinkSummary != null) {
            extLinkSummary.setText(getString(R.string.refresh_manage_summary, ExternalLinkConfig.selectedCount(this)));
        }
    }

    private LinearLayout header() {
        LinearLayout header = row();
        header.setPaddingRelative(dp(20), dp(14), dp(16), dp(10));
        ImageView logo = new ImageView(this);
        logo.setBackground(surface(com.google.android.material.R.attr.colorSurfaceContainer, 12));
        logo.setClipToOutline(true);
        logo.setImageResource(R.drawable.ic_launcher);
        header.addView(logo, dp(44), dp(44));
        LinearLayout labels = column();
        labels.setPaddingRelative(dp(12), 0, dp(8), 0);
        header.addView(labels, new LinearLayout.LayoutParams(0, WRAP, 1));
        labels.addView(label(getString(R.string.app_name), 27, true));
        version = "";
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException ignored) { }
        labels.addView(label(version, 13, false));

        statusBadge = label("", 13, true);
        statusBadge.setPadding(dp(12), dp(6), dp(12), dp(6));
        statusInfo = row();
        statusInfo.setGravity(Gravity.CENTER);
        statusInfo.setMinimumHeight(dp(48));
        statusInfo.addView(statusBadge);
        ripple(statusInfo);
        statusInfo.setOnClickListener(v -> {
            MaterialAlertDialogBuilder dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.module_status_label)
                .setMessage(getString(R.string.status_version, statusBadge.getText(), version))
                .setPositiveButton(android.R.string.ok, null);
            ModuleApplication app = (ModuleApplication) getApplication();
            if (app.connected()) {
                dialog.setNeutralButton(R.string.hot_reload_system_action, (d, which) -> app.hotReloadSystemServer(true));
            }
            dialog.show();
        });
        header.addView(statusInfo, WRAP, WRAP);
        return header;
    }

    private void showGroupDialog(HookGroup group) {
        ScrollView scroll = new ScrollView(this);
        LinearLayout switches = column();
        switches.setPadding(dp(8), 0, dp(8), 0);
        for (AppHook feature : group.features()) {
            switches.addView(hookRow(feature, true, 0, 0), MATCH, WRAP);
        }
        scroll.addView(switches);
        openGroup = group;
        new MaterialAlertDialogBuilder(this).setTitle(group.getTitle()).setView(scroll)
            .setOnDismissListener(dialog -> openGroup = null)
            .setPositiveButton(android.R.string.ok, null).show();
    }

    private LinearLayout hookRow(AppHook hook, boolean inDialog, float topRadius, float bottomRadius) {
        boolean refresh = VideoRefreshConfig.KEY.equals(hook.getKey());
        boolean fullscreen = FullscreenConfig.KEY.equals(hook.getKey());
        boolean extLink = ExternalLinkConfig.KEY.equals(hook.getKey());
        LinearLayout row = row();
        row.setPaddingRelative(dp(14), dp(12), dp(10), dp(12));
        row.setMinimumHeight(dp(74));
        if (inDialog) {
            ripple(row);
        } else {
            row.setBackground(segmentedCardBackground(topRadius, bottomRadius));
            row.setFocusable(true);
        }
        if (!inDialog) {
            ImageView icon = new ImageView(this);
            if (hook instanceof UnrealGraphicsGroup) {
                icon.setImageResource(R.drawable.ic_unreal_engine);
                icon.setPadding(dp(2), dp(2), dp(2), dp(2));
            } else if (hook.isSystemHook()) {
                icon.setImageResource(systemIconRes(hook.getKey()));
                icon.setPadding(dp(7), dp(7), dp(7), dp(7));
                icon.setColorFilter(color(com.google.android.material.R.attr.colorOnPrimaryContainer));
                icon.setBackground(surface(com.google.android.material.R.attr.colorPrimaryContainer, 12));
            } else {
                icon.setImageDrawable(targetIcon(hook));
            }
            row.addView(icon, dp(36), dp(36));
        }
        LinearLayout labels = column();
        labels.setPaddingRelative(dp(12), 0, dp(6), 0);
        row.addView(labels, new LinearLayout.LayoutParams(0, WRAP, 1));
        TextView title = label(hook.getTitle(), 16, true);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        labels.addView(title);
        TextView description = label(hook.getDescription(), 13, false);
        if (!inDialog) {
            description.setMaxLines(2);
            description.setEllipsize(TextUtils.TruncateAt.END);
        }
        description.setPadding(0, dp(3), 0, 0);
        labels.addView(description);
        MaterialSwitch toggle = new MaterialSwitch(this);
        toggle.setMinHeight(dp(48));
        toggle.setContentDescription(hook.getTitle());
        toggle.setChecked(HookPreferences.isHookEnabled(this, hook));
        toggle.setOnCheckedChangeListener((button, checked) -> HookPreferences.setHookEnabled(this, hook, checked));
        row.addView(toggle, WRAP, WRAP);
        if (hook instanceof UnrealGraphicsGroup) {
            row.setOnClickListener(v -> startActivity(new Intent(this, UnrealSettingsActivity.class)));
        } else if (inDialog) {
            row.setOnClickListener(v -> toggle.toggle());
        } else if (hook instanceof HookGroup) {
            row.setOnClickListener(v -> showGroupDialog((HookGroup) hook));
        } else if (refresh) {
            refreshSummary = description;
            description.setTextColor(color(com.google.android.material.R.attr.colorPrimary));
            row.setOnClickListener(v -> startActivity(new Intent(this, VideoAppsActivity.class)));
        } else if (fullscreen) {
            fullscreenSummary = description;
            description.setTextColor(color(com.google.android.material.R.attr.colorPrimary));
            row.setOnClickListener(v -> startActivity(new Intent(this, FullscreenAppsActivity.class)));
        } else if (extLink) {
            extLinkSummary = description;
            description.setTextColor(color(com.google.android.material.R.attr.colorPrimary));
            row.setOnClickListener(v -> startActivity(new Intent(this, ExternalLinkAppsActivity.class)));
        } else {
            row.setOnClickListener(v -> new MaterialAlertDialogBuilder(this).setTitle(hook.getTitle())
                .setMessage(hook.getDescription() + "\n\n" + getString(R.string.target_packages_label)
                    + "\n" + TextUtils.join("\n", hook.getTargetPackages()) + "\n\n"
                    + getString(hook.targetsSystemFramework() ? R.string.hook_reboot_note : R.string.hook_effect_note))
                .setPositiveButton(android.R.string.ok, null).show());
        }
        return row;
    }

    private int systemIconRes(String key) {
        if (VideoRefreshConfig.KEY.equals(key)) return R.drawable.ic_refresh_display;
        if (FullscreenConfig.KEY.equals(key)) return R.drawable.ic_fullscreen;
        if (ExternalLinkConfig.KEY.equals(key)) return R.drawable.ic_open_external;
        if ("stock_noto_emoji".equals(key)) return R.drawable.ic_emoji;
        if ("hyperos_navbar_fix".equals(key)) return R.drawable.ic_nav_bar;
        if ("securitycenter_enabled".equals(key)) return R.drawable.ic_security_shield;
        if ("long_screenshot_footer".equals(key)) return R.drawable.ic_screenshot;
        if ("hide_adb_framework".equals(key)) return R.drawable.ic_adb_hide;
        return R.drawable.ic_nav_system;
    }

    private Drawable targetIcon(AppHook hook) {
        PackageManager pm = getPackageManager();
        for (String name : hook.getTargetPackages()) {
            if ("com.nn.accelerator.box".equals(name)) return getDrawable(R.drawable.ic_nn_accelerator);
            try {
                return pm.getApplicationIcon(name);
            } catch (PackageManager.NameNotFoundException ignored) { }
        }
        return pm.getDefaultActivityIcon();
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout row() {
        LinearLayout layout = new LinearLayout(this);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private TextView label(String value, int size, boolean emphasized) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color(emphasized ? com.google.android.material.R.attr.colorOnSurface
            : com.google.android.material.R.attr.colorOnSurfaceVariant));
        if (emphasized) text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return text;
    }

    private void ripple(View view) {
        TypedValue value = new TypedValue();
        if (getTheme().resolveAttribute(android.R.attr.selectableItemBackground, value, true)) {
            view.setBackgroundResource(value.resourceId);
        }
        view.setFocusable(true);
    }

    private void updateStatus() {
        boolean active = ((ModuleApplication) getApplication()).connected();
        String status = getString(active ? R.string.xposed_activated : R.string.xposed_unactivated);
        statusBadge.setText(status);
        statusBadge.setBackground(surface(active ? com.google.android.material.R.attr.colorPrimaryContainer
            : com.google.android.material.R.attr.colorSurfaceContainerHigh, 20));
        statusBadge.setTextColor(color(active ? com.google.android.material.R.attr.colorOnPrimaryContainer
            : com.google.android.material.R.attr.colorOnSurfaceVariant));
        statusInfo.setContentDescription(getString(R.string.module_status_label) + " · " + status);
    }

    private static final class PageHolder extends RecyclerView.ViewHolder {
        PageHolder(View itemView) {
            super(itemView);
        }
    }

    private static final class PillTab {
        final LinearLayout root;
        final ImageView icon;
        final TextView label;

        PillTab(LinearLayout root, ImageView icon, TextView label) {
            this.root = root;
            this.icon = icon;
            this.label = label;
        }
    }
}
