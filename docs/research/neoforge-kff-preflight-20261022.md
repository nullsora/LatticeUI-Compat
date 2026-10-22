# MC 1.21.1 的 NeoForge／KFF 配置依据

核查日期：2026-10-22。仅固定本轮第一手资料与用户决定，不是加载／功能通过名单。

## 已采用的配置

- NeoForge **21.1.264**：官方 Maven 完整版本列表中当前最高的 `21.1.*` 正式版。其 moddev 配置明确目标为 MC **1.21.1**，NeoForm 为 `1.21.1-20240808.144430`，FML 为 **4.0.45**。[版本元数据](https://maven.neoforged.net/releases/net/neoforged/neoforge/maven-metadata.xml)、[该版配置](https://maven.neoforged.net/releases/net/neoforged/neoforge/21.1.264/neoforge-21.1.264-moddev-config.json)。
- KFF **5.12.0**：作者官方发行记录中支持 MC 1.21.1／NeoForge 的最新正式版，发布于 2026-06-28。全局新版 6.4.0 对应 MC 1.21.9 起的新分支，不用于本工程。[过滤版本列表](https://api.modrinth.com/v2/project/kotlin-for-forge/version?loaders=%5B%22neoforge%22%5D&game_versions=%5B%221.21.1%22%5D)、[5.12.0 发行](https://modrinth.com/mod/kotlin-for-forge/version/uhJhCT7X)、[6.4.0 的固定版本属性](https://raw.githubusercontent.com/thedarkcolour/KotlinForForge/7b1286def9a006593b421548321c40ae619c75ae/gradle.properties)。
- KFF 发布 POM 提供 Kotlin stdlib／reflect **2.4.0**、coroutines **1.11.0**、serialization runtime **1.11.0**。Kotlin JVM 插件对齐 **2.4.0**，与本体一致；没有需求时不新增 serialization 编译器插件。[精确 POM](https://thedarkcolour.github.io/KotlinForForge/thedarkcolour/kotlinforforge-neoforge/5.12.0/kotlinforforge-neoforge-5.12.0.pom)。
- Java **21** 是目标游戏／NeoForge 的要求。[官方 1.21.1 开发文档](https://docs.neoforged.net/docs/1.21.1/gettingstarted/)。
- 用户明确要求两个工程的 Wrapper 均为 **9.7.1**；NeoGradle 保持本体与模板已有的 **7.1.39**。没有查到这次 NeoForge 补丁升级强制换插件或 Wrapper 的要求；上游自身构建采用的 Gradle 版本不等于消费方的最低版本。[NeoGradle 发布元数据](https://maven.neoforged.net/releases/net/neoforged/gradle/userdev/7.1.39/userdev-7.1.39.module)。
- Parchment 保持本体／模板已有的 **2024.11.17**；本轮没有调查其最新版本，不宣称这是上游最新版。

## 从本体旧 NeoForge 21.1.251 升级的注意事项

[21.1.264 官方累计 changelog](https://maven.neoforged.net/releases/net/neoforged/neoforge/21.1.264/neoforge-21.1.264-changelog.txt) 包含 FML／Mixin／MixinExtras 更新、网络输入限制、初始 attachment 同步过滤和渲染行为修复。`StackCopySlot` 旧构造器保留，仅弃用；未发现普遍强制重命名 API、切换 Minecraft 或改用其他 Gradle 插件的迁移要求。

这不等于零风险，尤其不能用配置可解析代替本体回归或目标模组运行验证。目标发行 jar、普通 Kotlin provider 组合、可选加载和真实客户端／独服记录仍由 issue 01 后续验证；不得将普通包与 `with-kotlin` 包重复叠装。

本轮实际编译与打包证据见[配置验证记录](../verification/issue-01-project-configuration.md)。
