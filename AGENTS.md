# ani-rss 项目级协作与发版约定

本文件补充本仓库（`ArisMaid/ani-rss`）的专用工程规则，与全局规则并行生效；冲突时以用户最新明确指令与本文件为准。

## 一、日常同步与 GitHub 推送即发版约定（用户显式授权）

- **平时默认仅同步本机 Gitea**：日常开发、缺陷修复与架构重构完成验收后，默认**仅提交并推送至本机 Gitea 私有二改仓**（`gitea`，`ssh://git@gitea-local/aris/arismaid--ani-rss--custom.git`），**不自动推送至 GitHub**。
- **仅在用户单独说明时推送 GitHub，且默认走完整发版闭环**：只有用户明确要求“推送到 GitHub”时才执行 `origin` 推送；凡涉及实质功能更新、架构重构或缺陷修复并推送至 GitHub 时，默认按以下完整发版流程执行，无需再次追问是否发版（除非用户当次明确指示仅推送分支、不发版）：

1. **递增四段版本号**：前三段对齐当前上游基线，第四段本地修订号 `+1`，同步更新以下 4 处版本声明：
   - `pom.xml`
   - `ani-rss-application/pom.xml`
   - `ani-rss-ui/pom.xml`
   - `ani-rss-ui/src/js/config.js`
2. **更新文档**：在 `UPDATE.md` 顶部补充新版本中文更新说明，在 `UPSTREAM_SYNC.md` 同步记录本地修订摘要，并按需维护 `.agents/notes/` 决策笔记与本地离线看板。
3. **主分支门禁验收**：提交并推送 `origin master`，等待 GitHub Actions `build-test`（全量 JDK 17、SpotBugs、前端测试、`check:bundle` 与 W7/N08 浏览器冒烟）全部通过。
4. **精确打标与发布验收**：对已过门禁的精确 commit 创建注释标签 `v<四段版本号>` 并推送 `origin v<四段版本号>`，监视 `build` 工作流完成并独立核验：
   - GitHub Release 为正式版（`isDraft: false`、`isPrerelease: false`），核对 `ani-rss.jar`、`ani-rss.exe` 与 `SHA256SUMS` 摘要一致；
   - GHCR 三组多架构镜像（`temurin`、`openj9`、`arm32v7`）均已推送并记录 manifest digest。
5. **同步本机 Gitea 私有二改仓**：同步推送 `gitea master` 与新 tag 至 `ssh://git@gitea-local/aris/arismaid--ani-rss--custom.git`（不强推、不删除既有远端标签）。

## 二、Fork 核心合同红线

所有上游同步与本地开发必须遵守 `UPSTREAM_SYNC.md` 与 `docs/fork-contracts.md`（保留 Java 17、`ani-rss.exe` 与 `--gui` 托盘、`SYSTEM` 通知、SQLite 持久化与 Schema 兼容性、Cookie + CSRF、`SafeImageView`、`el-scrollbar always`、首屏包体预算与两阶段安全提交原则）。
