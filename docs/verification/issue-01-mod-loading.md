# 01：首批目标模组装载预检

日期：2026-10-23；客户端确认与结案更新：2026-10-24。状态：固定全量开发组合的专服、自动化及用户自主客户端启动通过，用户授权 issue 01 结案；不以旧构建／回归日志代替本轮实际加载。

本轮接续[工程配置验证](issue-01-project-configuration.md)，目标为 [01 票](../../.scratch/latticeui-compat/issues/01-template-and-version-preflight.md)剩余的发行包、provider 和实际加载预检。工具链基线沿用 README，不自动升级目标候选或修改上游包。

## 用户确认的验证方式

用户明确要求先实际完成，不直接将票标记完成；选择**全部目标模组＋本体＋附属一个全量组合**，不另设拆分装载矩阵。仅遇加载失败时按证据定向隔离。由此得到的通过证据只覆盖该全量组合，不声称缺目标组合已经实测；可选依赖／专服隔离要求仍须保留，后续适配不能据此引入强制目标依赖。

真实客户端由用户自主操作。专服启动检查使用附属忽略的 `run/loadcheck/` 开发目录，沿用用户已经接受的 EULA；仅绑定本机、随机端口，不操作用户存档。通过真实服务端控制台发送 `stop`，必须观察本次 `Done`、实际 Mod List 和正常退出；零退出或陈旧日志本身不算通过。

## 本轮证据状态

- [x] 固定候选的实际发行 jar、元数据、必须依赖与 SHA-256；候选和通过名单分开。
- [x] JEI 实包范围与 FML 默认回退已核对；19.69.0.456 原包通过专服版本检查与启动，不修改元数据。其余四候选仅核对文件／元数据，未运行。
- [x] BD／CompixelUI 普通 Maven 包与 KFF 在双端实际共载，不重复叠装 `with-kotlin`；不将客户端启动外推为全部 Compose／native 界面功能验收。
- [x] 全量组合专服实际启动、正确模组身份和正常退出；保存新的失败与成功日志。
- [x] 用户自主完成同一全量组合的客户端启动检查，明确确认无问题；对应新日志与反馈已归档。
- [x] 实际发布 jar 无误捆目标依赖／运行库／开发验证输出，生成的 POM 不强制导出目标模组；01 按用户最终确认结案。

本轮没有实施 JEI／Curios／SB／BD Adapter 功能，不将模组可装载解释成布局模块或物品交互已经完成。

## 固定输入与装载范围

精确仓库、实际文件 hash、JarJar、Maven 薄包与玩家包差异及来源见[发行输入研究](../research/compat-release-inputs-20261023.md)。本轮使用其中的 Curios、SB／SC、BD、Compixel 普通 Maven 薄包＋standard runtime，以及单一 JEI **19.69.0.456**（beta），不装其他 JEI 或 Compixel 玩家包／with-kotlin。实际 Gradle 文件已逐 hash 对照研究下载件；Modrinth 平台文件名与玩家文件名不同但字节一致。

BD 的 Maven 动态 TinyPinyin 依赖被显式固定为 **2.0.3**，解析出的文件与 BD 原样嵌入件同 SHA-256；传递 ahocorasick 为 **0.3.0**。这只是开发依赖身份与启动证据，真实中文拼音搜索不在本轮已验证功能内。

## 真实启动失败与处理历史

同一个全量组合执行 `runServer -Pcompat_load_check=true --no-configuration-cache`：

1. 首次启动失败，`ModuleLayerHandler` 报 `dev.compixel.runtime` 与独立 `org.jetbrains.annotations` 的分裂包。保存原始日志和 134 项 runtime 工件清单，未改上游 jar。
2. 仅从 `runtimeClasspath` 排除独立 annotations 后仍失败；工件清单减少到 133，但 NeoGradle `writeMinecraftClasspathServer` 的另一条 legacy classpath 仍含 `annotations-24.1.0.jar`。这排除了“普通 runtime 去重已经足够”的假设。
3. 查阅实际 NeoGradle **7.1.39** sources：`UserDevRuntimeDefinition` 使用单独的 detached configuration 生成 legacy classpath。通过 `ClasspathSerializer` 原始输入的**副本**过滤重复 jar，编译 classpath 不变。第一次包装误保留了 `getFrom()` live set，造成自引用 `StackOverflowError`；已用 `writeMinecraftClasspathServer --stacktrace` 定点复现，再改为复制输入集合后验证成功。没有手工修改生成文件或裁剪 jar。
4. 最终全量专服在 **14:38:18** 输出 `Done (3.911s)`、BD 服务端初始化和正常 `Stopping server`，退出 **0**（27s）。日志的 **12 个 mod ID／版本**均精确匹配固定组合，包括所有首批目标、本体、附属、KFF 与内嵌 MezzConfig；没有模块解析异常。

