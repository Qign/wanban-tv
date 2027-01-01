# 宿主平台基础（0.5.5.11 起）

## 0.5.5.13 新增

- `pause.menu`：DEX 小应用可通过 `setPauseActions` 提供暂停操作，支持 1–6 列、分页、禁用状态和操作回调。
- `network`：`request` 提供可取消的异步 HTTP 请求；传输错误通过回调返回，HTTP 状态保留在响应中。
- `files`：`files()` 提供按应用 ID 隔离的 data/cache 异步读写、删除、用量查询和缓存清理；更新保留数据，移除应用清理对应目录。
- `ui`：`showMessage` / `showConfirm` / `showChoice` 复用宿主消息、确认和可滚动选择弹窗，由宿主管理绘制、焦点和返回。

以上接口需声明相应能力，沿用下文的能力查询及旧宿主兼容规则。异步任务可取消，应用会话关闭后不再交付回调。本版自动检查包含 555 项单元测试、Release 构建及 Lint；设备上的界面、输入、网络和生命周期行为仍待实测。

## 0.5.5.12 基础与历史试点

适用范围为 DEX 小应用、SDK v1。能力查询与短音效基础保留。试听反馈后，文字兵棋塔防 0.1.7、飞机大战 0.1.4 已撤回六个音效文件、audio 声明及播放调用，继续复用存档、最高分和提示。本轮没有统一 Web / NES 的运行时。

## 可用能力与版本

版本表示当前 DEX 接口的首次供给；0.5.5.11 前的 audio 虽有方法但为空实现。

| 能力 | DEX 最低宿主版本 | 声明、供给与降级 |
| --- | --- | --- |
| save | 0.4.0.5 | 声明后提供 saveGet/Put/Remove，按 app id 隔离；未声明读 null，写/删忽略 |
| bestscore | 0.4.0.5 | 声明后提供 bestScore/submitScore，只更新更高分；未声明读 0，提交忽略 |
| toast | 0.5.2.9 | 需声明且绑定提示出口；否则静默 |
| audio | 0.5.5.11 | 需声明，播放本包 assets/audio 下的短音效；不可用则静默 |
| input.dpad / input.second | 0.4.0.5 | 归一化输入，动作仍以 input.actions 为准；查询不代表设备已连接 |
| pause | 0.4.0.5 | 暂停/继续回调；兼容旧分包，没有声明也仍交付回调 |
| overlay.pad | 0.4.0.5 | 浮层按设备、设置、input.pad 决定；无浮层仍可玩 |

capabilities 是能力声明，不能当作实现清单或系统权限隔离。现有运行时没有按 input.dpad 能力名拒绝整个条目，实际输入路由读取 input.actions。本轮不新增 requiredCapabilities / minHostVersion 字段。

## 查询和兼容

- AppContext.supportsCapability(name)：宿主有实际实现，与本包是否声明、静音和设备连接无关；toast 还要求提示出口已绑定。
- AppContext.canIUse(name)：宿主实际支持，且当前安装包声明了该能力。未知和 null 返回 false。静音不改变 audio 查询结果。
- 新方法从 0.5.5.11 提供，默认实现保守返回 false。SDK v1 原有方法与签名保持不变，旧分包继续运行。
- 新分包在旧宿主上不能只依赖 default：旧宿主根本没有这些方法，查询必须捕获 NoSuchMethodError / AbstractMethodError。两个试点以此关闭可选音效并继续游玩。toast 要求宿主至少 0.5.2.9。
- 应用 compileOnly 依赖 SDK；D8 使用公开 SDK classpath，SDK 类不进入分包 dex。

```java
boolean audio;
try { audio = ctx.canIUse(Capabilities.AUDIO); }
catch (NoSuchMethodError | AbstractMethodError oldHost) { audio = false; }
if (audio) ctx.playAudio(assetName);
```

音效在本轮是可选能力，不能作为通关条件。必须依赖新能力的应用应在入口查询，提示缺少的宿主能力并提供返回方式；不能假设清单会自动阻止旧宿主加载。

## 短音效规则

