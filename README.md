# MyHooks

MyHooks 使用 libxposed API 102，需要支持 API 102 的 LSPosed。开启功能时，模块会为已安装的目标申请缺少的作用域；在 LSPosed 通知中确认即可。关闭功能会保留已授权的作用域。

首页各分组按 Hook 首次加入项目的时间从早到晚排列。新增 Hook 追加到 `HookRegistry.HOOKS` 末尾，已有功能改名或合并分组不改变原来的先后顺序。

## 当前已实现

- 雷神加速器（`com.nn.accelerator.box`，3.0.1 / 701）：首页右侧开关控制整组功能，点击「雷神加速器」可分别设置「自动暂停计时」和「去除开屏广告」。确认停止手游或本机热点/Wi-Fi 转发加速时，同时调用原生接口暂停计时；计时开启且连续 3 分钟未加速时自动暂停，开始倒计时和暂停时弹出提示，并在「我的」页计时状态栏实时显示倒计时，重新加速会重置等待。仅处理可暂停时长，活动时长沿用应用规则；启动时跳过第三方及官方开屏广告。暂停请求需要联网，后台监控依赖宿主进程运行；失败后会在未加速时重试。首次授权作用域后重启加速器，诊断信息见 LSPosed 日志 `[MyHooks/NN]`。
- QQ/TIM 合并转发头像：在聊天记录中长按头像可打开预览。已适配 QQ 9.3.85 的原生长按入口，优先读取当前消息的 `multiTransInfo.fromFaceUrl`。
- 哔哩哔哩（`tv.danmaku.bili`）：首页「哔哩哔哩」右侧开关控制整组功能，点击该行可在弹窗中分别开关「图片自动点击查看原图」和「修复横屏直播弹幕不显示」。前者在图片弹窗和动态大图页自动点击「查看原图」，在 8.60.0 的多图动态中翻页后仅加载当前图片原图；后者拦截 `ChronosPackage.createPackageFromFile`，绕过热更新直播弹幕包（`3.21.0`）新增的 `_cutoutMask`（`CropNode`）遮罩节点，修复 8.60.0 原生 Chronos 引擎将横屏直播弹幕裁空的问题（诊断日志标记为 `[MyHooks/bili_live_danmaku_cutout_fix]`）。
- YouTube：首页右侧开关控制整组功能，点击「YouTube」可分别设置「长按保存图片」「Shorts 相对滑动进度条」和「分享完整链接」。在 Shorts 底部进度条左右滑动，从当前播放位置快进或回退。分享和复制时，`youtu.be` 短链会展开为 `https://www.youtube.com/watch?v=视频ID`，保留时间戳和播放列表。
- YouTube 长按保存图片。授权 YouTube 作用域并重启应用，长按已加载的帖子配图、封面或头像，即可将图片保存到 `Pictures/YouTube`。头像和帖子优先下载图片服务器提供的完整尺寸，视频封面优先下载最高画质版本。Shorts 评论和回复中的动图会按源文件格式保存。源图不可用时，静图保存当前预览，动图保存当前帧，并在提示中标明。
- 应用高刷与画质增强：在模块首页点此项可搜索、勾选应用。系统框架为所选应用的前台主窗口请求高刷，并为已适配的双芯视频增强场景请求 120 Hz。电量和性能（`com.miui.powerkeeper`）按同一列表过滤应用级 60 Hz 限制。首次启用需授权这两个作用域并重启设备，之后编辑列表只需重新进入应用。
- HyperOS SystemUI：隐藏手势提示线并保留旋转建议和全屏手势
- 长截图底部重复修复：在导航栏实际占位为零时，修正系统截图备用滚动流程读取的导航栏高度，避免把第一屏底部内容重复覆盖到长图末尾。应用自身固定底栏仍由截图程序识别。已适配 HyperOS 4 系统截图 `RELEASE-1.6.3.47-11051508`；首次开启需授权「系统截图」作用域并重启截图应用，诊断日志标记为 `[MyHooks/long_screenshot_footer]`。
- Unreal 引擎画质控制：点击首页入口，在顶部切换 Fortnite 和「怪物猎人：旅人」。帧率和 3D 比例可点选常用档或点击当前数值精确输入，抗锯齿和可展开的画质增强项均按游戏自动保存。每个游戏有独立开关与配置，Fortnite 沿用原有设置。首次授权对应游戏的作用域后重启游戏。

