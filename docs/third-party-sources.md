# 第三方组件和源码

Drnux 应用代码以 [GPL-3.0-only](../LICENSE) 发布。第三方组件保留各自的许可证和版权声明，随 APK 提供的许可文件位于 [licenses](../app/src/main/assets/licenses)。

| 组件 | 对应源码与构建说明 |
| --- | --- |
| Termux 0.118.3 | [上游源码](https://github.com/termux/termux-app/tree/v0.118.3)。项目中的修改位于 [terminal](../terminal) 和 [PTY JNI](../tools/pty/termux.c)，JNI 构建脚本位于 [tools/build-native.sh](../tools/build-native.sh)。参见 [Termux 许可说明](../licenses/Termux.md) |
| WLDroid 0.0.5 | [上游标签](https://github.com/Shelnutt2/wldroid/tree/v0.0.5) 和 [构建使用的子模块](https://github.com/Shelnutt2/wldroid/tree/v0.0.5/external)。先用 `git clone --recurse-submodules --branch v0.0.5 https://github.com/Shelnutt2/wldroid.git` 检出源码，再参照其构建说明。Drnux 使用该标签发布的 compositor AAR。参见 [MIT 许可](../licenses/WLDroid.txt) |
| PRoot | [WLDroid 发行包里的 PRoot 对应源码](https://github.com/Shelnutt2/proot/tree/fb60adb2f4a17329d85bb6ae6ed0686db8d5f528)。参见 [PRoot 许可](../licenses/PRoot.txt) |
| Alpine 3.22.8 和 Weston | [镜像软件包及许可证](alpine-packages.tsv)、[对应 Alpine aports 提交和软件包版本](alpine-source-revisions.tsv)、[Alpine v3.22 源码归档](https://distfiles.alpinelinux.org/distfiles/v3.22/)。将表中的提交哈希填入 [aports 仓库](https://github.com/alpinelinux/aports) 的提交路径，按软件包 origin 找到对应 APKBUILD。各 APKBUILD 列出原始源码、构建步骤和补丁。Drnux 在镜像内加入的 [桌面配置](../guest) 和 [打包工具](../tools/pack.py) 也在此仓库中 |
| Java 与 Kotlin 依赖 | 组件及精确版本见 [Gradle 配置](../app/build.gradle)。依赖及其对应源码包可从 [Google Maven](https://maven.google.com/) 或 [Maven Central](https://central.sonatype.com/) 获取 |

Ubuntu、Debian、Arch Linux ARM 和 Fedora 的基础镜像由应用从上游镜像服务下载，不包含在 APK 内。