- 资源为 assets/audio/name，限本包；可使用相对子目录，拒绝绝对路径、URI、反斜线、.. 和越界路径。
- 支持 WAV / OGG，单文件 1–262144 字节，每次运行最多 16 个样本、同时 4 路，不循环。推荐短的单声道 22050 Hz PCM WAV。不支持的编码、缺失文件、超预算与解码失败均静默。
- 首次按需创建 SoundPool，异步解码；同一样本解码期间重复请求合并成一次。
- 与 NES 共用 sound_on 开关，保留首次安装默认静音，实际响度还受系统媒体音量控制。
- 暂停、切后台、失焦停止声音并清除待播事件，继续时不补播；关闭声音立即停止。
- 退出、重开、更新、移除、回调异常和 Activity 销毁释放对应 session。暂停/继续回调异常也按既有异常隔离契约停用实例。退出后再次启动创建新实例，从宿主恢复存档。
- 短音效以 0.65 增益与用户主动选择的宿主音乐混音，不申请独立音频焦点，不修改音乐开关、队列或播放意图。

## 试点和验收

两个应用只使用公开 SDK，均通过 save 保存 visits、bestscore 保存最高分、toast 显示操作提示、audio 播放事件音效。visits 表示进入应用次数，由宿主按 id 隔离；更新/回退不清档，移除只清当前应用。

历史试点素材为确定性生成的非音乐噪声。0.1.7 / 0.1.4 已撤下全部六个文件及调用；生成器归档于本地 .dev-trash，不随新包分发。以下自动化夹具针对上一轮有音效的本地试点版本，不能当作当前无音效包的实测结果。

本地执行 gradlew.bat 的 :app:testDebugUnitTest、:app:assembleDebug、:app:assembleRelease、:app:lintDebug。

电视端 PlatformPilotInstrumentation 使用独立 cache/platform-pilot-时间戳 目录和同前缀的 SharedPreferences。将以下文件放进 app/build/pilot-test-assets，构建 :app:assembleDebugAndroidTest 后安装验收 APK。验收 APK 没有桌面入口，使用 ADB 运行，测完移除。

| 夹具名 | wanban-apps 来源 |
| --- | --- |
| hextd-old.wba | apps/tv.wanban.hextd/0.1.5.wba |
| hextd-new.wba | apps/tv.wanban.hextd/0.1.6.wba |
| plane-old.wba | apps/tv.wanban.plane/0.1.2.wba |
| plane-new.wba | apps/tv.wanban.plane/0.1.3.wba |
| index.json | 根目录 index.json |

```powershell
adb shell am instrument -w -e expectAudio true tv.wanban.arcade.test/tv.wanban.testing.PlatformPilotInstrumentation
```

0.5.5.10 上参数为 expectAudio false；0.5.5.11 上为 true。覆盖新旧 DEX 加载、绘制/输入/暂停/继续、真实音效解码与播放请求、统一静音和释放、分别更新、存档保留与单独移除。安装调用真实 DexInstaller，隔离夹具写安装记录并刷新库，不替代市场网络下载的完整验收。听感、实际响度和用户音乐并播仍需人工确认。


## 0.5.5.14 Beta 联合测试：玩家、设备与后台任务

本轮为 Beta 测试构建，versionCode 92，通过 GitHub Pre-release 分发；DEX SDK v1 以 default 方法增量扩展，Web / NES 仍沿用各自运行时。能力名与入口如下：

| 声明 | AppContext 入口 | 返回值 |
| --- | --- | --- |
| players | players() | AppPlayers；未声明或会话结束返回 null |
| device.info | deviceInfo() | 不可变 DeviceInfo 快照；未声明或会话结束返回 null |
| tasks | jobs() | AppJobs；未声明或会话结束返回 null |

新类型 AppPlayers、AppController、DeviceInfo、AppJobs 与更新的 AppContext / Capabilities / GameApp / InputEvent 在宿主与分包 SDK 源码完全一致。InputSpec 等宿主适配器保持各仓库原有差异。

### 玩家绑定和输入

