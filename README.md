# 玩伴 TV

宿主构建与发布使用[固定发布工具](docs/releasing.md)：统一准备、计时、失败恢复和知识库回写；版本规则以知识库 E-08 为准。

面向安卓电视的轻量单人小游戏大厅：纯 Java 自绘界面、无游戏引擎，内容以「网页应用 + 游戏市场」分发。

> 当前正式版 **v0.6.0**（versionCode 106），收口上一正式版之后至 **v0.5.6.10** 的 Beta 改动，并将宿主下载自动重试上限提高到 5 次。大版本沿革见文末「版本沿革」。

历史测试包保留为 Pre-release；正式版和“正式版 + Beta”通道均可更新到 0.6.0。宿主后续发包统一使用 [tools/release.py](docs/releasing.md)。

## 本版正式包

**v0.6.0 / versionCode 106（正式版）**：包含 UIv2.1 页面与市场分类、收藏和个人库、市场动态、音乐收藏及直播记忆、手机触控板、设备与玩家/FC 双人、分类声音和音频缓存、手机心跳/持久配对/自动重连及源默认修复。宿主下载首次失败后最多自动重试 5 次（最多 6 次尝试，等待 1/2/3/4/5 秒）；永久 HTTP、TLS 和存储错误直接提示，可取消，短包拒绝安装。用户已反馈 0.5.6.10 电视安装体验并批准正式发布；新增五次上限及历史未覆盖的设备专项仍待实测。固定签名覆盖安装保留本地数据，完整说明见应用内版本说明及 GitHub Release。

上一 Beta 0.5.5.15 修复旧 DEX 分包输入回调兼容及大厅底部裁切，见[修复与真机回归](docs/input-compat-0.5.5.15.md)。

上一 Beta 0.5.5.14 合并 P1～P4 设备绑定、设备信息、后台任务/定时器公共接口，Debug 内置平台能力验收 0.1.0；详见[联合测试说明](docs/platform-test-0.5.5.14.md)。

## 当前形态

暂停面板支持 DEX 小应用自定义操作、分页与列数配置；返回大厅、返回大厅·保留、重新开始均直接执行。FC 普通返回丢弃本局快照，保留返回可继续本局。DEX 提供异步网络、应用独立文件和宿主弹窗接口，见 [宿主平台基础](docs/platform-capabilities.md)。暂停时保留 DEX 画面，音乐空队列可直接按播放开始。沿用常驻音乐入口及独立更新目录，见 [大厅音乐](docs/music.md)。本轮市场、设置、直播和音乐调整见 [0.5.6.3 电视反馈修复](docs/release-0.5.6.3.md)。

- **平台**：Android TV / Leanback，横屏全屏；仅 `arm64-v8a`（minSdk 23，targetSdk 28，compileSdk 35）
- **主包内容**（v0.5.6.6 起）：游戏市场与运行容器，不再内置 H5 或 Java 小游戏；网页应用也从市场按需添加

| 内容 | 说明 |
| --- | --- |
| 在线网页应用（小恐龙 / GamesOnTV / Surf / 快手） | 不进主包：由 `wanban-apps/webapps.json` 在线拉取并缓存（`files/market/webapps.json`），`WebGameActivity` 内嵌 WebView 加载 |
| 节奏接物 H5（历史） | 宿主已移除，原样归档在应用仓库 `archives/rhythmcatch-h5/`，不进入市场；Java 版继续使用 `tv.wanban.rhythmcatch`，不迁移 H5 存档 |
| FC 模拟器游戏 | 游戏市场在线下载，FCEUmm 核心运行（白名单清单不进主包：由 `wanban-apps/fc-rom.json` 在线拉取并缓存 `files/market/fc-rom.json`） |
| 玩伴小应用（DEX） | 远端源 `wanban-apps` 的 `index.json` 分发，如 10 号「迷宫追逐」；`.wba` 包经 `DexRuntime` 加载 |
| 手机手柄 H5 插件 | 设置 ›「扩展与插件」从 `wanban-apps/plugins.json` 在线拉取（`kind: pad-h5`），缓存 `files/plugins/pad-h5/<ver>/handheld.html`；校验不过或未装时回退内置 `assets/www/handheld.html` |
| 虚拟手柄布局包 | 设置 ›「扩展与插件」从 `wanban-apps/plugins.json` 在线拉取（`kind: pad-layout`），缓存 `files/plugins/pad-layout/<ver>/layout.json`；未装或校验不过用宿主内置布局 |

> v0.4.0.6 起内置 Java 小游戏（贪吃蛇、坦克大战、俄罗斯方块、2048、打砖块、五子棋、推箱子、斗地主练习版、天天过马路、飞机大战、黄金矿工）已整体移出主包，源码归档在内部目录 `D:\AI\待分发`（不在本仓库）；原 id 1–8、10–13 永久作废不复用。

