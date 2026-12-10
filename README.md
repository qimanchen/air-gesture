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

## 使用说明（安装与快速测试）

- 从 [`release/`](release/) 下载 APK（arm64-v8a，需要 Android 9 及以上），安装时允许"未知来源应用"。
- 首次使用顺序：先在系统设置中开启本应用的无障碍服务，再回到应用内启动前台服务。
- 在应用内选择手势生效的白名单应用（首启默认仅红果），切到白名单应用即可隔空刷视频。
- 手势：**1 指=上滑、2 指=下滑、3 指=左滑、4 指=右滑**，握拳和其它手型不触发；一次触发后手回正才会重新武装。
- 耗电门控：灭屏或离开白名单应用时相机自动断电，宽限期（临时切走不断电的时长）可在应用内调整。

## 发布与签名

- `release/` 下的发布包由维护者使用**自己的签名密钥**构建并发布。签名密钥由两个本地文件组成：`android/keystore/release.jks`（密钥库）与 `android/keystore/password.txt`（密钥口令），均已被 `.gitignore` 排除，不随本项目分发。
- Android 仅允许相同签名的包覆盖安装：因此**若你要修改代码自行构建安装，请生成并使用自己的签名密钥**；自构建的包与本项目发布包签名不同，无法互相覆盖安装。
- 上述两个密钥文件一旦丢失，无法以原签名继续发版（需换新密钥、卸载后重装），请自行妥善备份。

## License

本项目基于 [GPL-3.0](LICENSE) 发布。任何人引用、修改或二次分发本项目（全部或部分）代码，新项目必须同样以 GPL-3.0 协议开源。