运行侧只去除 Compixel runtime 已包含的 annotations 重复副本；`dependencyInsight --configuration compileClasspath --dependency org.jetbrains:annotations` 确认编译仍解析该依赖。客户端和 JUnit legacy classpath 也已生成并确认无重复项。普通构建的 configuration cache 已实际复用；显式专服检查因控制台输入流使用 `--no-configuration-cache`。

## 自动化与产物

- 附属 `clean build writeCompatRuntimeArtifacts writeMinecraftClasspathClient generatePomFileForMavenJavaPublication --offline` 退出 **0**（26s）；随后相同最终构建／依赖检查命令连续成功，第二次明确复用 configuration cache。
- 本体本轮另跑 `clean fullCheck --offline`，退出 **0**（48s），GameTest **127/127** 实际完成。该次 JUnit 先复用了构建缓存，随后又执行 `test --rerun verifyJUnitResults --offline`：真实发现 **317**、通过 **313**、失败 **0**、跳过 **4**；skip 仍为已明确的 Windows 符号链接权限限制，不计入通过。
- 附属本身仍无 JUnit／GameTest 用例，不借本体数字冒充附属功能覆盖。
- 当前附属 jar 为 **3229 字节**，SHA-256 与[前一配置记录](issue-01-project-configuration.md)一致；装载／审计工具及目标类均未进入 jar。实际 TOML 仍仅强制 Minecraft、NeoForge、本体；生成 POM 无 JEI／Curios／SB／SC／BD／Compixel／拼音库目标依赖。

本轮日志为 `D:\Temp\latticeui-compat-20261023-*.log`。失败、定点复现和成功证据归档在 `/tmp/opencode/latticeui-compat-loading-20261023/`，包括 `03-fullset-server-success/`、`final-automation/`、实际 runtime-artifacts JSON、client／server legacy classpath、生成 POM、全新 JUnit XML 和 GameTest 日志。研究工件路径见研究报告；若以后临时文件丢失，不把此摘要冒充新的运行证据。

## 2026-10-24：用户自主客户端与结案依据

用户首次执行不带 `--offline`／代理参数的 `runClient` 时，在下载 Mojang `version_manifest.json` 阶段失败；尚未启动 Minecraft。随后的 `client run type` 错误来自 NeoForge 初始化中断，不是缺少 client 配置。诊断时同一 URL 直连与 Clash 均返回 HTTP 200，不能据此追认当时具体是超时、TLS 或其他网络异常；独立 `help --offline --no-daemon --console=plain` 配置检查成功（8s），没有为此修改产品代码。

在收到使用已缓存的 `runClient --offline --no-daemon --console=plain` 重试的建议后，用户明确反馈：**“重试正常启动也无问题了，可以标记完成然后交接。”** 用户未另贴重试的完整命令，不据此推断下载失败的具体网络原因已被确认。代理只读核对了其真实客户端日志，没有启动、截图、操纵客户端或代做界面验收。

本次 `run/client/logs/latest.log` 最后写入时间为 **2026-10-24 05:24:09 UTC**；实际观察到固定组合 **12 个 mod ID／版本**全部匹配，KFF 启用、日志本机时间 **13:21:03** BD 客户端初始化、启动集成世界、**13:22:18** JEI 启动完成、**13:24:09** 正常 `Stopping!`，无 `ResolutionException`。日志中仍有下节的四条 BD loot 资源错误，因此不描述为“零日志错误”。

原始客户端日志与不含玩家身份的摘要、离线配置检查日志，归档于 `/tmp/opencode/latticeui-compat-loading-20261024/user-client/`。原始日志仅作为本机证据，不将可能包含的玩家身份等信息写入公开记录或交接。

结合 2026-10-23 的原包／依赖核对、全量专服与自动化，用户授权按其确认的单一全量组合范围结案 01。此反馈证明启动及进入世界，不追认每个原生界面、中文搜索、多人或尚未实现的附属功能。独立缺目标矩阵按用户选择未执行，不能写成通过。

## 日志中保留的非致命观察与未测项

专服虽然正常启动，日志并非完全无错：BD 有四条 loot table 引用未注册物品的错误（`rs_net_pathway`、`mana_pool_pathway`、`ars_source_pathway`、`schematicannon_pathway`）。它们未阻止本次启动；本轮没有修改这些上游资源，也没有验证相关功能。另有 Curios 开发 refmap、MixinExtras 源依赖选择和首次默认配置类 warning，原样保留。

开发服务器仅绑定 `127.0.0.1`、随机端口，开发环境日志提示离线认证模式；不是对外服务器交付或鉴权配置建议。

当前通过声明仅覆盖上述**固定开发 Maven 全量组合的双端启动与用户确认的进入世界**，不外推到 Compixel 玩家胖包、其他 JEI 版本、任意缺目标组合、中文搜索、完整 GUI、多人、物品交互或后续 Adapter。01 已按用户确认结案，不把已记录的上游非致命观察改写为已修复，也不关闭本体父票或自动开始下票。