## 主要功能

- **大厅**：顶部导航 + 收藏 / 其余分区 + 分类筛选 + 游戏市场；遥控器 / 键盘 / 手柄 / 鼠标统一走 `InputRouter` + 各层 `FocusModel` 的语义路由，返回键分层（`BackLayerStack`）
- **手机手柄**：TV 端局域网 HTTP + WebSocket（端口 8765），手机浏览器扫码打开 H5 虚拟手柄即可操控（`service.pad`；页面优先取在线插件 `files/plugins/pad-h5/<ver>/handheld.html`，否则回退内置 `assets/www/handheld.html`）
- **手机自绘虚拟手柄**（v0.5.2.3）：按标准 Android 手柄协议注入（`DPAD_*` / `BUTTON_A/B/X/Y` / `L1/R1/L2/R2` / `START/SELECT/BACK`），显示哪些键由内容 `input` 声明决定；`M` 键连发修饰（按住 M 点按开/关该键连发，双击 M 清空；连发状态以 M 键外圈提示色 + 连发键右上角小点表示）；默认连发 / 核心连发由内容分发声明 `input.turbo` 给出，宿主不按游戏品类特判；位置、尺寸与手柄样式由 `pad-layout` v2 布局包在线更新（左摇杆 / 方向键，顶部「切换」小键循环切换并记住选择）
- **屏幕休眠**（v0.5.2.3）：大厅 / 网页应用 / 游戏都不再申请窗口常亮，长时间无操作跟随系统自动休眠（按系统配置熄屏 / 进入屏保）
- **FC 模拟器**：预编译 FCEUmm 核心（`libfceumm_libretro_android.so`，GPL-2.0）+ 自研 JNI 桥（`libwanban_nes.so`，`app/src/main/jni/nes_bridge.c`）；ROM 从市场下载到应用私有目录，带存档 / 即时存档与原生崩溃守护
- **设置**：左侧分类导航 + 右侧行列表；「通用与操作」（音效 / 按键调试 / 手机方向键 / 手机手柄）、「版本与更新」（检查更新 / 下载 / 安装更新 / 更新通道 / 自动检查更新 / 下载代理加速）与「扩展与插件」（手机手柄 H5 检查并更新 / 恢复内置手柄页 / 虚拟手柄布局检查并更新 / 恢复内置布局 / 模拟器核心占位）
- **应用内在线更新**：从 GitHub Releases 检查与下载 APK；更新通道分「仅正式版」「正式版 + Beta」（可拉 Pre-release）；APK 下到私有目录后经只读 `content://` provider 交给系统安装器，不做静默安装；固定签名覆盖安装不丢本地 ROM / 最高分 / 收藏

## 技术栈与结构

- Java 17，纯自绘 Canvas UI；外部依赖仅 `junit:junit:4.13.2`（test）与 `androidx.webkit:webkit:1.11.0`（离线 H5）
- AGP 8.7.3，Gradle Wrapper 9.7.1；`packaging.jniLibs.useLegacyPackaging = true`（核心 so 必须真实落盘）
- 单测 681 项（JVM 单测，`./gradlew testDebugUnitTest`）

```
app/src/main/java/tv/wanban/
  arcade/    壳：MainActivity、WebGameActivity、UpdateApkProvider
  sdk/       GameRegistry、GameMetadata、InputSpec、约定契约
  core/      hall（大厅/游戏层）、input（输入路由）、settings（设置页）、ui（UiTokens）、lifecycle
  service/   nes（FC 引擎）、rom（ROM 下载/库）、market（市场源）、apps（DEX 小应用）、
             web（网页应用）、pad（手机手柄）、plugin（插件中心：plugins.json 拉取/校验/缓存/回退）、
             update（在线更新）
  apps/      内置小游戏占位（v0.4.0.6 起已移出）
app/src/main/jni/nes_bridge.c      JNI 桥源码（产出 libwanban_nes.so，预编译放在 jniLibs）
app/src/main/assets/               market（源注册表 sources.json）、release-notes（当前版本说明）、www（手机手柄页）
```

## 构建

前置：JDK 17、Android SDK（platform 35 + build-tools）；只有重编 so 时才需要 NDK（r30）。

```bash
# local.properties 写入 sdk.dir=<Android SDK 路径>（该文件不入库）
./gradlew testDebugUnitTest assembleRelease
# 离线构建：加 --offline；若缺 lint 缓存：-x lintVitalAnalyzeRelease -x lintVitalReportRelease -x lintVitalRelease

# 产物：app/build/outputs/apk/release/WanbanTV-arm64-v<versionName>-release.apk
```

