# Agent Note: 自动化洗版体验重构、规则预设升级与 UI 统一

Status: implemented

## Problem

路线 A 重构（[2026-12-02-auto-upgrade-route-a-refactor.md](./2026-12-02-auto-upgrade-route-a-refactor.md)）打通了本地库存与多模式自动订阅，但在实际使用中仍暴露三类核心问题：

1. **交互过于繁琐复杂**：首次启用需跨多页完成 7 步强前置（规则表为空阻塞任务保存）；高频“执行记录”与低频“系统设置”混在同一 Tab；页面直接暴露字节数、`=>` 路径语法与 3 处手写 JSON（字幕组别名、章节映射、候选修正）；作品与候选同页叠放 3 张表。
2. **规则预设不完善且存在引擎盲区**：仅内置 13 组字幕组与 6 套高度趋同预设，不支持字幕组梯队并列，缺少字幕格式/色深/HDR/音频/TV 与流媒体源归一化/关键词与单集体积过滤/真实标题试跑器；`QualityPolicyEngine.atTopQuality()` 存在首维度早退停扫 Bug，`ReleaseAnalysisService` 存在下划线词边界漏检语言（如 `[CHS_JPN]`）和双语布局误判 Bug。
3. **UI 与 `ani-rss` 原生设计语言不统一**：`UpgradeView.vue` 单文件 959 行，偏离 `DashboardView`/`ConfigView` 的 `.metric-grid`、语义 `el-tag`、`el-empty`、`bg text` + `el-dropdown` 与响应式 `el-dialog` + `el-scrollbar always` 规范。

## Decision

在不升级 SQLite Schema（保持 v12，所有扩展字段落入信封表 JSON `payload`）且严守 `bundle-budget.json`（`home` CSS gzip 上限 `62600 B`，100% 复用全站既有 Element Plus 组件）的前提下，完成前后端联合重构：

1. **首次开箱自动预置默认规则**：在 `UpgradeSettings` 新增 `defaultPolicyInitialized` 幂等标记；`UpgradeCampaignService.ensureDefaultPolicyInitialized()` 在首次无活跃规则时自动以稳定 ID `default:seasonal-balanced` 创建“当季追更 · 均衡默认”规则并设为 `defaultPolicyId`，在 `GET /v2/upgrade/status` 与 `GET /v2/upgrade/policies` 自动触发，既消除首启阻塞又避免用户刻意删除后复活。
2. **质量引擎修复与规则预设全面升级**：
   - 修复 `QualityPolicyEngine.atTopQuality()` 为校验所有已配置排序维度（除 `CORRECTION` 外）全部达到最优梯队才判定顶配；
   - 修复 `ReleaseAnalysisService` 语言正则词边界（支持 `[CHS_JPN]`、`[BIG5_MP4]`）、简日/繁日双语布局识别以及跳过前置非字幕组标签继续提取字幕组；
   - 扩展 `QualityPolicyEngine.Policy` 与 `UpgradeModels.Release` 支持字幕组梯队并列（`groupTiers`，兼容旧 `groups`）、`SUBTITLE_FORMAT`（ASS/SRT/PGS）、`BIT_DEPTH`（10BIT/8BIT）、`HDR`（DV/HDR10+/HDR10/SDR）、`AUDIO`（FLAC/OPUS/AAC/AC3）、TV/流媒体源归一化、`includeKeywords`/`excludeKeywords`（含安全正则校验）、`minEpisodeSizeMb`/`maxEpisodeSizeMb` 与 `batchPreference`；同步扩展 `MediaVerificationService` 的 `ffprobe` 流提取；
   - `QualityPolicyPresets.catalog()` 扩容至 **34 个主流与压制字幕组**与 **8 套场景化规则预设**，前端清理冗余参数项并按“字幕/画质/片源与编码/过滤”重组快捷参数胶囊；
   - 新增 `POST /v2/upgrade/policies/simulate` 真实种子标题试跑接口，复用 `ReleaseAnalysisService` 与 `QualityPolicyEngine` 返回解析标签、硬条件裁决、排名与 `winnerIndex`。
3. **前端 5 Tab 模块化重构与原生 UI 统一**：
   - 将 959 行 `UpgradeView.vue` 拆分为 `ani-rss-ui/src/view/home/upgrade/` 下 8 个高内聚组件（`UpgradeCampaignsTab`、`UpgradeTargetsTab`、`UpgradePoliciesTab`、`UpgradeJobsTab`、`UpgradeSettingsTab`、`UpgradeCampaignDialog`、`UpgradePolicyDialog`、`UpgradeTargetDetailDialog`）；
   - 确立 5 个职责单一的独立 Tab：`自动订阅`（融合精简模式条 + 原生 `.metric-grid` 指标卡 + 任务主表）、`作品进度`（搜索 + 6 聚合状态胶囊 + 独立详情弹窗）、`质量规则`（8 套场景预设卡片 + 分层编辑器 + 实时标题试跑器）、`执行记录`（独立运维 Tab）、`基础设置`（底部唯一保存栏 + GB 单位 + 可视化两列路径映射 + 条件显示 Emby）；
   - 消灭普通用户路径上的手写 JSON，统一走响应式 `el-dialog` + `<el-scrollbar always>` + 语义 `<el-tag>` + `<el-empty>`。

## Alternatives considered

1. **将“执行记录”收进顶栏弹窗，压成 4 个主 Tab**：虽能减少一个顶层 Tab，但用户高频查看下载、校验与替换进度，最终按用户决策保留 `执行记录` 为第 5 个独立 Tab，与 `基础设置` 解耦。
2. **引入 `el-drawer` / `el-steps` / `el-descriptions` 等新 Element Plus 组件**：因 `bundle-budget.json` 的 `home` CSS 仅剩 150 B 余量，引入未在首屏共享的组件会击穿包体门禁，因此 100% 复用全站既有组件。
3. **升级 SQLite Schema 至 v13 为新维度建独立列**：增加迁移复杂度与回滚风险；依托现有信封 + JSON `payload` 存储架构，零 DDL 迁移即可实现完全向后兼容。

## Consequences

- **收益**：首次打开自动化洗版即具备可用默认规则；质量规则编辑器告别冗长表单并具备真实标题试跑能力；`atTopQuality` 与下划线语言解析缺陷消除；页面视觉与交互全面对齐 `ani-rss` 原生风格，首屏包体预算零漂移。
- **代价与维护边界**：前端由单文件拆分为 9 个文件，后续改字段需同步 `upgrade.js` 与对应弹窗组件；正则关键词过滤依赖 `QualityPolicyEngine.validate()` 拦截非法语法。

## Testing

- **后端全量回归（JDK 17.0.19 + Maven 3.9.11）**：`mvn -B -pl ani-rss-application -Pci test spotbugs:check` 通过，**594 项测试（584 通过、0 失败、0 错误、10 跳过）**，SpotBugs **0 缺陷 / 0 错误**，SQLite Schema 保持 **v12**。
- **前端单测与包体门禁（Node 26.12.1 + pnpm 12.15.0）**：`pnpm test` **10 文件 59/59 全部通过**；隔离 Vite 构建 + `scripts/check-bundle.mjs` 通过（`forbiddenModules: []`，首屏包体预算合规）。
- **未实测边界**：真实 Emby 实例、公网 Mikan/AnimeGarden 源与多下载器实体联动仍待部署后在运行环境中观测。
