# Fork 上游同步规则

## 当前上游基线：v3.3.3

本地修订 `3.3.3.85` 优化自动化洗版弹窗滚动适配、Mikan 宽版 3 列网格目录挑选与多选季度支持：修复 6 处弹窗 `<el-scrollbar max-height>` 滚动与首次默认规则加载顺序；移除 `CURRENT_SEASON`（自动追当季）范围模式，保留 `QUARTER` 与 `DATE_RANGE`，并将 `QUARTER` 升级为支持多选 1–24 个季度（按 `mikanId` 合并去重、向后兼容旧单季度字段，保持 SQLite Schema v12 零 DDL 迁移）。详见[本次更新](UPDATE.md)。

本地修订 `3.3.3.84` 完成自动化洗版体验重构、质量规则预设扩容与原生 UI 统一（继续保持 SQLite Schema v12 零 DDL 迁移与首屏包体预算）：首次空库幂等预置「当季追更 · 均衡默认」规则并设为默认；修复 `atTopQuality()` 首维度早退停扫与下划线词边界语言漏检/双语识别/前置标签截断；扩展 `groupTiers` 字幕组梯队并列、字幕格式/色深/HDR/音频/TV 与流媒体源/关键词/单集体积与合集策略，内置字幕组扩容至 34 组、场景规则预设扩容至 8 套并新增 `POST /v2/upgrade/policies/simulate` 真实标题试跑接口；前端拆分为 8 个模块化组件并确立 5 个职责单一独立 Tab，消灭普通路径手写 JSON。详见[体验与规则预设重构决策记录](.agents/notes/implemented/architecture/2026-12-06-auto-upgrade-ux-presets-redesign.md)与[本次更新](UPDATE.md)。

本地修订 `3.3.3.83` 完成自动化洗版模块「路线 A」全链路重构（保持 SQLite Schema v12 零 DDL 迁移）：新增本地媒体目录一等库存（`LOCAL`）解除 Emby 强依赖，开放「自动追当季 / 指定季度 / 自定义时间段」三模式与 `ARCHIVE_ONCE` / `AUTO_UPGRADE` 分层动作、任务软删除、偷跑/跨季半年番保留、自动完结降频与达顶配停扫；升级质量比较为“已知优于未知 + 双未知穿透下比”并补齐 `[Baha]`/`[中字]` 与 `SOURCE`/`CORRECTION` 默认维度；实现基于 `Bangumi subjectId` 的手动订阅让权与一键接管、目标级提交隔离、`CLEANUP_PENDING` 人工收口、跨盘拷贝移出全局锁、做种旧版 `SUPERSEDED_SEEDING` 退役与 Transmission/Aria2/通知修复，并重塑前端 `UpgradeView.vue`。详见[路线 A 重构决策记录](.agents/notes/implemented/architecture/2026-12-02-auto-upgrade-route-a-refactor.md)与[本次更新](UPDATE.md)。

fork `3.3.3.82` 按功能对照上游 `v3.3.2–v3.3.3`（`22f98c03`）同步，不整体合并。覆盖 Bangumi 搜索、合集下载、订阅管理、下载预览、批量添加与日志列的弹窗/响应式排版优化、`NotificationController` 未知类型保护与前端 `getLabel` 兜底文案，以及 Spring AI `2.1.0` 正式版、Hutool `5.8.48`、ical4j `4.5.0`、CommonMark `0.33.0`、tmdb-api `1.0.11`、jsoup `1.24.1`、springdoc `3.2.1`、Element Plus `2.14.9`、Vite `8.4.0` 依赖更新。

