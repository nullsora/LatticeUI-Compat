# 首批兼容发行输入：固定 jar、元数据与开发依赖

日期：2026-10-23。研究基线：Minecraft **1.21.1**、NeoForge **21.1.264**／FML **4.0.45**、Java **21**、KFF **5.12.0**、Kotlin **2.4.0**、Gradle **9.7.1**；附属继续依赖同级本体源码。本文补充[先前主源调查](../../../latticeui-1.21.1/docs/research/first-batch-compatibility-1.21.1.md)，不替代附属[规格](../../.scratch/latticeui-compat/spec.md)，**不表示 issue 01 已完成或任一组合已运行通过**。

## 1. 结论与证据边界

1. **全部固定候选都有官方发布的二进制，已实际下载、读取 jar 并计算哈希；没有换版。**“已发布”不等于 stable：JEI 五候选中仅 **19.64.0.455** 在作者 Modrinth 上标为 `release`，其余四个是 `beta`。Curios、SB、SC 为 `release`；BD、CompixelUI 对应 GitHub Release 均为非 draft、非 prerelease。[C-api][SB-api][SC-api][J-api][B-release][P-release]
2. **JEI 疑点是真实 jar 内容，但不是本基线下已经成立的拒载结论。**五个 jar 都声明 MC `[1.21, 1.21.1)`；FML 4.0.45 的 `VersionSupportMatrix` 在 MC 1.21.1 下会用 **1.21** 重试版本检查，且 `ModSorter` 确实调用该矩阵。因此静态判定这项依赖会被上游内建回退接受；不需要改 jar、手工删除依赖或换版。仍未启动验证。[J-jars][N-config][FML-source]
3. **本基线首选 CompixelUI 普通包＋现有 KFF 5.12.0，不装 with-kotlin。**作者明确列出此组合；普通包不嵌入 Kotlin stdlib／coroutines-core／serialization-core，with-kotlin 则嵌入另一套版本，且作者禁止与 KFF 叠装。实际库版本和重复类证据见第 5 节。[P-compat][P-release]
4. **CompixelUI 的 Maven 开发薄包不是 GitHub 玩家发行包。**同一逻辑文件名，前者约 3.36 MB，后者约 76.92 MB；Maven POM 另带 `compixel-runtime-standard:1.0.0`。不能只下载薄包后当成完整发行运行包，也不能同时加载薄包和玩家包。[P-pom][P-artifacts]
5. **SB／SC 可用作者官方 Modrinth 文件与已验证的平台 Maven 桥。**桥的 POM 没有补出 SB → SC 的必要依赖，必须显式添加固定 SC。BD 还需处理 TinyPinyin 的开发期 classpath 与其传递库，不能凭顶层 jar 已下载就宣布依赖闭合。[SB-maven][SC-maven][B-readme][T-source]

本轮只修改本报告；未修改 Gradle、源码、票或其他文档，未提交、推送、fetch git，未启动 Gradle／Minecraft。网络下载使用 Windows PowerShell `Invoke-WebRequest -Proxy http://127.0.0.1:7890`，未改全局代理、未使用或打印凭据。另使用 `javap` **只读反汇编**已下载／已缓存的 class，没有执行目标模组入口。

### 工件根目录与复核方式

- Windows：`D:/Temp/latticeui-compat-release-probe-20261023/`
- WSL：`/mnt/d/Temp/latticeui-compat-release-probe-20261023/`
- 下文未另说明的本地文件均是此目录下的**实际文件**；主发行 jar 使用原始文件名。
- `download-results-*.json`：请求 URL、HTTP 状态、字节数；成功下载均为 HTTP 200。
- `inventory.json`：实际 SHA-1／SHA-256／SHA-512、原样元数据、递归 jar 清单、包内第三方 POM 目录。
- `hash-checks.json`：Curios／API、SB、SC、五个 JEI 的 Modrinth SHA-1／SHA-512，以及 BD／CompixelUI 的 GitHub digest 对比，均一致。另核对了 KFF 与 Maven SHA sidecar，数值列在后文。
- `bundle-comparisons.json`：KFF／CompixelUI 重复类交集、玩家包与 Maven 包的逐 entry 内容差异，保留了第 5 节比较的完整清单。
- `evidence/<外层文件名>/META-INF/…` 和 `evidence/<外层文件名>!<内层文件名>/…`：解出的元数据与第三方 POM；`nested/` 保存原样内层 jar。**未重打包或修改任何 jar。**
- `VersionSupportMatrix.java`、`ModSorter.java` 来自官方 FML 4.0.45 sources jar；`fml-VersionSupportMatrix-javap.txt` 来自当前 Gradle 缓存的实际 `loader-4.0.45.jar`，两者回退逻辑一致。

## 2. 可用坐标、官方 API 与精确文件

### 2.1 已验证的获取入口

| 对象 | 仓库／坐标或官方 API | 核验结果 |
| --- | --- | --- |
| Curios | 仓库 `https://maven.theillusivec4.top/`；`top.theillusivec4.curios:curios-neoforge:9.5.1+1.21.1`；API classifier 为 `:api` | POM、主 jar、API jar 均 200；主 jar 与作者 Modrinth 文件逐哈希相同。[C-maven][C-api] |
| SB | 平台仓库 `https://api.modrinth.com/maven`；`maven.modrinth:sophisticated-backpacks:AW1Jh0G5` | POM、jar 均 200，jar 与作者官方版本 API 文件相同。固定版本号为 `1.21.1-3.26.13.2214`，ID 不是新版别名。[SB-api][SB-maven] |
| SC | 同上；`maven.modrinth:sophisticated-core:n2ZY9dML` | POM、jar 均 200，jar 与作者官方版本 API 文件相同。固定版本号 `1.21.1-1.5.16.2422`。[SC-api][SC-maven] |
| BD | 仓库 `https://maven.wintercogs.com/releases`；`com.wintercogs.beyonddimensions:beyonddimensions-1.21.1-neoforge:0.8.0` | POM、module、主 jar 均 200；Maven jar 与 GitHub 发行 jar 完全同哈希。[B-pom][B-module][B-release] |
| CompixelUI 普通开发包 | 同一 wintercogs 仓库；`dev.compixel:compixel-neoforge-1.21.1:0.1.12` | POM、薄 jar、SHA-256 sidecar 均 200；`.module` 为 404，但有有效 POM，不能因此判定 Maven 不可用。[P-pom][P-thin] |
| CompixelUI 开发运行库 | 同上；`dev.compixel:compixel-runtime-standard:1.0.0` | POM、jar、SHA-256 sidecar 均 200。普通开发包 POM 通过 compile scope 引入它。[P-runtime] |
| CompixelUI 玩家包 | 作者 GitHub Release API `/repos/Frostbite-time/CompixelUI/releases/tags/v0.1.12` | 普通包与 with-kotlin 都实际下载；正式运行应选普通包，见下列直链。[P-release] |
| JEI 全量发行包 | 仓库 `https://maven.blamejared.com/`；`mezz.jei:jei-1.21.1-neoforge:<固定版本>` | 下列五版本各自 POM、jar 均 200；每个 jar 都与作者 Modrinth 文件 SHA-1／SHA-512 一致。[J-metadata][J-jars][J-api] |
| JEI 公开 API | 同上；`mezz.jei:jei-1.21.1-common-api:19.69.0.456` 和 `mezz.jei:jei-1.21.1-neoforge-api:19.69.0.456` | 两个实际 API jar／POM 均 200；NeoForge API POM 依赖同版 common API。只核验了这一版 API 工件，其余四版本轮核验的是全量包。[J-common-api][J-neo-api] |

