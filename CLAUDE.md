# CLAUDE.md — air_gesture

摄像头隔空手势识别：前置摄像头看到手，输出上/下/左/右四向滑动事件。**应用无关**——感知层只产出方向事件，未来由 Android 端的映射层决定对红果、bili、抖音等各 App 注入什么手势。PC 端（`pc/`）是 Python 原型（Python + webcam + MediaPipe），验证算法与调参；Android 端在 `android/`（CameraX + MediaPipe + 无障碍注入），手势注入与 hongguo 项目（红果广告自动跳过，独立仓库）同源（调研见 OpenViking `resources/hongguo/摄像头手势滑动可行性调研.md`、`resources/air_gesture/notes/2026-12-08_开源调研与手型编码范式决策.md`）。

## 核心范式（2026-12-08 转变，改代码前必读）

**手型编码方向，flick 只负责触发，物理运动方向被刻意忽略。** 展开的手指数（食指到小指，拇指不计）编码意图：**1 指=UP，2 指=DOWN，3 指=LEFT，4 指=RIGHT**；握拳（0 指）和其它手型不触发。同一手型无论往哪个物理方向快速挥动，都触发它编码的那个方向——这从原理上消除了旧"运动方向"方案的回弹、投影、整手平移误触问题。机制移植自开源项目 Lterckski/dumscrl（Kotlin，前置摄像头+MediaPipe+无障碍刷短视频，MIT 许可）。

## 架构分层（依赖方向只能从左到右）

| 层 | 文件 | 职责 | 依赖 |
|---|---|---|---|
| 采集 | `pc/hand_tracker.py` | MediaPipe HandLandmarker 封装；镜像翻转（自拍视角）、宽高校正（各向同性，单位=画面高度）、时间戳严格递增 | mediapipe、opencv |
| 关键点 | `pc/landmarks.py` | 关键点常量、3D 距离、手掌尺度 `palm_scale`、指尖质心（纯几何，零依赖） | stdlib |
| 手型 | `pc/hand_pose.py` | 数伸展手指（3D 腕距比，反手鲁棒）→ 手指数→方向映射 | landmarks |
| 判定 | `pc/classifier.py` | 纯逻辑：窗口式 FlickDetector（手掌归一化、窗口速度、静止 re-arm、当前帧手型主导+窗口有效性过滤）→ `GestureEvent` | hand_pose、landmarks，stdlib only |
| 相机 | `pc/camera_utils.py` | 先建窗口再预热相机，规避 AVStream 冷启动 1~3s 黑窗 | opencv |
| 演示 | `pc/main.py` | webcam 采集、骨架/手型/事件可视化，只打印事件不控制任何设备 | opencv |
| 诊断 | `pc/diag_capture.py` | 手动分段（空格/n/q）按手型场景录 CSV 到 tmp | opencv |
| 测试 | `pc/test_classifier.py` | 合成关键点单测（手型映射、物理方向忽略、慢动作/握拳拦截、re-arm、抖动），不依赖摄像头 | stdlib unittest |

映射层（方向事件 → 目标 App 的具体滑动路径/作用域）暂不存在，是 Android 阶段的事；PC 代码里不要出现任何 App 名称或包名。

## 判定规则（改阈值前先读）

- **手型=方向**：`hand_pose.classify_pose` 逐指判伸展需**同时满足**两个条件（AND）：① 3D 腕距 `dist(腕,tip) > 1.05·dist(腕,pip)`；② PIP 关节夹角 `joint_angle(MCP,PIP,TIP) ≥ 140°`。真机数据（run18）：单靠腕距比在反手/握拳时会把卷曲指误判伸展（误判指角度仅 3~132°，真伸直 160~179°），加角度门（dumscrl 同款 140°）后两类误判堵住且正常手势不受影响。数 0~4 根查 `POSE_DIRECTION`（1=UP/2=DOWN/3=LEFT/4=RIGHT）。
- **运动只触发不判向**：`classifier` 维护 200ms 采样窗口，速度=窗口行程/跨度（非逐帧瞬时速度），要求 `min_speed=4 palms/s`、`min_travel_palms=0.6`、`min_span_ms=60`（单帧抖动成不了 flick）。所有位移除以 `palm_scale=dist(腕,掌心9)`，单位 palms，手离镜头远近不影响阈值。
- **当前帧主导 + 连续性确认（2026-12-08 真机迭代定稿）**：触发方向取**当前帧**手型（用户此刻比几根就是哪个方向），不做跨帧多数投票——旧 plurality 在快速切换 1→2→3 时让窗口残留旧手型带偏结果。两道稳定性过滤：① 400ms 窗口内 ≥ `min_pose_frames=3` 个 pointing 帧（非 pointing 帧不入队）；② 连续性确认——当前手型须在最近 `continuity_frames=3` 个 pointing 帧中出现 ≥ `continuity_min_hits=2` 次，滤掉运动中的单帧手型抖动（真机发现误判都发生在手移动过程中），真实切换第 2 帧即通过、迟滞仅一个相机间隔。
- **PIP 关节夹角门控**：判手指伸直需腕距比 AND `joint_angle ≥140°` 双条件，反手/握拳时腕距比可能越界但卷曲指角度仅 3~132°（真机 run18 数据），角度门把它们拦住，真伸直 160~179° 不受影响。
- **静止才 re-arm**：触发后 `armed=False`，只有手真正静止（近 100ms 速度 < `still_speed=1.5` 持续 `still_ms=150`）才重新武装，配合 `cooldown_ms=600`，保证一次 flick 只出一个事件、手回正不重复触发。
- **丢手清空**：手消失超 `gap_ms=300` 清空采样与手型窗口。
- 所有阈值集中在 `ClassifierConfig`，单位是 palms 或毫秒；调参先采数据（diag_capture）再定，不盲调。新行为先在 `test_classifier.py` 加合成用例。
- 旧的运动方向状态机（速度门控、滚动张掌比例、方向段、行程上限）已随范式转变整体删除，别从 git 历史里捡回来。