Fortnite 的适配按物理屏幕尺寸设置窗口和场景像素预算。MHOutlanders 使用标准 UE 移动渲染参数；该版本的日志没有可用的明文画质回读，前台每 10 秒重新提交开启锁定的目标，抗锯齿、纹理过滤和骨骼模型细节距离按实验项展示，尚未验证实战效果；布料物理仅在 Fortnite 提供。两款游戏的后台任务都在游戏暂停时停止。
- HyperOS 手机管家（`com.miui.securitycenter`）：首页「手机管家」右侧开关控制整组功能，点击该行可在弹窗中分别开关「快充通知自动启用」和「AI 智控解除第三方应用限制」。前者在快充加速通知触发时自动执行「立即使用」；后者通过 DexKit 定位 `agentCtlAppWhiteList` 白名单方法并扩展为本机全部已安装应用，同时保持 AI 智控开关可见，解除「AI 识屏和智控 -> AI 智控 -> 应用管理」对第三方应用的隐藏限制（诊断日志标记为 `[MyHooks/securitycenter_ai_control_all_apps]`）。
- Microsoft RDP：首页「RDP」右侧开关控制整组功能，点击该行可在弹窗中分别开关「会话控件增强」和「横屏使用刘海区域」。会话控件默认隐藏悬浮栏，三指轻触可临时呼出，长按音量减可切换原生键盘。更改开关后重启 Windows App 生效。
- 小米文件管理远程路径跳转（`com.android.fileexplorer`）：在远程 NAS / 电脑磁盘目录页路径栏新增「跳转」按钮，也可长按路径胶囊呼出 HyperOS 样式弹窗，支持直接输入或粘贴路径（自动转换 Windows 盘符路径为 `/root_<盘符>` 格式）、复制当前路径、按设备自动记住最近访问的 10 条路径（自动折叠连续父目录），并在返回上一级目录时记住并恢复原来的滚动位置。首次开启需授权「文件管理」作用域并重启应用，诊断日志标记为 `[MyHooks/fileexplorer_nas_path_jump]`。
- 超级小爱（`com.miui.voiceassist`）：首页「超级小爱」右侧开关控制整组功能，点击该行可在弹窗中分别开关「超级小爱专家模式新会话隔离」和「禁止生成外部空 audio 目录」。前者在浮窗或语音重新唤起专家模式触发新对话（`setRenewSession(true)`）时自动截断默认主会话 `osbot.main` 的旧上下文并推进锚点（不删本地历史，不影响全屏独立话题）；后者拦截蓝牙语音 SDK 调试路径拼接，阻止在 `/sdcard` 根目录生成无用的 `com.miui.voiceassist/audio` 空目录。首次开启需授权「超级小爱」作用域并重启超级小爱。
- 小米互联禁止生成外部目录（`com.milink.service`）：拦截乐播投屏 SDK（`com.hpplay.common.utils.ContextPath`）在 `/sdcard` 根目录创建 `Xiaomi/com.milink.service/source/sdk` 空目录结构及冗余的 `lecast` 鉴权备份文件，鉴权信息继续通过应用私有 `SharedPreferences` 读写。首次开启需授权「小米互联通信服务」作用域并重启服务，诊断日志标记为 `[MyHooks/milink_block_hpplay_external_dir]`。
- 屏幕录制回退旧版悬浮窗（`com.miui.screenrecorder`）：通过 DexKit 定位 `IslandCompat` 的超级岛可用性判断方法并强制返回 `false`，禁用屏幕录制超级岛交互，自动回退为旧版悬浮窗录屏与旧版设置项，同时保留录制完成通知。首次开启需授权「屏幕录制」作用域并重启屏幕录制，诊断日志标记为 `[MyHooks/screenrecorder_legacy_float]`。

### Fortnite 44.00

原 mod 的 Java 配置层向游戏提供屏幕尺寸和 DPI，悬浮菜单通过 JNI 读写目标帧率、3D 比例与画质档。菜单每 5 秒刷新读数，开启锁定后每 10 秒检查偏差。菜单中的「当前帧率」读的是引擎设置值，实际出帧可用训练岛的性能报告或 Android 合成层呈现时间核对。

MyHooks 在游戏启动时按物理屏幕设置窗口 DPI 和场景像素预算。帧率和渲染比例分别通过 Unreal 的帧上限、Android 帧节奏与屏幕百分比设置应用。前台控制器跟踪游戏重新应用设置的日志，切换大厅和对局时重新检查锁定项，游戏暂停时停止检查。

抗锯齿可跟随游戏，或选高质量 TAA、SMAA。角色布料控制已有服装的布料模拟；高清纹理过滤使用零 Mip 偏移和 16 倍各向异性过滤；史诗场景细节调整移动端已有的场景质量组和骨骼模型细节距离。可用的纹理、着色器和模型层级由 Android 客户端资源决定。

### 雷神加固兼容

当前 arm64 安装包需要兼容其 LSPosed 环境检测。模块在主进程和同包子进程启动时加载 `libnncompat.so`，核对加固库的完整文件指纹及目标指令后，仅修改进程内的三处检测位置，不改动加速器 APK。计时监控只运行在主进程。兼容库匹配当前设备 Android 17 的线程入口，未知库或入口会跳过修改并记录日志。

原生源码为 `app/src/main/cpp/nn_compat.c`，预编译 arm64 库随项目提供。修改源码后运行 `bash tools/build-nn-native.sh` 再构建 APK；Termux 使用本机 clang，其他环境需设置 `ANDROID_NDK_HOME`。计时状态机测试运行 `bash tests/nn/run.sh`。当前账号使用不可暂停的活动时长，未进行可暂停时长的服务端扣时实测。

## 结构

- `app/src/main/java/moe/frisk/myhooks/HookEntry.java`
  Xposed 入口
- `app/src/main/java/moe/frisk/myhooks/AppHook.java`
  单个 Hook 的统一接口
- `app/src/main/java/moe/frisk/myhooks/HookRegistry.java`
  Hook 注册表
- `app/src/main/java/moe/frisk/myhooks/qq/`
  QQ/TIM 相关 Hook

## 添加新的应用 Hook

1. 新建一个实现 `AppHook` 的对象
2. 填好 `key` 和 `targetPackages`
3. 在 `onPackageLoaded` 里写对应应用的 Hook 逻辑
4. 把它注册到 `HookRegistry.HOOKS`

这样可以把不同应用的 Hook 放在同一个模块里，而不用给每个目标单独维护一个仓库。