SB／SC 的源码发布脚本另外使用作者 GitHub Packages（`net.p3pp3rf1y` 组），并配置发布凭据；**本轮没有读取凭据或验证这些原生 GitHub Packages 工件，不把从源码推测的坐标当匿名可解析保证**。上表的 Modrinth 是作者官方发布项目，Maven 桥是平台提供，不冒称作者自建 Maven。[SB-build][SC-build]

### 2.2 原始文件名与可重复下载的直链

以下链接都已实际下载；放到同一空工件目录即可复用，**不要把所有 JEI 候选或 CompixelUI 两种变体一起装载**。

| 文件 | 官方下载 URL |
| --- | --- |
| `curios-neoforge-9.5.1+1.21.1.jar` | <https://cdn.modrinth.com/data/vvuO3ImH/versions/yohfFbgD/curios-neoforge-9.5.1%2B1.21.1.jar> |
| `curios-neoforge-9.5.1+1.21.1-api.jar` | <https://maven.theillusivec4.top/top/theillusivec4/curios/curios-neoforge/9.5.1+1.21.1/curios-neoforge-9.5.1+1.21.1-api.jar> |
| `sophisticatedbackpacks-1.21.1-3.26.13.2214.jar` | <https://cdn.modrinth.com/data/TyCTlI4b/versions/AW1Jh0G5/sophisticatedbackpacks-1.21.1-3.26.13.2214.jar> |
| `sophisticatedcore-1.21.1-1.5.16.2422.jar` | <https://cdn.modrinth.com/data/nmoqTijg/versions/n2ZY9dML/sophisticatedcore-1.21.1-1.5.16.2422.jar> |
| `beyonddimensions-1.21.1-neoforge-0.8.0.jar` | <https://github.com/Frostbite-time/BeyondDimensions/releases/download/v0.8.0-1.21.1-neoforge/beyonddimensions-1.21.1-neoforge-0.8.0.jar> |
| `compixel-neoforge-1.21.1-0.1.12.jar` | <https://github.com/Frostbite-time/CompixelUI/releases/download/v0.1.12/compixel-neoforge-1.21.1-0.1.12.jar> |
| `compixel-neoforge-1.21.1-0.1.12-with-kotlin.jar`（仅研究对照，不装） | <https://github.com/Frostbite-time/CompixelUI/releases/download/v0.1.12/compixel-neoforge-1.21.1-0.1.12-with-kotlin.jar> |
| `jei-1.21.1-neoforge-19.57.0.451.jar` | <https://maven.blamejared.com/mezz/jei/jei-1.21.1-neoforge/19.57.0.451/jei-1.21.1-neoforge-19.57.0.451.jar> |
| `jei-1.21.1-neoforge-19.64.0.453.jar` | <https://maven.blamejared.com/mezz/jei/jei-1.21.1-neoforge/19.64.0.453/jei-1.21.1-neoforge-19.64.0.453.jar> |
| `jei-1.21.1-neoforge-19.64.0.454.jar` | <https://maven.blamejared.com/mezz/jei/jei-1.21.1-neoforge/19.64.0.454/jei-1.21.1-neoforge-19.64.0.454.jar> |
| `jei-1.21.1-neoforge-19.64.0.455.jar` | <https://maven.blamejared.com/mezz/jei/jei-1.21.1-neoforge/19.64.0.455/jei-1.21.1-neoforge-19.64.0.455.jar> |
| `jei-1.21.1-neoforge-19.69.0.456.jar` | <https://maven.blamejared.com/mezz/jei/jei-1.21.1-neoforge/19.69.0.456/jei-1.21.1-neoforge-19.69.0.456.jar> |

BD 此固定 Release 只有上表一个主 jar，**没有 BD with-kotlin 发行物**；“with-kotlin”选择发生在 CompixelUI，不是让 BD 和 CompixelUI 各装一套 Kotlin。[B-release][P-release]

## 3. 文件大小、上游 hash 与实际 hash

### 3.1 本地实际 SHA-256

以下 SHA-256 均由下载后的字节计算，不把推测／源码版本当文件身份。`compixel-maven-thin-0.1.12.jar` 是本轮为防覆盖而使用的**本地研究文件名**，其远端名仍是 `compixel-neoforge-1.21.1-0.1.12.jar`。

