# 0.5.5.14 联合测试包

Beta 测试包，versionCode 92，arm64-v8a，Android 6 / API 23 起；固定 Wanban 签名。通过 GitHub Pre-release 分发 Release APK，Beta 在线更新使用此包；平台能力验收 Debug APK 另附于 WanbanTV-arm64-v0.5.5.14-platform-test.zip，解压后安装。验收小应用不发布到远端应用市场。

## 安装与入口

使用 app/build/outputs/apk/debug/WanbanTV-arm64-v0.5.5.14-debug.apk。可按常规方式覆盖安装；ADB 安装示例：

    adb install -r app/build/outputs/apk/debug/WanbanTV-arm64-v0.5.5.14-debug.apk

启动后在“我的”打开“平台能力验收”。Debug 第一次启动会把自带的 8 KiB WBA 通过真实 DexInstaller 验证并登记；无需联网和市场发布。已有同 ID 安装记录时不覆盖；手动移除后也不会每次重启强行重装。Release 构建包含三类公共能力，不内置验收分包。

## 验收操作

左右切换三个页面，上下选择，确认执行。返回进入宿主暂停菜单。

| 页面 | 检查方法 | 期望 |
| --- | --- | --- |
| 玩家绑定 | 选 P1～P4 → 确认 → 用目标设备确认加入；菜单解绑 | 输入显示来源、设备 ID 和玩家位；重复占位被拒绝 |
| 多设备 | 组合 USB / 蓝牙手柄、键盘、手机或屏幕虚拟手柄 | 每台设备按键与摇杆保持自身玩家；拔出释放，重连重新加入 |
| 设备信息 | 查看屏幕像素、设计坐标、刷新率、核心/内存、控制器数 | 每秒刷新，确认立即刷新；与系统实际信息比对 |
| 异步任务 | 执行 1.5 秒任务并切页 | 页面响应正常，日志显示 WanbanAppIO → 主线程 |
| 定时器 | 执行 3 秒延时；启动 1 秒循环后打开暂停菜单 | 结果主线程交付；暂停期间计数继续，游戏输入冻结 |
| 取消 | 启动任务和定时器后取消全部 | 取消后的未交付结果不再出现 |
| 退出/重开 | 启动循环和延时后退出，再重新进入 | 全新会话，玩家绑定和计数不保留，无旧结果 |
| 配额/异常 | 提交 20 个延时器；执行任务抛异常 | 会话共享上限 16，超限报错；普通异常错误回调 |

手机手柄当前只支持一个活动连接，本轮没有增加四手机配对。后台工作需配合取消中断；定时器不跨进程存活，不保证系统休眠期间唤醒。

## 已完成检查

- 574 项单元测试，0 失败、0 错误、0 跳过；覆盖原有 555 项回归及新增 19 项能力/安装检查。
- Debug、Release 构建通过；Lint 无错误，48 项警告。
- 公开 SDK 关键类一致、真实离线 WBA 安装校验通过；DEX 不含宿主 SDK 定义，包大小与 SHA-256 匹配本地索引。
- 新验收包在 0.5.5.13 和缺少查询方法的旧接口夹具下显示升级提示，生命周期不因缺少新类型而崩溃。
- 实际应用代码已生成三页桌面预览；设备数据为模拟，不能作为电视截图或实测报告。
- APK 版本、最低 API、arm64 架构与固定签名已校验；Debug 内置分包与源 WBA 一致，Release 未携带测试分包。

本机没有已连接的 ADB 设备。真实蓝牙/USB 热插拔、四设备并发、遥控器返回焦点、息屏/切后台与设备信息准确性仍需电视验收。

## 构建与相关位置

宿主：gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug --offline

验收小应用：wanban-apps/apps/platformprobe；出包命令 python tools/pack.py --app platformprobe --version 0.1.0。独立 WBA 位于 wanban-apps/apps/tv.wanban.platformprobe/0.1.0.wba。

更新验收小应用后需把经过校验的 WBA 与带 size/sha256 的索引同步至 app/src/debug/assets/platform-test/，再重建宿主 Debug。真实安装器的 PlatformBundleTest 会检查随 APK 分发的那份分包。

桌面预览和归档验证记录位于设计工作区 design/平台能力验收/。接口细则见 platform-capabilities.md 的 0.5.5.14 节。
