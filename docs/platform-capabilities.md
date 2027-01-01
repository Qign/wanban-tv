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