| 实际本地文件名 | 字节数 | 实算 SHA-256 |
| --- | ---: | --- |
| `curios-neoforge-9.5.1+1.21.1.jar` | 410690 | `a45df2125c26219974aba7507ffc9afe7b83acc941a386af3faacb1cc0056fde` |
| `curios-neoforge-9.5.1+1.21.1-api.jar` | 131888 | `4a249c280a9d9be0e6b1a79bd832c4db84ea80ae6a00608a28832cba991900ec` |
| `sophisticatedbackpacks-1.21.1-3.26.13.2214.jar` | 1253534 | `7247afbc68e7114dd52a64baf692bac114a58d7c1db929d6d50a0bede7abe30f` |
| `sophisticatedcore-1.21.1-1.5.16.2422.jar` | 1819621 | `a4ee41bb9299b3d842e75b8d4dcfd499d5f108fd2b976364458dc44e94d3d31e` |
| `beyonddimensions-1.21.1-neoforge-0.8.0.jar` | 2517261 | `4faa8df7a1428b96f61c9cebe7580d57b52dee6d921e141e16958b31a02f6823` |
| `compixel-neoforge-1.21.1-0.1.12.jar` | 76921224 | `46a66cfe08b6f47a08a677d89a7540bab13c7cb589cbde57d78ad24f79e98c9d` |
| `compixel-neoforge-1.21.1-0.1.12-with-kotlin.jar` | 80363615 | `95bfc5e5208df0bfe68b7a4aaf0405bf85acd6d3cce43af7f882e0e91afefffb` |
| `jei-1.21.1-neoforge-19.57.0.451.jar` | 2253017 | `44fcda225b26d14502bb1890512f4356db0a2577a6c63757b92948a6b951180a` |
| `jei-1.21.1-neoforge-19.64.0.453.jar` | 2374619 | `255f9f8e99fb61c399466b2c9f6f26648542bf19532d7952f517bc99be5a4fa7` |
| `jei-1.21.1-neoforge-19.64.0.454.jar` | 2375741 | `a3bff17187be70220c6d6c6f5d7f3571fcf4b9c0fe550708c8c8c0bab324e934` |
| `jei-1.21.1-neoforge-19.64.0.455.jar` | 2375741 | `f7a9de3d7ee07eed8d293a1a1a0f6afaac556eb43c103523457bd07ebb551e7b` |
| `jei-1.21.1-neoforge-19.69.0.456.jar` | 7350892 | `fa5c05991b793149db702898b2e44b39b9b32db182de6aa7ff5bae66d7e149c6` |
| `compixel-maven-thin-0.1.12.jar` | 3357626 | `82514bf6c290291f76858b0c427bd5ea0639726be5329c877315ce961b56b463` |
| `compixel-runtime-standard-1.0.0.jar`（Maven） | 75546577 | `7981da7ba726123bab597d3a1b50f5accee6312d32564962beb4efc2c333aedf` |
| `kotlinforforge-5.12.0-all.jar`（基线对照） | 7279264 | `2785a4dd6de5c6c56065fd8eb789c82771bd2ee773c30794c23160a3b2c39139` |

### 3.2 上游提供的 hash 与同算法实算值

下表刻意把“上游给出的值”和“本轮实算值”分列。Modrinth 还提供 SHA-512，已逐一比对并保存在 `hash-checks.json`；不把本轮自算 SHA-256 冒称 Modrinth 提供的 SHA-256。[C-api][SB-api][SC-api][J-api][K-api]

| 文件／版本 | 算法／上游来源 | 上游值 | 实算值 |
| --- | --- | --- | --- |
| Curios 主 jar | SHA-1，Modrinth | `418fcd42e3a7844c9bdc71c9b6401fdb3894e0c4` | `418fcd42e3a7844c9bdc71c9b6401fdb3894e0c4` |
| Curios API jar | SHA-1，Modrinth | `cb1f24ce0b444608e635057bf0821cc56d455ef0` | `cb1f24ce0b444608e635057bf0821cc56d455ef0` |
| SB 固定主 jar | SHA-1，Modrinth | `54b882cf78927ab23353a5eb0d86018d38e673b3` | `54b882cf78927ab23353a5eb0d86018d38e673b3` |
| SC 固定主 jar | SHA-1，Modrinth | `c262a906ea3ac2035312afffe56cb5da864b5707` | `c262a906ea3ac2035312afffe56cb5da864b5707` |
| JEI 19.57.0.451 | SHA-1，Modrinth | `d639d83bf108b258e722a53f40a41a69e83f8ca6` | `d639d83bf108b258e722a53f40a41a69e83f8ca6` |
| JEI 19.64.0.453 | SHA-1，Modrinth | `afdf131475a02ac060a2cc7d5c45e9359804f40b` | `afdf131475a02ac060a2cc7d5c45e9359804f40b` |
| JEI 19.64.0.454 | SHA-1，Modrinth | `6852234fb30328d831e653b91a04770748988900` | `6852234fb30328d831e653b91a04770748988900` |
| JEI 19.64.0.455 | SHA-1，Modrinth | `f6d6fc08d54c40752926b570a2220471e8c45c1a` | `f6d6fc08d54c40752926b570a2220471e8c45c1a` |
| JEI 19.69.0.456 | SHA-1，Modrinth | `a5d3f2fcd38d27fcfd0b68034693ad043c00e5a2` | `a5d3f2fcd38d27fcfd0b68034693ad043c00e5a2` |
| BD 0.8.0 | SHA-256，GitHub asset digest／Maven module | `4faa8df7a1428b96f61c9cebe7580d57b52dee6d921e141e16958b31a02f6823` | `4faa8df7a1428b96f61c9cebe7580d57b52dee6d921e141e16958b31a02f6823` |
| CompixelUI 普通玩家包 | SHA-256，GitHub digest／`SHA256SUMS` | `46a66cfe08b6f47a08a677d89a7540bab13c7cb589cbde57d78ad24f79e98c9d` | `46a66cfe08b6f47a08a677d89a7540bab13c7cb589cbde57d78ad24f79e98c9d` |
| CompixelUI with-kotlin 玩家包 | SHA-256，GitHub digest／`SHA256SUMS` | `95bfc5e5208df0bfe68b7a4aaf0405bf85acd6d3cce43af7f882e0e91afefffb` | `95bfc5e5208df0bfe68b7a4aaf0405bf85acd6d3cce43af7f882e0e91afefffb` |
| CompixelUI Maven 薄包 | SHA-256，Maven sidecar | `82514bf6c290291f76858b0c427bd5ea0639726be5329c877315ce961b56b463` | `82514bf6c290291f76858b0c427bd5ea0639726be5329c877315ce961b56b463` |
| CompixelUI Maven runtime | SHA-256，Maven sidecar | `7981da7ba726123bab597d3a1b50f5accee6312d32564962beb4efc2c333aedf` | `7981da7ba726123bab597d3a1b50f5accee6312d32564962beb4efc2c333aedf` |
| KFF 5.12.0 all | SHA-1，Modrinth | `d10d062caf1aad9aec82d7852f2fee1781735c1f` | `d10d062caf1aad9aec82d7852f2fee1781735c1f` |

BD 的上游 hash 来自 [GitHub Release][B-release] 和 [Maven module][B-module]；CompixelUI 来自 [Release][P-release]、[校验文件][P-sums]、[Maven 薄包][P-thin]／[runtime][P-runtime]的 `.sha256`。哈希相同是文件来源／完整性证据，**不是加载或功能兼容性证据**。

## 4. 实际发行元数据与端侧约束

### 4.1 `META-INF/neoforge.mods.toml` 实读结果

