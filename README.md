# Drnux 0.5.3

面向 Android 10 及以上 ARM64 设备的实验版。点「新建容器」选择发行版、桌面环境和运行方式，默认使用无需 Root 的 PRoot。早期缺少发行版和桌面配置的容器继续按 Alpine 和 Weston 读取。

## 容器配置

[新建容器](docs/profiles/config.png) · [发行版](docs/profiles/distros.png) · [桌面环境](docs/profiles/sessions.png) · [容器列表](docs/profiles/containers.png)

[Xfce](docs/profiles/xfce.png) · [KDE Plasma](docs/profiles/kde.png) · [GNOME](docs/profiles/gnome.png) · [GNOME Mobile](docs/profiles/gnome-mobile.png)

| 发行版 | 基础系统来源 | 桌面软件源 |
| --- | --- | --- |
| Alpine 3.22.8 | 内置 ARM64，含 Weston 14 | apk，GNOME Mobile 额外使用 postmarketOS v25.06 |
| Ubuntu 24.04 LTS | LXC ARM64（北外、清华、上游） | APT |
| Debian 13 | LXC ARM64（北外、清华、上游） | APT |
| Arch Linux ARM | LXC ARM64（北外、清华、上游） | pacman，清华 TUNA 镜像 |
| Fedora 44 | LXC ARM64（北外、清华、上游） | DNF5，Android 兼容性待验证 |

- 每个发行版可以选仅终端、Weston、Xfce、KDE Plasma、GNOME。GNOME Mobile 使用移动版 Mutter 和 Shell，仅 Alpine 提供。选项表示有对应安装脚本，实测覆盖范围见[测试记录](docs/testing.md)。
- Alpine 的仅终端和 Weston 使用内置镜像，展开后约 354 MiB。其他配置需要联网。建议为大型桌面预留 2–6 GB，安装期间保持应用运行。网络环境需要能访问对应软件仓库和镜像站。
- Ubuntu、Debian、Arch Linux ARM 和 Fedora 使用 TMOE 旧版采用的北外和清华 LXC 镜像，LXC 上游也参与测速和失败切换。无有效本地缓存时优先访问 LXC 上游目录。上游读取或验签失败时，尝试镜像站提供的签名目录。验签通过后选择当前 ARM64 构建。每个源都用同一份签名清单中的 SHA-256 校验整包。有强 ETag 且支持 HTTP Range 的同源下载可续传。文件变化或换源时重新下载。
- 新建同发行版容器时，已下载的快照经本地验签和 SHA-256 校验后可断网复用。Alpine 继续使用内置 ARM64 镜像，既有容器的根文件系统保留原样。
- [快照目录和镜像站](app/src/main/java/dev/drnux/LxcImages.kt) · [镜像校验和解包](app/src/main/java/dev/drnux/RootImage.kt) · [桌面安装](app/src/main/assets/drnux-install) · [会话启动](app/src/main/assets/drnux-desktop)。基础镜像校验通过后才解包。桌面由客体包管理器联网安装，安装失败会保留基础系统，卡片支持「继续安装」和终端排查。即使运行方式选 chroot，安装软件阶段也使用 PRoot。
- Xfce 和缺少 devkit 的 GNOME Shell 在 Weston 内通过 XWayland 运行，具体手势取决于 X11 客户端。KDE Plasma 使用嵌套 KWin，较新版 GNOME 使用 Mutter devkit。GNOME Mobile 仅在容器提供锁屏服务时启用 Shell 的电源管理。图形会话异常退出后可以临时打开 Weston，容器仍会保存原先选择的桌面。

## 容器维护

- 容器卡片的菜单提供「启动诊断」，检查客体架构、PRoot 程序和加载器、运行目录以及简单的客体命令。选用 chroot 的容器也通过 PRoot 进行此检查，无需调用 su。
- 结束容器的终端、桌面和触控测试后，从卡片菜单「导出备份」。备份保存根文件系统、发行版、桌面配置、安装状态和等比缩放比例。系统文件选择器决定保存位置，备份未加密，可能包含容器中保存的私人文件。
- 从首页顶栏「容器工具」选择「从备份恢复」。导入可信的 Drnux 备份会创建新的 PRoot 容器并处理重名。备份跳过运行时目录，不还原文件所有者、特权位或扩展属性。当前导入格式为 Drnux 的 tar.gz 备份，TMOE 归档和任意第三方 rootfs 不在此入口的支持范围内。
- 设计来源见 [TMOE PRoot 参考记录](docs/tmoe-reference.md)。

