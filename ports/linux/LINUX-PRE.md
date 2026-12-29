# Linux-pre 逐项审查

[English](LINUX-PRE.en.md)

三个个人 fork 共用分支名 `Linux-pre`。它们保留各自的起点。**要试用功能，请检出对应 PR 的来源分支。** 一项功能一份草稿，跨仓实现分别审查。以下链接均指向个人 fork。

## 先审当前功能

| 草稿 | 功能 | 适用条件 | 验证与回退 |
| --- | --- | --- | --- |
| [FlutterUI #2](https://github.com/3265204/ModAVD-FlutterUI/pull/2) | 扩核 · Linux 整包 | Linux x64 Next，默认 6。上限为 `min(32, max(6, N))`，N 是管理器启动时可用的逻辑处理器数。后端支持且上限超过 6 才显示高级开关。 | 保存后冷启动。降级前先调回 1–6 核。 |
| [Manager #1](https://github.com/3265204/ModAVDManager/pull/1) | 扩核 · 独立管理器 | 同上限，覆盖 CLI、MCP、创建、修改和启动。换主机后原配置超限时保留配置并阻止启动。 | 和上一项对照 4、7、12、32 线程。经典引擎及其他平台维持原规则。 |
| [FlutterUI #1](https://github.com/3265204/ModAVD-FlutterUI/pull/1) | 单 CCD 绑核 | Linux amd64 Next、AMD、至少两组可核实的共享 L3。默认关，自动或指定组只限制当前实例的 KVM 虚拟核线程。 | 容量不足交给系统调度。关闭时仅恢复仍受管理的线程。可独立于扩核运行。 |
| [FlutterUI #12](https://github.com/3265204/ModAVD-FlutterUI/pull/12) | 高刷与恢复 | Linux Next 原生镜像。高于 60 Hz 冷启动，识别策略后备份、写入并读回。仅重启 Android 时核对本轮值，只恢复调度。 | 降到 60 Hz 或以下并冷启动。外部修改或归属不明时保留现状。 |
| [FlutterUI #13](https://github.com/3265204/ModAVD-FlutterUI/pull/13) | 游戏性能模式 | 依赖上一项。Linux Next Google Play x86_64，默认关。冷启动同步超过 60 Hz 后，只处理支持性能模式且仍在标准模式的合格游戏。 | 关闭或降到 60 Hz 再冷启动。仅还原同一安装中由管理器切换且未被改动的模式。 |

- **先看两份扩核。** 两份各自实现上限，改一处不会更新另一处。FlutterUI 的来源提交已适配新版机型和图形设置，独立 Manager 保留原提交。上游的两份草稿及其来源分支保持原样。
- **再看高刷和性能模式。** FlutterUI 第 13 号以第 12 号的 `pre/next-refresh-restore` 为比较基线，只显示新增的性能模式。检查单项时请看 PR 的 Files changed。其余四份以各自的 `Linux-pre` 为目标。
- **联合测试时保留两套字段。** 单 CCD 和游戏模式在 7 个文件中重叠，涉及 CLI、实例更新、HTTP、三份英文翻译和 Flutter 实例设置。组合后复核保存一项不覆盖另一项。高核数超过单组容量时核对实际调度。显示刷新、窗口补帧、前台呈现和游戏逻辑帧率分别测量。

## 三个仓库怎样配合

| 个人仓库与起点 | 职责 |
| --- | --- |
| [ModAVD-linux · 8a57adf9](https://github.com/3265204/ModAVD-linux/tree/Linux-pre) | Linux 窗口补丁、打包工具和[整包登记](../../tools/pubrel/config/package-inputs.json)。当前 0.61.2 登记的是 Fishtank 0.1.1 和 FlutterUI Linux 整包。 |
| [ModAVD-FlutterUI · 301b3ca4](https://github.com/3265204/ModAVD-FlutterUI/tree/Linux-pre) | Linux 整包在这个仓库构建 Dart 界面、Go 后端和 CLI。运行 [package.py](https://github.com/3265204/ModAVD-FlutterUI/blob/Linux-pre/ports/linux/package.py) 时用 `--modavd` 显式选择配套的窗口和打包仓库检出目录。 |
| [ModAVDManager · 3d4a96a7](https://github.com/3265204/ModAVDManager/tree/Linux-pre) | 独立 GTK 管理器、CLI 和 MCP，单独构建。涉及共同规则时用关联 PR 比较两边的行为。 |

[Linux 预览工作流](https://github.com/3265204/ModAVD-FlutterUI/blob/Linux-pre/.github/workflows/flutterui-linux.yml)的推送与 PR 过滤器只包含 `main` 和 `flutterui-integration`。此处的草稿需要单独做本地 Linux 验证。正式发行输入、更新源和安装目录保持原样。试用时用独立目录和空白测试实例，避免用正式版更新覆盖试用版本。

## 历史对照与实验

**以下草稿只比较 `exp/*` 分支。** 不要把旧基线整批并入当前版本。FlutterUI 第 3 至 10 号按编号逐项叠加。旧版 08 依赖 Linux x86_64 Next 专用开发环境，实验入口要求 `modavd_unity_lab` 构建标签和 `MODAVD_UNITY_LAB=1`。没有随附镜像、运行数据、签名材料或应用加载器。详细依赖、开关和回退步骤见各 PR。

| 草稿 | 范围 | 前提与限制 |
| --- | --- | --- |
| [窗口 #1](https://github.com/3265204/ModAVD-linux/pull/1)、[FlutterUI #11](https://github.com/3265204/ModAVD-FlutterUI/pull/11)、[Manager #2](https://github.com/3265204/ModAVDManager/pull/2) | 早期窗口、FSR 与 NVIDIA 光流 | 各自的 `exp/framegen-base`。旧 Fishtank、Vulkan 1.3 和匹配插件。FSR 需要 FidelityFX，光流另需兼容 GPU、驱动和 SDK。×2–×6 是上限。 |
| [FlutterUI #15](https://github.com/3265204/ModAVD-FlutterUI/pull/15)、[Manager #3](https://github.com/3265204/ModAVDManager/pull/3) | 旧 Android 默认游戏限帧 | 接续各自的窗口分支。API 35 及以上，启动时自动调整本轮默认策略。与当前需显式开启的逐应用模式分开。 |
| [Manager #4](https://github.com/3265204/ModAVDManager/pull/4) | 旧机型和 ANGLE | 接续 Manager 窗口分支。专用 Linux x64 Next 镜像与系统模块，仅名称兼容测试。 |
| [窗口 #4](https://github.com/3265204/ModAVD-linux/pull/4)、[FlutterUI #14](https://github.com/3265204/ModAVD-FlutterUI/pull/14) | Unity 高刷离线测试 | 旧基线上的 C++ 输入策略和 Dart 状态隔离，只有合成输入，未接入应用进程。 |
| [窗口 #2](https://github.com/3265204/ModAVD-linux/pull/2)、[窗口 #3](https://github.com/3265204/ModAVD-linux/pull/3) | 08 转译和显示组件 | DigitalisX64 `0fe085eb` 对应的 V5 增量，不能叠加 0107/0108。显示组件依赖 API 37 系统权限。探针最低 API 31。 |
| [FlutterUI #3](https://github.com/3265204/ModAVD-FlutterUI/pull/3)、[FlutterUI #4](https://github.com/3265204/ModAVD-FlutterUI/pull/4) | 08 窗口、刷新和机型 | 从 `exp/08-base` 的 `e55c3a48` 开始。API 37 userdebug 和匹配转译层。机型按本机已安装变体校验。 |
| [FlutterUI #5](https://github.com/3265204/ModAVD-FlutterUI/pull/5)、[FlutterUI #6](https://github.com/3265204/ModAVD-FlutterUI/pull/6) | 08 虚拟 CPU 与诊断 | 调频策略或配套内核频率表。诊断需运行中实例及可读计数。标称频率无法推断宿主频率或游戏帧率。 |
| [FlutterUI #7](https://github.com/3265204/ModAVD-FlutterUI/pull/7)、[FlutterUI #8](https://github.com/3265204/ModAVD-FlutterUI/pull/8) | 08 运行时和绑核 | 指令扩展依赖 KVM 与宿主。交换空间上限需 systemd 和 cgroup v2。单 CCD 原型另需共享 L3 拓扑和线程权限。 |
| [FlutterUI #9](https://github.com/3265204/ModAVD-FlutterUI/pull/9)、[FlutterUI #10](https://github.com/3265204/ModAVD-FlutterUI/pull/10) | 08 核数和图形后端 | 旧拓扑最多 32 核。切换 Vulkan 依赖匹配机型的 ANGLE 和硬件元数据，冷启动生效。 |
| [Manager #5](https://github.com/3265204/ModAVDManager/pull/5)、[FlutterUI #16](https://github.com/3265204/ModAVD-FlutterUI/pull/16) | 原工作区快照 | 独立 GTK 管理器 40 个文件、早期 Flutter 图层读数和刷新设置 57 个文件。与现行功能重叠，仅作来源对照。 |

## 验证和后续开发

本轮在独立临时目录组合四项 FlutterUI 变更，手工处理上述重叠。Go 1.26.5 下 79 个包通过，Flutter 3.50.2 静态分析和 222 项测试通过，Linux 桌面预览可打开空实例页。独立 Manager 扩核与基线组合后 91 个包通过。没有启动真实模拟器或验收 GPU、功耗、帧率和整包升级。不同步发布产物。

历史快照的完整 Flutter 测试有 8 项与对应旧基线相同的失败。部分旧版检查还涉及脚本版本、工作流和架构约束。请分别查看每条 PR 的本地验证说明和 GitHub Checks，不能用当前版本的结果代替历史验证。

1. 先在对应 fork 从 `Linux-pre` 新建 `pre/<功能>`。实验用单独的 `exp/<实验>` 和明确的比较基线。保留已有上游草稿的来源分支。
2. 在功能分支完成必要提交和本地检查。只向 `3265204` 名下对应仓库推送新分支。开草稿时显式指定个人仓库、来源分支和目标分支，避免 GitHub 默认选到上游。
3. PR 写明默认值、触发条件、缺少能力时的行为、回退、实测和未测范围。跨仓功能互相链接。等待人工逐项审查，禁止直接写入 `main` 或 `Linux-pre`，不自动合并。稳定后的上游迁移另行决定。
