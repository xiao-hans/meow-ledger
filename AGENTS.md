# AGENTS.md — 喵啊记账 · 自动记账 App 复刻工程

> 本文件是本仓库所有 Agent 的唯一入口约定。任何模型开始动手前先读完本文件。
> 用户级约定以运行环境提供的用户级 `AGENTS.md`、`CLAUDE.md`、`RTK.md` 为准；本仓库 `CLAUDE.md` 只包含 `@AGENTS.md`。

## 0. 项目定位与任务背景（必读）

- 目标：在 `works/`（本仓库根）用 `kmp/` 单基座物理复刻父目录 `../` 的 `base.apk` 的全部功能与全部接口，并保持 App 无广告。
- 交付物：仅 `kmp/` 下的 Android App（三模块 KMP）。`src/`、`public/`、`android-shell/` 是 Web/WebView 规格参考，不参与交付验收。
- 样本身份：`com.android.miaoa.achai` v1.8.1「喵啊记账 / puppy」类自动记账 Android App，不是影视播放器。
- 本仓库是独立 Git 仓库；父目录是只读证据区，任何情况下都不要把父目录的文件直接加入本仓库索引。

父目录交付文档按可信度排序：

- `../00-总览与结论.md` — 身份、证据链、复刻路线。
- `../01-功能点全量清单.md` — 21 个功能模块、约 100 个业务页面，每条带 Activity / 表 / 权限证据。
- `../02-业务架构.md` — 分层架构、数据流、Room 表、SDK 矩阵。
- `../03-接口文档.md` — 业务 API、配置、上报、广告、第三方 SDK 五类端点与数据契约。
- `../04-复刻实现蓝图.md` — 技术选型、完整 DDL、模块拆分、里程碑、自建后端接口契约。
- `../05-证据与差异核对.md` — O/D/I/U 证据分级、失败清单、开放差异。
- `../probe-result.md`、`../_work/apk-strings.md` — 静态探针全文。
- `../rea-artifact-evidence.json` — REA 归档清单 Evidence。
- `../jadx_out/sources/` — jadx 1.4.7 反编译源码（23,028 个 `.java`）。
- `../apktool_out/` — 资源反编译。
- `../screens/screen.png` — 灯影 App 截图，仅作 Web 规格参考；KMP 视觉目标以阿柴记账样本与 `docs/风格对照.md` §8 为准。
- `../base.apk` — 样本只读副本（约 81 MB）。

仓库内的设计与状态入口：

- `docs/superpowers/specs/2026-11-11-kmp-full-replica-design.md` — 设计说明。
- `docs/superpowers/plans/2026-11-11-kmp-full-replica-plan.md` — 实施计划与验收记录。
- `docs/功能差距表.md` — 当前功能、接口、数据表与验证状态。
- `docs/接口实现对照表.md` — 端点级实现位置。
- `docs/功能页面对照.md` — 页面与 KMP 路由。

KMP 阿柴风格以仓库内的 `kmp/ui/src/commonMain/kotlin/com/meow/ledger/ui/theme/` 和 `docs/风格对照.md` §8 为准；Web 规格参考仍沿用灯影风格：

- `Color.kt`：`LightPalette` / `DarkPalette`。
- `Glass.kt`：`LightGlass` / `DarkGlass`。
- `AppTheme.kt`：`isDarkTheme` / `paletteOf` / `glassOf` / `MeowTheme`。
- `AppTypography.kt`：`AppTypographyScheme` / `AppTypography`。
- KMP 视觉基准：薄荷绿背景、暖纸色账单页、黄边纸张与自绘夹子、深青文字、五入口 Dock；不得复制样本图稿或会员促销。
- Web 规格交互基准：胶囊搜索框、横向 chip、圆角卡片网格、玻璃底栏 Dock。

工作树边界：

- `works/` 是主工作树，当前在 `master`。
- `../wt-group/`、`../wt-push/`、`../wt-rebind/` 是同一仓库的独立 worktree，分别承载功能分支。
- 不跨 worktree 复制未提交文件；不把某一个 worktree 的 `AGENTS.md` 当作另一个 worktree 的现行版本。

**大文件纪律**：`base.apk`、jadx/apktool 产物、REA evidence、日志和本机截图不复制进本仓库，只引用父目录路径或说明证据来源。

## 1. 硬性要求与不可越过的边界

