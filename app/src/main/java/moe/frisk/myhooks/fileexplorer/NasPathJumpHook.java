package moe.frisk.myhooks.fileexplorer;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import moe.frisk.myhooks.AppHook;
import moe.frisk.myhooks.hook.HookCallback;
import moe.frisk.myhooks.hook.Hooks;
import moe.frisk.myhooks.hook.HostPackage;
import moe.frisk.myhooks.hook.Reflect;
import moe.frisk.myhooks.util.AndroidUi;

public final class NasPathJumpHook implements AppHook {

    private static final String TARGET_PACKAGE = "com.android.fileexplorer";
    private static final String ABS_NAS_FILE_FRAGMENT = "com.android.nas.base.AbsNasFileFragment";
    private static final String ABS_NAS_ROUTE_FRAGMENT = "com.android.nas.base.AbsNasRouteFragment";
    private static final String ABS_NAS_VIEW_MODEL = "com.android.nas.base.AbsNasViewModel";
    private static final String UI_STATE_SHOW_SUCCESS = "com.android.nas.seal.UIState$ShowSuccess";
    private static final String NAS_FILE_INFO = "com.android.nas.data.model.NasFileInfo";
    private static final String VFILE_CLASS = "com.xiaomi.dist.file.client.kit.manager.VFile";
    private static final String PATH_SEGMENT_CLASS = "com.android.fileexplorer.model.PathSegment";
    private static final String MIUIX_ALERT_BUILDER = "miuix.appcompat.app.AlertDialog$Builder";
    private static final String HISTORY_PREFS = "myhooks_nas_path_history";
    private static final int MENU_ID_JUMP_PATH = 0x5F4E4153;
    private static final int VFILE_ATTR_DIRECTORY = 16;
    private static final int HYPER_BLUE = 0xFF0D84FF;

    private static volatile boolean sHooked = false;
    private static final WeakHashMap<Object, Map<String, DirSnapshot>> sDirSnapshots = new WeakHashMap<>();
    private static final WeakHashMap<Object, DirSnapshot> sPendingSnapshots = new WeakHashMap<>();
    private static final WeakHashMap<Object, Boolean> sSilentRefreshVms = new WeakHashMap<>();

    private static final class DirSnapshot {
        final int firstPosition;
        final int firstOffset;
        final List<?> voList;
        final List<?> nasFileList;

        DirSnapshot(int firstPosition, int firstOffset, List<?> voList, List<?> nasFileList) {
            this.firstPosition = firstPosition;
            this.firstOffset = firstOffset;
            this.voList = voList;
            this.nasFileList = nasFileList;
        }
    }

    @Override
    public String getKey() {
        return "fileexplorer_nas_path_jump";
    }

    @Override
    public String getTitle() {
        return "小米文件管理远程路径跳转";
    }

    @Override
    public String getDescription() {
        return "在远程 NAS / 电脑磁盘页面支持输入路径跳转、记住最近访问路径，并返回上一级时恢复滚动位置。";
    }

    @Override
    public String[] getTargetPackages() {
        return new String[]{TARGET_PACKAGE};
    }