- AppPlayers.bind(player, deviceId) 接受玩家位 1～4，仅允许当前在线控制器；成功返回 true，越界、离线设备或被其他设备占用的玩家位返回 false。
- 同一个设备只能对应一个玩家位；移到空位自动释放旧位。unbind(player) 释放指定玩家位。controllers() 返回新数组，AppController 不可变，player 为 0 表示未绑定。
- 玩家绑定属于本次 DEX 会话，退出、重开和会话销毁清除；设备热插拔通知和在线快照检查会释放离线设备。设备 ID 仅在连接期间有效，重连需要重新绑定；不保存硬件标识。
- 新宿主通过 GameApp.onInput(InputEvent) 交付语义输入，事件增加 deviceId 和 player（0 / P1～P4），已有构造函数和 key/pointer/scroll 工厂继续可用。withPhase 保留来源与玩家。
- GameApp.onInput 在源码中默认转发旧 onKeyDown/onKeyUp，releaseInputs 默认空实现。**独立 DEX 的二进制兼容必须由宿主补齐**：minSdk 23 的 D8 脱糖会把默认实现移到伴生类，旧分包没有新方法的转发实现；即使运行在 API 31 也不能直接调用新增接口方法。0.5.5.15 起，宿主加载时检查具体实现：旧包转发 onKeyDown/onKeyUp、复位为空操作；新包调用自己的 onInput/releaseInputs。应用回调内部的异常仍按原失败隔离处理，不通过吞掉 AbstractMethodError 掩盖错误。暂停、设备和绑定变化触发清场，宿主保留返回与暂停控制。
- 实体设备、手机手柄与屏幕虚拟手柄保留各自来源。实体/手机摇杆对声明 players 的小应用按设备独立追踪四向按下/抬起，旧小应用继续沿用原导航链路。
- 目前手机手柄服务仅一个活动连接，不在本轮扩成四手机连接；四玩家可组合实体手柄、键盘、手机手柄和屏幕虚拟手柄。

### 设备快照

DeviceInfo 包含当前默认屏幕物理像素、固定 1280×720 设计坐标、密度、刷新率、CPU 可用核心数、应用内存等级（MiB）、系统总/可用内存、低内存设备标志，以及在线控制器列表。未知刷新/内存信息用 0；控制器数组在构造和读取时均复制。

这些是资源和适配信息，不是 GPU/CPU 跑分、实际渲染帧率或性能保证。不会返回设备序列号、目录或 Android Context。仅声明 device.info 也能查看控制器；只有同时声明 players 才提供玩家绑定信息。

### 后台任务与定时器

- AppJobs.run(Callable<T>, AppCallback<T>) 在线程池执行工作；after(delayMs, callback) 提供一次延时，结果为 1；repeat(initialDelayMs, intervalMs, callback) 从 1 开始递增。
- 线程池沿用网络/文件队列：全宿主 2 个工作线程、64 个等候任务；每会话最多 16 个在途工作/定时器，共享配额。拒绝通过主线程回调报告 TOO_MANY_TASKS / HOST_BUSY，返回句柄仍可取消。
- 定时器由宿主调度；不占用睡眠工作线程。周期为主线程交付后的固定延迟，最小 100ms；主线程阻塞期间不积压补发。延时和间隔上限均为 24 小时，参数无效通过 INVALID_TIMER / INVALID_INTERVAL 回调。
- 正常结果、错误和定时回调都在主线程执行；任务返回值的使用由应用负责。耗时计算写在 Callable 内，回调保持简短。返回的 AppTask 取消会请求中断，并抑制尚未交付的回调；工作代码需配合线程中断，取消不保证强制终止任意第三方代码。
- 暂停仍可收到结果，游戏模拟保持冻结。退出、重开、更新、卸载和 Activity 销毁关闭会话，取消所有旧任务/定时器并抑制排队中的旧回调。无后台常驻、系统唤醒、进程重启续跑或跨重启定时保证。
- 工作中的普通异常走错误回调（通用错误 IO_ERROR；规范错误码保留）；致命 Error 与应用回调异常沿用停用实例、清理会话和回大厅边界。

新分包在旧宿主应先 try/catch LinkageError 查询能力，通过后才初始化引用新类型的辅助类；不能只依赖新增 default 方法。平台能力验收包已在缺少 AppJobs 等类型的 0.5.5.13 与缺少查询方法的旧接口夹具上验证升级提示与生命周期。

验收入口、覆盖范围与待测项见 [0.5.5.14 联合测试包](platform-test-0.5.5.14.md)。