**签名**：`keystore/wanban-release.jks` + `wanban-release.properties` 不入库，需自备；缺失时构建不报错，但产物签名不一致，无法覆盖安装（会丢数据）。

**重编 JNI 桥**（改了 `nes_bridge.c` 或搬了 `NesCore` 的包之后必须执行）：

```bash
$NDK/toolchains/llvm/prebuilt/windows-x86_64/bin/aarch64-linux-android23-clang \
  -shared -fPIC -O2 -o app/src/main/jniLibs/arm64-v8a/libwanban_nes.so \
  app/src/main/jni/nes_bridge.c -llog -ldl
```

> `libwanban_nes.so` 用静态 JNI 命名（`Java_tv_wanban_service_nes_NesCore_*`），符号名必须与 `NesCore` 的 Java 包名一致；`JniSymbolTest` 会检查并卡住不一致的提交（v0.4.0.6 就因此出过 FC 全部打不开的线上问题）。

## 版本与发版

- 版本号单一来源：`app/build.gradle.kts` 的 `appVersionName` / `appVersionCode`；开发期第 4 位递增（`0.4.0.x`），`versionCode` 必须单调递增
- 测试包流程：`main` 提交 → 升第 4 位 → `assembleRelease` → `git commit` + `tag vX` → 推送 → GitHub **Pre-release**（Beta 通道可见）
- 正式版：测试包验收通过后打三段号（如 `0.4.1`）发正式 Release，正式通道只认 `releases/latest`
- APK / `RELEASE_NOTES_*.md` / keystore 不进代码库，只作为 GitHub Release 资产

已发布：https://github.com/Qign/wanban-tv/releases

## 版本沿革

