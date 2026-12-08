# MyHooks

MyHooks 使用 libxposed API 102，需要支持 API 102 的 LSPosed。开启功能时，模块会为已安装的目标申请缺少的作用域；在 LSPosed 通知中确认即可。关闭功能会保留已授权的作用域。

## 当前已实现

- QQ/TIM 合并转发头像：在聊天记录中长按头像可打开预览。已适配 QQ 9.3.85 的原生长按入口，优先读取当前消息的 `multiTransInfo.fromFaceUrl`。
- 哔哩哔哩：图片弹窗和动态大图页自动点击“查看原图”。在 8.60.0 的多图动态中，翻页后仅加载当前图片的原图。
- YouTube：首页右侧开关控制整组功能，点击「YouTube」可分别设置「长按保存图片」「Shorts 相对滑动进度条」和「分享完整链接」。在 Shorts 底部进度条左右滑动，从当前播放位置快进或回退。分享和复制时，`youtu.be` 短链会展开为 `https://www.youtube.com/watch?v=视频ID`，保留时间戳和播放列表。
- YouTube 长按保存图片。授权 YouTube 作用域并重启应用，长按已加载的帖子配图、封面或头像，即可将图片保存到 `Pictures/YouTube`。头像和帖子优先下载图片服务器提供的完整尺寸，视频封面优先下载最高画质版本。Shorts 评论和回复中的动图会按源文件格式保存。源图不可用时，静图保存当前预览，动图保存当前帧，并在提示中标明。
- 应用高刷与画质增强：在模块首页点此项可搜索、勾选应用。系统框架为所选应用的前台主窗口请求高刷，并为已适配的双芯视频增强场景请求 120 Hz。电量和性能（`com.miui.powerkeeper`）按同一列表过滤应用级 60 Hz 限制。首次启用需授权这两个作用域并重启设备，之后编辑列表只需重新进入应用。
- HyperOS SystemUI：隐藏手势提示线并保留旋转建议和全屏手势
- Unreal 引擎画质控制：点击首页入口，在顶部切换 Fortnite 和「怪物猎人：旅人」。帧率和 3D 比例可点选常用档或点击当前数值精确输入，抗锯齿和可展开的画质增强项均按游戏自动保存。每个游戏有独立开关与配置，Fortnite 沿用原有设置。首次授权对应游戏的作用域后重启游戏。

Fortnite 的适配按物理屏幕尺寸设置窗口和场景像素预算。MHOutlanders 使用标准 UE 移动渲染参数；该版本的日志没有可用的明文画质回读，前台每 10 秒重新提交开启锁定的目标，抗锯齿、纹理过滤和骨骼模型细节距离按实验项展示，尚未验证实战效果；布料物理仅在 Fortnite 提供。两款游戏的后台任务都在游戏暂停时停止。
- HyperOS 手机管家：快充通知触发时自动启用快充加速
- Microsoft RDP：首页「RDP」右侧开关控制整组功能，点击该行可在弹窗中分别开关「会话控件增强」和「横屏使用刘海区域」。会话控件默认隐藏悬浮栏，三指轻触可临时呼出，长按音量减可切换原生键盘。更改开关后重启 Windows App 生效。

### Fortnite 44.00

原 mod 的 Java 配置层向游戏提供屏幕尺寸和 DPI，悬浮菜单通过 JNI 读写目标帧率、3D 比例与画质档。菜单每 5 秒刷新读数，开启锁定后每 10 秒检查偏差。菜单中的「当前帧率」读的是引擎设置值，实际出帧可用训练岛的性能报告或 Android 合成层呈现时间核对。

MyHooks 在游戏启动时按物理屏幕设置窗口 DPI 和场景像素预算。帧率和渲染比例分别通过 Unreal 的帧上限、Android 帧节奏与屏幕百分比设置应用。前台控制器跟踪游戏重新应用设置的日志，切换大厅和对局时重新检查锁定项，游戏暂停时停止检查。

抗锯齿可跟随游戏，或选高质量 TAA、SMAA。角色布料控制已有服装的布料模拟；高清纹理过滤使用零 Mip 偏移和 16 倍各向异性过滤；史诗场景细节调整移动端已有的场景质量组和骨骼模型细节距离。可用的纹理、着色器和模型层级由 Android 客户端资源决定。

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
