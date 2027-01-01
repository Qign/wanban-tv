# 0.5.5.15 / 93：旧分包输入兼容与大厅底部绘制

Beta 修复包，固定 Wanban 签名、arm64-v8a、minSdk 23，通过 GitHub Pre-release 分发。没有重打包或更新用户已安装的小应用。

## 故障与修复

0.5.5.14 / 92 新增 GameApp.onInput 和 releaseInputs 后，宿主直接调用新接口。Release APK 的实际 DEX 中，这两个方法已经由 D8 转成抽象声明，默认实现位于 GameApp$-CC。独立构建的旧 WBA 入口没有新方法的转发实现，收到首次输入即抛 AbstractMethodError；运行时隔离异常并返回大厅，当前进程内将该小应用标记为停用。

在华为智慧屏 KUNL-370A（API 31）原版 92 上，隔离安装旧版六角塔防，通过 DexRuntime.onInput 复现：

    app tv.wanban.hextd disabled in onInput: java.lang.AbstractMethodError:
      abstract method "boolean tv.wanban.sdk.GameApp.onInput(tv.wanban.sdk.InputEvent)"

AppInputDispatch 在加载时缓存回调可用性。没有具体 onInput 实现的旧包按 DOWN/UP 转发原 onKeyDown/onKeyUp；没有具体 releaseInputs 实现时不调用该入口。新包及继承的具体实现继续正常调用，完整保留来源、设备、玩家位、时间和重复次数。不捕获应用回调内部的链接错误作为降级条件，真正的应用错误仍交给原来的异常隔离边界。

“我的”“市场”原先把整个列表裁切到 Canvas y=640（屏幕高 720），使 1080p 电视底部 120px 出现空带。现将绘制与可见卡片筛选范围扩展到 H，滚动及焦点继续使用安全区。

## 验证

- 580 项 JVM 单元测试通过，0 失败、0 错误、0 跳过；其中 6 项新增输入派发检查。
- Debug/Release 构建、Lint 通过。
- 电视从 92 覆盖安装固定签名的 Release 93，保留原有小应用与数据。
- 同一台电视、同一批旧 WBA、相同真实 DexInstaller/DexRuntime 路径：92 首次归一化输入失败；93 的 61 项回归通过，覆盖输入按下/抬起、复位、绘制、暂停恢复、独立更新、存档/最高分隔离及生命周期。
- 全目录 16 个独立 WBA 在该电视上通过 102 项检查，覆盖安装、启动、绘制、输入、复位和暂停恢复；新回调的设备元数据与复位实现也通过检查。
- “我的”“市场”真机截图确认列表绘制延伸至屏幕底部，原有底部空带消除。市场最终截图为 `平台能力验收-修复后市场-真机-v0.5.5.15-v3.png`；FC 源未作修改。

原有 PlatformPilotInstrumentation 直接调用旧 onKeyDown/onKeyUp，未覆盖 92 版大厅实际使用的新派发入口。现已改为优先通过反射调用 DexRuntime.onInput，逐步检查 blocked 状态，随后调用 releaseInputs；旧宿主没有新入口时继续走旧键方法。

测试使用独立 cache/platform-pilot-时间戳 目录及同前缀 SharedPreferences，不操作用户真实的小应用安装记录和存档。验收 APK 运行示例：

    adb shell am instrument -w -e expectAudio true tv.wanban.arcade.test/tv.wanban.testing.PlatformPilotInstrumentation
    adb shell am instrument -w -e catalog true tv.wanban.arcade.test/tv.wanban.testing.PlatformPilotInstrumentation

catalog 模式读取验收 APK 的 compat-apps/ 内 WBA，逐一安装、启动、绘制、输入、复位、暂停恢复、停止；平台验收包额外检查新回调收到设备元数据、复位实现确实执行。将待验 WBA 放入 app/build/pilot-test-assets/compat-apps/ 后构建 :app:assembleDebugAndroidTest。

截图、两份通过日志与[正式验收记录](D:/AI/Codex/wanban/design/平台能力验收/平台能力验收-兼容与大厅修复-验证记录-v0.5.5.15.md)位于 D:\AI\Codex\wanban\design\平台能力验收\。真机多控制器并发与热插拔未在本轮完整验证。验收 APK 已卸载，电视保留正式签名的本地 Release 93。