1. **功能完整，不落接口**：覆盖 21 个模块的功能面，并逐一实现 `03` §3 与 `spec/endpoints.json` 的全部 114 条记录（112 个注解端点 + 2 个动态 `@Url` 条目）；字段名应与样本一致。发现接口不完整时，用 REA 回样本补取。
2. **KMP UI 与阿柴样本一致**：配色、纸张账单结构、字阶、圆角和五入口底栏对齐 `docs/风格对照.md` §8 与仓库内主题 token；Web 规格参考继续使用灯影风格。交互逻辑必须满足 §6。
3. **App 保持无广告**：不接广告 SDK，不调用广告请求，不展示广告位；`Config/GetV2` 广告开关固定关闭。
4. **本地优先**：所有写操作先落本地 SQLDelight 库，再进入 `sync_queue` 同步；云端不可达不能阻塞记账。
5. **Git 与远程仓库**：远程仓库已建立为 `xiao-hans/meow-ledger`。里程碑完成后的提交/推送以用户当前授权为准，不把本文件当作单独的授权。
6. **AGENTS.md 与 CLAUDE.md 同步**：`CLAUDE.md` 只写 `@AGENTS.md`。任何 Agent 入口规则以本文件为准。
7. **Skill / MCP 调度**：本文件 §7、§8 是入口；技能和 MCP 的实际名称、安装状态必须按当前会话核实，不凭记忆写。

不可越过的边界：

- 不接支付渠道、会员购买入口或自动续费；`member_order`、`group_vip` 的数据与契约可以保留，但 UI 不提供购买路径。
- 不接运营商一键登录真实 SDK；保留 `LoginGateway` 与本地沙箱实现，真实短信/运营商能力只作为可替换接口。
- 不接个推与厂商推送；账单提醒由本地 `AlarmManager` + 通知承担，`PushGateway` 不可用时明确返回不可用。
- 不复现 `DataNative.encrypt/decrypt/getAutoBillKey` 的私有算法或密钥；契约层发送明文 JSON。
- 不复制原 App 的图标、插画、协议文本、CDN 资源或教程视频；文案与图标自绘。
- 不在本仓库内初始化 CodeGraph 索引；索引由用户决定。
- 不修改父目录文件；本仓库之外的写入需先获得用户确认。

## 2. 接口权威清单（不要凭记忆写）

- **唯一权威来源**：父目录 `jadx_out/sources/com/android/miaoa/achai/api/a.java`（597 行）。
- 机器提取结果：`spec/endpoints.json` 共 114 条，包含 112 个 `@POST` / `@GET` 注解路径和 2 个动态 `@Url` 方法（文件下载、OSS 直传）。
- 注解端点分组：`Account 10`、`Member 10`、`Bills 12`、`BillsBook 10`、`Budget 9`、`Cate 6`、`FundAccount 6`、`ConsumptionInstallment 6`、`SavePlan 14`、`KeyWordMatchingRule 4`、`MemberTag 4`、`MemberImportBillFile 2`、`BillRefund 3`、`Order 5`、`VipGroupBuy 3`、`Upload 3`、`Operation 2`、`Behavior 1`、`Config 1`、`PersonCenter 1`。
- 重载：`Bills/ImportBills` 分别接受 `ImportBillsReq` 与 `ImportOcrBillsReq`，按 body 字段区分。
- `Config/GetV2` 带 `@Headers({"urlType:configManage"})`，走配置域 `meow-config.aiyouaiyou.cn`；其余走主域 `puppy-api.cqmiaoa.com/api/`。
- 动态方法：`@Streaming @GET @Url`（文件下载，返回 `ResponseBody`）、`@POST @Url + MultipartBody`（OSS 直传，返回 `UploadOssData`）。
- `03` §2 的请求管线：form/body 字段原本被打包成 `data=...`（native 加密串）；本复刻不复现私有加密，按 `04` §5 的明文 JSON 契约实现（功能等价）。统一响应形态为 `{code:0, message:"", data:{...}, trace_id:"..."}`。
- 任何接口新增/修改，必须同步更新 `spec/endpoints.json`、`docs/接口实现对照表.md`、`docs/功能差距表.md`，并与 `api/a.java` 对账。KMP 实现位置写 `kmp/shared/network/`。

## 3. 数据模型与迁移

