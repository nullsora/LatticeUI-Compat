# LatticeUI Compat

LatticeUI 的独立兼容附属，mod ID 为 `latticeui_compat`，双端安装。已接入 JEI、Curios、精妙背包和超越维度。各集成的验证与结案状态见[本地票据](.scratch/latticeui-compat/issues/)。

## 安装组合

以下是 2026-12-18 的候选组合，四组均已完成独立专服启动检查，客户端和双玩家验收待确认。请按[共同记录](../docs/verification/core-22-20261218.md)核对两份 JAR 的 SHA-256；升级时一起替换。先备份存档和配置，在独立测试实例中操作，避免用缺少模组的组合打开原有存档。

使用 Java 21、Minecraft 1.21.1、NeoForge 21.1.264。客户端与专服的 `mods/` 按同一组安装，每行在上一行基础上增加：

| 组 | 新增文件或版本 |
| --- | --- |
| A | `kotlinforforge-5.12.0-all.jar`、`latticeui-1.0.0.jar` |
| B | `latticeui_compat-1.0.0.jar` |
| C | JEI 19.69.0.456（NeoForge） |
| D | Curios 9.5.1+1.21.1、精妙背包 1.21.1-3.26.13.2214、精妙核心 1.21.1-1.5.16.2422、超越维度 0.8.0、CompixelUI 0.1.12 |