## 历史方案为何被弃（避免走回头路）

物理运动方向承担语义时，单目摄像头的回弹、投影、检测抖动让"逐帧阈值+净位移"范式有原理性天花板，历经速度门控、滚动张掌比例、方向段、行程上限等多轮补丁仍有误触。三条修复路线均被真机数据否决：MCP 手型判据（握拳 1.16 vs 张掌 1.30 重叠）、速度持续性（N=5 时握拳 7 窗 vs 翻指 6 窗无区分度）、相对手腕坐标（握拳弯曲也改变相对位置）。详见 OpenViking 调研笔记。


## 环境与运行

独立 conda 环境，不污染 base（mediapipe 要求 protobuf<5 且带 opencv-contrib，与 base 的 protobuf 7 / opencv-python 冲突）：

```bat
F:\Programs\Miniconda\Scripts\conda.exe create -n air_gesture python=3.12 -y
F:\Programs\Miniconda\envs\air_gesture\python.exe -m pip install -i https://pypi.tuna.tsinghua.edu.cn/simple -r pc\requirements.txt
```

环境必须落在 `F:\Programs\Miniconda\envs`（C 盘是系统盘，不允许 conda 回退写入）。2026-12-07 已用 icacls 给 luoda 授予 envs/pkgs 完全控制；若 `conda env list` 显示环境跑到 `C:\Users\luoda\.conda\envs`，说明 F 盘写权限又丢了，先停下排查，别在 C 盘继续。

模型（约 8MB，Google storage，国内需代理，下载一次即可，不入库）：

```bat
mkdir models
curl -L -o models\hand_landmarker.task https://storage.googleapis.com/mediapipe-models/hand_landmarker/hand_landmarker/float16/1/hand_landmarker.task
```

运行与测试（Git Bash 下路径示例）：

```bash
# 单测：base 环境即可，不依赖 mediapipe
"F:/Programs/Miniconda/python.exe" -m unittest -v test_classifier
# 真机 webcam 演示：必须用 air_gesture 环境
"F:/Programs/Miniconda/envs/air_gesture/python.exe" main.py
# 按键：q 退出，f 切换骨架叠加；画面显示状态（NO HAND/FIST/OPEN/COOLDOWN）、FPS 与触发事件
```

## 资源约束（罗大锅点名的关注项）

- `num_hands=1`：只追踪一只手，减少推理量；640×480 采集，HandLandmarker 用 float16 模型。
- 模型文件不入库（`.gitignore` 已排除 `models/*.task`）。
- 后续 Android 端只打 arm64-v8a 单 ABI，APK 增量与实测功耗必须真机量化后再汇报。

## 协作约定

- 对罗大锅手机的操作授权边界与 hongguo 项目一致：默认只读，安装/点击/改设置逐项征得同意。
- 代码注释与日志用英文；正文文档用中文。
- 临时文件放仓库根 `tmp/`，不放本模块。

## Android 端（android/，Gradle 官方路径，2026-12-08 立项）

**产品约束（罗大锅拍板）**：独立 Gradle App；手势触发滑屏（非自动）；**作用域=用户可选的多应用白名单**（`AppScope`，SharedPreferences 持久化，首启默认仅红果）。选择在 `AppPickerActivity`：PackageManager 列本机真实 launcher 应用（不写死可用性），红果/抖音/B站/小红书四个推荐置顶，整行点击即时增删；manifest 用 launcher intent 的 `<queries>` 满足 Android 11+ 包可见性，不申请敏感的 QUERY_ALL_PACKAGES。**单层运行时门控（2026-12-08 晚重构，OS 层 packageNames 过滤已拆除）**：res/xml 不设 packageNames，无障碍服务接收所有窗口的 `typeWindowStateChanged` 事件（只读事件包名，不读窗口内容），注入前唯一关卡是 `AppScope.allows(getRootInActiveWindow 实时包名)`，非白名单 App 物理上不可能收到滑动。**作用域演进**：PlayerScope（包名+播放页后缀）→ HongguoScope（红果单包）→ AppScope（多应用白名单），前两个类已删。注入参数全 App 统一、不做 per-app 分化。hongguo 原样保留继续管自动跳广告，两 App 共存。