- 当前 SQLDelight schema 为 **version 10**，`.sq` 文件共 **39 张表**；`Member.sq` 只有查询、没有建表。`spec/ddl.sql` 是逻辑基线，实际列以 `kmp/shared/src/commonMain/sqldelight/` 为准。
- `kmp/shared/build.gradle.kts` 的 `version = 10`；迁移文件为 `migrations/1.sqm` 至 `9.sqm`。
- 迁移语义：`N.sqm` 表示从版本 N 升级到 N+1。`3.sqm` 修复「版本戳已是 3、结构却漂移」的历史库；`4.sqm` 增加 `ticket_image`；`5.sqm` 增加 `qq_session`；`6.sqm` 把 `fixed_bill.fixed_type` 从旧编码（月=1/周=2/年=3）迁到样本编码（每天或工作日=0/周=1/月=2）；`7.sqm` 把 `bill.source` 从旧编码（2 截屏/3 OCR/4 导入/5 周期）迁到样本编码（2 导入/3 定时/4 存钱/6 截屏/7 OCR）；`8.sqm` 给 `save_plan` 加五类模板列（`plan_cycle/cycle_money/start_date/end_date/periods`）、给 `save_plan_item` 加 `save_date/bill_client_id`，把旧 `save_plan.type_id` 0/1/2/3 迁到样本 -1/3/2/4，把旧 `installment_plan.status = 2` 迁到样本 3。`9.sqm` 新增每日记账提醒表 `member_remind`，与周期账的 `bill_remind` 分开，默认提醒由 `ensureLedgerDefaults` 初始化；`10.sqm` 给 `fixed_bill` 增加周期账双账户、币种、起止日期、利息与计入方列。`MigrationTest` 覆盖 v1 至 v10 升到 v11，并校验升级后结构等于全新安装、核心账单数据不丢。
- **硬规则**：每次修改 `.sq` 必须新增下一个 `N.sqm`，同时把 `version` +1；否则老安装查询不存在的表会启动崩溃。迁移测试必须与 schema 变更同一次提交。
- `bill` 使用复合主键 `(member_id, client_id)`；`client_id` 是端侧幂等键。
- `bill.type`：`1 支出 / 2 收入 / 3 转账`；`bill.source` 对齐样本 `Bill.getSourceStr()`：`0 手工 / 1 自动(通知) / 2 导入 / 3 定时(周期) / 4 存钱 / 5 自动(无障碍) / 6 截屏 / 7 OCR / 9 分期`（样本 8 同 OCR、10 同分期）。
- `day` 为 `yyyyMMdd` 整数；时间格式为 `yyyy-MM-dd HH:mm:ss`；金额列是 `bill.money INTEGER`，单位是整数分，不使用 `REAL`/`double` 累加金额。
- `sync_queue` 是本地写入后的同步队列；本地优先、断网可记账是硬约束。
- 自动记账去重键：`hash(sourceApp + money + occurredAt/60s + merchant)`；通知、无障碍、截屏三路共用。识别结果先进入待确认队列，绝不静默入账。
- `Clear.sq` 只做逐表 `DELETE`，不新增表；广告 SDK 私有表不建，业务侧只保留必要的广告开关/空实现语义。

## 4. 技术栈与模块拓扑

| 层 | 选型 | 说明 |
|---|---|---|
| 运行形态 | Kotlin Multiplatform + Compose Multiplatform Android App | 唯一交付物；`:app` 装配 `:shared` 与 `:ui` |
| 样式 | `kmp/ui/` 的阿柴薄荷 / 暖纸主题 token | 深浅色三态；页面不硬编码颜色 |
| 本地库 | SQLDelight 2.4.1 + `MeowDatabase` | schema v11，39 张表，迁移 1–10 |
| 网络 | Ktor Client 3.6.0 + `MeowApi` | 114 条契约记录，明文 JSON，统一响应封装 |
| 系统能力 | Android Service / Receiver / Provider 与动态权限 | 通知监听、无障碍、MediaProjection、精确闹钟、小组件、生物识别 |
| 图表 | Compose Canvas | 使用语义主题色，深浅色可读 |
| 图标 | 自绘矢量图标 | 不复制原 App 资源 |

构建基线：JDK 17、Gradle 8.11.1、AGP 8.7.3、Kotlin 2.1.10、Compose Multiplatform 1.7.3、Ktor 3.6.0；Android `minSdk = 26`，`compileSdk = 36`，`targetSdk = 36`。

模块依赖：

