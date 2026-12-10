# air-gesture（手势刷视频助手）

摄像头隔空手势识别：前置摄像头看到手，输出上/下/左/右四向滑动事件。**应用无关**——感知层只产出方向事件，由 Android 端的映射层决定对目标 App 注入什么手势。

核心范式：手型编码方向，flick 只负责触发，物理运动方向被刻意忽略。展开的手指数编码意图：1 指=UP，2 指=DOWN，3 指=LEFT，4 指=RIGHT；握拳和其它手型不触发。这从原理上消除了"运动方向"方案的回弹与误触问题。

- `pc/`：PC 原型（Python + webcam + MediaPipe），用于验证算法与调参
- `android/`：Android App（Gradle 构建，CameraX + MediaPipe + 无障碍注入），作用域为用户可选的多应用白名单，已真机验证

手势判定机制移植自开源项目 [Lterckski/dumscrl](https://github.com/Lterckski/dumscrl)（MIT）。

## 运行环境（已验证）

- **PC 原型（`pc/`）**：Python 3.12 + MediaPipe + OpenCV。MediaPipe 依赖 protobuf<5 与 opencv-contrib，与常见 base 环境冲突，需独立环境（如 conda 环境 `air_gesture`）；输入为普通 webcam。
- **Android（`android/`）**：JDK 17、Gradle 8.10.2（无 wrapper，需本机安装）+ AGP 8.7.2，compileSdk 36 / build-tools 35.0.0 / minSdk 28 / targetSdk 34，Java 17；仅 arm64-v8a，APK 约 42.6MB。依赖 MediaPipe tasks-vision 1.3.0、CameraX 1.4.2；Maven 已配置阿里云镜像、官方仓库兜底（`android/settings.gradle.kts`）。
- **真机验证**（OPPO Find X8s，ColorOS 17，2026-12-08）：四向手势、握拳负向、多应用白名单作用域隔离（110 次注入 0 失败）、事件驱动耗电门控（灭屏/离开白名单断电、grace 宽限与到期对账）全部通过；相机稳态 FPS 25。

## 构建与打包

PC 端：

```bash
# 独立环境安装依赖（不要装进 base；国内可加清华镜像 -i https://pypi.tuna.tsinghua.edu.cn/simple）
conda create -n air_gesture python=3.12 -y
python -m pip install -r pc/requirements.txt

# 模型下载一次即可（约 8MB，不入库；PC 端默认读仓库根 models/）
curl -L -o models/hand_landmarker.task \
  https://storage.googleapis.com/mediapipe-models/hand_landmarker/hand_landmarker/float16/1/hand_landmarker.task

# 单测（纯标准库实现，无需 mediapipe，在 pc/ 目录下执行）
cd pc && python -m unittest -v test_classifier

# 真机 webcam 演示（q 退出，f 切换骨架叠加）
python pc/main.py
```

Android 端：

```bash
# 需要 JDK 17 与 Android SDK（sdk.dir 写入 android/local.properties，不入库）
cd android
gradle testDebugUnitTest   # 58 个纯 JVM 单测
gradle assembleDebug       # 产物 app/build/outputs/apk/debug/app-debug.apk
```

Android 端模型放 `android/app/src/main/assets/hand_landmarker.task`（同一地址下载，不入库）。

## 使用说明

（待补充）

## License

本项目基于 [GPL-3.0](LICENSE) 发布。任何人引用、修改或二次分发本项目（全部或部分）代码，新项目必须同样以 GPL-3.0 协议开源。