同步适配与保留合同：因本 fork 仍向 Windows 用户交付带托盘的 `ani-rss.exe`（`launch4j` `<cmdLine>--gui</cmdLine>`），明确保留 `--gui`、`SystemTrayUtil`、`SystemNotification` 与 `SYSTEM` 通知类型，不移植上游移除系统托盘与系统通知的提交（`793960ae`）；`BgmView.vue` 继续通过 `SafeImageView` 加载封面；`CollectionView.vue` 保留 `<el-scrollbar always>`、`api/upload?type=getBase64` 与 `.torrent` 5MB/上传态校验；`PreviewView.vue` 保留 `scrollbar-always-on` 与种子位置弹窗；继续维持 Java 17、`ani-rss.jar` / `ani-rss.exe` 与 temurin/OpenJ9/ARM32 多架构发布合同。详见[工程决策记录](.agents/notes/implemented/architecture/2026-12-01-upstream-v3-3-3-sync.md)与[本次更新](UPDATE.md)。

## 历史上游基线：v3.3.1

fork `3.3.1.81`（`3.3.1.80` 在 `v3.3.1.80` 发布构建中因上游 `wushuo894/ani-rss-macos` 归档已下线返回 404 未发布，随即在 `package.sh` 移除 `macos` profile 并递增至 `.81`）按功能对照上游 `v3.2.55–v3.3.1`（`0ea2d5a3`）同步，不整体合并。覆盖 Bangumi `yyyy-MM` 与线程安全日期解析、重命名保留 `+NCOPED`、qBittorrent 仅调用 `/torrents/start`、自动偏移类型（`AUTO_OFFSET` / `BGM_OFFSET`）、首页删除订阅刷新、AnimeGarden 直连封面、AstrBot 通知与封面上传、通知管理页网格与快捷启停、WASM 播放器按需加载反馈、默认登录凭据按需提醒以及 `--ani-rss-desktop=true` 桌面更新暂存。

同步适配与保留合同：`BgmOffset` 以 `subjectId` 缓存最小正篇集数并保留主备 RSS 各自按 `offset=0` 副本独立计算；`BgmUtil` 与 `WebMvcConfig` 维持 Java 17 兼容，不引入 Java 21+ `SequencedCollection` API；`AnimeGardenService` 保留快照隔离、48 项上限、过期 409 与评分重试；`AstrBotNotification` 的 `astrBotApiKey` 纳入 `ConfigService` 脱敏与唯一身份回填，封面读取受 `PathPolicy` 约束；默认登录检测由 `AuthService.isDefaultLogin` 在密码脱敏前计算且不落盘，前端提醒弹窗拆为懒加载组件以守住首屏包体；`linux/` 脚本保持指向 `ArisMaid/ani-rss` 的 `master` 分支。不移植上游移除 Windows EXE、开机自启与 JDK 25 的改动，继续维持 Java 17、`ani-rss.jar` / `ani-rss.exe` 与 temurin/OpenJ9/ARM32 多架构发布合同；旧版 macOS DMG 打包因上游仓库下线不再随 `package.sh` 执行。详见[工程决策记录](.agents/notes/implemented/architecture/2026-11-27-upstream-v3-3-1-sync.md)与[本次更新](UPDATE.md)。

## 历史上游基线：v3.2.54

fork `3.2.54.79` 沿用上游 `v3.2.54`（`ab8887c4`）。同步 MCP 的 RSS 转完整对象、调整后预览与添加，保留 fork 日期规范化、原校验/归属流程及重复拒绝；编辑仍为部分合并，删除仍默认保留媒体。macOS 等待修复位于独立 `ani-rss-macos` 仓库，打包固定到 `2729d5b8e598bc03db9059b73548648d0542ff23`，避免旧缓存；未声称 macOS 实机验证。另按用户要求扩展 13 个字幕组、6 套规则及 16 个单项参数预设，原六组偏好顺序不变。

本地修订 `.77` 修复完整质量预设只应用六组的问题，增加全部 13 组应用入口和短标签；季度订阅按已核对的 Mikan/Bangumi 身份保存逐部取消映射，两条发现路径与自动执行均遵守选择，保持其他任务独立及现有媒体安全。工程决定与验证范围见 `.agents/notes/implemented/`；发布状态以对应 tag 的 Actions、Release 及镜像为准。

