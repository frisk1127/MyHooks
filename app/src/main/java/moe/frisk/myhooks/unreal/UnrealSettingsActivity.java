package moe.frisk.myhooks.unreal;

import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.tabs.TabLayout;

import java.util.function.Consumer;
import java.util.function.IntConsumer;

import moe.frisk.myhooks.HookPreferences;
import moe.frisk.myhooks.ModuleApplication;
import moe.frisk.myhooks.R;
import moe.frisk.myhooks.ui.ModuleActivity;

public final class UnrealSettingsActivity extends ModuleActivity {
    private SharedPreferences prefs;
    private LinearLayout form;
    private ScrollView scroll;
    private UnrealGame game;
    private boolean expanded;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = HookPreferences.appPreferences(this);
        View page = getLayoutInflater().inflate(R.layout.activity_unreal_settings, null);
        showPage(page, false);
        ((MaterialToolbar) page.findViewById(R.id.unreal_toolbar)).setNavigationOnClickListener(v -> finish());
        form = page.findViewById(R.id.unreal_form);
        scroll = page.findViewById(R.id.unreal_scroll);
        TabLayout tabs = page.findViewById(R.id.unreal_games);
        UnrealGame[] games = UnrealGame.values();
        game = games[0];
        for (UnrealGame item : games) {
            if (state != null && item.name().equals(state.getString("game"))) game = item;
            tabs.addTab(tabs.newTab().setText(item.getTitle()).setTag(item), false);
        }
        expanded = state != null && state.getBoolean("expanded");
        tabs.selectTab(tabs.getTabAt(game.ordinal()));
        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override public void onTabSelected(TabLayout.Tab tab) {
                game = (UnrealGame) tab.getTag();
                expanded = false;
                render();
                scroll.scrollTo(0, 0);
            }
            @Override public void onTabUnselected(TabLayout.Tab tab) {}
            @Override public void onTabReselected(TabLayout.Tab tab) {}
        });
        render();
        if (state != null) scroll.post(() -> scroll.scrollTo(0, state.getInt("scroll")));
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("game", game.name());
        state.putBoolean("expanded", expanded);
        state.putInt("scroll", scroll.getScrollY());
    }

    private void render() {
        form.removeAllViews();
        UnrealOptions o = new UnrealOptions(prefs, game);
        MaterialSwitch enable = toggle(card(), "启用此游戏的画质控制", HookPreferences.isHookEnabled(this, game),
            checked -> HookPreferences.setHookEnabled(this, game, checked));
        enable.setContentDescription(game.getTitle() + "：启用画质控制");
        if (!prefs.getBoolean(UnrealGraphicsGroup.KEY, true)) {
            note(form, "首页的 Unreal 总开关已关闭。");
        }
        number("目标帧率", " FPS", UnrealOptions.FPS, o.fps, 360, new int[]{30, 45, 60, 90, 120},
            "锁定帧率", UnrealOptions.FPS_LOCK, o.lockFps);
        number("3D 渲染比例", "%", UnrealOptions.PERCENT, o.percent, 100, new int[]{60, 75, 90, 100},
            "锁定渲染比例", UnrealOptions.SCALE_LOCK, o.lockScale);

        LinearLayout aa = card();
        aa.addView(title(game == UnrealGame.FORTNITE ? "抗锯齿" : "抗锯齿（实验）"));
        choices(aa, new String[]{"跟随游戏", "高质量 TAA", game == UnrealGame.FORTNITE ? "高质量 SMAA" : "FXAA"},
            new int[]{0, 1, 2}, o.aa, v -> applyInt(UnrealOptions.AA, v));

        LinearLayout detail = card();
        MaterialButton more = textButton();
        more.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        detail.addView(more, -1, -2);
        LinearLayout extras = new LinearLayout(this);
        extras.setOrientation(LinearLayout.VERTICAL);
        detail.addView(extras);
        if (game == UnrealGame.FORTNITE) {
            toggle(extras, "角色布料物理", o.cloth, v -> applyBoolean(UnrealOptions.CLOTH, v));
        } else {
            note(extras, "已在客户端找到以下渲染参数，实战画面效果尚未验证。");
        }
        toggle(extras, game == UnrealGame.FORTNITE ? "高清纹理过滤" : "纹理过滤（实验）", o.textures,
            v -> applyBoolean(UnrealOptions.TEXTURES, v));
        toggle(extras, game == UnrealGame.FORTNITE ? "史诗场景细节" : "骨骼模型细节距离（实验）", o.epic,
            v -> applyBoolean(UnrealOptions.EPIC, v));
        note(extras, "关闭增强项后，重启游戏可恢复默认画质。");
        Runnable update = () -> {
            extras.setVisibility(expanded ? View.VISIBLE : View.GONE);
            more.setText(expanded ? "收起画质增强  ▴" : "展开画质增强  ▾");
        };
        update.run();
        more.setOnClickListener(v -> { expanded = !expanded; update.run(); });
        note(form, "参数自动保存，锁定项每 10 秒复查。更改游戏启用开关后需重启游戏。");
    }

    private void number(String label, String unit, String key, int initial, int max, int[] presets,
                        String lockLabel, String lockKey, boolean locked) {
        LinearLayout box = card();
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        box.addView(row);
        row.addView(title(label), new LinearLayout.LayoutParams(0, -2, 1));
        MaterialButton value = textButton();
        row.addView(value);
        IntConsumer display = v -> {
            value.setText(v + unit + "  ›");
            value.setContentDescription("自定义" + label + "，当前 " + v + unit);
        };
        display.accept(initial);
        String[] labels = new String[presets.length];
        for (int i = 0; i < presets.length; i++) labels[i] = Integer.toString(presets[i]) + ("%".equals(unit) ? "%" : "");
        ChipGroup chips = choices(box, labels, presets, initial, v -> {
            applyInt(key, v);
            display.accept(v);
        });
        value.setOnClickListener(v -> custom(label, unit, prefs.getInt(game.key(key), initial), max, n -> {
            applyInt(key, n);
            chips.clearCheck();
            for (int i = 0; i < presets.length; i++) {
                if (presets[i] == n) chips.check(chips.getChildAt(i).getId());
            }
            display.accept(n);
        }));
        toggle(box, lockLabel, locked, v -> applyBoolean(lockKey, v));
    }

    private ChipGroup choices(LinearLayout box, String[] labels, int[] values, int selected, IntConsumer save) {
        ChipGroup group = new ChipGroup(this);
        group.setSingleSelection(true);
        group.setChipSpacingHorizontal(dp(6));
        group.setChipSpacingVertical(0);
        box.addView(group);
        for (int i = 0; i < values.length; i++) {
            int value = values[i];
            Chip chip = new Chip(this);
            chip.setId(View.generateViewId());
            chip.setCheckable(true);
            chip.setText(labels[i]);
            group.addView(chip);
            if (value == selected) group.check(chip.getId());
            chip.setOnClickListener(v -> { group.check(chip.getId()); save.accept(value); });
        }
        return group;
    }

    private void custom(String title, String unit, int current, int max, IntConsumer save) {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setText(Integer.toString(current));
        input.setSelectAllOnFocus(true);
        input.setContentDescription(title);
        LinearLayout container = new LinearLayout(this);
        container.setPadding(dp(24), 0, dp(24), 0);
        container.addView(input, -1, -2);
        AlertDialog dlg = new MaterialAlertDialogBuilder(this).setTitle("自定义" + title)
            .setMessage("1–" + max + unit).setView(container)
            .setNegativeButton(android.R.string.cancel, null).setPositiveButton(android.R.string.ok, null).create();
        dlg.setOnShowListener(ignored -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                int n = Integer.parseInt(input.getText().toString().trim());
                if (n >= 1 && n <= max) { save.accept(n); dlg.dismiss(); return; }
            } catch (NumberFormatException ignoredNumber) {}
            input.setError("请输入 1 到 " + max + " 之间的整数");
        }));
        dlg.show();
    }

    private void applyInt(String key, int value) {
        prefs.edit().putInt(game.key(key), value).apply();
        ((ModuleApplication) getApplication()).syncSettings();
    }

    private void applyBoolean(String key, boolean value) {
        prefs.edit().putBoolean(game.key(key), value).apply();
        ((ModuleApplication) getApplication()).syncSettings();
    }

    private LinearLayout card() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(6), dp(14), dp(6));
        box.setBackground(surface(com.google.android.material.R.attr.colorSurfaceContainer, 16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(10);
        form.addView(box, lp);
        return box;
    }

    private MaterialButton textButton() {
        return (MaterialButton) getLayoutInflater().inflate(R.layout.unreal_text_button, form, false);
    }

    private TextView title(String text) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(17);
        label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        label.setTextColor(color(com.google.android.material.R.attr.colorOnSurface));
        return label;
    }

    private void note(LinearLayout box, String text) {
        TextView note = new TextView(this);
        note.setText(text);
        note.setTextSize(13);
        note.setTextColor(color(com.google.android.material.R.attr.colorOnSurfaceVariant));
        box.addView(note);
    }

    private MaterialSwitch toggle(LinearLayout box, String label, boolean checked, Consumer<Boolean> save) {
        MaterialSwitch sw = new MaterialSwitch(this);
        sw.setText(label);
        sw.setMinHeight(dp(48));
        sw.setChecked(checked);
        box.addView(sw, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sw.setOnCheckedChangeListener((v, state) -> save.accept(state));
        return sw;
    }
}
