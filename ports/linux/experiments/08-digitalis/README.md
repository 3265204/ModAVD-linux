# 08 实验版的 Digitalis 转译补丁

[English](README.en.md)

仅保留旧版 Linux x86_64 实验系统使用的 ARM64 转译源码差异。补丁以 Apache 2.0 许可的 [DigitalisX64 源码](https://github.com/DigitalisX64/platform_frameworks_libs_binary_translation/tree/0fe085eb8d74cf19a4719718e9b243c423e403cf) 为基准，保留原项目的作者和许可说明。仓库根目录含[许可文本](../../../../LICENSE)。本目录没有加入正式窗口、SDK 或整包的构建清单。

## 适用范围与顺序

1. `digitalis-0fe085eb-counted.patch` 恢复历史版本的计数循环判断与转译层选择，保留前端与运行时测试。
2. `08-after-counted.patch` 在第一步之上还原 V5 的输出回退、局部循环与寄存器处理。遇到不可安装的结果仍需走 Lite 路径。

两份补丁只适用于指定源码。当前 ModAVDDigitalis 的 0107 和 0108 使用另一条补丁链，不要交叉叠加。没有附带镜像、桥接库、设备配置、性能记录或签名材料。任何微基准结果都不能代替应用帧率和正确性验证。

## 复核

在指定版本的干净、可丢弃的转译器源码副本根目录执行。将 `PATCH_DIR` 设为本目录的绝对路径。遇到偏移、失败或拒绝片段即停下检查，恢复时丢弃副本。

```sh
set -eu
test "$(git rev-parse HEAD)" = 0fe085eb8d74cf19a4719718e9b243c423e403cf
test -z "$(git status --porcelain)"
for name in digitalis-0fe085eb-counted 08-after-counted; do
    patch --batch --forward --fuzz=0 -p1 --dry-run < "$PATCH_DIR/$name.patch"
    patch --batch --forward --fuzz=0 -p1 < "$PATCH_DIR/$name.patch"
done
```

使用与该版本匹配的 Android 构建树，先验证机器码缓冲区回退、前端和运行时转译测试，再做隔离实例的稳定性与性能比较。只做源码回放无法验证镜像可启动或转译等价。