| 模块 | 职责 | 允许依赖 |
|---|---|---|
| `:app` | Android 入口、Manifest、系统服务/Receiver、权限、仪器测试 | `:shared`、`:ui` |
| `:ui` | Compose 页面、导航、阿柴风格主题与组件 | `:shared` |
| `:shared` | SQLDelight、网络契约、领域规则、Repository、同步队列、平台抽象 | 不依赖 `:ui` / `:app` |

依赖方向是约束，不是建议：`:shared` 不得反向依赖 `:ui` 或 `:app`；`:ui` 不得依赖 `:app`。需要改变依赖方向时，先在设计中说明原因，再改构建脚本。

`src/` 与 `android-shell/` 只作规格参考，不参与 Gradle 构建或交付验收。`kmp/` 下没有 `gradlew` / `gradlew.bat` 脚本，只有 `gradle/wrapper/gradle-wrapper.jar` 和 `gradle-wrapper.properties`；所有 Gradle 命令从 `kmp/` 目录用 wrapper main 类执行。

## 5. 目录约定

```text
works/
├─ AGENTS.md                  本文件（仓库级工程宪法）
├─ CLAUDE.md                  仅 @AGENTS.md
├─ README.md                  项目说明、运行方式、路线图
├─ package.json               Web 规格参考的 npm 脚本
├─ spec/                      endpoints.json、ddl.sql、features.md
├─ docs/                      设计、计划、接口/页面/差距表、风格文档
├─ kmp/
│  ├─ settings.gradle.kts     include(":app", ":shared", ":ui")
│  ├─ build.gradle.kts        广告依赖黑名单门禁 checkAdDeps
│  ├─ gradle.properties
│  ├─ gradle/
│  │  ├─ libs.versions.toml   版本目录
│  │  └─ wrapper/             Gradle wrapper jar 与属性
│  ├─ config/
│  │  └─ ad-sdk-blacklist.txt
│  ├─ app/
│  │  ├─ src/androidMain/     Manifest、Kotlin、res
│  │  └─ src/androidInstrumentedTest/
│  ├─ shared/
│  │  ├─ src/commonMain/kotlin/...
│  │  ├─ src/commonMain/sqldelight/.../*.sq 与 migrations/*.sqm
│  │  ├─ src/androidMain/、src/jvmMain/
│  │  └─ src/jvmTest/         仓储、迁移、契约与同步测试
│  └─ ui/
│     └─ src/commonMain/kotlin/.../ui/
│        ├─ theme/            Color.kt、Glass.kt、AppTheme.kt、AppTypography.kt
│        ├─ home/ bills/ stats/ manage/ auto/
│        └─ ...
├─ src/ + public/             Web 规格参考，不参与交付
└─ android-shell/            WebView 规格参考，不参与交付
```

生成物和本机文件不得提交：`kmp/**/build/`、`kmp/.gradle/`、`kmp/.kotlin/`、`dist/`、`node_modules/`、`.tmp/`、`.verify/`、`_work/`、`*.log`、`kmp/local.properties`、`kmp/.gradle-java.properties`、`kmp/app/src/androidTest/`。

文档与规则中的路径一律写仓库相对路径；不要新增机器绝对路径。涉及本机 SDK/JDK 的配置只写在被忽略的本机文件中。

## 6. 交互纪律（防「反人类逻辑」）

1. 任何删除/解绑/退出账本/清空数据 → 二次确认对话框，明确写出后果。
2. 表单（记一笔、预算、资产、计划）在页面切换/返回时保留草稿，提交成功后才清空。
3. 金额输入用受控字符串 + 即时校验，不吞字符、不强制两位小数、不自动改数量级。
4. 每个空态应给出「下一步」按钮（去记一笔 / 去新建 / 去开启自动记账）。
5. 筛选（账本、月份、分类）显式展示当前值，切换不清空其它条件；「重置」是独立按钮。
6. 加载中/失败/成功三态齐全；失败可重试，不静默吞错。
7. 自动记账识别结果应进「待确认队列」，用户批量通过/修改后才写账，绝不静默入账（对齐 `BillIdentifiedActivity`）。
8. 深浅色切换即时生效且持久化；系统偏好只在「跟随系统」模式生效。
9. 主导航：底部 Dock 常驻，当前项高亮；二级页有明确返回入口；不出现「进得去出不来」的页面。
10. 危险操作红色用 `danger` token，禁止用品牌色充当警告色。

## 7. Skill 调度（当前会话核实）

