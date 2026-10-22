# 01：附属工程配置验证

日期：2026-10-22。范围为用户授权的模板接线与工程配置，**不是 issue 01 全部验收完成**。用户确认本体原地工作、附属统一 `compat` 命名、配置后初始化独立本地 Git 并提交，不创建远端或推送；本轮明确跳过复审。

## 实际工程与配置

- 工作区外层 `/mnt/d/Codes/Projects/MinecraftMod/LatticeUI` 不是 Git 仓库。本体位于同级 `latticeui-1.21.1`；附属位于 `latticeui-compat-1.21.1`。
- 收到的用户模板原为 Java 入口、`latticeui_compact`，NeoForge 21.1.264／Wrapper 9.2.1，未接 Kotlin/KFF。保留原有规划、模板许可与构建入口，按用户决定改为 `latticeui_compat`／`LatticeUI Compat`，入口为 Kotlin 的 `LatticeUICompat`，Mixin 配置名与包名同步。
- 两边统一 NeoForge **21.1.264**、Wrapper **9.7.1**。Wrapper 脚本、jar、属性四文件已由 9.7.1 任务生成并逐字节核对一致；`.gitattributes` 明确 shell LF／batch CRLF。
- 对齐本体 Java **21**、Kotlin JVM 插件 **2.4.0**、KFF **5.12.0**、NeoGradle **7.1.39**、Parchment **2024.11.17**。实际 Windows Java 为 Temurin **21.0.4**，缓存 `D:\Temp\gradle`。
- 附属使用 `modLoader="kotlinforforge"`、loader 范围 `[5.12,6)`，声明 MC `[1.21.1]`、NeoForge `[21.1.264,)`、本体 `[1.0.0]`，本体加载顺序为 `AFTER`，依赖均为双端。
- 本体开发依赖 `com.nullsora.latticeui:latticeui-1.21.1:1.0.0` 经 composite build 替换为同级源码。`dependencyInsight` 实际选择 `project ':latticeui-1.21.1'` 的 `runtimeElements`／jar 变体，不从旧 `build/libs` jar 接线。
- 本体当前实现提交为 **`cf704b3327ce3c059c53bb84d3866d2b8a3f9fc7`**；本体原有规划／领域文档改动仍留在工作树，不混入该提交。其本轮配置及图集已提交，生产源码与本轮产物对应。
- KFF 的依赖检查实际解析为同一个 `thedarkcolour:kotlinforforge-neoforge:5.12.0`，由附属与本体共同引用。尚未安装第三方目标，不把这项依赖解析视为 BD／CompixelUI 普通 provider 组合已经运行通过。
- CI 已改为同级检出两工程，见 README 的源码 ref／私有仓库只读 token 要求；没有运行远端 CI。公开 GitHub API 返回 404，Windows／WSL 均无 `gh`，没有据此宣称本体不存在在线 PR。

## 本轮实际运行

通过 Windows `pwsh` 与 `Local\LatticeUI-Gradle` mutex 串行执行，使用仓库 Wrapper，没有使用 WSL Gradle：

1. `wrapper compileKotlin compileJava processResources`：附属及所依赖本体编译成功。首次直连 Maven 超时；用户提供 Clash 后，仅为命令添加 `http(s).proxyHost=127.0.0.1`／`proxyPort=7890` 即恢复，没有改变系统代理或提交代理设置。一个含 `nonProxyHosts` 管道字符的 Windows batch 重试失败，移除该额外参数后成功；第一次在运行中的 batch 自身再生 wrapper 时还出现续读旧偏移并重复执行的尾部现象，之后从新 wrapper 独立执行的构建均正常退出。
2. 本体 `test --tests '*ModuleDrawingPlanTest' --tests '*ControlModuleRenderingTest'`：**23/23 通过，0 skip**。
3. 本体 `clean fullCheck`：退出 **0**；JUnit 发现 **317**、通过 **313**、失败 **0**、跳过 **4**；四项实际 XML 均明确因 Windows 缺少符号链接权限／Developer Mode 而跳过，不计为通过。GameTest **127/127** 完成，required／optional failure 均 **0**，发布物隔离检查通过。用户先明确同意 EULA，再为忽略的开发测试目录写入确认文件。
4. 附属 `clean build dependencyInsight --dependency com.nullsora.latticeui --configuration runtimeClasspath`：退出 **0**（31s），本体源码替换符合预期。
5. 两次相同的 `build dependencyInsight --dependency kotlinforforge-neoforge --configuration runtimeClasspath --offline`：均退出 **0**；第二次明确 `Configuration cache entry reused`。
6. 直接读取实际 jar 的 TOML、类与资源：展开无残留变量，附属新 ID／入口／Mixin 一致，无旧 `compact` 条目，无捆入本体／KFF／Kotlin 运行库／JUnit／GameTest 类；本体包内图集 SHA-256 与用户提供的新图一致。

附属当前没有 JUnit／GameTest 用例，`test`／`testJunit` 为 `NO-SOURCE`，上述测试数字均属于本体，不能冒充附属的功能测试。没有为纯接线新增浅层布局／库存替身测试。

日志与证据：`D:\Temp\latticeui-compat-20261022-*.log`；本轮原始日志、定点 XML、完整 XML／GameTest 日志、产物审计归档至 `/tmp/opencode/latticeui-compat-config-20261022/`。本体持久摘要为同级工程 `docs/verification/neoforge-21.1.264.md`。

## 本轮产物身份

| 产物 | 字节 | SHA-256 |
| --- | ---: | --- |
| `latticeui-1.21.1/build/libs/latticeui-1.0.0.jar` | 900189 | `976c748571aaf120875da714ae060b1985686f7cceff1941bfcdcf2a5334677e` |
| `latticeui-compat-1.21.1/build/libs/latticeui_compat-1.0.0.jar` | 3229 | `7bf833dd90543970720768290a3408b1bc1339ca8ceb55760e57015fd52b5a0a` |

用户图集 SHA-256：`97e132de311f501eb22d7a7df87dbc42e6be1c848b1b382bc2f0fd0bf31477d1`。已核对包内字节，不复用交接中的旧 jar 身份。

## 仍未验证的边界

- 本轮没有启动附属的真实客户端或独服，没有完成缺失各目标时的实际加载矩阵；静态入口没有客户端引用不等于专服已通过。
- Curios／SB＋SC／BD＋CompixelUI 的实际 jar 身份、普通 Kotlin provider 组合，以及 JEI 的发行元数据疑点与加载仍待 issue 01 后续预检。
- 没有实现目标 Adapter 或本体 P5 Interface，没有完成真实 GUI、缩放／输入或双客户端验证；这些由后续任务与用户自主验收完成。
- 没有执行独立复审，遵从用户本轮要求；不能记为审查通过。

因此只勾选 issue 01 的模板／环境及本体依赖身份两项，不添加 `Completion: completed`，其余任务的硬前置不因本轮配置自动解除。