D 组用 [CompixelUI 普通发行包](https://github.com/Frostbite-time/CompixelUI/releases/download/v0.1.12/compixel-neoforge-1.21.1-0.1.12.jar)（76,921,224 字节），自带 standard runtime。保留 KFF；不要叠装 `with-kotlin`、同名 Maven 薄包或单独的 `compixel-runtime-standard`。JEI 自带 MezzConfig，无需 JEI Improvements。其余文件见[发行来源](../docs/research/compat-release-inputs-20261023.md)。

在生存背包和标准容器的公共叠加层分别点齿轮 →「添加模块…」→「附属」。精妙背包从随身来源打开。缺少目标时不注册相应模块，旧布局中不可用的记录休眠，不占空间或授予访问。版本不匹配或桥接失败时，查看模块提示及 `logs/latest.log`，核对两端版本、依赖和重复文件后重启。不要把暂时不可用当成库存已清空。

## 窗口切换

点击标题 `−` 最小化，在底部任务栏还原。同一界面内，JEI 浏览器、书签和超越维度终端保留浏览位置。最小化超越维度存储终端只暂停该窗口的订阅，还原时重验选网并刷新；最小化合成终端不会清空共享九格。使用 JEI 填充前，请先还原要使用的合成窗口。

## JEI 侧栏与书签

可添加多个「JEI 浏览」，各自搜索、翻页。先退出文本输入，再悬停条目使用 JEI 配方／用途键。侧栏会避让展开窗口与固定任务栏；浮动任务栏、饰品展开区和背包升级栏可以暂时遮住侧栏，移开即可继续使用。

在模组列表的 **LatticeUI Compat → 配置 → JEI** 中，可分别隐藏背包和已启用公共层的原生 JEI 侧栏。两项默认关闭（沿用 JEI 原行为），不改变 JEI 的全局偏好或搜索文本。

两种布局各可添加一个独立的 **JEI 书签**模块，与原生界面共用材料和配方书签。悬停条目使用自己配置的 JEI 书签键：材料浏览可增删，书签模块可移除已有条目；书签模块内可以拖动重排，拖动时可滚轮翻页。配方、用途仍使用 JEI 原生页面。没有安装 JEI 时，浏览和书签模块都不注册。

内部书签与显隐适配限定开发候选 **JEI 19.69.0.456**，不适用时保留 JEI 原行为。实际专服、自动化以及待用户确认的客户端项目见[附属13验证记录](../docs/verification/jei-host-visibility-bookmarks-20261117.md)。

## Curios 饰品

添加「Curios 饰品」，右键标题栏选择横向或纵向。悬停展开同类槽，切换功能／外观视图；空间紧凑时按住 Shift 滚动找到切换按钮。渲染开关只改变佩戴外观。槽数和可装备物品遵循 Curios 规则；没有可见槽时先检查服务器的饰品槽配置。

精妙背包和 BD 便携终端可从主物品栏、快捷栏、副手、胸槽或 Curios 功能槽按各自规则识别。外观槽、嵌套物品和链接式背包不提供这类访问；移动来源或撤权后请重新打开或选网。

## 精妙背包

在 LatticeUI 背包或公共叠加层中，悬停可用的随身背包并按随身容器键（默认 `V`）打开。箱子界面没有显示副手、胸槽或 Curios 功能槽时，可在空白处按 `V`，从列表选择来源。

右键单击模块标题栏，在就地编辑面板中调整宽度（13～33 个布局网格，步长 2），每档增减一列。普通库存按可用宽度换行，滚轮上下浏览；把一个背包的标签拖到另一个背包的标签栏即可组页。

左侧升级栏支持安装、拆卸、替换及可用升级的启停。点顶部箭头收起升级栏能显示更多库存，不会停用升级。右上角的排序和背包图标分别执行原生排序、打开原生界面。持物时，背包槽上的黄色 `+` 表示有空间，绿色 `+` 表示还有同类物品或记忆槽匹配。

固定适配版本为 **精妙背包 1.21.1-3.26.13.2214**、**精妙核心 1.21.1-1.5.16.2422**。随身来源和验证边界见 [06 库存](.scratch/latticeui-compat/issues/06-backpack-inventory.md)、[07 升级](.scratch/latticeui-compat/issues/07-backpack-upgrade-management.md)、[14 滚动与标签](.scratch/latticeui-compat/issues/14-backpack-scrollable-tabs.md)。

## 超越维度与配方填充

- 添加「维度网络存储」，凭成员资格或有效绑定的便携终端选择网络。可同时开多个窗口，各自选网。按名称、ID 或 `@模组` 搜索，右键清空；可筛选物品、流体、FE，并设置转移数量上限。提示访问失效时先核对凭据再选网。
- 每个布局只能添加一个「维度网络合成」。同一玩家使用本人的共享九格。布局分享不会转移网络资格。选网、存取和合成以后，以服务端实际回执和库存为准。
- 在 JEI 有序／无序物品合成配方页点击「填入 LatticeUI」填一份，Shift 点击填最大数量。背包可选展开的 2×2 和已选网的 BD 3×3；公共层只有后者。只有一个匹配目标时直接填入，多个时先选；无目标时先还原合成窗口、选网并检查配方尺寸。原生「＋」保留原规则。
- 先用目标自己的材料池，不足再按打开顺序使用参与本次操作的潜影盒、末影箱和精妙背包普通库存。装备、饰品、升级槽和其他网络不会自动供料。填入只准备输入格，取出结果才合成；支持持续补料的目标沿用自身规则。部分填入时查看缺格；结果未确认时先核对合成格和库存，避免重复提交。

**BD 退料风险：** 换配方前先取走贵重物品，检查网络存入规则并留出背包空间。即使只填入部分材料，原九格中被换出的物品也可能按网络规则被销毁；网络拒收且背包已满时，余物可能掉在玩家身边。看到「没有足够的退料空间」时先腾出空间。

## 开发环境

- Minecraft **1.21.1**、NeoForge **21.1.264**、64 位 JDK **21**。
- Gradle Wrapper **9.7.1**、NeoGradle **7.1.39**。
- Kotlin JVM 插件 **2.4.0**、Kotlin for Forge **5.12.0**（NeoForge 变体）。KFF 6.x 不支持此 Minecraft 版本。
- Parchment **2024.11.17**，与本体一致。

保留同级目录结构，并从本工程目录执行命令：

```text
LatticeUI/
  docs/                      # 共享文档，不属于两个子仓库
  CONTEXT.md                 # 共享领域术语
  latticeui-1.21.1/          # 本体源码，必须存在
  latticeui-compat-1.21.1/   # 本工程
```

`settings.gradle` 将 `com.nullsora.latticeui:latticeui-1.21.1:1.0.0` 替换为同级本体源码工程。本体源码的最新编译输出参与依赖解析，**不直接引用历史 `build/libs` jar，也不把本体打进附属 jar**。开发阶段 API 尚在共同演进；相同 `1.0.0` 版本号不代表任意本体快照之间兼容。发布元数据要求本体 `1.0.0`，实际支持组合另记。

开发客户端和专服默认同时装载以下固定候选（不代表适配功能已实现）：Curios **9.5.1+1.21.1**、SB **1.21.1-3.26.13.2214**＋SC **1.21.1-1.5.16.2422**、BD **0.8.0**、CompixelUI **0.1.12**、JEI **19.69.0.456**（beta）。确切仓库、文件 hash、其他 JEI 候选及端侧约束见[发行输入研究](../docs/research/compat-release-inputs-20261023.md)。

这些模组使用 `compatMods` 配置，进入 `compileOnly` 和开发 `localRuntime`，不打入发布 jar，也不作为发布 POM 或模组元数据中的强制目标依赖。CompixelUI 使用普通 Maven 薄包＋唯一的 `compixel-runtime-standard:1.0.0`，不是玩家胖包和 Maven runtime 叠装，更不是 with-kotlin。BD 开发库固定 TinyPinyin **2.0.3** 及其 ahocorasick **0.3.0** 依赖，避免上游动态范围漂移。

## 构建与运行

本机使用 Windows PowerShell，沿用 `D:\Temp\gradle` 缓存，不与其他 Gradle 验证并发执行。

```powershell
.\gradlew.bat compileKotlin compileJava processResources
.\gradlew.bat build
.\gradlew.bat fullCheck --offline
.\gradlew.bat runClient
.\gradlew.bat runServer
```

依赖和开发产物已缓存时，建议使用 `.\gradlew.bat runClient --offline --no-daemon --console=plain`，避免启动配置阶段在线刷新 Mojang 清单；首次缺缓存则联网并按需附加下述代理参数。下载失败之后出现 `client run type` 错误可能只是 NeoForge 初始化失败的连带现象，不要直接删除或重写 run 配置。

客户端与服务端的开发目录分别是 `run/client`、`run/server`。首次启动服务端需由使用者阅读并接受 [Minecraft EULA](https://aka.ms/MinecraftEULA)。真实客户端与双客户端验收由用户自主操作。

需要对照 JEI 网格避让修正时，将 `jei-improvements-1.21.1/` 源码工程放在本仓库的同级目录，再启动：

```powershell
.\gradlew.bat runClient -Pwith_jei_improvements=true --offline
```

这会从同级源码构建 JEI Improvements 并只加到本次客户端运行，仍用 `run/client` 的配置和存档。省略开关即可用同一实例启动对照组。

附属已有 JUnit 与真实服务端 GameTest。完整验证使用 `fullCheck`，检查非空测试发现、真实 GameTest 完成与发布 JAR 隔离；`build` 不等于完成 GameTest 或客户端验收，也不替本体运行完整验证。先在本体完成 `fullCheck`，再在附属运行，命令与证据边界见共享[测试文档](../docs/testing.md)。测试数据随本仓库 `src/test/resources/` 版本管理，不读取 `docs/`。

需要使用本机 Clash 时，仅对当前 Gradle 命令添加 JVM 参数，不提交代理配置：

```powershell
.\gradlew.bat build '-Dhttp.proxyHost=127.0.0.1' '-Dhttp.proxyPort=7890' '-Dhttps.proxyHost=127.0.0.1' '-Dhttps.proxyPort=7890'
```

产物为 `build/libs/latticeui_compat-1.0.0.jar`。正式安装时仍需分别安装本体、NeoForge 版 KFF，以及需要接入的目标模组；不要重复叠装普通包与 `with-kotlin` 包。

## 装载预检

以下为工程建立阶段的[开发装载记录](../docs/verification/issue-01-mod-loading.md)。本次 A–D 使用独立 NeoForge 专服和成品 JAR，见[本体 22](../docs/verification/core-22-20261218.md)。

此固定开发组合已通过专服启动，2026-10-24 用户自主客户端重试正常、日志确认进入世界并正常退出，issue 01 已按用户确认结案。Compixel standard runtime 自带 JetBrains annotations，开发环境若同时带独立 `annotations-24.1.0.jar` 会产生 JPMS 分裂包；当前仅从游戏 runtime 及 NeoGradle 独立生成的 Minecraft legacy classpath 去除重复项，编译依赖仍保留，未裁剪或重打任何上游 jar。该配置针对当前固定基线，不承诺未来版本自动兼容。

`writeCompatRuntimeArtifacts` 会记录实际解析到的 runtime jar 路径、SHA-256、模组及 JarJar 元数据，输出到 `build/reports/compatibility/runtime-artifacts.json`，不修改第三方文件：

```powershell
.\gradlew.bat writeCompatRuntimeArtifacts
```

专服快速装载检查使用单独的 `run/loadcheck` 开发世界，需先由使用者确认 EULA 并准备该目录的 `eula.txt`。本机的此目录仅绑定回环地址和随机端口，不占用已有服务器；这些本机运行文件不提交。命令会在真正启动后通过服务器控制台执行 `stop`，不使用空 GameTest 冒充加载通过：

```powershell
.\gradlew.bat runServer -Pcompat_load_check=true --no-configuration-cache
```

这个显式检查使用控制台输入流，因此禁用该次 configuration cache；普通编译／构建仍保留缓存。必须读取本次 `run/loadcheck/logs/latest.log` 中的 Mod List、`Done` 和正常停止记录，不能仅凭退出码或旧日志判断通过。若需要联网，临时附加上面的代理参数。

## CI

工作流并排检出附属和 `nullsora/LatticeUI` 本体源码，先运行本体 `fullCheck`，成功后再运行附属 `fullCheck`，两边均准备一次性 GameTest 目录。失败也上传两库的 JUnit／GameTest／验证摘要，只有完整验证成功才上传附属发布 JAR。

两库均为私有仓库。附属 Actions Secret `LATTICEUI_SOURCE_DEPLOY_KEY` 保存专用 SSH 私钥，其公钥仅作为本体仓库的**只读 Deploy Key**；不复用个人 Git 凭据、不授予写权限，也不回退到仅能访问附属的 `GITHUB_TOKEN`。缺少密钥时在检出本体前明确失败；fork PR 不接收该 secret，应通过可信分支验证，不使用 `pull_request_target` 绕过隔离。

能修改附属 workflow 的同仓作者必须被视为获准读取本体；只读密钥限制写权限，不隔离该信任域内的恶意读取或源码外传。

仓库变量 `LATTICEUI_SOURCE_REF` 可指定本体提交／分支，未设置时使用 `main`；应选择实际验证过且远端可访问的提交。手动推送本次配套修复时先推本体，再推附属，避免附属检出尚未修复的本体测试。

两库远端已建立。本地未推送提交不会自动出现在 CI，配置与本地绿色不能替代远端 Actions 的结果。本次按用户要求仅提交、不推送或发布；授权配置、失败原因及验证边界见[CI 修复记录](../docs/verification/ci-portability-and-private-checkout.md)。

## 规格与记录

- [首批规格](.scratch/latticeui-compat/spec.md)、[01 工程与版本预检](.scratch/latticeui-compat/issues/01-template-and-version-preflight.md)。
- [NeoForge／KFF 版本依据](../docs/research/neoforge-kff-preflight-20261022.md)。
- [本轮配置验证](../docs/verification/issue-01-project-configuration.md)。
- [共享文档导航](../docs/README.md)、[附属规划入口](../docs/compat-planning.md)、[文档规整与当前完整验证](../docs/verification/documentation-cleanup.md)。

`.scratch/` 保留在本仓库内。共享文档集中在工作区根 `docs/`；根目录不是 Git 仓库，文档不属于两库提交，单独检出不包含它们。跨目录链接面向上述同级工作区，构建与测试不依赖共享文档。

issue 01 于 2026-10-24 结案。该次证据只覆盖当时的开发组合，不能用于确认本次客户端交互或其他 JEI 版本。

模板许可保留在 `TEMPLATE_LICENSE.txt`；模组许可证为 `All Rights Reserved`。Mojang 映射名遵守其[独立许可](https://github.com/NeoForged/NeoForm/blob/main/Mojang.md)。