## Material 3 界面

[首次使用](docs/m3/welcome.png) · [浅色](docs/m3/light.png) · [深色](docs/m3/dark.png) · [横屏](docs/m3/landscape.png) · [部署](docs/profiles/config.png) · [终端](docs/m3/terminal.png) · [全屏桌面](docs/windows/full.png) · [左侧工具条](docs/profiles/menu.png) · [键盘](docs/windows/keyboard.png)

前端使用 Kotlin、Android Views 和 Material Components 的 Material 3 DayNight 主题。青绿色调跟随系统明暗变化，桌面和终端保留 Linux 应用自己的配色。屏宽达到 720 dp 时使用双列卡片，屏高低于 700 dp 时将新建入口移到顶栏。主题切换时单独更新会话的工具栏和快捷键。

- [界面组件](app/src/main/java/dev/drnux/MaterialScreen.kt)
- [全屏桌面与左侧工具条](app/src/main/java/dev/drnux/DesktopActivity.kt) · [最近任务管理](app/src/main/java/dev/drnux/DesktopTasks.kt)
- [主页和会话](app/src/main/java/dev/drnux/MainActivity.kt)
- [主题](app/src/main/res/values/theme.xml) · [浅色](app/src/main/res/values/colors.xml) · [深色](app/src/main/res/values-night/colors.xml)

## 试用

