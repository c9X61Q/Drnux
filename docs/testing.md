# 验证记录

## 0.5.3

| 范围 | 结果 |
| --- | --- |
| KDE 旋转 | API 36 模拟器开启模拟刘海。以 150% 从竖屏切到横屏，再转回竖屏。KWin 和 Plasma Shell 进程保持不变。横屏完整显示桌面和底部任务栏，收起后的工具按钮位于桌面左侧留白区 |
| 软键盘 | KDE 横屏弹出输入法后，画面整体缩进键盘上方。Android 合成器在弹出前后都使用 1457 × 636 的完整源画面 |
| 固定输出 | Xfce 从竖屏切到横屏，681 × 1473 的桌面等比居中，两侧留黑边，顶部和底部面板完整。保存 200% 设置时，当前会话的输出和进程保持不变。保持横屏重开后使用 1094 × 477 的横屏输出。GNOME 和 GNOME Mobile 的固定输出、各档缩放和旋转适配由单元测试覆盖 |
| 双指触控 | 独立触控测试和嵌套 Weston 均通过。独立触控三段轨迹的像素计数为 297 / 309 / 130，嵌套 Weston 为 332 / 345 / 146 |
| 构建 | ARM64 调试 APK 构建、签名、SHA-256 校验均通过。33 项单元测试通过，覆盖安全区、画面等比居中、旋转、软键盘和固定输出。Android Lint 为 0 错误、48 警告。未覆盖安装到实体手机 |

[KDE 横屏](profiles/kde-fit-landscape.png) · [KDE 弹出键盘](profiles/kde-fit-keyboard.png) · [Xfce 保持竖屏比例](profiles/xfce-fit-landscape.png)

## 0.5.2

| 范围 | 结果 |
| --- | --- |
| KDE 旋转 | 在 API 36 模拟器对照版使用 KDE Plasma 6.3 和相同的 WLDroid 合成器。旧版竖屏启动后旋转，画面只占 2400 像素宽窗口中间的 486 像素。新版随窗口在 1080 × 2400 和 2400 × 1080 之间切换，KWin 和 Plasma Shell 进程保持运行。横屏可点开 KDE 左下角应用菜单 |
| 缩放与键盘 | 横屏切换至 150% 后，KWin 输出变为 1600 × 720。打开 Android 输入法时，Wayland 输出维持该尺寸。单元测试覆盖双向旋转、等比缩放、键盘留白和 XWayland 会话的固定输出 |
| 构建 | ARM64 调试 APK 构建、签名和 SHA-256 校验通过。31 项单元测试通过，Android Lint 为 0 错误、47 警告。未覆盖安装到实体手机 |

[修复前](profiles/kde-landscape-before.png) · [修复后](profiles/kde-landscape.png)

