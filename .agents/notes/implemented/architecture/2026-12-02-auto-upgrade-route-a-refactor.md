# Agent Note: 自动化洗版模块（路线 A）重构

Status: implemented

## Problem

深度审查自动化洗版模块后发现，既有实现无法按用户预期（“按预设配置自动订阅特定季度或特定时间段的番剧；如果是当季新番，则按预设配置进行自动化洗版”）完整闭环，存在 4 处架构级错位与多项 P0/P1 代码级缺陷：

1. **强绑定 Emby**：未配置 Emby 媒体库或 Emby 索引超过 24 小时时，`UpgradeScheduler` 三重门禁拦截所有下载与替换，“仅订阅监测（`UNASSIGNED`）”无法下载任何视频，`MetadataEnrichmentService` 无 `embyMappings` 会持续抛 `EMBY_OUTPUT_PATH_NOT_MAPPED`。
2. **范围发现与动作模式缺失**：前端新建任务硬编码为单个固定 Mikan 季度（隐藏了后端已有的 `DATE` 自定义时间段），缺乏「自动追当季」、任务软删除以及“往季仅下载最优一次（`ARCHIVE_ONCE`） vs 当季持续自动洗版（`AUTO_UPGRADE`）”区分；同时 Mikan 季度被自然季首播日期硬截断导致提前偷跑与跨季半年番被静默丢弃，又无条件叠跑 Bangumi 全量日期搜索灌入数百部短片/PV。
3. **调度、质量比较与提交闭环存在 P0 断链**：
   - 冷启动 `season=null` 被 Emby 扫成 `1` 后与既有 `Version` 失配，第一版永远洗不掉；
   - `QualityPolicyEngine` 在旧版缺字段时永久卡死 `WAITING_EVIDENCE`，`ReleaseAnalysisService` 不认 `[Baha]`/`[中字]` 且 AI 二次强校验误杀 AI 结果，默认维度缺失 `SOURCE` 与 `CORRECTION`；
   - `UpgradeCommitService.commitPending()` 查全局状态导致单点卡死阻塞全系统且无法取消，做种旧版跳过删除后未退役仍报 `COMPLETED`；
   - `UpgradeScheduler` 存在 `targetOffset` 分页游标漂移漏扫、`Target.finished` 几乎死代码、`recover()` 每次重启重排所有历史 `METADATA` 任务、单线程同步大锁阻塞普通订阅等问题；
   - `UpgradeFileCoordinator.managed()` 依赖路径前缀匹配，在容器/NAS 路径不一致时引发手动 `Ani` 订阅与自动化双跑抢种。

## Decision

按用户确认的**路线 A**分 5 个阶段完成自动化洗版模块全链路重构（后端 Phase 1–4 由 Codex 按契约分两批实现，前端 Phase 5 与全流程审查验收由 Antigravity 完成）：

1. **独立托管 + 本地目录一等基线（零 DDL 保持 SQLite Schema v12）**：
   - 自动发现的番剧统一托管于 `upgrade_targets`（不批量污染首页手动 `Ani` 列表）；
   - 抽出 `MediaInventoryService` 与 `MediaInventoryRouter`，实现 `LocalLibraryIndexService` 扫描本地 `tvRoot` / `movieRoot`（复用 `LibraryPathMappingService.requireSafe` 与扩展两级目录 `Show/Season XX/tvshow.nfo` 的 `ExistingMetadataEvidence`），引入内置库 ID `LOCAL` 实现无 Emby 下的首次下载、本地接管、洗版替换与 NFO 补缺；
   - `MetadataEnrichmentService` 拆分为无条件本地 NFO 补缺与可选 Emby 刷新；`EmbyLibraryIndexService` 降级为可选增强，修复裁边分辨率只读 `Height` 的误判（改为宽×高归档）与冷启动 `season` 回填，并支持 `EmbyConnectionDraft` 表单草稿直测与直扫。
