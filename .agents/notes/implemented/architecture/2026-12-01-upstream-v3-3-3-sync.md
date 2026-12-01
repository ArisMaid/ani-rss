# Agent Note: 按功能同步上游 v3.3.2–v3.3.3 至 3.3.3.82

Status: implemented

## Problem

上游 `wushuo894/ani-rss` 从 `v3.3.1` 更新至 `v3.3.3`（`22f98c03`），包含三类改动：
1. 前端 6 个常用弹窗与页面的布局及响应式优化（`BgmView`、`CollectionView`、`ManageView`、`PreviewView`、`BatchAdditionView`、`LogsView`）；
2. 上游提交 `793960ae` 彻底移除了 `--gui` 启动参数、`SystemTrayUtil` 系统托盘以及 `SYSTEM` 系统通知渠道，同时在 `NotificationController` 与 `notification-type.js` 增加了对历史缺失通知类型的防崩溃兜底；
3. 后端与前端依赖升级：Spring AI 从 `2.1.0-M1` 升至 `2.1.0` 正式版，Hutool `5.8.48`、ical4j `4.5.0`、CommonMark `0.33.0`、tmdb-api `1.0.11`、jsoup `1.24.1`、springdoc `3.2.1`、Element Plus `2.14.9`、Vite `8.4.0`。

若直接移植上游提交 `793960ae`，会导致本 fork 仍向 Windows 用户交付的 `ani-rss.exe`（`launch4j-maven-plugin` 配置 `<headerType>gui</headerType>` 与 `<cmdLine>--gui</cmdLine>`）失去系统托盘与退出入口，同时直接照搬前端视图会覆盖本 fork 的 `SafeImageView`、`el-scrollbar always`、合集 `.torrent` 上传校验及预览种子位置查看能力。

## Decision

按功能逐项同步上游 `v3.3.2–v3.3.3`，四段版本号递增至 `3.3.3.82`（同步更新根 `pom.xml`、`ani-rss-application/pom.xml`、`ani-rss-ui/pom.xml`、`ani-rss-ui/src/js/config.js`、`UPDATE.md` 与 `UPSTREAM_SYNC.md`）：

1. **保留 Windows EXE 托盘与 `SYSTEM` 通知，仅移植空值兜底**：
   - 继续保留 `--gui` 参数、`SystemTrayUtil`、`SystemNotification`、`SystemNotificationView.vue` 与 `notification-type.js` 中的 `SYSTEM` 项，确保 `ani-rss.exe` 桌面运行体验不受破坏。
   - 同步 `NotificationController.java` 在 `ReflectUtil.newInstance(aClass)` 前的 `aClass == null` 保护（返回 `Result.error("该通知类型已不受支持")`），以及前端 `getLabel` 的 `?? '已移除的通知类型'` 兜底，兼容旧配置或其他来源导入的未知通知类型。
2. **前端视图按能力融合，不覆盖 fork 合同**：
   - `BgmView.vue`：同步搜索弹窗卡片栏、响应式表格与空态样式，继续通过 `<SafeImageView>` 加载封面而不退回原始 `proxyImage`。
   - `CollectionView.vue`：同步三步引导条、分组表单卡片、已选种子文件条与页脚排版，继续保留 `<el-scrollbar always>`、`api/upload?type=getBase64`、5MB `.torrent` 校验与 `hasUploadedTorrent` 守卫。
   - `ManageView.vue`、`PreviewView.vue`、`BatchAdditionView.vue`、`LogsView.vue`：同步弹窗宽度、工具栏容器、表格边框、已选计数与移动端断点适配，保留 `PreviewView.vue` 的 `scrollbar-always-on` 与种子位置弹窗。
3. **依赖升级与 Java 17 兼容**：
   - Spring AI 升级至 `2.1.0` 正式版，同步其余 6 项 Maven 依赖及前端 `element-plus 2.14.9` / `vite 8.4.0`（更新 `pnpm-lock.yaml`），保持 `<java.version>17</java.version>`、Windows EXE 打包与 temurin/OpenJ9/ARM32 发布合同不变。
   - 鉴于本次后端改动仅 1 处 4 行空值保护与 7 项依赖版本号更新，按控额原则直接完成，全量 JDK 17 编译、单测、SpotBugs 与 JaCoCo 交由 GitHub Actions `build-test` 独立门禁验证。

## Alternatives considered

1. **跟随上游 `793960ae` 移除 `--gui`、`SystemTrayUtil` 与 `SYSTEM` 通知**
   - 最强理由：消除 AWT 托盘相关代码并与上游 `v3.3.3` 保持完全一致。
   - 不采用原因：本 fork 的 `v3.3.1.81` 决策已明确继续分发 `ani-rss.exe`（参见 [2026-11-27-upstream-v3-3-1-sync.md](./2026-11-27-upstream-v3-3-1-sync.md)），移除托盘会让 Windows GUI 启动器无可视化入口与退出方式，破坏既有交付体验。
2. **仅升级依赖与空值保护，跳过 6 个前端视图的视觉排版同步**
   - 最强理由：减少 Vue 文件改动与样式回归面。
   - 不采用原因：上游 `v3.3.2–v3.3.3` 的核心用户可见价值集中在高频弹窗（订阅管理、下载预览、合集、Bangumi 搜索）的移动端与桌面排版优化，且在不破坏 `SafeImageView` / `el-scrollbar always` / 上传合同的前提下融合成本低、首屏包体无超预算。

## Consequences

- **收益**：
  - 消除上一个版本遗留的 Spring AI `2.1.0-M1` 里程碑依赖，切换至 `2.1.0` 正式版。
  - 同步上游 `v3.3.2–v3.3.3` 全部高频对话框与移动端视觉修复，同时完整保留 `ani-rss.exe` 托盘、`SYSTEM` 通知与各项 fork 安全/性能合同。
- **代价与限制**：
  - 后续同步上游时仍需持续审阅 `SystemTrayUtil` / `SYSTEM` 通知及 Windows EXE 相关差异，避免被上游纯 Web 路线覆盖。
  - 本机未安装 Maven，后端 JDK 17 全量编译与单测需通过远端 `build-test` 工作流验证，不能仅凭前端与静态检查宣称后端通过。

## Testing

- **前端本地验证（Node 26.12.1 / pnpm 12.15.0）**：`pnpm install --frozen-lockfile` 通过；`pnpm test` 10 个测试文件 56/56 全部通过（含新增的 `SYSTEM` 与未知通知类型兜底断言）；唯一目录 `target/v333-dist-20261201` 生产构建与 `pnpm check:bundle` 通过（`forbiddenModules = []`，未放宽任何 JS/CSS 预算）。
- **远端 CI 与发布验证**：推送 `master` 后由 GitHub Actions `build-test` 执行全量 `mvn -B verify -Pci`、SpotBugs、JaCoCo、前端测试、`check:bundle` 及 W7/N08 浏览器 smoke；随后通过精确 commit 的 `v3.3.3.82` tag 触发 `build` 工作流完成 GitHub Release 与 GHCR 三组多架构镜像验收。
