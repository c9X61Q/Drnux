# TMOE PRoot 参考记录

[TMOE 的 `2` 分支](https://gitee.com/mo2/linux/tree/2) 提供 POSIX Shell 入口和 AWK 安装程序。原链接末尾的 `2.awe` 返回 404，实际文件是 [`2.awk`](https://gitee.com/mo2/linux/blob/2/2.awk)。它会寻找或下载旧版管理器，容器部署逻辑位于归档的 [2021 分支](https://gitee.com/mo2/linux/tree/2021/share/old-version)。以下对照基于归档提交 `94ea399`，只阅读源码。

| 能力 | TMOE 的做法 | Drnux 可借鉴的部分 |
| --- | --- | --- |
| rootfs 下载与复用 | [安装脚本](https://gitee.com/mo2/linux/blob/94ea399a2a2c9371f33c1cce42c3c3caa9bf0463/share/old-version/share/container/install#L199) 保存下载文件，文件已存在时跳过下载。使用 aria2 分段，LXC 下载有备用镜像 | 用应用私有目录保存经校验的镜像，按镜像 SHA-256 复用。现有按延迟选源和固定摘要校验保留。下载中断时可先为同源实现续传，检查 HTTP Range 响应与远端文件标识，完成后仍做整包校验 |
| PRoot 启动诊断 | [启动模板](https://gitee.com/mo2/linux/blob/94ea399a2a2c9371f33c1cce42c3c3caa9bf0463/share/old-version/share/container/proot/startup#L124) 把运行参数、设备映射、共享内存和兼容选项拆开，并提供调试输出。安装时会检查部分 /proc 文件的可读性 | 用 Kotlin 记录解释器路径、客体架构、加载器、必要映射和最小命令的启动结果。先重现具体问题再加兼容开关。保持现有的逐容器共享内存和最少权限 |
| 备份与恢复 | [备份和恢复脚本](https://gitee.com/mo2/linux/tree/94ea399a2a2c9371f33c1cce42c3c3caa9bf0463/share/old-version/share/compression) 归档容器并排除外部挂载，可选文件恢复 | 通过 Android 系统文件选择器导入和导出。第一版只备份已停止的容器，记录格式版本和容器元数据，跳过运行时套接字。恢复到新容器，校验路径和内容后再加入列表 |

## 实施顺序

1. 先做已校验 rootfs 缓存。重复创建同版本容器时无需重新联网下载。继续覆盖缓存损坏和空间不足的情况。
2. 再做同源断点续传和启动诊断。下载服务不支持 Range 或文件已变化时重新下载。图形安装失败继续保留基础系统和重试入口。
3. 最后做备份和迁移。验证换机恢复、损坏归档和同名容器的处理。

## 下载源迁移

Drnux 0.5.1 沿用 TMOE 归档版 [LXC 镜像配置](https://gitee.com/mo2/linux/blob/94ea399a2a2c9371f33c1cce42c3c3caa9bf0463/share/old-version/share/container/install#L149) 中的北外 BFSU 和清华 TUNA，并使用 LXC 上游作为候选源。四个联网发行版保留 Drnux 原有版本。Alpine 保留随 APK 内置的离线镜像。下载安装由 Drnux 自身处理，无需运行 TMOE 的联网安装脚本。

快照优先从 [LXC 官方签名索引](https://images.linuxcontainers.org/meta/1.0/index-system) 发现。上游暂不可用时尝试清华和北外的签名索引。镜像的 SHA-256 来自对应构建的签名清单。内置公钥的指纹为 E7FB 0CAE C817 3D66 9066 514C BAEF F88C 22F6 E216，与 [LXC 官方旧版下载客户端](https://github.com/lxc/lxc/blob/lxc-3.0.4/templates/lxc-download.in#L36) 一致。公钥从 [Ubuntu 公钥服务器](https://keyserver.ubuntu.com/pks/lookup?op=get&search=0xE7FB0CAEC8173D669066514CBAEFF88C22F6E216) 按完整指纹取得。若发布方更换签名公钥，Drnux 需要更新内置公钥。

独立 Android 桌面窗口、Wayland 和多点触控沿用现有实现。此次迁移只改变新容器的基础镜像下载与初始配置。