> 使用技能前先读对应 `SKILL.md`。下表只列当前环境实际存在、名称已核实的 skill；不再使用旧的 slash 命令或旧 agent 名。技能是工作流，不是额外授权。

| 场景 | 应调用的 skill | 理由 |
|---|---|---|
| 所有回复、所有任务 | `i-have-adhd` | 先给下一步动作、编号多步、跨轮复述状态、去掉旁支、给时间估计 |
| 新功能/行为变更，动手之前 | `brainstorming` | 先澄清意图、边界与验收条件 |
| 开发功能、修复、重构 | `software-development-workflow` | 小步增量、先定 Definition of Done、每步可验证 |
| 写代码、审代码、重构 | `karpathy-guidelines` | 外科手术式改动、避免过度设计、把假设显式化 |
| 2 个以上互不依赖的独立任务 | `dispatching-parallel-agents` | 并行分派，减少等待 |
| 声明完成/修复/测试通过/提交前 | `verification-before-completion` | 必须先跑验证命令并看到输出 |
| 报告 bug、抛错、性能回归 | `diagnose` | 复现 → 最小化 → 假设 → 插桩 → 修复 → 回归 |
| 需求是 TDD / 红绿重构 | `tdd` | 测试先行，先红后绿 |
| UI/页面/组件/视觉实现或改版 | `frontend-design`，必要时再 `design-taste-frontend` | 延续阿柴样本的薄荷 / 纸张视觉，不走模板化 AI 观感 |
| 主题 token、切换与视觉系统 | `theme-factory` | 统一深浅色与组件 token |
| 写/改 README、架构说明、接口对照表 | `hai-simplified-technical` | 术语一致、句子短、无翻译腔 |
| 文档写完后核对与代码/接口清单是否漂移 | `hai-audit-docs` | 防止 114 条契约与实现脱节 |
| 文档被反复打补丁、需要推倒重写 | `hai-rewrite-doc` | 按最新结论重建，不继续叠补丁 |
| 修正/废弃方案后写正式文档 | `no-negative-echo` | 清理「此地无银三百两」式残留和编辑旁白 |
| 逆向 APK、核对接口/资源/Manifest/DEX | `reverse-engineer-anything` | 配合 REA MCP；不可用时回退父目录 jadx/probe |
| PowerShell/cmd/长 Windows 路径出现字符丢失 | `win-shell-paths` | 防止跨 shell 路径错乱和静默丢字符 |
| 提交、写提交信息、拆分 commit | `git-commit` | Conventional Commits，中文 subject，零 AI attribution |
| 新建/更新 AGENTS.md、CLAUDE.md | `project-agents-md` | 仓库事实、调度表、验证约定一次校准 |
| 需要发现或安装新 skill | `find-skills` / `skill-installer` | 先核实是否已有，再决定安装 |

**技能发现记录**：`i-have-adhd` 已存在于 `~/.agents/skills/i-have-adhd/SKILL.md`，frontmatter 为 `ALWAYS ACTIVE`，无需重复安装；其他名称已按当前会话技能列表与磁盘 `SKILL.md` frontmatter 核对。若未来名称变化，先重新核实再写入本表。

**ADHD 输出约定**：`i-have-adhd` 全程生效。回复第一行给下一步动作；多步工作编号；跨轮复述当前进度；去掉旁支；给具体时间估计；明确写出阶段性成果。用户说「stop adhd mode / normal mode」才关闭。

**语言与命令输出约定**：默认用中文回复；代码、命令、路径、标识符和引用保留原文。RTK 已启用时，压缩后的命令输出视为完整结果；只有结果为空且预期有输出、与退出码矛盾或乱码时，才用 `rtk bypass 命令` 重跑。

**记忆维护约定**：遵循 Basic Memory 的 `memory://main/rules/memory-consolidation-policy`（项目 `main`）。动手前先 `bm_search`；环境/构建坑、代码禁忌、架构数据流、疑难 bug 根因、用户工作偏好、跨轮断点才写入；先改已有笔记，不重复新建。项目专属笔记放仓库名对应子目录，通用事实才放根级分类。

## 8. MCP 与工具调度（当前会话核实）

> MCP 名称是当前会话实际暴露的 server / tool 名。旧版命名已失效；只使用本表与当前会话实际可调用的名称。