所有目标主 jar 均实际带 `neoforge.mods.toml`，未发现把它们混作 Fabric／Forge 包的依据；这些目标主 jar 内均未发现 `fabric.mod.json` 或旧 `META-INF/mods.toml`。下表是**jar 中已展开的值**，不是源码 properties。[C-api][SB-api][SC-api][B-release][P-release][J-jars]

| 主 jar | 实际 modId／mod version | modLoader／loaderVersion | Minecraft required | NeoForge required | 其他必需／可选依赖 |
| --- | --- | --- | --- | --- | --- |
| Curios | `curios`／`9.5.1+1.21.1` | `javafml`／`[1,)` | `[1.21, 1.22)`，BOTH | `[21.1.60,)`，BOTH | 无其他 required mod，无 JarJar |
| SB | `sophisticatedbackpacks`／`3.26.13` | `javafml`／`[4,)` | `[1.21.1,1.21.2)`，BOTH | `[21.1.229,)`，BOTH | **SC `[1.5.15,)`，required BOTH**；无 JarJar |
| SC | `sophisticatedcore`／`1.5.16` | `javafml`／`[4,)` | `[1.21.1,1.21.2)`，BOTH | `[21.1.229,)`，BOTH | JEI `[19.32.0.359,)` optional CLIENT；Create mixin 仅 `requiredMods=["create"]`；无 JarJar |
| BD | `beyonddimensions`／`0.8.0` | `javafml`／`[1,)` | `[1.21.1]`，BOTH | `[21.1.194,)`，BOTH | **CompixelUI `[0.1.12,0.2)` required BOTH、AFTER**；KFF optional BOTH／AFTER、未设版本范围；Create `[6.0.0,)` optional BOTH／AFTER |
| CompixelUI，两玩家变体及 Maven 薄包 | `compixel`／`0.1.12` | `javafml`／`[1,)` | `[1.21.1]`，BOTH | `[21.1.1,)`，BOTH | TOML 不声明 KFF required；实际另有 Kotlin／Compose 运行库检查，见第 5 节 |
| 五个 JEI | `jei`／各自完整版本号 | `javafml`／`[4,)` | **`[1.21, 1.21.1)`，BOTH** | `[21.1.238,)`，BOTH | MezzConfig required BOTH；MezzConfigGUI `[0.5.5,)` optional CLIENT；详见下一表 |

SB／SC 的 TOML mod version **不含 MC 前缀和构建编号**。例如 `[1.5.15,)` 比较的不是 Maven 文件版本 `1.21.1-1.5.16.2422`；本固定 SC 的 mod version 为 1.5.16，静态满足 SB 下限，但这不是运行验收。

### 4.2 JEI 每版与内层 MezzConfig

| JEI | 作者 Modrinth 状态／发布时间 UTC | required MezzConfig 范围 | 实际内嵌文件 |
| --- | --- | --- | --- |
| 19.57.0.451 | beta，2026-10-05 09:37:02 | `[0.5.12,1.0.0)` | `META-INF/jarjar/mezz_config-1.21.1-neoforge-0.5.12.jar` |
| 19.64.0.453 | beta，2026-10-12 13:42:30 | `[0.6.3,1.0.0)` | `META-INF/jarjar/mezz_config-1.21.1-neoforge-0.6.6.jar` |
| 19.64.0.454 | beta，2026-10-14 13:38:55 | `[0.6.3,1.0.0)` | 同上，0.6.6 |
| 19.64.0.455 | release，2026-10-16 08:32:41 | `[0.6.3,1.0.0)` | 同上，0.6.6 |
| 19.69.0.456 | beta，2026-10-19 11:36:21 | `[0.6.3,1.0.0)` | 同上，0.6.6 |

各内层 MezzConfig jar 也已读取：`javafml [4,)`，MC **`[1.21.1]`**，NeoForge **`[21.0.118-beta,)`**，required BOTH。它们已由 JEI 发行 JarJar 携带，不需再按 Modrinth 页面“required”机械叠装一份。MezzConfigGUI 仍是可选独立 mod，不是首批加载必需品。19.69.0.456 中 Lucene 类已经重定位到 `mezz/jei/modshade/org/apache/lucene/`，不是需要另行给玩家装一份 Lucene 的条目。[J-api][J-jars]

### 4.3 JEI 的 MC 范围如何判定

不能抹掉这个矛盾：上游 Modrinth 标签有 **1.21、1.21.1**，实际五个发行 jar 都写 **`[1.21, 1.21.1)`**，普通 Maven 范围比较确实不含 1.21.1。[J-api][J-jars]

但本基线 NeoForge moddev config 指定 FML 4.0.45。[N-config] 官方 sources jar 中 `net/neoforged/fml/loading/VersionSupportMatrix.java` 实际包含：

```java
if (MavenVersionAdapter.createFromVersionSpec("[1.21.1]").containsVersion(version)) {
    add("mod.minecraft", "1.21");
    add("mod.neoforge", "21.0.166");
}
```

`testVersionSupportMatrix` 先做正常检查，失败时再用上述候选版本测试 `declaredRange.containsVersion`；`ModSorter.modVersionNotContained` 对 mod 依赖使用此方法。实际缓存 loader 的反汇编也有 `[1.21.1]`、`mod.minecraft`、`1.21` 和该回退分支。[FML-source]

所以 **在 MC 1.21.1＋此 FML 下，JEI 声明范围能通过这一静态版本检查**，不是已证实的 metadata 硬阻塞。这里靠的是上游默认矩阵，**不是手工配置覆盖或改包**。该结果不保证后续类链接、JEI 初始化、独服、GUI 或查询桥通过，也不外推到别的 MC／FML 版本。

### 4.4 server／client 安装边界

- 作者 Modrinth 项目 API 将 **Curios、SB、SC 的 client_side／server_side 都标为 required**；不要作为纯客户端 UI mod。实际 jar 必需依赖亦适用于 BOTH。[C-project][SB-project][SC-project]
- BD 含真实网络／物品／Menu／payload，按本批规格在双端装载；其 CompixelUI required 依赖是 **BOTH**，不能仅在客户端加 CompixelUI 后宣称独服完整。CompixelUI 的运行库检查源码刻意可在 server 安全加载，但这不代替独服启动证据。[B-release][P-kotlin-guard][P-compose-guard]
- JEI 项目 API 的 client_side／server_side 均为 **optional**；实际 TOML 是 `displayTest="IGNORE_SERVER_VERSION"`，允许客户端加入没装 JEI 的服务端。**这不是“JEI 不能装服务器”或“所有服务端功能无须 JEI”的声明**；JEI 的 GUI／配方查询是客户端能力，具体填充／服务端能力仍按后续实现验证。[J-project][J-jars]
- 缺目标时的附属类隔离、专用服务器不加载客户端类、只装部分目标和双客户端行为，本轮均未验证。