本地修订 `.78` 修正混合 RSS 的作品识别、洗版与普通做种的归属边界，以及备份恢复期间的调度。普通订阅按来源映射集号和核对容器，季度改名保留扫描进度，Emby 增量与调度查询只处理所需数据。详见[本次更新](UPDATE.md)。

本地修订 `.79` 修复洗版辅助的首次连接、模型选择和候选补证。模型列表与自检读取当前表单，已存密钥按服务地址复用。详见[连接修复记录](.agents/notes/implemented/bug-fix/2026-11-02-deepseek-connection.md)。

## 历史上游基线：v3.2.53

fork `3.2.53.75` 按功能同步上游 `v3.2.53`（`74a28c0d1a40f9a5f98ee7f4209dc7508eaa13a9`），不整体合并。MCP 的 `edit_subscription` 支持完整对象和部分字段更新，复用原订阅校验与持久化并保留进度；`null` 视为未提供，清空文本和列表分别使用空字符串和空数组，列表返回的 UTC 时间会还原为原日期。`delete_subscription` 复用 fork 的归属删除服务，默认保留本地文件但移除已归属的下载器任务。MCP 传输仍使用 API Key 鉴权，默认关闭；HTTP 会话认证和文件移动选项保持原有边界。同步上游依赖及构建工具补丁，保留 Java 17、多架构、自动洗版和 OpenList 兼容。

## 历史上游基线：v3.2.52

当前 fork 为 `3.2.52.73`，基于自动洗版本地提交 `200e405c`，按功能对照上游 `v3.2.52`（`c5ca167f`）同步 `v3.2.44–v3.2.52`，没有整体合并。覆盖批量添加与逐条确认、重复覆盖确认、编辑／回填修复、逐源剧集偏移、WASM 播放、邮件多收件人、多音字排序、完结摸鱼检测和移动布局；保留自动洗版、Java 17、ARM32、OpenList 旧下载配置和上传通知，以及下列全部 fork 合同。

批量加载可取消且隔离世代，缺失作品 ID 的源不合并；确认提交使用当前编辑后的 RSS 和匹配规则。覆盖通过同一个持久写锁原子替换，保留原 ID 和已跟踪进度，写入失败回滚。WASM 只在播放时加载，独立文件与播放模块加入首屏禁入检查，保留标准播放器和独立签发的外部媒体句柄。依赖与 Node／pnpm 工具链对齐上游补丁，保留 fork 的测试和 CI 依赖。

自动洗版为默认关闭的实验功能。单元、隔离夹具、浏览器、CI、Release 和镜像构建分别验证；生产 Emby／下载器及人工冻结数据集验收仍按自动洗版文档标记边界。

## 历史上游基线：v3.2.43

当前 fork 版本为 `3.2.43.72`，对照上游 `v3.2.43`（`42fe943955a541bb96267da37820b77e58b109da`）。本轮按能力同步 `v3.2.39 → v3.2.43`：小数集偏移/刮削、封面菜单与标签、种子 ID 目录与位置展示、Bangumi 按钮、移动布局及依赖更新。种子缓存兼容两代标题目录，不执行批量迁移；fork 继续保留卡片布局和显示视频列表选项。上游默认配置工厂拆分不改变业务默认值，保留 fork 的既有初始化；容器 JDK 27 更新不移植，继续维持 Java 17 与 ARM32 发布合同。合集仍仅接受种子文件，上传总上限为 200MB，认证、备份、归属、恢复、分页和缓存以 fork 为准；以下旧版记录保留用于追溯。

此前发布为 `v3.2.39.71`（tag 精确指向 `4a6a7e4b63e783db097c45d621690694f479ac8a`），本轮没有整体合并上游；认证、Cookie + CSRF、SQLite/ownership、缺集恢复、媒体访问、图片缓存和既有构建合同继续以 fork 版本为准。