2. **多模式发现、分层策略与调度根治**：
   - 扩展 `Campaign` JSON 字段支持 `scopeMode`（`CURRENT_SEASON` / `QUARTER` / `DATE_RANGE`）、`actionMode`（`ARCHIVE_ONCE` / `AUTO_UPGRADE`）、`includeBangumiSupplement`（默认 `false`）、`allowedTypes`、`activeYear`/`activeSeason`、`excludedMikanIds` 及 `DELETE /v2/upgrade/campaigns/{id}` 软删；
   - Mikan 季度模式信任目录归属（保留提前偷跑与跨季半年番、新番暂无 RSS 仍建档），修复 `mikanHost` 空值回退与 `SubjectCatalogProvider` 跨月 `isDaily` 复位；
   - `SubjectEpisodeResolver` 依 Bangumi 正篇末集播映日自动更新 `finished`；`UpgradeScheduler` 改按 `dueTargets(nextScan <= now)` 到期查询根除 `targetOffset` 游标漂移，修复 `recover()` 仅对本次新完成提交触发通知与 `METADATA`，实现 `ARCHIVE_ONCE` 一次入库与 `AUTO_UPGRADE` 达顶配停扫（规则修订自动唤醒）；
   - 业务互斥层改按 `Bangumi subjectId` 实现“首页手动启用订阅优先让权（`YIELDED_TO_MANUAL_SUBSCRIPTION`）+ 完结停用后无缝接力 + `POST /v2/upgrade/targets/{id}/takeover` 一键接管”，底层恢复锁保留路径级硬保护。
3. **质量引擎 v2 与候选源修复**：
   - `ReleaseAnalysisService` 补齐 `[Baha]`/`[中字]`/`[中文]`/`[内嵌中字]`/`[内封中字]`/`[外挂中字]` 词库与前置公告/季号/色深防误抓；
   - `QualityPolicyEngine` 升级为“已知优于未知 + 双未知穿透下比”，默认排序维度补全为 `SUBTITLES > GROUP > SOURCE > RESOLUTION > CORRECTION`；
   - `DeepSeekAnalysisClient.applyValidated()` 保留精确引文子串防幻觉校验，按值域接收合法结构化结果不再被弱正则二次误杀；
   - `ReleaseProvider` 将 AnimeGarden 别名查询改为标准 GET 查询参数，纳入普通订阅备用 RSS，洗版候选绕过全局排除词误杀，对缺失 Hash 的 `.torrent` 按每轮最多 8 个/单文件 ≤ 4 MB 下载算 Hash，`ItemsUtil.parseRaw()` 同步支持 `<link>*.torrent` 与 `<torrent><magneturi>`。
4. **目标级提交隔离、清理收口与下载器修复**：
   - 冷启动规范落盘 `season` 并在 `sameChapter()` 兼容历史 `null`↔`1`；`UpgradeRepository.commitPendingForTarget()` 将提交检查收窄至同 `targetId`，新增 `POST /v2/upgrade/jobs/{id}/resolve-cleanup`（`RETRY` / `KEEP_OLD`）彻底消除单点死锁；
   - 做种保留旧版退役为 `SUPERSEDED_SEEDING` 防止循环洗版；下载前预检 `tvRoot`/`movieRoot`；`NOT_BETTER` 与跨盘拷贝终版按 `autoCleanStaging` 自动清理自有暂存，保留同盘硬链接；将跨盘文件拷贝移出全局 `UpgradeFileCoordinator.LOCK`；
   - 修复 `UpgradeNotificationService` 空首播日 NPE 并启用 `ASTRBOT` 通道；修复 `TransmissionTorrentsInfo` `status=5`（排队做种）映射与 `Aria2.delete()` 异常任务删除；放宽多文件合集附带文件校验容错。
