package moe.frisk.myhooks.fortnite;

import android.app.Activity;
import android.content.SharedPreferences;
import android.text.InputType;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import moe.frisk.myhooks.HookPreferences;

public final class FortniteSettingsDialog {
    private FortniteSettingsDialog() {}

    public static void show(Activity activity, Runnable sync) {
        SharedPreferences prefs = HookPreferences.appPreferences(activity);
        FortniteOptions options = new FortniteOptions(prefs);
        ScrollView scroll = new ScrollView(activity);
        LinearLayout form = new LinearLayout(activity);
        int pad = (int) (activity.getResources().getDisplayMetrics().density * 24 + 0.5f);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(pad, 0, pad, 0);
        form.setFocusableInTouchMode(true);
        scroll.addView(form);
        EditText fps = number(form, "目标帧率（1–360 FPS）", options.fps);
        CheckBox lockFps = check(form, "锁定帧率（大厅和对局）", options.lockFps);
        EditText percent = number(form, "3D 分辨率（1–100%）", options.percent);
        CheckBox lockScale = check(form, "锁定 3D 分辨率", options.lockScale);
        label(form, "抗锯齿");
        Spinner aa = new Spinner(activity);
        ArrayAdapter<String> methods = new ArrayAdapter<>(activity, android.R.layout.simple_spinner_item,
            new String[]{"跟随游戏", "TAA（高质量）", "SMAA（高质量）"});
        methods.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        aa.setAdapter(methods);
        aa.setSelection(options.aa);
        form.addView(aa);
        CheckBox cloth = check(form, "角色布料物理", options.cloth);
        CheckBox textures = check(form, "高清纹理过滤", options.textures);
        CheckBox epic = check(form, "史诗场景细节", options.epic);
        label(form, "保存后在游戏前台应用，锁定项每 10 秒复查。游戏菜单显示游戏自身的预设。关闭附加画质后，重启游戏可恢复默认值。");
        AlertDialog dlg = new MaterialAlertDialogBuilder(activity)
            .setTitle("Fortnite 画质控制").setView(scroll)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok, null).create();
        dlg.setOnShowListener(ignored -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int f = value(fps, 360), p = value(percent, 100);
            if (f == 0 || p == 0) return;
            prefs.edit().putInt(FortniteOptions.FPS, f).putInt(FortniteOptions.PERCENT, p)
                .putInt(FortniteOptions.AA, aa.getSelectedItemPosition())
                .putBoolean(FortniteOptions.FPS_LOCK, lockFps.isChecked())
                .putBoolean(FortniteOptions.SCALE_LOCK, lockScale.isChecked())
                .putBoolean(FortniteOptions.CLOTH, cloth.isChecked())
                .putBoolean(FortniteOptions.TEXTURES, textures.isChecked())
                .putBoolean(FortniteOptions.EPIC, epic.isChecked()).apply();
            sync.run();
            dlg.dismiss();
        }));
        dlg.show();
    }

    private static TextView label(LinearLayout form, String text) {
        TextView view = new TextView(form.getContext());
        view.setText(text);
        form.addView(view);
        return view;
    }

    private static EditText number(LinearLayout form, String title, int value) {
        TextView name = label(form, title);
        EditText input = new EditText(form.getContext());
        input.setId(android.view.View.generateViewId());
        name.setLabelFor(input.getId());
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setSingleLine(true);
        input.setText(Integer.toString(value));
        form.addView(input);
        return input;
    }

    private static CheckBox check(LinearLayout form, String title, boolean value) {
        CheckBox box = new CheckBox(form.getContext());
        box.setText(title);
        box.setChecked(value);
        form.addView(box);
        return box;
    }

    private static int value(EditText input, int max) {
        try {
            int value = Integer.parseInt(input.getText().toString().trim());
            if (value > 0 && value <= max) return value;
        } catch (NumberFormatException ignored) {}
        input.setError("请输入 1 到 " + max + " 之间的整数");
        return 0;
    }
}