1. 安装 [ARM64 调试包](https://github.com/c9X61Q/Drnux/releases/download/v0.5.3/Drnux-0.5.3-arm64-debug.apk)。选择「新建」，沿用 PRoot，点「部署」。
2. 先打开「触控测试」。在深色区域同时滑动两指，先抬起一指，另一指继续画。不同颜色的轨迹由 Linux 客户端绘制。
3. 返回容器卡片，点「打开桌面」。桌面画面会在手机可见区域内等比居中，四边完整可见。比例不同时留黑边，并避开刘海、圆角、系统栏和弹出的键盘。[KDE 横屏效果](docs/profiles/kde-fit-landscape.png) · [键盘弹出效果](docs/profiles/kde-fit-keyboard.png)。
   - 左侧箭头在桌面画面外。点箭头向右展开横向工具条。键盘图标调出或收起输入法，四格图标启动终端、编辑器和触控测试。「触控」可切换为单指鼠标。点左箭头或工具条外侧收起。
   - 点[百分比](docs/profiles/scale.png)选择 75% 至 200% 的桌面缩放。此设置改变 Linux 桌面的输出分辨率。画面仍完整适配屏幕。每个容器单独保存设置。Weston 和 KDE 随 Android 窗口和缩放设置调整输出，保留当前会话。Xfce 和 GNOME 系列维持启动时的输出尺寸，缩放设置下次打开桌面时生效。要让这几种桌面使用横屏分辨率，请在横屏状态下结束桌面并重新打开。中文输入取决于客户程序和输入法，当前镜像仅配备基本字体。
4. 返回列表会暂停桌面画面，保留进程。独立终端可在各容器间切换。启动桌面后，在相同容器的独立终端运行 `wev` 可以观察嵌套 Weston 的输入事件。每个桌面对应独立的 Android 最近任务卡片，按返回键放入后台，点「返回桌面」或最近任务卡片恢复。独立触控测试按返回直接退出。合成器在每个进程中只支持一个实例，当前设置四个进程槽位，最多保留四个图形窗口，含触控测试。Android 可能回收后台进程，任务卡片无法保证原来的进程仍在运行。
5. 卡片右上角的三点菜单可结束终端或桌面，终端、桌面和独立触控测试均已关闭时才可删除容器。记得保存工作，进程可能被 Android 回收，卸载应用会清空私有目录。

## 输入路径和权限

```text
Android SurfaceView / MotionEvent
  → Kotlin TouchRouter（pointer ID、移动、抬起和取消）
  → WLDroid / wlroots → wl_touch → 容器内 Weston → Wayland 应用
                              └→ 独立测试模式直接连接 weston-simple-touch
```

坐标按 Android 显示区域与 Wayland 输出尺寸映射。原生触控支持多指，手势的具体行为由 Linux 客户端决定。图形通道走应用私有目录中的 Unix socket。没有 VNC、无障碍服务、系统输入注入、物理触摸设备监听或虚拟内核触屏。网络和网络状态权限分别供 Linux 程序联网和读取部署时的 DNS 配置使用。AndroidX 还会合并应用自己的动态广播接收器保护权限。

PRoot 以应用 UID 运行。可选 chroot 模式启动时调用 su，在独立挂载命名空间内挂载 /dev 和 /proc，切换根目录后降到应用 UID 才运行客体程序。它依赖设备的 Root 管理器和系统策略，未经真实 Root 设备验证。环境共用 Android 应用身份，独立根目录只用于组织环境，请仅运行可信程序。

## 工程

应用逻辑位于 [Kotlin 源码](app/src/main/java/dev/drnux)。[部署与命令构造](app/src/main/java/dev/drnux/Containers.kt)、[图形与输入](app/src/main/java/dev/drnux/Desktop.kt)、[触点状态](app/src/main/java/dev/drnux/TouchRouter.kt)、[终端](app/src/main/java/dev/drnux/Console.kt) 分开维护。AGP 内置 Kotlin 支持。第三方终端沿用 Java 和 JNI，chroot 启动器使用 C。

项目使用 JDK 25、Android SDK 36、Gradle Wrapper 9.9.1。首次从 GitHub 检出源码后，运行以下命令下载并校验离线 Alpine 镜像，再构建 APK。已有镜像与此版本匹配时，脚本会直接复用。普通构建无需重新打包 Linux 或编译 NDK。

```sh
./tools/fetch-alpine.sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:assembleDebugAndroidTest :app:lintDebug
```

产物在 `app/build/outputs/apk/debug/app-debug.apk`。如修改 C 启动器或 PTY，可运行 `tools/build-native.sh`，默认 NDK 28.2.13676358。修改桌面配置后用 `python3 tools/pack.py <专用的干净根文件系统目录>` 重新打包，只影响之后新建的容器。打包脚本会写入该目录中的配置文件，请使用专用副本。镜像使用 gzip，文件头 DRX1，文件记录含相对路径、类型和文件内容或链接目标。解包时先写文件，再创建链接。删除时不跟随符号链接。

[镜像准备脚本](tools/prepare-image.sh) 供维护者在 x86_64 Linux 上重建。需要 apk.static 和可写入包属性的构建环境。脚本固定基础镜像校验值，软件包来自 Alpine v3.22 仓库，版本可变化。随包的 [133 个包清单](docs/alpine-packages.tsv) 对应此次构建。制作本次镜像时普通用户无法恢复部分目录权限与 gst-ptp-helper 的特权属性。部署仅用应用私有权限，未测试 PTP。首次使用已附带的 APK 无需执行此脚本。

### 许可证与第三方来源

Drnux 以 [GPL-3.0-only](LICENSE) 发布。各第三方组件保留其原有许可证。[第三方许可证和对应源码](docs/third-party-sources.md)。

- [WLDroid v0.0.5](https://github.com/Shelnutt2/wldroid/releases/tag/v0.0.5) 的 compositor-release.aar 及 proot-release.aar 中的 ARM64 可执行文件，已比对发行版 SHA-256。[PRoot 源码](https://github.com/Shelnutt2/proot/tree/fb60adb2f4a17329d85bb6ae6ed0686db8d5f528)。
- [Termux v0.118.3](https://github.com/termux/termux-app/tree/v0.118.3) 的 terminal-view 和 terminal-emulator，已调整资源包引用。无需另外安装 Termux。
- [Alpine 3.22.8 aarch64](https://dl-cdn.alpinelinux.org/alpine/v3.22/releases/aarch64/) 和 Weston 14.0.2。使用软件渲染。
- [LXC 镜像服务](https://images.linuxcontainers.org/) 和 [签名公钥来源](docs/tmoe-reference.md)，以及 [postmarketOS 公钥包与移动桌面](https://mirror.postmarketos.org/postmarketos/v25.06/aarch64/)。
- 通过 Gradle 引入 OkHttp 4.12.0 下载 rootfs，使用 Apache Commons Compress 1.28.0 和 XZ for Java 1.9 读取 tar 和 xz，使用 Bouncy Castle 1.86 验证 LXC OpenPGP 签名。

详见 [测试说明](docs/testing.md) 和 [许可文件](licenses/)。这是本地开发用调试版。公开分发前需核对所包含的包和对应源码分发要求。