    @Override
    public void onPackageLoaded(HostPackage lpparam) throws Throwable {
        if (sHooked) {
            return;
        }
        ClassLoader loader = lpparam.classLoader;
        Class<?> absNasFileFragment = Reflect.findClassIfExists(ABS_NAS_FILE_FRAGMENT, loader);
        Class<?> absNasRouteFragment = Reflect.findClassIfExists(ABS_NAS_ROUTE_FRAGMENT, loader);
        Class<?> nasFileInfo = Reflect.findClassIfExists(NAS_FILE_INFO, loader);
        if (absNasFileFragment == null || absNasRouteFragment == null) {
            Hooks.log("[MyHooks/" + getKey() + "] NAS fragment classes not found");
            return;
        }

        Hooks.findAndHookMethod(absNasFileFragment, "onCreateOptionsMenu", Menu.class, new HookCallback() {
            @Override
            protected void after(Call call) {
                if (!absNasRouteFragment.isInstance(call.thisObject)) {
                    return;
                }
                Menu menu = (Menu) call.args[0];
                if (menu == null || menu.findItem(MENU_ID_JUMP_PATH) != null) {
                    return;
                }
                MenuItem item = menu.add(Menu.NONE, MENU_ID_JUMP_PATH, Menu.NONE, "跳转路径");
                item.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
            }
        });

        Hooks.findAndHookMethod(absNasFileFragment, "onOptionsItemSelected", MenuItem.class, new HookCallback() {
            @Override
            protected void before(Call call) {
                if (!absNasRouteFragment.isInstance(call.thisObject)) {
                    return;
                }
                MenuItem item = (MenuItem) call.args[0];
                if (item != null && item.getItemId() == MENU_ID_JUMP_PATH) {
                    showJumpDialog(call.thisObject, loader);
                    call.setResult(Boolean.TRUE);
                }
            }
        });

        Hooks.findAndHookMethod(absNasRouteFragment, "initView", View.class, new HookCallback() {
            @Override
            protected void after(Call call) {
                bindPathBarControls(call.thisObject, loader);
            }
        });

        if (nasFileInfo != null) {
            Hooks.findAndHookMethod(absNasRouteFragment, "openDirectory", nasFileInfo, new HookCallback() {
                @Override
                protected void before(Call call) {
                    captureDirSnapshot(call.thisObject);
                }

                @Override
                protected void after(Call call) {
                    recordCurrentPath(call.thisObject, true);
                }
            });
        }

        Hooks.findAndHookMethod(absNasRouteFragment, "onPathChanged", String.class, new HookCallback() {
            @Override
            protected void before(Call call) {
                captureDirSnapshot(call.thisObject);
                prepareSilentRestore(call.thisObject, (String) call.args[0]);
            }

            @Override
            protected void after(Call call) {
                applyPendingSnapshot(call.thisObject, loader);
                recordCurrentPath(call.thisObject, true);
            }
        });

        Class<?> absNasViewModel = Reflect.findClassIfExists(ABS_NAS_VIEW_MODEL, loader);
        if (absNasViewModel != null) {
            Hooks.findAndHookMethod(absNasViewModel, "refreshFiles", boolean.class, new HookCallback() {
                @Override
                protected void before(Call call) {
                    boolean silent;
                    synchronized (sSilentRefreshVms) {
                        silent = Boolean.TRUE.equals(sSilentRefreshVms.remove(call.thisObject));
                    }
                    if (silent) {
                        // Avoid ShowLoading and scrollToPosition(0) when returning to a cached parent directory.
                        call.args[0] = Boolean.FALSE;
                    }
                }
            });
        }

        sHooked = true;
        Hooks.log("[MyHooks/" + getKey() + "] Installed NAS path jump hooks");
    }