同步时必须保留以下本地合同：

1. 缺集恢复、SQLite 归属与备份迁移边界。
2. Cookie + CSRF 会话、401/403 语义、内网访问限制和 SSRF 防护。
3. 媒体短期句柄、外部播放器兼容和下载器失败不可伪装为空。
4. Mikan 列表先返回、按需/可取消评分、48 项批量上限、最多 2 个 worker 和 20s 总预算。
5. AnimeGarden subjects 先返回；补载允许部分对象和 retryable；48 项数值 ID 限制；不同消费者互不清空快照。
6. 公共图片认证 GET、跨会话 SHA-256 缓存、ETag、TTL、同 key lock/read lease、失败 30s/5000 上限和 manifest 恢复。
7. 评分 DB freshness 使用 `min(expires_at, updated_at+6h)`；异步写入携带观测时刻计算的绝对到期时间。
8. 懒路由/懒弹窗、静态 hash 资源长缓存与 HTML/API 不缓存；bundle 必须保留静态入口和实际场景两种口径。
9. 隐藏/deactivated 取消当前 generation，恢复后按 needsListReload 重取；备份超时保留 operationId 并提供重新查询入口。
10. 验证和打包流程不得用 `clean` 删除既有输出；发布必须由精确 commit 的 tag 工作流完成。
11. 版本号前三段跟随上游，第四段本地递增，并同步根 POM、模块 POM、前端默认版本和 `UPDATE.md`。

详细合同见 [`docs/fork-contracts.md`](docs/fork-contracts.md)，历史测量与验收结果以对应 tag、CI 日志及 Release 为准。

## 3.2.32.69 本轮同步与滚动优化记录

