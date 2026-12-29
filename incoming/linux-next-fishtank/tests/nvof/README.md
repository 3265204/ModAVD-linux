# Linux Next 窗口的 NVIDIA 光流补帧

这是可选组件。使用 [FSR 构建流程](../fsr/README.md) 准备已应用 0001 至 0013 的 Linux 窗口源码，或在 release/0.56 + Windows #806 上执行同目录的 `apply-806.sh`。先构建窗口和 FSR 插件并运行 FSR 测试，暂缓生成校验文件。

## 编译

在 Linux x64 上使用 C++17 编译器、CUDA 12.8 头文件、NVRTC 12 及驱动库 `libcuda.so.1` 和 `libnvidia-opticalflow.so.1`。测试使用 [NVIDIA Optical Flow SDK 头文件](https://github.com/NVIDIA/NVIDIAOpticalFlowSDK/tree/edb50da3cf849840d680249aa6dbef248ebce2ca)。将 `NVOF_HEADERS` 设为这两个文件所在目录。以下为使用的 SHA-256。

```text
a83f6045e5c470b35a6c50672f92e082b78d55752fe51cc20eb1a2738be05b9d  nvOpticalFlowCommon.h
07defc79637fb9893f2a06204972eaa6bcf9e5bea400c88440439ebaaa39f115  nvOpticalFlowCuda.h
```

`QEMU`、`OUT`、`STAGE` 沿用 FSR 脚本的变量。`CUDA_INCLUDE` 指向包含 cuda.h 的目录，`FLOW_OUT` 指向新的插件构建目录。NVRTC 只在构建时用于编译内置 PTX。将 NVRTC 和配套 builtins 放在动态库搜索路径下。在本目录执行以下命令。

```sh
linux="$QEMU/android/android-ui/apps/fishtank/linux"
python3 "$linux/nvof/build.py" "$NVOF_HEADERS" "$CUDA_INCLUDE" "$FLOW_OUT" --nvrtc libnvrtc.so.12
bash check.sh "$OUT" "$FLOW_OUT"
install -Dm644 "$FLOW_OUT/libmodavd-nvof.so" "$STAGE/lib64/libmodavd-nvof.so"
install -m644 "$linux/nvof/NVIDIA-Optical-Flow-NOTICE.txt" "$STAGE/"
python3 "$linux/fsr/manifest.py" "$STAGE"
env -u DISPLAY "$STAGE/fishtank" --host-nvof-capabilities-json
```

## 工作方式和验证

窗口通过 NVIDIA 硬件计算双向光流，再用 CUDA 对两个画面做运动补偿插值。插件仅使用宿主进程可见的第一张 CUDA 显卡。能力探测会用已知位移测试五张中间帧。成功后，新管理器才提供 `nvof` 和 ×2 至 ×6 的上限。缺少插件或探测失败时，已选择光流的实例会保留原帧。FSR 独立校验。

在 144 Hz 屏幕上，稳定的 24 FPS 输入最多可补到六倍，48 FPS 输入最多约三倍，60 FPS 输入可交替安排两倍和三倍。窗口会优先显示原帧，跳过重复、过期或切换场景的插值。高于半刷新率的输入按可用时间点补帧，达到目标时直接显示。高倍率可能增加延迟，遮挡区域、界面文字及快速转向时可能出现伪影。该方案与 DLSS 帧生成使用不同的算法。

测试覆盖多种输入帧率、各倍率上限、重复帧和同时开启 FSR1 超分辨率。离屏计数只反映 Qt 绘制。实机测试需查看窗口日志中的 `Host NVOF intermediate painted` 及屏幕刷新率，并核对原帧顺序、切换窗口和退出表现。