## 5. BD／CompixelUI／KFF 的真实运行库组合

### 5.1 BD 0.8.0 本身

BD 的 `META-INF/jarjar/metadata.json` 只有：

```text
com.github.promeg:tinypinyin
artifactVersion = 2.0.3
range = [2.0.3,)
path = META-INF/jarjar/tinypinyin-2.0.3.jar
```

没有嵌入 Kotlin／Compose／CompixelUI。内层 TinyPinyin 为 **96410 字节**，实算 SHA-256 **`083648e8a4412cecaa72d26c11c4116f49ec9c887cc046fabc21458c78c6cbf8`**；没有独立上游 hash 记录可供这份摘取件单独比对，但父 BD 发行 jar 已核对上游 hash。原样摘取件在：

```text
D:/Temp/latticeui-compat-release-probe-20261023/nested/beyonddimensions-1.21.1-neoforge-0.8.0.jar!tinypinyin-2.0.3.jar
```

BD 的 Maven module／POM 另列 runtime TinyPinyin `[2.0.3,)` 和 CompixelUI 0.1.12；作者 README 明确开发运行需要 Kotlin provider 和拼音库，示例用 ModDevGradle 的 `additionalRuntimeClasspath` 添加 TinyPinyin。[B-pom][B-module][B-readme]

**额外依赖风险：**TinyPinyin 作者固定 `v2.0.3` 源码依赖 `org.ahocorasick:ahocorasick:0.3.0`；实际内层 `Pinyin.class`／`Engine.class` 引用了 `org/ahocorasick/trie/Trie`，但 BD 顶层、内层和 JarJar 清单都没有该库。TinyPinyin 的发行 POM（BD 构建使用的 Aliyun 仓库所存）也声明它为 runtime dependency；Maven Central 的 TinyPinyin 2.0.3 POM 本轮返回 404，Aliyun 对应 POM 为 200。**不应只加 mavenCentral 就承诺 TinyPinyin 坐标可解析。**[T-source][T-pom][B-build]

这不等于已复现 BD 默认拼音搜索崩溃：BD 调用 `Pinyin.init(Pinyin.newConfig())` 及逐字符转换；固定 TinyPinyin 源码的空字典 config 会使 `init` 提前返回，不能仅凭其他路径引用 Trie 就声称当前路径必崩。应为开发期显式处理该传递库，并在真实拼音搜索中验证类链接；不修改上游 jar 伪造修复。[B-pinyin][T-pinyin]

可用附加库：Maven Central **`org.ahocorasick:ahocorasick:0.3.0`**，实际下载 `ahocorasick-0.3.0.jar`（20998 字节）；上游 SHA-1 **`cdad5220a78701f2c37b4c4fdd20e148393ee178`**，实算 SHA-1 **`cdad5220a78701f2c37b4c4fdd20e148393ee178`**；实算 SHA-256 **`bf9f86b3ffeb0d1a8e9d9d841a159ec66718c91bf83cea4fed9642ed8ebd4cb1`**。[T-aho]

### 5.2 CompixelUI 两玩家包不是两个不同 mod

两个玩家包和 Maven 薄包都声明 **同一个 `compixel` 0.1.12**；普通／with-kotlin 只能选一个。实际内容：

| 形态 | 实际 JarJar／传递运行库 | Kotlin provider |
| --- | --- | --- |
| 普通玩家包 | `dev.compixel:compixel-runtime-standard:1.0.0`，range `[1.0.0,)`；内层 75547011 字节 | 需外部 provider；本基线为已有 KFF 5.12.0 |
| with-kotlin 玩家包 | 同一个 standard runtime，另带 `dev.compixel:compixel-kotlin:1.0.0`，range `[1.0.0,)`；Kotlin bundle 3769879 字节 | 自带运行库；**禁止再与 KFF／其他 Kotlin runtime 叠装** |
| 普通 Maven 薄包 | jar 内没有上述嵌套库；POM compile 依赖 `compixel-runtime-standard:1.0.0` | 同样依赖外部 provider；薄包单独不是完整玩家包 |

普通与 with-kotlin 玩家包内的 standard runtime 完全同哈希：实算 SHA-256 **`0f9c840491a921ddb342b25763f82292913a88c8a6c5506e9fde019095090a4d`**。with-kotlin 的 Kotlin bundle 实算 SHA-256 **`8803c6d5e00f8b8ac5d3db3e14bd3c8c04ea790b4fd2b92434f87ad0d10b819c`**；二者没有单独上游 digest 声明，父发行包 hash 已核对。[P-release]

包内 `META-INF/compixel/runtime.properties` 为 `profile=standard`、`version=1.0.0`；内层 `RuntimeInfo` 实际常量一致。standard runtime 包含 **Compose 1.12.0、Skiko 0.150.1**、Windows／Linux／macOS 的 x64／arm64 native 库，以及 AndroidX、atomicfu 等依赖。版本不只是源码 catalog 推测：内层保留了 `META-INF/compixel-third-party/<group>/<artifact>/<version>/pom.xml`。[P-runtime]

**Maven 与玩家内层 runtime 的 hash 不同，不要混写：**Maven 独立 runtime 是 75546577 字节／SHA-256 `7981…aedf`，玩家嵌套 runtime 是 75547011 字节／`0f9c…90a4d`。逐 ZIP entry 内容比较，文件集合相同，唯一不同文件为 `META-INF/compixel-third-party/THIRD-PARTY-NOTICES.md`；所有 class／native 内容相同。Maven 薄包与玩家外层共有的 **471 个 class** 亦全部逐字节相同。这个对比说明分发包装差异，不把两个 jar 的整文件 hash 冒称相同。

### 5.3 Kotlin 与 provider 风险：哪些是已知，哪些还未验证