- 上游对照：目标为 `v3.2.32` commit `b29bd244a082e8f16de57103af388893dbb526f6`；仅按能力映射局部同步，没有整体合并上游，fork 的 Cookie + CSRF、SQLite/ownership、缺集恢复、媒体句柄、图片缓存、可信代理和构建发布合同继续保留。
- U01 封面动作：已同步为 fork 本地等效实现。`cover-click-action` 仅接受 `edit`/`playlist`/`cover`，无效值归一化为 `cover`；设置页增加“点击封面”，卡片和封面两种布局复用现有编辑/播放/封面事件，标题仍打开 Bangumi，失败占位也可操作，`showPlaylist` 只控制快捷入口可见性；保留 lazy/async/失败/generation 行为并补充键盘可达性。
- U03 种子缓存：已修复同 hash 的常规缓存选择顺序：优先现有 `.txt`，其次现有 `.torrent`，均不存在时才按当前链接类型返回目标；`saveTorrent`/`getMagnet` 语义未改。新增四种临时目录回归覆盖。
- U04 网络限制：`innerIp` 现在在静态转发和缓存头之前覆盖所有应用入口；API 继续使用 v2 Problem JSON/legacy JSON，index/普通静态资源返回短 403 HTML 且 `no-store`，hash 静态资源在允许访问时保留长期缓存；`AuthUtil.getIp`、可信代理、IPv4/IPv6 策略未旁路。
- U05/U06：manifest 增加 `crossorigin="use-credentials"`；pnpm lockfile 使用目标 pnpm 冻结安装更新，未整文件覆盖，保留 fork 测试和工具依赖。
- U07/U08：jsoup `1.23.2`、markdown-it `^15.0.2`、Vue `^3.5.42`、terser `^5.51.2`、Vite `^8.3.0`，Node `v26.8.1`、pnpm `12.3.4` 已分别同步到 POM、package、lockfile 和 CI；NFO/日志没有引入不必要的业务改动。当前本机没有 Maven，Java/SpotBugs/打包门禁由远端 workflow 继续执行。
- S01 分页：保留全量数据用于已有搜索、日期、启用状态、星期和排序；顺序仍是过滤 → 排序/星期顺序 → 全局分页 → 当前页分组，固定每页 60 条，星期分组跨页允许重复标题；切换筛选/排序重置页码和滚动，换页归零，刷新/编辑保留页码，删除后夹紧末页，批量操作仍面向全部匹配结果。
- S02/S03：分组说明改为文本 + native `title`，移除封面组 tooltip；封面 hover 缩放仅在 fine pointer 下启用。订阅列表和已审查的首页、设置、Mikan、AnimeGarden、AniBT、播放列表、资源弹窗统一使用可发现的 `el-scrollbar always`，移除订阅页 `hide-scrollbar` 和无用全局规则，保持单一滚动拥有者。
- S04 刷新生命周期：订阅列表刷新使用单一约 5 秒客户端跟踪链和 120 秒累计等待预算；后台刷新不覆盖已有列表 loading/滚动，deactivated 只停止客户端 timer 并使旧 generation 失效，不取消后端任务；重新激活后重取一次并在仍运行时恢复单链轮询，超时提示后台可能仍在刷新。
- 保留合同：`.68` 的公共/私有图片加载、`SafeImageView` 生命周期、缓存失败边界、懒路由和 hash 静态缓存未被上游覆盖；TorrentUtil、WebFilter 新增测试分别覆盖缓存优先级和 API/静态限制语义。
- 本地证据：前端 5 个测试文件 35/35；`corepack pnpm@12.3.4 install --frozen-lockfile`；Vite `8.3.0` 生产构建成功。真实浏览器使用同一 Playwright Chrome for Testing `154.0.8037.0` 与隔离 fixture，对 v3.2.28.68 基线和当前工作树各测 60/300/1000 条。未声称 FPS；Performance 长任务、真实图片冷网、真实刷新后端、Maven 和外部 SSO 仍需远端/真实环境验证。
- 发布：版本按规则定为 `3.2.32.69`；[`build-test` run 35124869519](https://github.com/ArisMaid/ani-rss/actions/runs/35124869519) 与 [`v3.2.32.69` tag workflow run 35125384219](https://github.com/ArisMaid/ani-rss/actions/runs/35125384219) 均成功。[GitHub Release v3.2.32.69](https://github.com/ArisMaid/ani-rss/releases/tag/v3.2.32.69) 为非 draft、非 prerelease；`ani-rss.jar` SHA-256 为 `9e9d251f4516d2763874e223e949923fd7fddfc0e00f3db328d33e6f4c61f785`，`ani-rss.exe` SHA-256 为 `700cdfd5cbdd0474b9f48e62fcaa5abd077e71d2d23c951ab8537571ef99da4a`。GHCR temurin/openj9/arm32v7 manifest digest 分别为 `sha256:da03c64570399d3140c3cc17bbaf74d8477827c2f932fe4cb46a73755b11b20d`、`sha256:403b2b21df88f4f386214b156ef7580ae89c54f6aaf098206ce802e4e0e2f2a7`、`sha256:37f24c3b98d2ba9e9181695c7c2719d0e811f96054eb93e0b05bde725e000e18`；Docker Hub 因未配置凭据按 workflow 条件跳过。

## 同步审计步骤

1. 从当前四段版本号的前三段确定上游基线标签。
2. 只审阅该基线标签到目标标签之间的提交与差异；同时检查目标上游与 fork 的最终文件差异，不能只看提交标题。
3. 按能力映射“上游旧入口 → 新入口 → fork API → 对应行为测试”；目录改名按能力迁移。
4. 每项 fork 差异标记为“保留”“被上游等效替代”“明确淘汰”或“待确认”，并写出依据。
5. 同步 UI 时检查 `http.js` 使用点、v2/legacy 响应、媒体句柄、恢复状态和 package scripts；同步下载/清理功能运行合同测试。
6. 同步构建时比较首屏模块图、每场景包体预算和生产浏览器冒烟，保留 pageerror、console error、chunk 404 回归。
7. 版本沿用四段编号；同步上游前三段时第四段本地修订号递增一次，不夹带无关新功能。
8. 每次同步在 PR 或 Release 描述中记录功能、网络次数、首屏包、已验证项目和未验证项目；无需把实施报告提交进代码仓库。

## 3.2.28.68 本轮资源加载优化记录

- 保留：`.67` 已交付的功能修复、懒路由/静态缓存合同、唯一生产 dist 门禁、W7/N08 浏览器证据和精确 tag 发布流程。
- 修复：`SafeImageView` 增加 active 生命周期、取消与 generation 保护；私有图片请求实现有界队列、同 URL 独立消费者取消、等待/总超时与底层 finally 归还；公共图片任务增加有界等待和启动截止时间；封面启用 lazy/async 与失败占位；订阅过滤移除整表 JSON 深拷贝。
- 本地证据：前端 35/35；生产 UI 构建 `target/resource-optimization-20260914` 通过；bundle gate static `105229/48953`、login `202916/63229`、home `193135/61822`、subscriptions `187368/63970`（JS/CSS gzip），`forbiddenModules=[]`；W7/N08 fixture 浏览器 smoke 错误计数均为 0。
- 后端与发布证据：本机未安装 Maven；[`build-test` run 34815224498](https://github.com/ArisMaid/ani-rss/actions/runs/34815224498) 与精确 tag [`build` run 34815586170](https://github.com/ArisMaid/ani-rss/actions/runs/34815586170) 均成功，分别完成 319 项后端测试（0 failures）及 Release/镜像发布。[GitHub Release v3.2.28.68](https://github.com/ArisMaid/ani-rss/releases/tag/v3.2.28.68) 为非 draft、非 prerelease；`ani-rss.jar` SHA-256 为 `8e57ac08b8ff843b8cb58f124f7d56a2eebfd47bd0175544f67a6cd312b3ae96`，`ani-rss.exe` SHA-256 为 `e2cf1ecc5a87637a16ca32e9f01d2b0e1e1c09ff1cd839122186e8e8986b92de`。GHCR manifest index 为 temurin `sha256:2ea6dcbec150464a178fc417bf44069de98e4a90a1e278d78ea2d70c5c86b2ff`（linux/amd64、linux/arm64）、openj9 `sha256:369b31be9eaa498dbe781366f85498bccbb66122e188054d42f349e401c50aed`（linux/amd64、linux/arm64）和 arm32v7 `sha256:3cc683d09611227aa19fe77388be0c6bedeb74d10324b3432ca4faa793c21cbe`（linux/arm/v7）。Docker Hub 因未配置凭据按 workflow 条件跳过；GHCR 三组镜像均已成功发布。

## 3.2.28.67 本轮功能修复记录

- 保留：`.66` 已交付的列表状态、公共图片缓存锁序、维护暂停 SOP、版本规则、唯一生产 dist 门禁和发布流程合同。
- 修复：Mikan 评分批次更新后，展示副本按最新有限评分降序重排，未知评分置后并使用稳定 URL key；首页显式按需注册 `AniCoverView`，非空当天订阅才加载卡片；首页日期与停更天数读取轮询/刷新周期更新的响应式时间；设置项改名为“订阅排序”。
- 明确边界：不增加评分等待、排序服务、轮询线程、后端接口、订阅数据迁移或新的长期测试矩阵；本轮真实页面检查使用隔离 HTTP fixture，不代表真实下载器、账号或外部源验证。
- 本地证据：前端 35/35；生产 UI 唯一目录 `ani-rss-ui/target/release-67-dist-20260909` 构建通过；bundle gate static `105227/48953`、login `202044/63229`、home `192264/61822`、subscriptions `186271/63912`（JS/CSS gzip），`forbiddenModules=[]`。
- 远端 [`build-test` run 34341684631](https://github.com/ArisMaid/ani-rss/actions/runs/34341684631) 与 [`v3.2.28.67` tag build run 34342179506](https://github.com/ArisMaid/ani-rss/actions/runs/34342179506) 均成功；[GitHub Release v3.2.28.67](https://github.com/ArisMaid/ani-rss/releases/tag/v3.2.28.67) 已发布且为非 draft、非 prerelease。Release 附件 `ani-rss.jar` SHA-256 为 `bf14c585b45ef6e1dc3eb4cf5e383fed9df0b19ba5b127df5ed11de3b8e8b646`，`ani-rss.exe` SHA-256 为 `4fb6b1c7d43ca21e6055b94e0b28d508d5a8e949ebcbed6a6a349b46d0d09548`；GHCR manifest index 为 temurin `sha256:d207f3ce31dbab4e7702d4dc6df55cd7c19bf4e9b72feb4702b85cf7f1d4e4fd`（linux/amd64、linux/arm64）、openj9 `sha256:159b37df9b99bf6479f08f9918f76ffcfa992be2d3c1006f5c36219e2b34f2ef`（linux/amd64、linux/arm64）和 arm32v7 `sha256:2f09c2cb6c5fafaa723acded7b369fd4f301373f2e1ac76fb87da307838f4c8f`（linux/arm/v7）。Docker Hub 登录因未配置凭据按 workflow 条件跳过；GHCR 三组镜像已成功发布。

## 3.2.28.66 本轮审计记录

- 保留：F01–F39 的缺集恢复、ownership、认证/CSRF、媒体句柄、备份、下载器失败、懒路由、静态缓存、RSS monotonic clock、8 秒轮询、tag 工作流和同一生产 dist 门禁合同。
- 修复：AnimeGarden 匹配确认和批量入口在交付前再次校验当前列表快照，失效时清理匹配交互；ImageCache 将 pending 预留、发布和本次失败撤销收进现有 key lock；维护暂停保持到重启，暂停时先允许热缓存读取并停止后续淘汰、pending 清理和新持久化。
- 明确保留边界：不新增恢复事务、状态枚举、管理 API、并发注入框架或浏览器矩阵；pending 交错只做静态锁序复核，异常文件按管理员 SOP 处理，代理不执行批量/递归删除。
- 待确认：真实外部源/下载器/账号/媒体/数据库费用、生产浏览器完整交互、删除失败故障注入、Docker Desktop/Linux engine 本地构建，以及强杀/断电/系统 I/O 阻塞下的缓存索引一致性。
- 证据：本地 Java 319 tests、0 failures、0 errors、4 skipped；ImageCacheServiceTest 19/19；前端 35/35；唯一目录生产 UI build 与 bundle gate 通过。远端 [`build-test` run 34217520584](https://github.com/ArisMaid/ani-rss/actions/runs/34217520584) 与 [`v3.2.28.66` tag build run 34218050737](https://github.com/ArisMaid/ani-rss/actions/runs/34218050737) 成功；Release 附件和 GHCR manifest digest 已核验。

## 3.2.28.65 本轮审计记录

- 保留：F01–F30、F34 的缺集恢复、ownership、认证/CSRF、媒体句柄、备份、下载器失败、懒路由、静态缓存、RSS monotonic clock、8 秒轮询、tag 工作流和同一生产 dist 门禁合同。
- 修复：AnimeGarden 成功重载不再迁移旧 enrichment/group/selection；`ANIME_GARDEN_LIST_EXPIRED` 只进入人工重新加载入口；ImageCache 先按实际新 bytes/临时文件准入并有限淘汰，pending 达上限或历史 manifest 超限时暂停新增与重写；close final flush 排入既有单 writer，最多等待 5 秒。
- 明确淘汰：v3.2.28.64 中“过期一次受控自动 reload”和“close 最终严格追平”的表述；近期封面缓存允许重建，清理积压由维护 SOP 处理。
- 待确认：真实外部源/下载器/账号/媒体/数据库费用、生产浏览器完整交互、Docker Desktop/Linux engine 本地构建，以及强杀/断电/系统 I/O 阻塞下的缓存索引一致性。
- 证据：Java 319 tests、0 failures、0 errors、4 skipped；ImageCacheServiceTest 19/19；前端 35/35；bundle gate 通过。`build-test` run `34193929884` 与 tag build run `34194388721` 成功；Release 附件和 GHCR digest 已核验。

## 3.2.28.64 本轮审计记录

- 保留：F01–F29 的缺集恢复、ownership、认证/CSRF、媒体句柄、备份、下载器失败、懒路由、静态缓存、RSS monotonic clock、8 秒轮询和 tag 发布合同。
- 新增并强化：R63-01/02 的请求归属与列表级恢复；R63-03/04 的 manifest revision 单 writer、close 最终 flush 与生命周期诊断；R63-05 的 pending deletion 路径并集预算、准入和退避；R63-06 的 CI N08 同构建产物门禁。
- 被上游等效替代：无。本轮未执行上游提交合并，没有把冲突解决成功误记为行为等效。
- 明确淘汰：无。未删除原有恢复、归属、完成、备份、下载和媒体路径。
- 待确认：真实外部源/下载器/账号/媒体/数据库费用、Linux engine 本地构建；4 个 Java 测试仍因符号链接或外部样本缺失跳过。
- 证据：Java 319 tests、前端 35/35；W7/N08 raw reports 均记录 `commit=bff06cb...` 和 `dirty=false`；远端 `build-test` run `34109933350` 与 tag build run `34110438143` 均成功，Release 附件和 GHCR digest 已核验。

## 3.2.28.63 本轮审计记录

- 保留：F01–F21 的缺集恢复、ownership、认证/CSRF、媒体句柄、备份、下载器失败、懒路由、静态缓存和 tag 发布合同；本轮没有删除状态枚举、数据库表或下载/删除/移动策略。
- 保留并强化：F22 无评分有限 JSON 语义；F23 pending/手动重试；F24 AnimeGarden 409/一次受控重载与 10,000/100,000 有界索引；F25–F27 图片 busy、single-flight、manifest、pending deletion 和 shutdown；F28 RSS 同一 monotonic clock；F29 8 秒页面轮询 single-flight。
- 被上游等效替代：无。本轮未执行上游提交合并，因此没有把冲突解决误记为行为等效。
- 明确淘汰：无。未删除原有恢复、归属、完成、备份、下载和媒体路径。
- 待确认：真实外部源/下载器/账号/媒体/数据库费用、Linux engine 本地构建；符号链接和真实 upstream backup sample 4 个测试因环境/样本缺失跳过。
- 证据：完整 Java `verify` 为 311 tests、0 failures、0 errors、4 skipped；前端为 33/33；W6/W7 原始报告均记录 `commit=f550cdd...` 和 `dirty=false`。

## 3.2.28.62 本轮审计记录

- 保留：R01/R02 部分对象 + retryable、R04 有界补载、R05 生成代际、R06 图片 lock/lease、R07 失败状态上限、R09 6h 评分 freshness、W6/W7 合成证据。
- 新增测试：后端 AnimeGarden/Cache/Image/Score 和 W6 三条服务链；前端 loader、两个实际 View lifecycle、播放和恢复契约；CI 生产唯一目录/bundle/browser smoke。
- 明确后置：真实外部源波动、真实下载器 8 秒页面停留、T7 DB/network/file 费用计数、Docker/Linux engine 本地构建。
- 结果：完整 Java `verify` 为 302 tests、0 failures、0 errors、4 skipped；W7 原始报告在 `4df5e7e2` 上 `dirty:false`。

Fork 版本号使用 `上游版本.本地修订号` 格式。例如 `3.2.1.48` 表示基于上游 `v3.2.1`，本地修订号为 `48`。从 `3.2.1.48` 同步上游 `v3.2.2` 时，审阅 `v3.2.1..v3.2.2`，发布版本为 `3.2.2.49`。