    private void bindPathBarControls(final Object fragment, final ClassLoader loader) {
        try {
            Object pathRouter = Reflect.callMethod(fragment, "getMPathRouter");
            if (!(pathRouter instanceof ViewGroup)) {
                return;
            }
            ViewGroup pathView = (ViewGroup) pathRouter;
            View.OnLongClickListener longClickListener = v -> {
                showJumpDialog(fragment, loader);
                return true;
            };
            pathView.setOnLongClickListener(longClickListener);
            int firstPathId = pathView.getResources().getIdentifier("first_path", "id", TARGET_PACKAGE);
            View firstPath = firstPathId == 0 ? null : pathView.findViewById(firstPathId);
            if (firstPath != null) {
                firstPath.setOnLongClickListener(longClickListener);
            }

            // Add a HyperOS pill button aligned with first_path at the start of the path bar.
            if (pathView.findViewWithTag("myhooks_nas_jump_pill") == null) {
                Context context = pathView.getContext();
                boolean night = isNightMode(context);
                TextView pill = new TextView(context);
                pill.setTag("myhooks_nas_jump_pill");
                pill.setText("跳转");
                pill.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                pill.setTextColor(night ? 0xE6FFFFFF : 0xCC000000);
                pill.setGravity(Gravity.CENTER);
                if (firstPath instanceof TextView) {
                    TextView ref = (TextView) firstPath;
                    pill.setTextSize(TypedValue.COMPLEX_UNIT_PX, ref.getTextSize());
                    int padV = ref.getPaddingTop() > 0 ? ref.getPaddingTop() : dp(context, 6);
                    int padH = ref.getPaddingStart() > 0 ? ref.getPaddingStart() : dp(context, 12);
                    pill.setPaddingRelative(padH, padV, padH, padV);
                    if (ref.getMinHeight() > 0) {
                        pill.setMinHeight(ref.getMinHeight());
                    }
                } else {
                    pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                    pill.setPaddingRelative(dp(context, 12), dp(context, 6), dp(context, 12), dp(context, 6));
                }
                pill.setBackground(createSolidPillDrawable(
                    night ? 0xFF2B2B2E : 0xFFF5F5F7,
                    night ? 0x28FFFFFF : 0x18000000,
                    night ? 0x33FFFFFF : 0x1F000000,
                    dp(context, 20),
                    Math.max(1, dp(context, 1) / 2)
                ));
                pill.setElevation(dp(context, 2));
                pill.setOnClickListener(v -> showJumpDialog(fragment, loader));

                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                );
                lp.gravity = Gravity.CENTER_VERTICAL;
                lp.setMarginEnd(dp(context, 8));
                pathView.addView(pill, 0, lp);
            }
        } catch (Throwable error) {
            Hooks.log("[MyHooks/" + getKey() + "] bindPathBarControls failed: " + error);
        }
    }

    private void showJumpDialog(final Object fragment, final ClassLoader loader) {
        AndroidUi.runOnMainThread(() -> {
            try {
                Context context = getFragmentContext(fragment);
                if (context == null) {
                    return;
                }
                Object vm = Reflect.callMethod(fragment, "getMNasViewModel");
                if (vm == null) {
                    return;
                }
                Object rootFile = Reflect.callMethod(vm, "getRootFile");
                Object currentFile = Reflect.callMethod(vm, "getCurrentFile");
                String rootPath = getVFilePath(rootFile);
                String currentPath = getVFilePath(currentFile);
                if (TextUtils.isEmpty(currentPath)) {
                    currentPath = rootPath;
                }
                String deviceId = resolveDeviceId(vm, rootFile, currentFile);
                if (TextUtils.isEmpty(deviceId)) {
                    AndroidUi.toast(context, "未获取到远程设备信息");
                    return;
                }

                boolean night = isNightMode(context);
                int primaryTextColor = night ? 0xE6FFFFFF : 0xE6000000;
                int secondaryTextColor = night ? 0x73FFFFFF : 0x73000000;
                int inputBgColor = night ? 0x14FFFFFF : 0x0A000000;
                int groupBgColor = night ? 0x12FFFFFF : 0x08000000;
                int dividerColor = night ? 0x14FFFFFF : 0x10000000;
                int rippleColor = night ? 0x24FFFFFF : 0x14000000;
                Typeface mediumFont = Typeface.create("sans-serif-medium", Typeface.NORMAL);

                // Match MIUIX dialog horizontal inset (24dp) so content aligns cleanly with title and buttons.
                LinearLayout container = new LinearLayout(context);
                container.setOrientation(LinearLayout.VERTICAL);
                container.setFocusable(true);
                container.setFocusableInTouchMode(true);
                container.setPadding(dp(context, 24), dp(context, 4), dp(context, 24), dp(context, 4));

                final EditText input = new EditText(context);
                input.setSingleLine(false);
                input.setMaxLines(2);
                input.setMinHeight(dp(context, 48));
                input.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
                input.setInputType(InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                    | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
                input.setImeOptions(EditorInfo.IME_ACTION_GO);
                input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
                input.setTextColor(primaryTextColor);
                input.setHintTextColor(secondaryTextColor);
                input.setPadding(dp(context, 16), dp(context, 12), dp(context, 16), dp(context, 12));
                input.setBackground(createInputBackground(inputBgColor, dp(context, 16), dp(context, 1)));
                input.setHint(TextUtils.isEmpty(rootPath)
                    ? "输入远程路径，支持 Windows 路径"
                    : "粘贴 C:\\... 或 " + rootPath + "/...");
                if (!TextUtils.isEmpty(currentPath)) {
                    input.setText(currentPath);
                    input.setSelection(currentPath.length());
                }
                container.addView(input, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ));

                final String finalCurrentPath = currentPath == null ? "" : currentPath;
                final Dialog[] dialogHolder = new Dialog[1];

                LinearLayout actionRow = new LinearLayout(context);
                actionRow.setOrientation(LinearLayout.HORIZONTAL);
                actionRow.setGravity(Gravity.CENTER_VERTICAL);
                actionRow.setPadding(dp(context, 4), dp(context, 14), dp(context, 2), dp(context, 8));

                List<String> history = loadHistory(context, deviceId);
                TextView header = new TextView(context);
                header.setText(history.isEmpty() ? "支持直接粘贴 Windows 路径" : "最近访问 · 长按可删除");
                header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                header.setTextColor(secondaryTextColor);
                actionRow.addView(header, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                ));

                if (!TextUtils.isEmpty(finalCurrentPath)) {
                    TextView copyBtn = new TextView(context);
                    copyBtn.setText("复制当前");
                    copyBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                    copyBtn.setTypeface(mediumFont);
                    copyBtn.setTextColor(HYPER_BLUE);
                    copyBtn.setPadding(dp(context, 10), dp(context, 4), dp(context, 6), dp(context, 4));
                    copyBtn.setBackground(createRippleRoundedDrawable(Color.TRANSPARENT, rippleColor, dp(context, 10)));
                    copyBtn.setOnClickListener(v -> {
                        AndroidUi.copyText(context, "nas_path", finalCurrentPath);
                        AndroidUi.toast(context, "已复制当前路径");
                    });
                    actionRow.addView(copyBtn);
                }
                container.addView(actionRow);

                if (!history.isEmpty()) {
                    ScrollView historyScrollView = new ScrollView(context);
                    historyScrollView.setVerticalScrollBarEnabled(true);
                    historyScrollView.setScrollbarFadingEnabled(true);
                    historyScrollView.setNestedScrollingEnabled(true);
                    // Prevent MIUIX dialog container from intercepting vertical scroll gestures.
                    historyScrollView.setOnTouchListener((v, event) -> {
                        if (v.getParent() != null) {
                            int action = event.getActionMasked();
                            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
                                if (v.canScrollVertically(-1) || v.canScrollVertically(1)) {
                                    v.getParent().requestDisallowInterceptTouchEvent(true);
                                }
                            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                                v.getParent().requestDisallowInterceptTouchEvent(false);
                            }
                        }
                        return false;
                    });
                    GradientDrawable groupBg = new GradientDrawable();
                    groupBg.setColor(groupBgColor);
                    groupBg.setCornerRadius(dp(context, 16));
                    historyScrollView.setBackground(groupBg);
                    historyScrollView.setClipToOutline(true);

                    LinearLayout listLayout = new LinearLayout(context);
                    listLayout.setOrientation(LinearLayout.VERTICAL);
                    historyScrollView.addView(listLayout);

                    for (int i = 0; i < history.size(); i++) {
                        final String historyPath = history.get(i);
                        final View divider;
                        if (i > 0) {
                            divider = new View(context);
                            divider.setBackgroundColor(dividerColor);
                            LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                Math.max(1, dp(context, 1) / 2)
                            );
                            divLp.setMarginStart(dp(context, 16));
                            divLp.setMarginEnd(dp(context, 16));
                            listLayout.addView(divider, divLp);
                        } else {
                            divider = null;
                        }

                        LinearLayout row = new LinearLayout(context);
                        row.setOrientation(LinearLayout.VERTICAL);
                        row.setPadding(dp(context, 16), dp(context, 11), dp(context, 16), dp(context, 11));
                        row.setBackground(createRippleRoundedDrawable(Color.TRANSPARENT, rippleColor, 0));

                        TextView titleView = new TextView(context);
                        titleView.setText(NasPathSupport.extractDisplayName(historyPath));
                        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
                        titleView.setTypeface(mediumFont);
                        titleView.setTextColor(primaryTextColor);
                        titleView.setMaxLines(1);
                        titleView.setEllipsize(TextUtils.TruncateAt.END);
                        row.addView(titleView);

                        TextView pathView = new TextView(context);
                        pathView.setText(historyPath);
                        pathView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                        pathView.setTextColor(secondaryTextColor);
                        pathView.setMaxLines(1);
                        pathView.setEllipsize(TextUtils.TruncateAt.START);
                        pathView.setPadding(0, dp(context, 2), 0, 0);
                        row.addView(pathView);

                        row.setOnClickListener(v -> {
                            if (dialogHolder[0] != null) {
                                dialogHolder[0].dismiss();
                            }
                            navigateToPath(fragment, loader, context, historyPath);
                        });
                        row.setOnLongClickListener(v -> {
                            removeHistoryEntry(context, deviceId, historyPath);
                            int idx = listLayout.indexOfChild(row);
                            listLayout.removeView(row);
                            if (divider != null) {
                                listLayout.removeView(divider);
                            } else if (idx == 0 && listLayout.getChildCount() > 0) {
                                View first = listLayout.getChildAt(0);
                                if (!(first instanceof LinearLayout)) {
                                    listLayout.removeView(first);
                                }
                            }
                            if (listLayout.getChildCount() == 0) {
                                historyScrollView.setVisibility(View.GONE);
                            }
                            AndroidUi.toast(context, "已删除记录");
                            return true;
                        });

                        listLayout.addView(row, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ));
                    }

                    // Keep a fixed scrollable list height regardless of keyboard focus so visible count stays consistent.
                    int fixedListHeight = history.size() > 2 ? dp(context, 152) : ViewGroup.LayoutParams.WRAP_CONTENT;
                    container.addView(historyScrollView, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        fixedListHeight
                    ));
                }

                DialogInterface.OnClickListener onJump = (d, which) ->
                    navigateToPath(fragment, loader, context, input.getText().toString());

                Dialog dialog = createHyperOsDialog(context, loader, "远程路径跳转", container, onJump);
                dialogHolder[0] = dialog;

                input.setOnEditorActionListener((v, actionId, event) -> {
                    boolean enter = event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                        && event.getAction() == KeyEvent.ACTION_DOWN;
                    if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE || enter) {
                        dialog.dismiss();
                        navigateToPath(fragment, loader, context, input.getText().toString());
                        return true;
                    }
                    return false;
                });

                container.requestFocus();
                Window window = dialog.getWindow();
                if (window != null) {
                    window.setSoftInputMode(
                        WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN
                            | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    );
                }
                dialog.show();
            } catch (Throwable error) {
                Hooks.log("[MyHooks/" + getKey() + "] showJumpDialog failed: " + error);
            }
        });
    }

    private Dialog createHyperOsDialog(Context context,
                                       ClassLoader loader,
                                       String title,
                                       View contentView,
                                       DialogInterface.OnClickListener onJump) {
        try {
            Class<?> builderClass = Reflect.findClassIfExists(MIUIX_ALERT_BUILDER, loader);
            if (builderClass != null) {
                Constructor<?> ctor = builderClass.getConstructor(Context.class);
                Object builder = ctor.newInstance(context);
                try {
                    Reflect.callMethod(builder, "setMaterialEnabled", new Class<?>[]{boolean.class}, Boolean.TRUE);
                } catch (Throwable ignored) {
                }
                Reflect.callMethod(builder, "setCancelable", new Class<?>[]{boolean.class}, Boolean.TRUE);
                Reflect.callMethod(builder, "setTitle", new Class<?>[]{CharSequence.class}, title);
                Reflect.callMethod(builder, "setView", new Class<?>[]{View.class}, contentView);
                Reflect.callMethod(builder, "setPositiveButton",
                    new Class<?>[]{CharSequence.class, DialogInterface.OnClickListener.class}, "跳转", onJump);
                Reflect.callMethod(builder, "setNegativeButton",
                    new Class<?>[]{CharSequence.class, DialogInterface.OnClickListener.class}, "取消", null);
                Object dialog = Reflect.callMethod(builder, "create");
                if (dialog instanceof Dialog) {
                    return (Dialog) dialog;
                }
            }
        } catch (Throwable error) {
            Hooks.log("[MyHooks/" + getKey() + "] miuix AlertDialog fallback: " + error);
        }

        int theme = isNightMode(context)
            ? android.R.style.Theme_DeviceDefault_Dialog_Alert
            : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert;
        return new AlertDialog.Builder(context, theme)
            .setTitle(title)
            .setView(contentView)
            .setPositiveButton("跳转", onJump)
            .setNegativeButton("取消", null)
            .create();
    }

    @SuppressWarnings("unchecked")
    private void navigateToPath(Object fragment, ClassLoader loader, Context context, String rawInput) {
        try {
            Object vm = Reflect.callMethod(fragment, "getMNasViewModel");
            if (vm == null) {
                return;
            }
            Object rootFile = Reflect.callMethod(vm, "getRootFile");
            Object currentFile = Reflect.callMethod(vm, "getCurrentFile");
            String rootPath = getVFilePath(rootFile);
            String deviceId = resolveDeviceId(vm, rootFile, currentFile);
            if (TextUtils.isEmpty(deviceId)) {
                AndroidUi.toast(context, "未获取到远程设备信息");
                return;
            }

            String targetPath = NasPathSupport.normalizePath(rawInput, rootPath);
            if (TextUtils.isEmpty(targetPath)) {
                AndroidUi.toast(context, "路径不能为空");
                return;
            }

            Class<?> vfileClass = Reflect.findClass(VFILE_CLASS, loader);
            Constructor<?> vfileCtor = vfileClass.getDeclaredConstructor(String.class, String.class);
            vfileCtor.setAccessible(true);

            List<String> segmentPaths = NasPathSupport.buildSegmentPaths(rootPath, targetPath);
            List<Object> routeStack = (List<Object>) Reflect.callMethod(vm, "getRouteStack");
            routeStack.clear();

            Object targetVFile = null;
            for (int i = 0; i < segmentPaths.size(); i++) {
                String segPath = segmentPaths.get(i);
                Object vfile;
                if (i == 0 && rootFile != null && segPath.equals(rootPath)) {
                    vfile = rootFile;
                } else {
                    vfile = createDirectoryVFile(vfileCtor, segPath, deviceId);
                }
                routeStack.add(vfile);
                targetVFile = vfile;
            }
            if (targetVFile == null) {
                targetVFile = createDirectoryVFile(vfileCtor, targetPath, deviceId);
                routeStack.add(targetVFile);
            }

            captureDirSnapshot(fragment);
            Reflect.callMethod(vm, "set_currentFile", new Class<?>[]{vfileClass}, targetVFile);
            updatePathGallery(fragment, loader, rootPath, targetPath);
            Reflect.callMethod(vm, "refreshFiles", new Class<?>[]{boolean.class}, Boolean.TRUE);

            saveHistoryEntry(context, deviceId, targetPath, rootPath, false);
            Hooks.log("[MyHooks/" + getKey() + "] Jumped to: " + targetPath);
        } catch (Throwable error) {
            Hooks.log("[MyHooks/" + getKey() + "] navigateToPath failed: " + error);
            AndroidUi.toast(context, "路径跳转失败: " + error.getMessage());
        }
    }

    private Object createDirectoryVFile(Constructor<?> ctor, String path, String deviceId) throws Exception {
        Object vfile = ctor.newInstance(path, deviceId);
        Reflect.callMethod(vfile, "setAttributes", new Class<?>[]{int.class}, VFILE_ATTR_DIRECTORY);
        Reflect.callMethod(vfile, "setDisplayName", new Class<?>[]{String.class}, NasPathSupport.extractDisplayName(path));
        return vfile;
    }

    private void updatePathGallery(Object fragment, ClassLoader loader, String rootPath, String targetPath) {
        try {
            Object pathRouter = Reflect.callMethod(fragment, "getMPathRouter");
            if (pathRouter == null) {
                return;
            }
            Class<?> pathSegmentClass = Reflect.findClass(PATH_SEGMENT_CLASS, loader);
            Constructor<?> segCtor = pathSegmentClass.getDeclaredConstructor(String.class, String.class);
            segCtor.setAccessible(true);

            Object rootSegment = Reflect.callMethod(pathRouter, "getRoot");
            if (rootSegment == null && !TextUtils.isEmpty(rootPath)) {
                String rootDesc = (String) Reflect.callMethod(fragment, "getRootDescription");
                rootSegment = segCtor.newInstance(rootDesc == null ? "NAS" : rootDesc, rootPath);
            }

            if (rootSegment != null && NasPathSupport.isUnderRoot(targetPath, rootPath)) {
                Reflect.callMethod(
                    pathRouter,
                    "initPath",
                    new Class<?>[]{pathSegmentClass, String.class},
                    rootSegment,
                    targetPath
                );
            } else {
                Object targetSeg = segCtor.newInstance(NasPathSupport.extractDisplayName(targetPath), targetPath);
                Reflect.callMethod(
                    pathRouter,
                    "changeToPath",
                    new Class<?>[]{pathSegmentClass},
                    targetSeg
                );
            }
        } catch (Throwable error) {
            Hooks.log("[MyHooks/" + getKey() + "] updatePathGallery failed: " + error);
        }
    }

    private void captureDirSnapshot(Object fragment) {
        try {
            Object vm = Reflect.callMethod(fragment, "getMNasViewModel");
            if (vm == null) {
                return;
            }
            String currentPath = getVFilePath(Reflect.callMethod(vm, "getCurrentFile"));
            if (TextUtils.isEmpty(currentPath)) {
                return;
            }
            // Only snapshot directories that have finished loading so returning mid-load never corrupts state.
            Object uiStateLiveData = Reflect.callMethod(vm, "getUiState");
            Object uiState = uiStateLiveData == null ? null : Reflect.callMethod(uiStateLiveData, "getValue");
            if (uiState == null || !uiState.getClass().getSimpleName().contains("ShowSuccess")) {
                return;
            }
            Object recyclerObj = Reflect.callMethod(fragment, "getMContentRecyclerView");
            if (!(recyclerObj instanceof View)) {
                return;
            }
            View recyclerView = (View) recyclerObj;
            Object lm = Reflect.callMethod(recyclerObj, "getLayoutManager");
            if (lm == null) {
                return;
            }
            int firstPos = (int) Reflect.callMethod(lm, "findFirstVisibleItemPosition");
            if (firstPos < 0) {
                return;
            }
            int firstOffset = 0;
            Object firstViewObj = Reflect.callMethod(lm, "findViewByPosition", new Class<?>[]{int.class}, firstPos);
            if (firstViewObj instanceof View) {
                int decoratedTop = (int) Reflect.callMethod(lm, "getDecoratedTop", new Class<?>[]{View.class}, firstViewObj);
                firstOffset = decoratedTop - recyclerView.getPaddingTop();
            }
            Object liveData = Reflect.callMethod(vm, "get_fileItemVOList");
            Object voObj = liveData == null ? null : Reflect.callMethod(liveData, "getValue");
            Object nasObj = Reflect.callMethod(vm, "getNasFileList");
            if (!(voObj instanceof List)) {
                return;
            }
            List<?> voCopy = new ArrayList<>((List<?>) voObj);
            List<?> nasCopy = nasObj instanceof List ? new ArrayList<>((List<?>) nasObj) : null;
            synchronized (sDirSnapshots) {
                Map<String, DirSnapshot> map = sDirSnapshots.get(fragment);
                if (map == null) {
                    map = new HashMap<>();
                    sDirSnapshots.put(fragment, map);
                }
                map.put(currentPath, new DirSnapshot(firstPos, firstOffset, voCopy, nasCopy));
            }
        } catch (Throwable error) {
            Hooks.log("[MyHooks/" + getKey() + "] captureDirSnapshot failed: " + error);
        }
    }

    private void prepareSilentRestore(Object fragment, String targetPath) {
        if (TextUtils.isEmpty(targetPath)) {
            return;
        }
        try {
            DirSnapshot snapshot;
            synchronized (sDirSnapshots) {
                Map<String, DirSnapshot> map = sDirSnapshots.get(fragment);
                snapshot = map == null ? null : map.get(targetPath);
            }
            if (snapshot == null) {
                return;
            }
            Object vm = Reflect.callMethod(fragment, "getMNasViewModel");
            if (vm == null) {
                return;
            }
            synchronized (sPendingSnapshots) {
                sPendingSnapshots.put(fragment, snapshot);
            }
            synchronized (sSilentRefreshVms) {
                sSilentRefreshVms.put(vm, Boolean.TRUE);
            }
        } catch (Throwable error) {
            Hooks.log("[MyHooks/" + getKey() + "] prepareSilentRestore failed: " + error);
        }
    }

    private void applyPendingSnapshot(Object fragment, ClassLoader loader) {
        final DirSnapshot snapshot;
        synchronized (sPendingSnapshots) {
            snapshot = sPendingSnapshots.remove(fragment);
        }
        if (snapshot == null) {
            return;
        }
        try {
            Object vm = Reflect.callMethod(fragment, "getMNasViewModel");
            if (vm != null) {
                if (snapshot.nasFileList != null) {
                    Reflect.callMethod(vm, "setNasFileList", new Class<?>[]{List.class}, new ArrayList<>(snapshot.nasFileList));
                }
                Object liveData = Reflect.callMethod(vm, "get_fileItemVOList");
                if (liveData != null && snapshot.voList != null) {
                    Reflect.callMethod(liveData, "setValue", new Class<?>[]{Object.class}, new ArrayList<>(snapshot.voList));
                }
                // Clear any ShowLoading state immediately when returning before the child folder finished loading.
                Class<?> showSuccessClass = Reflect.findClassIfExists(UI_STATE_SHOW_SUCCESS, loader);
                if (showSuccessClass != null) {
                    Object instance = Reflect.findField(showSuccessClass, "INSTANCE").get(null);
                    Object uiStateLiveData = Reflect.callMethod(vm, "get_uiState");
                    if (uiStateLiveData != null && instance != null) {
                        Reflect.callMethod(uiStateLiveData, "setValue", new Class<?>[]{Object.class}, instance);
                    }
                }
            }
            Object recyclerObj = Reflect.callMethod(fragment, "getMContentRecyclerView");
            if (recyclerObj instanceof View) {
                final View recyclerView = (View) recyclerObj;
                final Object lm = Reflect.callMethod(recyclerObj, "getLayoutManager");
                if (lm != null) {
                    Reflect.callMethod(
                        lm,
                        "scrollToPositionWithOffset",
                        new Class<?>[]{int.class, int.class},
                        snapshot.firstPosition,
                        snapshot.firstOffset
                    );
                    recyclerView.post(() -> {
                        try {
                            int curPos = (int) Reflect.callMethod(lm, "findFirstVisibleItemPosition");
                            if (curPos != snapshot.firstPosition) {
                                Reflect.callMethod(
                                    lm,
                                    "scrollToPositionWithOffset",
                                    new Class<?>[]{int.class, int.class},
                                    snapshot.firstPosition,
                                    snapshot.firstOffset
                                );
                            }
                        } catch (Throwable ignored) {
                        }
                    });
                }
            }
        } catch (Throwable error) {
            Hooks.log("[MyHooks/" + getKey() + "] applyPendingSnapshot failed: " + error);
        }
    }

    private void recordCurrentPath(Object fragment, boolean fromBrowse) {
        try {
            Context context = getFragmentContext(fragment);
            if (context == null) {
                return;
            }
            Object vm = Reflect.callMethod(fragment, "getMNasViewModel");
            if (vm == null) {
                return;
            }
            Object rootFile = Reflect.callMethod(vm, "getRootFile");
            Object currentFile = Reflect.callMethod(vm, "getCurrentFile");
            String rootPath = getVFilePath(rootFile);
            String currentPath = getVFilePath(currentFile);
            String deviceId = resolveDeviceId(vm, rootFile, currentFile);
            saveHistoryEntry(context, deviceId, currentPath, rootPath, fromBrowse);
        } catch (Throwable ignored) {
        }
    }

    private void saveHistoryEntry(Context context, String deviceId, String path, String rootPath, boolean fromBrowse) {
        if (context == null || TextUtils.isEmpty(deviceId) || TextUtils.isEmpty(path)) {
            return;
        }
        if (path.equals(rootPath)) {
            return;
        }
        SharedPreferences prefs = context.getSharedPreferences(HISTORY_PREFS, Context.MODE_PRIVATE);
        String key = "history_" + deviceId;
        String updated = NasPathSupport.recordHistory(
            prefs.getString(key, ""),
            path,
            NasPathSupport.MAX_HISTORY,
            fromBrowse
        );
        prefs.edit().putString(key, updated).apply();
    }

    private List<String> loadHistory(Context context, String deviceId) {
        SharedPreferences prefs = context.getSharedPreferences(HISTORY_PREFS, Context.MODE_PRIVATE);
        return NasPathSupport.decodeHistory(prefs.getString("history_" + deviceId, ""));
    }

    private void removeHistoryEntry(Context context, String deviceId, String path) {
        SharedPreferences prefs = context.getSharedPreferences(HISTORY_PREFS, Context.MODE_PRIVATE);
        String key = "history_" + deviceId;
        String updated = NasPathSupport.removeHistory(prefs.getString(key, ""), path);
        prefs.edit().putString(key, updated).apply();
    }

    private static StateListDrawable createInputBackground(int fillColor, int radiusPx, int strokeWidthPx) {
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(fillColor);
        focused.setCornerRadius(radiusPx);
        focused.setStroke(Math.max(strokeWidthPx * 2, 2), HYPER_BLUE);

        GradientDrawable normal = new GradientDrawable();
        normal.setColor(fillColor);
        normal.setCornerRadius(radiusPx);
        normal.setStroke(strokeWidthPx, Color.TRANSPARENT);

        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{}, normal);
        return states;
    }

    private static RippleDrawable createRippleRoundedDrawable(int fillColor, int rippleColor, int radiusPx) {
        GradientDrawable content = new GradientDrawable();
        content.setColor(fillColor);
        content.setCornerRadius(radiusPx);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, null);
    }

    private static RippleDrawable createSolidPillDrawable(int fillColor,
                                                          int strokeColor,
                                                          int rippleColor,
                                                          int radiusPx,
                                                          int strokeWidthPx) {
        GradientDrawable content = new GradientDrawable();
        content.setColor(fillColor);
        content.setCornerRadius(radiusPx);
        content.setStroke(strokeWidthPx, strokeColor);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, null);
    }

    private static boolean isNightMode(Context context) {
        int uiMode = context.getResources().getConfiguration().uiMode;
        return (uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    private static Context getFragmentContext(Object fragment) {
        Object ctx = Reflect.callMethod(fragment, "getContext");
        return ctx instanceof Context ? (Context) ctx : null;
    }

    private static String getVFilePath(Object vfile) {
        if (vfile == null) {
            return null;
        }
        Object path = Reflect.callMethod(vfile, "getPath");
        return path instanceof String ? (String) path : null;
    }

    private static String resolveDeviceId(Object vm, Object rootFile, Object currentFile) {
        String id = getVFileDeviceId(rootFile);
        if (!TextUtils.isEmpty(id)) {
            return id;
        }
        id = getVFileDeviceId(currentFile);
        if (!TextUtils.isEmpty(id)) {
            return id;
        }
        Object nasId = Reflect.callMethod(vm, "getNasId");
        return nasId instanceof String ? (String) nasId : null;
    }

    private static String getVFileDeviceId(Object vfile) {
        if (vfile == null) {
            return null;
        }
        Object id = Reflect.callMethod(vfile, "getFromDeviceId");
        return id instanceof String ? (String) id : null;
    }

    private static int dp(Context context, int value) {
        return Math.round(TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value,
            context.getResources().getDisplayMetrics()
        ));
    }
}