| 项目 | CompixelUI 0.1.12 实际／作者要求 | 现有 KFF 5.12.0 实际 |
| --- | --- | --- |
| 构建编译器 | 作者文档／固定 catalog：Kotlin **2.4.10**、Compose 插件同版 | Maven 库为 Kotlin **2.4.0**；附属编译器基线亦 2.4.0 |
| 外部 stdlib 门槛 | `KotlinRuntime.requireAvailable` 检查 **≥2.2.21**，不是必须精确 2.4.10；实际 class 反汇编一致 | stdlib／reflect／jdk7／jdk8 **2.4.0** |
| Coroutines | guard 反射要求 `CoroutineDispatcher.limitedParallelism(int,String)`；standard runtime 自带 **swing 1.10.2**，没有 core | core-jvm／jdk8 **1.11.0** |
| Serialization | guard 反射要求 `KSerializer.getDescriptor()`；普通包没有 serialization-core | core-jvm／json-jvm **1.11.0** |
| with-kotlin 对照（不选） | 实际内层 POM：stdlib **2.4.10**、coroutines-core-jvm **1.10.2**、serialization-core-jvm **1.7.3** | **与 KFF 所供库并不一致** |

KFF 库版本同时由已发布 POM 与 `kotlinforforge-5.12.0-all.jar` 实际 JarJar 元数据证实；CompixelUI with-kotlin 的 stdlib 版本还用 `KotlinVersionCurrentValue.get()` 反汇编确认是 **2.4.10**。[K-pom][K-api][P-compat][P-kotlin-guard]

对两份发行物的普通 class 路径做交集（排除 MR-JAR 的 `META-INF/versions/` 与 `module-info.class`）：

- **普通 standard runtime 与 KFF all 的所有内层库：0 个重复 class 路径。**这不是全部 classloader／ABI 安全证明。
- **with-kotlin 的 Kotlin bundle 与 KFF：2043 个重复 class 路径**，包括 stdlib、coroutines-core、serialization-core；它被打成 `dev.compixel:compixel-kotlin` 聚合库，不能指望 JarJar 按 `org.jetbrains.kotlin:kotlin-stdlib` 自动消重。
- 作者明确要求 with-kotlin 不与 KFF 叠装；这是已有官方限制，不需要等撞出一次崩溃才避免。[P-release][P-compat]

CompixelUI 的 `javafml` 加载器和 Kotlin 运行库不是 KFF 的 **`kotlinforforge` 语言 provider**。with-kotlin 不能作为“移除本体／附属所需 KFF 语言 loader”的替代方案。保留本体现有 KFF 依赖，不因普通包的 TOML 未写 KFF required 就删掉 provider。

**仍未知：**CompixelUI 自带 swing 1.10.2 与 KFF core 1.11.0 的实际运行 ABI、Compose／Skiko native 初始化、Kotlin 2.4.0 编译附属时消费上游 2.4.10 编译产物的真实结果，以及 dedicated server 的类隔离。本轮没有发现作者将“普通包＋KFF 5.12.0”列为已知冲突，反而文档明确推荐此 provider；但没有运行，不能写成验证通过，也不能仅凭编译器 patch 版本不同就擅自升级 Kotlin／KFF。[P-compat][P-kotlin-guard][P-compose-guard]

## 6. 可操作的开发依赖建议（仅建议，未实施）

### 6.1 优先：官方普通发行 jar 做真实装载输入

首批可先选择：Curios 主 jar、固定 SB＋SC、BD 普通 jar、CompixelUI **普通玩家包**、**单一 JEI 候选**。沿用本体现有源码 composite 依赖和 KFF，不把目标模组打进附属发布物。

当前附属已存在 `runtimeClasspath.extendsFrom localRuntime`。可选目标用 `compileOnly`＋`localRuntime`；本地发行 jar 用 `files(...)` 比新造没有 POM 的 `flatDir` 坐标更明确。示意（不是本轮已执行的构建配置）：

```groovy
def probe = file('D:/Temp/latticeui-compat-release-probe-20261023')
def targets = files(
    new File(probe, 'curios-neoforge-9.5.1+1.21.1.jar'),
    new File(probe, 'sophisticatedbackpacks-1.21.1-3.26.13.2214.jar'),
    new File(probe, 'sophisticatedcore-1.21.1-1.5.16.2422.jar'),
    new File(probe, 'beyonddimensions-1.21.1-neoforge-0.8.0.jar'),
    new File(probe, 'compixel-neoforge-1.21.1-0.1.12.jar'),
    // 此处只选一个；切换候选时替换，绝不累加。
    new File(probe, 'jei-1.21.1-neoforge-19.69.0.456.jar')
)
dependencies {
    compileOnly targets
    localRuntime targets
    // 若编译签名需要 Compose 类型，外层 jar 的嵌套库不会由 javac/Kotlin 自动成为编译路径。
    compileOnly 'dev.compixel:compixel-runtime-standard:1.0.0'
}
```

该示例追求运行输入与第 3 节实际玩家包一致；`compileOnly` 的独立 standard runtime **不能又加入同一运行配置**，因为普通玩家包已带它。API-only 代码也可改用 Curios `:api`，其主 jar 仍只在开发运行时装载。

**还必须处理普通 Java 库的运行 classpath：**BD 已带 TinyPinyin，但开发工具是否扫描／展开依赖 mod 的 JarJar、是否把内层库放到可见路径，要在现有 NeoGradle userdev **7.1.39** 下真实验证。作者 README 的 `additionalRuntimeClasspath` 是其 **ModDevGradle** 配置，不应不经核对直接贴入本工程。需要显式补库时，可用上面的原样 TinyPinyin 摘取件和 Maven Central `org.ahocorasick:ahocorasick:0.3.0`，按 NeoGradle 实际支持的库路径机制放入；不要在 mod 列表中复制同一内层库、也不要为通过检查改 BD jar。[B-readme][B-build][T-source]

### 6.2 选择仓库解析时的精确坐标

仓库应限制 group，避免额外仓库影响无关依赖；以下是可用输入，不保证未运行的 Gradle 解析／装载结果：