5. **前端重塑（`UpgradeView.vue` / `upgrade.js`）**：
   - 开放三模式自动订阅新建/编辑弹窗、执行策略选择、任务删除、本地目录直配与自检、Emby 草稿直测/直扫、Mikan 断网可编辑既有季度、按 `mikanId` 离线排除、规则页一键设全局默认、目标让权状态与一键接管、执行记录状态筛选与 `resolve-cleanup` 人工收口、以及与后端完全对齐的重试/取消按钮门禁。

## Alternatives considered

1. **由 Campaign 自动批量创建并同步首页普通 `Ani` 订阅（方案 2）**
   - 最强理由：用户可在首页像普通订阅一样逐部编辑每部季度番的偏移与过滤词。
   - 不采用原因：每季会向 `ani.v2.json` 批量写入 40–60 条订阅淹没手动列表，且与 `DownloadService` 串行轮询、`(title, season)` 唯一键、`owner_kind='SUBSCRIPTION'` 归属及完结迁移反向删 `Ani` 存在 5 处架构级硬冲突。
2. **保持严格保守的“未知区间 `WAITING_EVIDENCE` 阻断”策略**
   - 最强理由：杜绝旧版缺失字段时多下载一次的风险。
   - 不采用原因：本地目录或 Emby 接管的重命名文件几乎必然缺失 `SOURCE` 或 `GROUP` 标签，严格阻断会导致无人值守洗版在真实环境中长期卡死。
3. **仅做 P0 最小止血（路线 B），不解除 Emby 绑定也不补齐多模式/分层动作**
   - 最强理由：改动面最小，无需调整既有 Emby 强依赖相关单测。
   - 不采用原因：无法满足用户“无 Emby 也能按预设自动订阅特定季度/时间段、当季新番自动洗版”的核心设计预期。

## Consequences

- **收益**：
  - 完整打通“自动追当季 / 指定季度 / 自定义时间段 → 往季一次性最优归档 / 当季持续洗版至终版”的端到端闭环，无需强制部署 Emby 即可直接基于本地媒体目录运行。
  - 根除冷启动首版洗不掉、单点全局提交死锁、未知字段卡死、游标漏扫、做种旧版不退役与跨路径双跑抢种等全部 P0/P1 隐患。
  - 保持 SQLite Schema v12 零 DDL 迁移，旧配置与既有安全提交锁无缝兼容。
- **代价与限制**：
  - 同步更新了绑定旧刚性假设的既有后端单测断言（`UpgradeSchedulerDecisionTest`、`UpgradeCampaignServiceTest`、`MikanQuarterCatalogTest`、`QualityPolicyEngineTest`、`UpgradeSourceContractTest`）。
  - 放宽“已知优于未知”后，若本地既有文件本身已是 BD 但丢失了全部标签信息，可能触发一次额外下载校验（命中指纹后不循环）。
  - 真实公网 Mikan/AnimeGarden 波动、真实 Emby 实例与真机多下载器长时间跑单仍需在部署环境复验。

## Testing

- **后端实测（JDK 17.0.19 / Maven 3.9.11）**：`mvn -pl ani-rss-application -Pci test spotbugs:check` 全模块 582 项测试（572 通过、0 失败、0 错误、10 跳过），SpotBugs 0 告警，SQLite Schema v12 持久化与备份契约测试全绿（含新增 `LocalLibraryIndexServiceTest`、`CurrentSeasonCampaignTest`、`ManualSubscriptionYieldTest`、`ReleaseAnalysisServiceTest`、`TargetIsolatedCommitTest`、`DownloaderAdapterRegressionTest`）。
- **前端实测（Node 26.12.1 / pnpm 12.15.0）**：`pnpm test` 10 文件 58/58 通过（含扩展的 `UpgradeView.test.js` 与 `upgrade.test.js`），唯一目录生产构建与 `pnpm check:bundle` 通过（`forbiddenModules=[]`，零放宽预算）。
- **远端 CI 独立验证**：推送 `origin master` 后由 GitHub Actions `build-test` 独立复核全量 `mvn -B verify -Pci`、SpotBugs、JaCoCo、前端独立校验及 W7/N08 浏览器冒烟。