设计参考 [AVNC 的窗口与画面尺寸处理](https://github.com/gujjwal00/avnc/blob/1e209d630d106d1901f6d8bec671da6c41c2f18a/app/src/main/java/com/gaurav/avnc/ui/vnc/LayoutManager.kt)。Drnux 通过 Wayland 的尺寸配置让 KWin 重新布局。Xfce 和 GNOME 保持固定输出，以兼容已有的嵌套会话。

## 0.5.1

| 范围 | 结果 |
| --- | --- |
| 构建 | ARM64 调试 APK 构建、签名和 SHA-256 校验通过。28 项单元测试通过，Android Lint 为 0 错误、47 警告 |
| LXC 镜像 | Ubuntu 24.04、Debian 13、Arch Linux ARM 和 Fedora 44 的实际 ARM64 文件均通过发布方签名清单和整包 SHA-256 校验。四个发行版在 API 36 模拟器均完成联网下载、解包和仅终端容器创建 |
| 缓存与换源 | Debian 13 冷缓存部署成功。关闭 Wi-Fi 和移动数据后复用缓存创建第二个容器，两个容器的 `/usr/bin/env` 摘要一致。回归测试覆盖元数据篡改、目录备用源、滚动快照、延迟排序、损坏镜像回退及同源续传 |
| 测试边界 | 模拟器用于验证基础系统部署，未验证 ARM64 PRoot 实际运行、桌面软件安装和桌面启动。未安装到手机 |

## 0.5.0

| 范围 | 结果 |
| --- | --- |
| 构建 | ARM64 调试 APK 构建、签名和 SHA-256 校验通过。20 项单元测试通过，Android Lint 为 0 错误、47 警告 |
| 镜像 | API 36 模拟器联网部署 Debian 13 后，关闭 Wi-Fi 和移动数据，使用同一份缓存再次部署成功。单元测试覆盖损坏缓存重下、同源断点续传、ETag 变化后重下，以及延迟排序和失败换源 |
| 启动诊断 | API 36 x86_64 对照版的 Alpine 客体命令启动成功。ARM64 安装包在 x86 模拟器的转译环境里报告客体启动检查超时 |
| 备份与恢复 | 通过 Android 文件选择器导出 Debian 13，再恢复成同名副本。原容器保留。抽查两个系统文件的 SHA-256 一致。回归测试覆盖执行权限、客体绝对符号链接、截断归档、路径越界以及运行时互斥 |
| 多点触控 | API 36 x86_64 对照版的独立触控测试和 Weston 150% 测试通过，两段触点轨迹及抬起一指后的继续轨迹均可见 |

## 0.4.1

| 范围 | 结果 |
| --- | --- |
| 构建 | ARM64 调试 APK 的签名和 SHA-256 校验通过。12 项测试通过，Android Lint 为 0 错误、46 警告 |
| 自动选源 | 回归测试覆盖并行探测、最低延迟优先、截断和校验失败后切换、Range 探测失败后保留为最后候选，以及全部失败后清理临时文件 |
| 线上镜像 | 从 gh-proxy.com 完整下载了 Ubuntu、Debian 和 Arch Linux ARM，Debian 也从 ghproxy.net 下载成功。Fedora 的 Princeton 和 FCIX 镜像均下载成功。上述文件 SHA-256 与内置值一致。ghproxy.net 的 Ubuntu 和 Arch Linux ARM 整包测试超过 120 秒未完成 |
| 模拟器 | API 36 上通过应用界面完成 Debian 13、Ubuntu 24.04 LTS、Fedora 44 和 Arch Linux ARM 的仅终端部署，检查了根文件系统和容器元数据。首次启动曾触发无响应提示，重启后未再出现。本轮未在真机安装 |

[Arch Linux ARM 下载进度与当前镜像源](profiles/rootfs-source.png)

## 0.4.0

| 范围 | 结果 |
| --- | --- |
| 构建与签名 | ARM64 调试包和独立触控测试包已构建，APK 签名与 SHA-256 校验通过。9 项 Kotlin 测试通过，Android Lint 为 0 错误、46 警告 |
| 基础系统 | Alpine 离线部署通过。Ubuntu、Debian、Arch Linux ARM、Fedora 的实际 ARM64 下载文件均通过 SHA-256 校验和解包测试。Debian 的仅终端配置通过应用界面完成部署 |
| Alpine 桌面启动 | API 36 x86_64 模拟器对照版已显示 Weston、Xfce、KDE Plasma 6.3、GNOME 48 和 GNOME Mobile 48 桌面。对照版的 Alpine 包通过本地缓存使用上游签名索引。GNOME Mobile 已验证安装脚本从包内资源生成两个兼容文件，Shell 在无锁屏服务的容器中进入桌面。GNOME 和 GNOME Mobile 分别确认使用 1080 × 2400 和 720 × 1600 的 XWayland 输出 |
| 任务与缩放 | 容器桌面与管理页分别出现在 Android 最近任务里。Xfce 从 100% 切换到 150%、拖动画面后原进程仍在，返回后最近任务保留。Weston 150% 使用 720 × 1600 输出 |
| 多点触控 | 模拟器对照版的直接测试和 Weston 150% 测试均返回成功。第一条线、第二条线前段、第一指抬起后第二条线后段的彩色像素计数分别为 293 / 308 / 127 和 316 / 330 / 137 |
| ARM64 真机 | 已覆盖安装并确认 versionName 0.4.0、versionCode 4。本轮应用内测试在模拟器完成 |
| 待实测 | Ubuntu、Debian、Arch Linux ARM、Fedora 的各桌面组合，Fedora DNF5 的 Android 兼容性，Root chroot，以及新桌面自身的多指手势 |

[发行版设置](profiles/distros.png) · [桌面设置](profiles/sessions.png) · [左侧工具条](profiles/menu.png) · [实时缩放](profiles/xfce-150.png) · [150% 缩放下的双指画线](profiles/weston-150-touch.png)

## 早期版本

| 范围 | 本次结果 |
| --- | --- |
| Kotlin 单元测试 | 4 项通过。覆盖触点 ID、抬指顺序、十指取消、镜像展开和符号链接安全删除 |
| Android 构建 | ARM64 调试 APK 和测试 APK 均已构建，签名验证通过。Android Lint 为 0 错误、43 警告，涉及依赖版本、终端私有 API、资源和可访问性等 |
| Material 3 | 验证了空状态、创建对话框、两容器列表、320 dp 窄屏、横屏双列、系统深浅模式实时切换、终端快捷键、图形工具栏及应用菜单。截图中的运行会话来自模拟器对照版 |
| ARM64 客体 | 在 Linux 主机使用 PRoot 和 QEMU 运行内置 Alpine 根目录，嵌套 Weston 启动并加载桌面，weston-simple-touch 成功提交首帧 |
| Android 模拟器 | API 36，x86_64。原 ARM64 包可以安装和部署，模拟器的 ARM 转译层不支持该 PRoot 的系统调用跟踪，客体进程未能正常启动 |
| 模拟器对照版 | 应用逻辑及 ARM64 合成器沿用主工程，测试使用同源 x86_64 PRoot、Alpine x86_64 和使用 clone 分支的 musl 1.2.5。使用 Pixman。对照镜像的部分 Mesa 和 LLVM 文件下载失败，未用于交付的 ARM64 镜像 |
| 对照版实测 | 创建两个环境、运行命令、打开图形终端、切换并恢复同一桌面进程、在嵌套桌面内画线。双指测试检查独立 Linux 客户端的渲染区域，第一条轨迹 334 个彩色像素，第二条前段 345 个，第一指抬起后后段 148 个 |
| Android 17 ARM64 真机，0.2.0 | PRoot 离线部署 Alpine 3.22.8 成功。独立终端及 Weston 14.0.2 图形终端均运行了命令。真机独立双指自动化测试通过，像素计数 299 / 308 / 132。桌面内测试未能定位半透明画布，后续在模拟器上修正检测 |
| 0.3.0 模拟器对照版 | 已验证两个桌面和管理页独立进最近任务，切换后进程保留，关闭一个窗口不影响另一个。左侧把手展开、触控与鼠标切换、应用菜单、软键盘缩放通过。独立双指测试计数 293 / 308 / 127，桌面内为 273 / 286 / 117 |
| 0.3.0 手机覆盖更新 | 仅安装，确认 versionCode 3，原有 Alpine 1 元数据保留。没有启动新版 |
| 仍需验证 | 新窗口功能在 ARM64 手机上的实际表现、真人双指操作、长时间后台保活和 Root chroot |

[真机终端](device/terminal.png) · [真机 Weston](device/desktop.png) · [真机直接双指](device/touch.png) · [模拟器嵌套 Weston 双指](windows/desktop-touch.png)

[容器管理截图](m3/light.png) · [双指触控实测画面](m3/touch.png)

## ARM64 设备回归

先在专用测试设备安装主 APK，使用默认 PRoot 创建一个测试环境。测试会重新启动应用，请先保存工作并关闭全部桌面窗口。测试程序使用 Android Instrumentation 在应用内部派发两组 MotionEvent，在 Linux 客户端着色后读取画面，只将测试区域保存到应用缓存。测试工具与用户安装的应用分包。

```sh
adb -s "$SERIAL" install -r dist/Drnux-0.4.0-arm64-debug.apk
# 首次启动，创建一个 PRoot 测试容器后再继续
adb -s "$SERIAL" install -r dist/Drnux-0.4.0-touch-test.apk
adb -s "$SERIAL" shell am instrument -w dev.drnux.test/dev.drnux.TouchCheck
adb -s "$SERIAL" exec-out run-as dev.drnux cat cache/touch-check.png > touch-check.png
adb -s "$SERIAL" shell am instrument -w -e mode desktop dev.drnux.test/dev.drnux.TouchCheck
adb -s "$SERIAL" exec-out run-as dev.drnux cat cache/desktop-check.png > desktop-check.png
```

成功时返回 INSTRUMENTATION_CODE 为 -1，并打印 first、second、continued 三个像素计数。计数取决于显示分辨率。多点测试只验证触摸传输，应用自身还需实现缩放、惯性滚动等手势。