```groovy
repositories {
    maven { url = 'https://maven.theillusivec4.top/' }
    maven { url = 'https://api.modrinth.com/maven' }
    maven { url = 'https://maven.wintercogs.com/releases' }
    maven { url = 'https://maven.blamejared.com/' }
    mavenCentral()
}
dependencies {
    compileOnly 'top.theillusivec4.curios:curios-neoforge:9.5.1+1.21.1:api'
    localRuntime 'top.theillusivec4.curios:curios-neoforge:9.5.1+1.21.1'

    compileOnly 'maven.modrinth:sophisticated-backpacks:AW1Jh0G5'
    localRuntime 'maven.modrinth:sophisticated-backpacks:AW1Jh0G5'
    compileOnly 'maven.modrinth:sophisticated-core:n2ZY9dML'
    localRuntime 'maven.modrinth:sophisticated-core:n2ZY9dML'

    // 显式控制 runtime 图，避免 BD 的 [2.0.3,) 动态拼音依赖漂移。
    compileOnly('com.wintercogs.beyonddimensions:beyonddimensions-1.21.1-neoforge:0.8.0') { transitive = false }
    localRuntime('com.wintercogs.beyonddimensions:beyonddimensions-1.21.1-neoforge:0.8.0') { transitive = false }

    // 此模式只装 Maven 薄包＋它的 standard runtime，不再装 CompixelUI 玩家包。
    compileOnly 'dev.compixel:compixel-neoforge-1.21.1:0.1.12'
    localRuntime 'dev.compixel:compixel-neoforge-1.21.1:0.1.12'

    // internal 查询桥需要全量 JEI 类；纯公开 API 则可以用第 2 节 API 坐标。
    compileOnly('mezz.jei:jei-1.21.1-neoforge:19.69.0.456') { transitive = false }
    localRuntime('mezz.jei:jei-1.21.1-neoforge:19.69.0.456') { transitive = false }
}
```

配套注意：

- 此示例与 6.1 是**两种互斥的 CompixelUI 运行形态**，不能拼起来叠装。Maven 薄包依赖独立 standard runtime；玩家包依赖其嵌入 runtime。
- JEI 全量包 POM 另带 common／lib／gui；这里为真实发行包装载选择 `transitive=false`，避免无意加装内部模块，MezzConfig 已内嵌。若仅公开 API，采用 common-api／neoforge-api compileOnly＋全量 JEI localRuntime；不要把 API jar 当 mod 运行包。[J-common-api][J-neo-api][J-pom]
- .456 是固定候选且是 beta，不以它“较新”证明更适合；其余四版替换上面的确切版本号，各自用第 3 节 hash 复核。实际支持版本仍等待逐版验证。
- `transitive=false` 的 BD 不会凭空提供开发 classpath 所需拼音库；上节 TinyPinyin／ahocorasick 的补充处理仍必需。若决定按 POM 解析 TinyPinyin，可将**已由 BD 构建声明的** `https://maven.aliyun.com/repository/public/` 限定为 `com.github.promeg`，显式固定 `com.github.promeg:tinypinyin:2.0.3`，并保留其 `org.ahocorasick:ahocorasick:0.3.0` 依赖；镜像不是本轮推荐的目标 mod 下载来源，官方 BD 嵌入件优先。[B-build][T-pom][T-source]
- 现有 `thedarkcolour:kotlinforforge-neoforge:5.12.0` 保持，不再叠加 Modrinth KFF all jar；本轮下载 all 仅作发布元数据／provider 对照。也不添加 CompixelUI `-with-kotlin` Maven 变体。
- 只消费网络／存储普通 API 不意味着附属必须启用 Compose 编译器插件。若后续真的编写 `@Composable` 调用，再专门核对编译器／Compose 插件组合；不能照抄上游 2.4.10 示例覆盖已确认基线。[P-start]

## 7. 阻塞、未知与 issue 01 需要的后续证据

| 项目 | 本轮结论 | 后续证据门槛 |
| --- | --- | --- |
| 固定版本是否存在 | 全部有官方发布文件；没有“未发行只能换新版”的阻塞 | 保存所选真实文件及本报告 hash，不用版本范围或 latest 代替 |
| JEI MC 版本区间 | 区间疑点真实；FML 默认矩阵静态上可接受，**不是确认拒载** | 未修改 jar 的客户端／独服加载日志，列明 JEI 与 FML 版本 |
| Kotlin provider | 普通 CompixelUI＋KFF 5.12.0 是作者明确方案；with-kotlin 叠装有明确禁止及重复类证据 | classpath／module／provider 清单、真实 Kotlin／Compose 初始化及服务器类隔离 |
| CompixelUI 分发包装 | 开发薄包与玩家包不同，依赖补齐方式明确 | 单一形态实际启动；确认没有两个 `compixel` 或两套 standard runtime |
| BD 拼音库 | 实际嵌入 TinyPinyin；开发路径及 ahocorasick 传递依赖不能忽略 | NeoGradle 下实际可见性、真实中文拼音搜索；未复现前不声称上游必崩或已修好 |
| SB → SC | 固定 SC 满足 jar 元数据版本下限；Modrinth Maven POM 不补依赖 | 实际两端装载及后续库存／升级功能，不以版本比较代替 |
| 可选目标与服务器 | 本轮只是静态端侧信息 | 缺依赖组合、独服、退出／重入、客户端隔离；功能验收按规格 |

**本研究没有完成装载验收。**没有 Gradle 依赖解析／编译结果，没有 Minecraft 加载日志，没有 GUI、双客户端、运行性能或物品守恒证据。主代理可以据此继续 issue 01 的真实目标装载，但不能用“研究完成”替代票的完成条件；后续遇问题保留原包与日志，不通过改上游范围、叠装 provider 或自动换版蒙混。

## 8. 第一手来源索引

### Curios、SB、SC

[C-api]: https://api.modrinth.com/v2/version/yohfFbgD
[C-project]: https://api.modrinth.com/v2/project/curios
[C-maven]: https://maven.theillusivec4.top/top/theillusivec4/curios/curios-neoforge/9.5.1+1.21.1/curios-neoforge-9.5.1+1.21.1.pom
[SB-api]: https://api.modrinth.com/v2/version/AW1Jh0G5
[SC-api]: https://api.modrinth.com/v2/version/n2ZY9dML
[SB-project]: https://api.modrinth.com/v2/project/sophisticated-backpacks
[SC-project]: https://api.modrinth.com/v2/project/sophisticated-core
[SB-maven]: https://api.modrinth.com/maven/maven/modrinth/sophisticated-backpacks/AW1Jh0G5/sophisticated-backpacks-AW1Jh0G5.pom
[SC-maven]: https://api.modrinth.com/maven/maven/modrinth/sophisticated-core/n2ZY9dML/sophisticated-core-n2ZY9dML.pom
[SB-build]: https://github.com/P3pp3rF1y/SophisticatedBackpacks/blob/6580623d121580ee7f30178f3d295484a4cce396/build.gradle
[SC-build]: https://github.com/P3pp3rF1y/SophisticatedCore/blob/9bdc66d509118c96e365ffce0388c3bf453397f4/build.gradle

### JEI 与实际 loader

