# 玩伴宿主开发与发布

- 宿主发包统一使用固定入口 `python tools/release.py`（`doctor` → `bump` → `prepare` → `publish`），命令与恢复方式见 `docs/releasing.md`。后续版本继续复用，不另写逐版发布脚本。

- 项目技能唯一来源为 `D:/Users/Documents/OS/wanban Wiki/Skills/`。宿主构建与发布先读 `wanban-tv-release/SKILL.md`；开发与发布小应用先读 `wanban-apps-dev/SKILL.md`；知识库回写读 `wanban-kb-maintain/SKILL.md`。
- 清单、SDK 能力、输入/触屏、音效或发布流程变化，当次同步 `D:/Users/Documents/OS/wanban Wiki/01-最新指导/技术方案/` 中受影响协议、`F-01-外部Java游戏开发指南.md` 和对应 skill 的步骤、示例、检查单与日期。核对实际 SDK 与运行实现，不只修改日期或日志。
- 技能入口必须能解析到当前知识库 `Skills/`，不要继续使用改名前的失效路径或复制件。新会话不确定入口时读 `wanban-tv-overview/SKILL.md`。
- 未实测内容如实记录，文档公开与发布应用包是独立动作。设计与截图按 `D:/AI/Codex/wanban/AGENTS.md` 归入 `design/<游戏名>/` 并保留历史。
