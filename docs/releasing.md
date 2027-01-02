# 宿主发布工具

发布规则以知识库 E-08 §一、§三至五、§十为准。所有后续宿主发包统一使用固定入口 python tools/release.py；适用本机 Windows、Python 3.10+ 与 JDK 17，仅用 Python 标准库，不依赖 gh。不再为每个版本复制发布、校验和知识库回写脚本。

## 本地准备

    python tools/release.py doctor
    python tools/release.py bump
    python tools/release.py prepare --notes build/changes.md --pending "电视遥控与手机触控待实测"

changes.md 用 UTF-8 编写，只写本轮变更，可含“新增／调整／修复”等 Markdown 小节。无需写版本、哈希、测试数量和发布状态。多个待测事项可重复传 --pending。bump 自动递增 Beta 第四段和 versionCode；如果开发任务已经升号，直接 prepare，避免再升一次。

prepare 先同步包内离线版本说明，再计算源码指纹；全量单测通过后才构建 Release 和执行 Lint。之后核验实际 APK 的版本、包名、ABI、固定签名 v1/v2、离线说明，再计算大小与 SHA-256，保存生产更新解析器快照，生成发布说明和交付报告。它会修改 app/src/main/assets/release-notes/current-version.txt，发布时把该文件列入本次提交范围。

默认使用项目 Gradle Wrapper、完整离线缓存和精简的构建环境，不自动 clean、不反复停止 Daemon、不自动跳过 Lint。依赖缓存不全时，核对错误日志后以 --online 重新准备或恢复。doctor 显示实际 JDK／SDK／缓存／Gradle 路径。工具不会写系统或全局 Git 配置。

机型路径优先读环境与 local.properties。换机可把 tools/release.local.example.json 复制为被 Git 忽略的 tools/release.local.json。需要其他 Gradle 入口时显式配置 gradle_executable，不静默替换项目 Wrapper。仓库非敏感配置在 tools/release-config.json，含 GitHub 仓库、分支、固定证书指纹、归档目录和知识库目录。

## 提交与发布

先审阅本次差异与 prepare 的交付报告，再在用户已要求发布时执行：

    python tools/release.py publish --files app/build.gradle.kts app/src/main/assets/release-notes/current-version.txt <其余已审阅文件> --message "Release: 本轮变更摘要"

--files 只能列出明确的仓库相对文件路径，不接受目录或自动 git add -A。已有暂存项、未纳入范围的构建输入、构建后变化的源码、签名材料或包产物都会阻止发布。无关文档改动可以保留，任何未提交的构建输入都不能混入 APK。也可自行完成经过审阅的提交，然后直接 publish。

publish 校验线上正式版、最近发布版和数字版本最大的候选源码中的 versionCode，确认新版本能被 Beta 通道发现；随后提交指定文件、建立附注 tag，并原子推送 main 与 tag。不会 force push 或覆盖已有 tag。Git 推送代理采用本次已验证的 API 通路；若 Git 单独连接失败，可显式加 --network proxy 重跑，不改全局代理。

Release 先建草稿，上传 APK 并核对远端大小、digest 后才公开。重跑时先查询已有 Release／资产，不重复上传一致的资产，不改写不同的公开发布。POST 响应丢失后会停止，让下次运行检查远端真实状态。上传未完成或资产内容冲突会明确报错，保留草稿供检查，不自动删除或覆盖。

公开后重新读取资产的下载地址，匿名下载核验完整 APK，执行随包保存的生产解析器，检查 Beta 选中本包、旧版本能发现升级、正式通道隔离。列表首条不作为选版依据。API、上传与匿名下载共用本轮网络路由缓存；凭据每进程只获取一次，仅发送给 GitHub API／上传主机，跨主机重定向清除认证头。匿名校验失败时保持待校验，不用已登录结果冒充电视可访问。

## 恢复与计时

    python tools/release.py status
    python tools/release.py prepare --resume --notes build/changes.md --pending "电视遥控与手机触控待实测"
    python tools/release.py publish
    python tools/release.py verify --network proxy
    python tools/release.py writeback

prepare 恢复要求源码、工具、变更文案和待测列表一致，跳过已通过的单测／构建；变化后新建准备记录。publish 恢复会重新检查远端状态，复用已上传资产。公开校验失败可单独 verify，知识库写入失败可单独 writeback。writeback --preview 可只生成预览。

默认使用最近一次准备记录，也能为上述命令传 --state 指定历史运行。状态保存在 build/releases/v版本/运行号/state.json，每阶段记录耗时、成功或失败及原因；进程锁避免同仓库并行发布。保留该 build 子目录用于直接恢复。

正式归档在配置的 D:/AI/Codex/wanban/design/玩伴TV/玩伴-宿主发布-v版本-rN/。APK、校验和、构建／签名日志、生产解析器与发布记录均在此处；记录和报告以 v1、v2 等修订留存，内容相同复用，内容不同另存，旧文件不覆盖。build 内状态是活动工作文件，归档内 release-record-vN.json 是历史快照，含 active_state 路径。

## 知识库与验收

公开校验通过才自动回写当前版本、E-08 §八、总览和开发日志。重复执行不会重复插入记录；首次接管当前版本页时，原人工记录完整保留在历史区。后续只替换带 wanban-release 标记的当前快照、更新总览最近更新、追加唯一发布表行和日志。页面存在冲突或并行修改时停止，原文备份保存在本次 build 工作目录。

变更说明只维护一份，测试数／字节数／哈希等从实际结果生成。普通发包不重复编辑全部协议；本次真正涉及 SDK、清单、输入、音效或发布流程变化时，另同步受影响规范和技能。技术性内容与设备验收不能由模板猜测，仍需按本次改动补充。已有未实测事项不会被工具自动关闭。

正式版需要用户电视验收通过并明确要求发正式版。随后才对 bump／prepare 同时传 --tv-accepted --approve-stable（bump 另加 --channel stable）。这两个参数是对已取得用户指令的记录，不代表工具替用户验收。签名、全量单测、公开包完整性与通道隔离不因优化而省略。

用户指定跨阶段版本时，升号用显式目标，例如 python tools/release.py bump --channel stable --version 0.6.0 --tv-accepted --approve-stable；已经升号则跳过 bump，prepare 仍传两项正式版标记。

## 工具验证

prepare 对最终 APK 的 assets 执行通用资源白名单检查：仅允许 market/sources.json、release-notes/current-version.txt、www/handheld.html、www/hub.html 与 www/host-game-audio.js。小应用图标、封面、截图及运行资源应归应用分发；新增宿主通用资源时需审阅并同步白名单与工具测试。原迁出文件保留在 .dev-trash 与正式游戏设计目录。

    python -m unittest discover -s tools/tests -v

覆盖丢失创建／上传／发布响应后的恢复、版本与 versionCode、资产冲突、凭据复用和重定向、文档幂等和历史保留；生产 Java 更新解析器用真实源码编译执行。GitHub 写入与推送使用测试替身，不创建线上测试 Release。

版本解析同时支持 LF 和 Windows CRLF；升号保留原换行。工作目录 Git 所有权不一致时，仅为本次进程传入 safe.directory，不写全局配置。

版本解析同时支持 LF 和 Windows CRLF；升号保留原换行。工作目录 Git 所有权不一致时，仅为本次进程传入 safe.directory，不写全局配置。