| 版本 | 要点 |
| --- | --- |
| 0.5.6.6 | Beta：市场收藏与个人库分离；Web 按需添加；按所选源检查更新与四项市场工具；当前宿主说明离线可读；手机挖孔背景与全屏退出遮罩；DEX 直接触摸与 32 音效样本；退役 H5 节奏接物，Java 版保留 |
| 0.5.6 | 正式版：收口至 0.5.5.16 的 Beta 改动；大厅音乐、主题与设置、最近游玩/搜索筛选/应用管理、小应用公共能力、旧 DEX 兼容、暂停布局与内容说明拆分；固定签名覆盖更新保留数据 |
| 0.5.5 | 正式版：源管理与手机通用入口、存储缓存清理、FC 双源与已下载内容保留、小应用更新输入声明同步 |
| 0.1.x – 0.2.6 | 第一版大厅与内置 Java 小游戏（贪吃蛇等 11 款 + 小恐龙网页版）、键鼠/手柄输入、设置与版本检查 |
| 0.3.0 | UI 统一收口（`UiTokens` 设计变量、返回键分层、收藏分区、卡片 5 列） |
| 0.3.0.1 – 0.3.0.11 | 手机手柄扫码链路：TV 端 8765 局域网服务 + 手机 H5 虚拟手柄 |
| 0.4.0 | 手机手柄扫码即用；下线抖音 / 快手 web 封装 |
| 0.4.0.3 | 设置页重构（左侧分类 + 右侧行）、应用内在线更新、移除内置 FC（改市场下载）、22 号节奏接物·TV |
| 0.4.0.4 – 0.4.0.5 | 代码分层归类（壳 / sdk / core / service / apps）、交互协议（输入声明 / 路由 / 焦点模型）、内置删除 10 号改由 DEX 小应用分发 |
| 0.4.0.6 | 开放 Beta 更新通道（可拉 Pre-release）；11 款内置 Java 小游戏移出主包 |
| 0.4.0.7 | 修复搬包后 JNI 符号失配导致 FC 模拟器全部打不开；新增 JNI 符号守门单测 |
| 0.4.0.8 | DEX 小应用帧调度按状态区分、暂停面板不重绘游戏画面、手机手柄页重写 |
| 0.5.0 | 数值槽位改为字符串 id 持久化；内置应用分发迁到 `wanban-apps`；在线更新分正式/Beta 通道 |
| 0.5.0.1 | 删除数字槽位映射与 `slotRange`，`GameMetadata.id` 全面改字符串；市场源按 id 去重 |
| 0.5.0.2 | 在线网页应用迁出宿主：4 款站点改由 `wanban-apps/webapps.json` 在线拉取缓存，宿主只内置离线 22 号节奏接物 |
| 0.5.0.3 | 小应用在线更新：`installed.json` 五态（含可更新）· 设置 › 版本与更新 可检查 · 更新保留存档/分数 · 保留上一版自动回滚 · 卡片「可更新」提示与详情卡选择直接进或更新 |
| 0.5.0.4 | 默认收藏只留宿主内置离线 22 号节奏接物 · 在线网页应用不再默认收藏（不再内置其站点配置）；`webapps.json` 去掉未消费的 `defaultFavorite` |
| 0.5.1 | 正式版收口 0.5.0.1~0.5.0.4 + `fc-rom.json` 在线拉取 + 手机虚拟按键（A/B 放大同高、摇杆四向带 10° 滞回） |
| 0.5.2.1 | Beta：虚拟按键指针锁定（摇杆出圈不再松键）+ A/B 激进档 120u/108u（窄屏等比缩回）；插件通道落地——`wanban-apps/plugins.json` 在线拉取手机手柄 H5、校验/回退内置；设置新增「扩展与插件」分类（布局/核心占位） |
| 0.5.2.2 | Beta：虚拟手柄改标准 Android 手柄协议（DPAD_* / A/B/X/Y / L1/R1/L2/R2 / START/SELECT/BACK，按键由 input 声明决定）+ M 键连发修饰（≈7.5Hz）+ `pad-layout` 布局参数包在线更新（设置 › 扩展与插件） |
| 0.5.2.3 | Beta：连发改由内容分发声明 `input.turbo` 给出（宿主不再识别 KIND_FC）；`pad-layout` 升 v2 多样式（左摇杆 / 方向键 + 顶部切换键）；暂停面板移除「按键样式」；连发视觉改为 M 键外圈提示色 + 连发键右上角小点；取消窗口常亮，跟随系统自动休眠 |
| 0.5.2.4 | Beta：UI 改版 v2（搜索页 / 详情九宫格 FR-62 / 设置四页与弹窗 / FR-63 完整更新说明 / 自定义源 tabs） |
| 0.5.2.5 | Beta：0.5.2.4 八项反馈修复 —— 顶栏左右只移焦点、确认才切页；设置左栏支持右键进右栏；市场首按 ↓ 落源切换按钮（取消「配置」按钮，选源弹层支持遥控器）；市场未下载确认与我的/市场菜单键统一打开小应用详情卡；搜索改左键盘（7 列字母 + 独立删除/清空/搜索行）+ 右侧最近搜索，支持左右穿透与拼音首字母；暂停面板按 DS-05 设计稿重排；默认回退图标改低饱和偏暗配色 |
| 0.5.2.6（未单发） | 菜单键归 `menu`、返回键两段式 `cancel` 输入协议收口（并入 0.5.2.7 发布） |
| 0.5.2.7 | Beta：含 0.5.2.6 菜单/返回协议收口；暂停面板字重与全局 32px 时钟；手机切市场源弹窗秒关修复；详情卡更新走 `update`、下载中「后台下载 / 取消下载」；详情卡「移除」方向链修复与脚注移除；全局左下角 `WeakToast` 弱提示；窗口常亮标志兜底清除；虚拟按键颜色支持布局包 `color/textColor`；市场网格/详情卡支持清单 `icon`/`cover` 图片与缓存 |
| 0.5.2.8 | Beta：「先进入、先玩本地的」冷启动改造（市场清单后台延迟解析、本地已装小应用独立可玩、深色启动底）+ 856 条市场性能治理 + 返回回顶「页面第一行、列号保持」 |
| 0.5.2.9 | Beta：0.5.2.8 八项反馈修复 + 详情类型胶囊与 SDK v1 `toast` 能力 + 手机虚拟按键时弱提示避让 |
| 0.5.2.10 | Beta：0.5.2.9 反馈四项修复（类型标签上移 Hero 分色、移除提示精简、详情关闭恢复滚动位置、市场源底部说明去除）+ 暂停面板加粗残留修复 |
| 0.5.3 | 正式版：收口 `0.5.2.8`~`0.5.2.10` 全部 Beta 改动 + 图片缓存孤儿清理（索引刷新按 URL 白名单删孤儿，30 天未访问淘汰与 16 MB 容量上限兜底，大厅与 `AppLibrary` 共用单一缓存实例） |
| 0.5.3.1 | Beta：直播解码验证页（系统 VideoView，清单 `live-probe.json` 走 `wanban-apps` 分发，宿主不内置流地址） |
| 0.5.3.2 | Beta：「我的」页头「▶ 直播」入口直接进入直播页；测试线更新报错修复 |
| 0.5.3.3 | Beta：直播源改 m3u 节目单（远程清单 v2 `source`）+ 直播页 OK 弹出分组节目单手动选台 + 记住上次频道 |
| 0.5.4 | 正式版：收口 `0.5.3.1`~`0.5.3.3` 直播全部 Beta 改动 + 节目单双栏焦点交互（左栏 ↑↓ 选组、OK/→ 进右栏；右栏 ↑↓ 选台、OK 确认、← 回左栏）与字号放大 + 直播页底栏 5 秒自动隐藏与右上角半透底时钟 + 我的/市场统一图标卡去内描边 |