| 场景 | 应调用的 MCP / 工具 | 说明 |
|---|---|---|
| 本仓库定位代码、查符号、读小文件 | `rg` / `Get-ChildItem` / 文件读取 | 本仓库当前**没有** `.codegraph/`；不自行初始化 CodeGraph |
| 有 `.codegraph/` 的仓库查符号 | `mcp__codegraph`（传 `projectPath`） | 一次拿源码 + 调用路径；当前未索引时回退 `rg` |
| 读大文件/日志、统计、过滤，或把大输出收敛成答案 | `mcp__context_mode__ctx_execute` | 代码只打印答案，不把原文灌进上下文；PowerShell/Python 均可 |
| 从已索引的大输出里找回被截断的部分 | `mcp__context_mode__ctx_search` | 配合 `ctx_execute` 的 `source` |
| 会话恢复、继续上次未完成工作 | `mcp__context_mode__ctx_resume` | 会话开始先看有没有历史断点 |
| 把文档/大段材料索引后反复查询 | `mcp__context_mode__ctx_index` | 先索引，再 `ctx_search` |
| 逆向 APK、核对接口/资源/Manifest/DEX | `mcp__rea` + `reverse-engineer-anything` | 可用时优先于静态文档；不可用时回退 `../jadx_out/.../api/a.java`、`../probe-result.md` |
| 查用户偏好、以往决策、环境事实 | `mcp__basic_memory__bm_search` / `mcp__basic_memory__bm_read` | 先搜再读；写入按当前会话实际工具和 `memory-consolidation-policy` 执行 |
| 查库/框架/SDK/CLI 的当前文档 | `mcp__context7` | 训练数据可能过时；库文档优先于普通网页搜索 |
| Web 规格参考的页面交互与截图核对 | `mcp__playwright` | 仅用于 `src/`/`public/` 参考页，不把 Web 结果当作 KMP 验收 |
| 上下文过长需要压缩/恢复 | `compress` / `decompress` / `search_context` / `acp_status` | 压缩已消费输出；保留接口清单、决策理由和未完成目标 |
| 非文档类联网检索 | 内置 `web_search` | 库文档优先 Context7 |
| Git/远程操作 | `git`、`gh` CLI | 远程仓库 `xiao-hans/meow-ledger`；推送需用户授权 |
| 修改文件 | `apply_patch` | 不用 shell 重定向或脚本覆盖源码 |

**MCP 发现记录**：本仓库没有项目级 `.mcp.json` 或等价配置；当前会话暴露 `context_mode`、`codegraph`、`context7`、`basic_memory`、`rea`、`playwright`、`node_repl` 等 server。不要为了一次性任务擅自新增项目 MCP 配置；需要新增时先说明用途、配置位置和回退路径。

**MCP 硬规则**：

1. 调用前确认 server / tool 在当前会话可用；不可用就写回退方案，不假装调用成功。
2. 不把 API key、token、cookie、私钥写入仓库或记忆库；只记录存放位置。
3. 只申请完成任务所需的最小权限；涉及提交、推送、安装、跨仓库写入时先获得用户授权。
4. 只读证据（父目录 APK、jadx、probe、REA evidence）不得被 MCP 或脚本改写。
5. 用户没要求时，不主动初始化索引、不新增全局 MCP 配置、不修改用户级设置。
6. MCP 返回的结果要能落到文件路径、命令或可复现验证；落不下来就标为待确认。

## 9. 验证与提交纪律

**Gradle 命令**（从 `kmp/` 目录执行；没有 `gradlew` 脚本）：

```powershell
cd kmp
java -cp gradle/wrapper/gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain :checkAdDeps :shared:jvmTest :app:assembleDebug
```

有 Android 设备/模拟器时再跑：

```powershell
cd kmp
java -cp gradle/wrapper/gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain :app:connectedDebugAndroidTest
```

前提：JDK 17。若系统 `java` 不是 17，在 `kmp/.gradle-java.properties` 中用 `org.gradle.java.home` 指向本机 JDK 17；该文件已被 `.gitignore` 忽略，不提交。Android SDK 通过 `kmp/local.properties` 的 `sdk.dir` 指定，同样不提交。

验证规则：