**技术栈与版本（与本机工具链匹配）**：Gradle 8.10.2（腾讯镜像下载到 `F:\Programs\gradle-dist`）、AGP 8.7.2、JDK 17、compileSdk 36、minSdk 28（MediaPipe 硬性要求）、targetSdk 34；Maven 走阿里云镜像（google/central/gradle-plugin）。SDK 在 `F:/Programs/android-build-tools/android-sdk`，路径写本机 `local.properties`（已 gitignore）。

**依赖（尖刺探明，Google Maven com.google.mediapipe 1.3.0）**：
- tasks-vision（纯 Java 封装 461K）+ tasks-core（含 jni/*.so，arm64 16.5M，打包须重映射 jni/→lib/）+ guava 27 + protobuf-javalite 4.26.1 + flogger + datatransport，Gradle 自动解析。
- 相机用 CameraX（官方示例可抄）；模型 hand_landmarker.task 放 app/src/main/assets/。
- 前台服务：FGS camera 类型 + CAMERA/FOREGROUND_SERVICE 权限（立项已接受打破无 FGS 原则）。
- 算法移植：pc/classifier.py + hand_pose.py 的三重保障（PIP 角度门/窗口有效性/连续性确认）翻成 Java，可对照 dumscrl 的 FlickDetector.kt；动作侧 dispatchGesture 四向 Path 泛化自 hongguo swipeUp。

**构建**：`JAVA_HOME=...jdk ANDROID_HOME=...android-sdk gradle assembleDebug`（单测 `testDebugUnitTest`，58 个纯 JVM 测试）。四阶段已全部真机验证通过（Find X8s，2026-12-08）：① Gradle 工具链 → ② 静态图 HandLandmarker（加载 186ms/单帧 50ms）→ ③ CameraX 实时识别（稳态 FPS 25、infer 25-30ms）→ ④ FGS-camera 感知 + 无障碍注入，四向/握拳负向/作用域隔离全通过，APK 42.6MB 单 arm64-v8a；后续多应用白名单（commit 777b2a2）真机验证红果/抖音/B站生效、非白名单 App 隔离（110 次注入 0 失败）。

**注入参数（SwipeGesture，真机调定，改前先看 OV 笔记）**：
- 竖滑 UP/DOWN：纵向 0.65H↔0.30H，行程 0.35H，时长 400ms（沿用 hongguo，纵向 ViewPager2 阈值低）。
- 横滑 LEFT/RIGHT：横向 **0.85W↔0.15W，行程 0.7W**，时长 400ms。红果播放页横向转场需「快速 fling」或「慢滑行程过半」才完整退出；初版 0.75↔0.25（恰 0.5W 临界）匀速拖会半滑回弹，加大到 0.7W 走慢滑长行程路径后真机稳定退出。
- **已知局限（2026-12-08 真机，罗大锅决定不改）**：B站竖屏播放页的内容区横滑不是页面转场——真人手指快滑/慢滑都只产生局部拉动，退出推荐主页只认系统返回（左边缘返回）。所以 4 指 RIGHT 在 B站播放页注入侧成功（dispatched+completed、画面有动）但退不出。若以后要支持，需对该包把 RIGHT 改成 `performGlobalAction(GLOBAL_ACTION_BACK)` 而非 swipe Path；当前坚持统一参数、不引入 per-app 动作表。
- 检测侧延迟埋点在 CameraGestureService（每事件打 span/travel/speed/fps），真机检测 span 典型 ~165ms；端到端 ≈ 165ms + 动画 400ms。
- 双组件：`CameraGestureService`（FGS type=camera，持 CameraX+runner+FlickDetector）出事件 → 静态 `AirGestureAccessibilityService.getInstance().onGestureEvent()` 注入；无障碍开关须用户手动在系统设置开，先开无障碍再启 FGS。a11y 服务另负责把每个窗口事件的包名推给 FGS 做门控。
- **耗电门控（2026-12-08 晚终版，事件驱动，治后台满速空转）**：FGS 保活、相机 use case 按需 bind，灭屏或非白名单前台时 `unbindAll()` 同时断掉传感器+ISP+推理三层耗电；landmarker 模型不卸载，恢复只付 CameraX rebind 成本、不付 186ms 模型加载。两条输入均为事件推送、**零轮询**：① 前台包名——a11y 收 `typeWindowStateChanged` 后 `onForegroundPackageChanged()` 推过来（ColorOS launcher 实测正常发事件，无需心跳纠偏）；② 屏幕状态——`DisplayManager.DisplayListener` 回调 + `PowerManager.isInteractive()` 去抖。纯 JVM 决策分两层：`CameraGate.decide`（屏幕 AND 白名单；a11y 未连接 fail-open，已连接但前台未知 fail-closed）+ `CameraGate.plan`（输出 BIND/UNBIND/SCHEDULE_UNBIND/CANCEL/NONE 动作）。
- **两个真机大坑（改门控前必读）**：① 禁止轮询 `getRootInActiveWindow()`——launcher 等 null-root 窗口上它阻塞**精确 5003ms** 才超时返回（框架 Binder 超时），放主线程轮询会冻住 UI 和 CameraX 初始化；内容窗口上仅 7ms。该方法只允许在 `probeExecutor` 后台线程做**启动一次性**兜底（窗口事件不向新启用的服务重播，FGS 在白名单 App 内启动时靠它拿初始包名）。② 不要用 SCREEN_ON/OFF 广播——`RECEIVER_NOT_EXPORTED` 动态注册的接收器在 ColorOS 17 上收不到（系统组件能收到、应用收不到，已实证），DisplayListener 是可靠替代；AOD 息屏显示期间 `isInteractive()=false`，与全黑灭屏同路径断电，回调去抖也吸收了 AOD 刷新。
- **grace 宽限期（`GateConfig`，罗大锅需求：临时切走回消息不应断电）**：离开白名单 App 不立即 unbind，先 `postDelayed` 一个可取消的暂停任务，期内返回走 CANCEL 分支、相机物理零断电；灭屏信号豁免宽限立即断电。8 档预设 0/5/10/30/60 秒/3/5/10 分钟，SharedPreferences（`air_gesture_gate`）持久化，MainActivity 卡片式选择，下一次切换即生效无需重启服务；0 = 立即断电。
- **grace 到期对账（治"看 1 分钟视频手势必失效"，2026-12-08 晚真机实锤）**：纯事件驱动的固有盲区——任务切换回白名单 App 时，launcher/systemui/assistantscreen 的 `WINDOW_STATE_CHANGED` 会**迟到约 0.5 秒**到达（实测红果事件后 0.36~0.47s），把 `latestForegroundPackage` 污染成系统 UI 包名；遮挡窗口消失时底下的播放页不重发事件，安静看视频期间无任何事件纠偏，grace 一到必断电。修法（`CameraGate.shouldVetoUnbind` + `reconcileAfterGrace`）：pauseTask 到期不直接断电，先在 `probeExecutor` 后台查一次 `getRootInActiveWindow` 真相——真实前台在白名单则 veto、按固定 15 秒节拍顺延（不能用 grace 值，0 秒档会退化成 postDelayed(0) 忙循环）；非白名单或 null 才确认 unbind。`unbindPending` 守卫丢弃已被窗口事件/灭屏取消的过期查询结果。真机：看红果连续 13 次 veto 相机零 DISCONNECT、7 手势全 completed；真停桌面到期 confirmed 正常断电。
- **待观察的偶发问题**：23:05 出现过一次 AirGestureAccessibilityService 崩溃（系统 `mCrashedServices` 记录，7 秒后自动重启），ColorOS 权限挡住 crash/dropbox 没拿到堆栈；复现时用 `adb logcat -b main -b crash -s ... AndroidRuntime:E` 落盘抓现场。
- **帧内存（P1-E 已落地）**：`FrameConverter` 首帧分配、之后每帧复用 Bitmap（row padding 走预分配 Canvas 1:1 裁剪），替代旧 `CameraFrames` 每帧新建 640×480 RGBA（≈1.2MB/帧、25fps 约 30MB/s 垃圾）；service onDestroy 统一 recycle。P1 剩余未做：NO HAND 隔帧推理（省不到传感器电、天花板低）、降帧率/分辨率（200ms 窗口采样点 5→3，须先采数据，一次只改一个变量）。
- 恢复正确性靠 `FlickDetector` 的 `gapMs=300`：暂停后首帧时间戳跨阈值，采样/手型窗口自动清空无脏状态。门控全过程打 logcat（`gate evaluate ... action=...`、`camera gate <old> -> <new>`、`screen interactive -> ...`），通知文案与 `statusText` 如实显示暂停/宽限倒计时。真机验证（Find X8s，2026-12-08）：启动 13ms 进 FGS、provider 66ms 就绪；grace 期内返回相机零 DISCONNECT、到期定时毫秒级精准；灭屏即时断电、亮屏后屏幕与白名单双条件 AND 恢复；手势回归 span 161ms/fps24~25 与优化前一致。
