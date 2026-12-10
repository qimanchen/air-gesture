# air-gesture（手势刷视频助手）

摄像头隔空手势识别：前置摄像头看到手，输出上/下/左/右四向滑动事件。**应用无关**——感知层只产出方向事件，由 Android 端的映射层决定对目标 App 注入什么手势。

核心范式：手型编码方向，flick 只负责触发，物理运动方向被刻意忽略。展开的手指数编码意图：1 指=UP，2 指=DOWN，3 指=LEFT，4 指=RIGHT；握拳和其它手型不触发。这从原理上消除了"运动方向"方案的回弹与误触问题。

- `pc/`：PC 原型（Python + webcam + MediaPipe），用于验证算法与调参
- `android/`：Android App（Gradle 构建，CameraX + MediaPipe + 无障碍注入），作用域为用户可选的多应用白名单，已真机验证

手势判定机制移植自开源项目 [Lterckski/dumscrl](https://github.com/Lterckski/dumscrl)（MIT）。

## 使用说明

（待补充）

## License

本项目基于 [GPL-3.0](LICENSE) 发布。任何人引用、修改或二次分发本项目（全部或部分）代码，新项目必须同样以 GPL-3.0 协议开源。