[J-api]: https://api.modrinth.com/v2/project/jei/version?loaders=%5B%22neoforge%22%5D&game_versions=%5B%221.21.1%22%5D
[J-project]: https://api.modrinth.com/v2/project/jei
[J-metadata]: https://maven.blamejared.com/mezz/jei/jei-1.21.1-neoforge/maven-metadata.xml
[J-jars]: https://maven.blamejared.com/mezz/jei/jei-1.21.1-neoforge/
[J-pom]: https://maven.blamejared.com/mezz/jei/jei-1.21.1-neoforge/19.69.0.456/jei-1.21.1-neoforge-19.69.0.456.pom
[J-common-api]: https://maven.blamejared.com/mezz/jei/jei-1.21.1-common-api/19.69.0.456/jei-1.21.1-common-api-19.69.0.456.pom
[J-neo-api]: https://maven.blamejared.com/mezz/jei/jei-1.21.1-neoforge-api/19.69.0.456/jei-1.21.1-neoforge-api-19.69.0.456.pom
[N-config]: https://maven.neoforged.net/releases/net/neoforged/neoforge/21.1.264/neoforge-21.1.264-moddev-config.json
[FML-source]: https://maven.neoforged.net/releases/net/neoforged/fancymodloader/loader/4.0.45/loader-4.0.45-sources.jar

五个 JEI 的作者单版本 API（状态、hash、文件链接）分别为：[19.57.0.451](https://api.modrinth.com/v2/version/RI8WCow6)、[19.64.0.453](https://api.modrinth.com/v2/version/OZIoQboh)、[19.64.0.454](https://api.modrinth.com/v2/version/viLBV5kx)、[19.64.0.455](https://api.modrinth.com/v2/version/iv3KiVkE)、[19.69.0.456](https://api.modrinth.com/v2/version/FLLyiWf8)。实际 jar 直链见第 2.2 节。

### BeyondDimensions 与 TinyPinyin

[B-release]: https://github.com/Frostbite-time/BeyondDimensions/releases/tag/v0.8.0-1.21.1-neoforge
[B-pom]: https://maven.wintercogs.com/releases/com/wintercogs/beyonddimensions/beyonddimensions-1.21.1-neoforge/0.8.0/beyonddimensions-1.21.1-neoforge-0.8.0.pom
[B-module]: https://maven.wintercogs.com/releases/com/wintercogs/beyonddimensions/beyonddimensions-1.21.1-neoforge/0.8.0/beyonddimensions-1.21.1-neoforge-0.8.0.module
[B-readme]: https://github.com/Frostbite-time/BeyondDimensions/blob/736edc2bcd508389d78a1801e6c552e7c25188c2/README.zh-CN.md#开发者
[B-build]: https://github.com/Frostbite-time/BeyondDimensions/blob/736edc2bcd508389d78a1801e6c552e7c25188c2/build.gradle
[B-pinyin]: https://github.com/Frostbite-time/BeyondDimensions/blob/736edc2bcd508389d78a1801e6c552e7c25188c2/src/main/java/com/wintercogs/beyonddimensions/util/TinyPinyinUtils.java
[T-source]: https://github.com/promeG/TinyPinyin/blob/c4c65b9c0c82cc8e60ef081e91f3cc66b7829dcc/lib/build.gradle#L88
[T-pinyin]: https://github.com/promeG/TinyPinyin/blob/c4c65b9c0c82cc8e60ef081e91f3cc66b7829dcc/lib/src/main/java/com/github/promeg/pinyinhelper/Pinyin.java
[T-pom]: https://maven.aliyun.com/repository/public/com/github/promeg/tinypinyin/2.0.3/tinypinyin-2.0.3.pom
[T-aho]: https://repo.maven.apache.org/maven2/org/ahocorasick/ahocorasick/0.3.0/

BD 原始 Release API：<https://api.github.com/repos/Frostbite-time/BeyondDimensions/releases/tags/v0.8.0-1.21.1-neoforge>；主 asset digest 接口：<https://api.github.com/repos/Frostbite-time/BeyondDimensions/releases/assets/650663438>。TinyPinyin 的 Aliyun POM 是镜像留存，不是把镜像当作者主源；依赖事实已追溯到作者固定 tag 的构建源码及实际 class 引用。

### CompixelUI 与 KFF

[P-release]: https://github.com/Frostbite-time/CompixelUI/releases/tag/v0.1.12
[P-sums]: https://github.com/Frostbite-time/CompixelUI/releases/download/v0.1.12/SHA256SUMS
[P-pom]: https://maven.wintercogs.com/releases/dev/compixel/compixel-neoforge-1.21.1/0.1.12/compixel-neoforge-1.21.1-0.1.12.pom
[P-thin]: https://maven.wintercogs.com/releases/dev/compixel/compixel-neoforge-1.21.1/0.1.12/compixel-neoforge-1.21.1-0.1.12.jar
[P-runtime]: https://maven.wintercogs.com/releases/dev/compixel/compixel-runtime-standard/1.0.0/compixel-runtime-standard-1.0.0.pom
[P-compat]: https://github.com/Frostbite-time/CompixelUI/blob/2733e54128178c4af94ac415d5c65cf431e24e51/docs/en/compatibility.md
[P-start]: https://github.com/Frostbite-time/CompixelUI/blob/2733e54128178c4af94ac415d5c65cf431e24e51/docs/en/getting-started.md
[P-artifacts]: https://github.com/Frostbite-time/CompixelUI/blob/2733e54128178c4af94ac415d5c65cf431e24e51/gradle/minecraft/artifacts.gradle
[P-kotlin-guard]: https://github.com/Frostbite-time/CompixelUI/blob/2733e54128178c4af94ac415d5c65cf431e24e51/platform/src/main/java/dev/compixel/platform/KotlinRuntime.java
[P-compose-guard]: https://github.com/Frostbite-time/CompixelUI/blob/2733e54128178c4af94ac415d5c65cf431e24e51/platform/src/main/java/dev/compixel/platform/ComposeRuntime.java
[K-api]: https://api.modrinth.com/v2/version/uhJhCT7X
[K-pom]: https://thedarkcolour.github.io/KotlinForForge/thedarkcolour/kotlinforforge-neoforge/5.12.0/kotlinforforge-neoforge-5.12.0.pom

CompixelUI 原始 Release API：<https://api.github.com/repos/Frostbite-time/CompixelUI/releases/tags/v0.1.12>；普通玩家包 asset：<https://api.github.com/repos/Frostbite-time/CompixelUI/releases/assets/650646859>；with-kotlin asset：<https://api.github.com/repos/Frostbite-time/CompixelUI/releases/assets/650646988>。运行库版本进一步以实际玩家包内第三方 POM／version 文件为证，不仅依据源码 catalog。