- KMP 功能改动：至少 `:shared:jvmTest` + `:app:assembleDebug`；涉及 SQLDelight 时 `MigrationTest` 必须通过。
- 声明「完成 / 已修复 / 测试通过」前：必须看到实际命令输出；没有输出就写「未验证」，不写通过。
- 纯文档提交：`npm run build` + `git diff --check`（仓库现有门禁）；只改 `AGENTS.md` / `CLAUDE.md` 时可只跑 `git diff --check`，除非用户要求完整门禁。
- 只暂存本次任务文件；禁止 `git add -A`，禁止把未跟踪的测试、ADR、日志或本机配置混进提交。
- 提交信息用 Conventional Commits，subject 用中文简短说明；禁止 AI attribution、`Co-Authored-By`、`Generated with` 或类似 footer。
- 用户原始要求是每完成一个里程碑 commit + push；执行时以当前请求授权为准。仅要求编辑时，停在未提交状态并如实报告。
- 不得覆盖/删除父目录文件；本仓库之外的写入需先确认。
- `base.apk`、jadx/apktool 产物、REA evidence 等大文件只引用，不复制进仓库。

## 10. 开放差异与限制（诚实记录，见 `05`）

1. 源码级证据只到字节码；混淆类名使个别 `@Body Map<String,Object>` 的具体 key 未取（U）。
2. 没有动态抓包：服务端真实响应、错误码、鉴权续期未验证；`data` 密文内部字段顺序未实测。真实自建后端联调未完成，`LocalBackendContractTest` 只覆盖 6 个核心端点和错误码/退避/零外发。
3. `DataNative.encrypt/decrypt/getAutoBillKey` 在 so 内，密钥由 `lc/a.java:114-116` 注入。KMP 契约层发送明文 JSON，不实现私有算法与密钥。
4. App 保持无广告：6 家 ADN 与自有 ADX 不接入，广告请求端点不调用；`ad_*` 相关模型/空实现与 `Config/GetV2` 广告开关保留，但开关固定关闭。
5. VIP/支付、运营商一键登录、厂商推送不接真实渠道：`member_order` / `group_vip` 数据与契约保留，UI 无会员/购买/续费入口；支付回调只显示兼容说明；`LoginGateway` 默认本地沙箱；`PushGateway` 明确返回不可用，账单提醒走本地 `AlarmManager` + 通知。
6. 协议/帮助 H5、CDN 图标、教程视频属原 App 资产；本复刻自行撰写文案与自绘图标。
7. 通知监听、无障碍、MediaProjection 截屏、精确闹钟、桌面小组件与前台服务由 Android 组件实现；模拟数据只用于自动化测试。
8. Android 仪器测试不拉起 Compose 界面，避免部分 ROM 拦截后台 Activity 导致无限等待；界面链路仍需真机/模拟器手工复核。其它品牌 ROM 的私有权限页不追。
9. QQ 登录只做登录不注册；真实 AH `/auth/login` 的 `app_auth_token` 签名在 Dart AOT 运行时内，未取到密钥，真实服务端会返回 `403`；界面如实显示拒绝原因，可切回本机沙箱走完整流程。
10. 开放差异与设计边界见 `docs/superpowers/specs/2026-11-11-kmp-full-replica-design.md` §8。

## 11. Definition of Done（每个里程碑）

- [ ] `spec/endpoints.json` 中该里程碑涉及的 114 条契约记录全部在 `kmp/shared/network/` 有实现，字段名一致；新增/修改已同步到 `docs/接口实现对照表.md`。
- [ ] `docs/功能差距表.md` 对应行标记状态、KMP 实现位置和验证方式；不得把「编译通过」写成「已实现」。
- [ ] `docs/功能页面对照.md` 登记该里程碑涉及的页面与 KMP 路由。
- [ ] KMP UI 使用 `kmp/ui/` 阿柴主题 token，无硬编码颜色；深浅色都检查过。
- [ ] 交互纪律 §6 的 10 条逐条过一遍。
- [ ] `.sq` 有变更时新增 `N.sqm`、`version` +1，且 `MigrationTest` 覆盖新路径。
- [ ] `:checkAdDeps`、`:shared:jvmTest`、`:app:assembleDebug` 通过；Android 能力有仪器测试或真机验证输出。
- [ ] 广告依赖黑名单检查通过；无广告 SDK 与广告请求端点。
- [ ] `docs/superpowers/plans/2026-11-11-kmp-full-replica-plan.md` 记录提交号与验证结果。
- [ ] `AGENTS.md` 与 `CLAUDE.md` 保持同步；`CLAUDE.md` 仍只包含 `@AGENTS.md`。
- [ ] 提交信息符合 `git-commit` 规则；已按用户授权 commit + push。
