# LatticeUI Compat

LatticeUI 的独立兼容附属，mod ID 为 `latticeui_compat`，双端安装。当前只建立工程基线，**尚未实现 JEI、Curios、精妙背包或超越维度集成**。

## 开发环境

- Minecraft **1.21.1**、NeoForge **21.1.264**、64 位 JDK **21**。
- Gradle Wrapper **9.7.1**、NeoGradle **7.1.39**。
- Kotlin JVM 插件 **2.4.0**、Kotlin for Forge **5.12.0**（NeoForge 变体）。KFF 6.x 不支持此 Minecraft 版本。
- Parchment **2024.11.17**，与本体一致。

保留同级目录结构，并从本工程目录执行命令：

```text
LatticeUI/
  latticeui-1.21.1/          # 本体源码，必须存在
  latticeui-compat-1.21.1/   # 本工程
```

`settings.gradle` 将 `com.nullsora.latticeui:latticeui-1.21.1:1.0.0` 替换为同级本体源码工程。本体源码的最新编译输出参与依赖解析，**不直接引用历史 `build/libs` jar，也不把本体打进附属 jar**。开发阶段 API 尚在共同演进；相同 `1.0.0` 版本号不代表任意本体快照之间兼容。发布元数据要求本体 `1.0.0`，实际支持组合另记。

## 构建与运行

本机使用 Windows PowerShell，沿用 `D:\Temp\gradle` 缓存，不与其他 Gradle 验证并发执行。

```powershell
.\gradlew.bat compileKotlin compileJava processResources
.\gradlew.bat build
.\gradlew.bat runClient
.\gradlew.bat runServer
```

客户端与服务端的开发目录分别是 `run/client`、`run/server`。首次启动服务端需由使用者阅读并接受 [Minecraft EULA](https://aka.ms/MinecraftEULA)。真实客户端与双客户端验收由用户自主操作。

当前附属没有 JUnit／GameTest 用例；`build` 不代表完成运行或功能验收，也不会替本体运行测试。本体回归入口见同级工程的 [`docs/testing.md`](../latticeui-1.21.1/docs/testing.md)。模板保留的 `runGameTestServer` 也不能以零发现冒充测试通过。

需要使用本机 Clash 时，仅对当前 Gradle 命令添加 JVM 参数，不提交代理配置：

```powershell
.\gradlew.bat build '-Dhttp.proxyHost=127.0.0.1' '-Dhttp.proxyPort=7890' '-Dhttps.proxyHost=127.0.0.1' '-Dhttps.proxyPort=7890'
```

产物为 `build/libs/latticeui_compat-1.0.0.jar`。正式安装时仍需分别安装本体、NeoForge 版 KFF，以及需要接入的目标模组；不要重复叠装普通包与 `with-kotlin` 包。

## CI

工作流会并排检出附属和 `nullsora/LatticeUI` 本体源码，再构建附属。仓库变量 `LATTICEUI_SOURCE_REF` 可指定本体提交／分支，未设置时使用 `main`；应固定为实际验证过且远端可访问的提交。本体为私有仓库时，需由维护者提供只读 secret `LATTICEUI_SOURCE_TOKEN`，默认工作流 token 通常不能读取另一个私有仓库。

本地未推送提交不会自动出现在 CI。本工程尚未建立远端，不把工作流配置视为已经运行成功，也不自动创建远端、推送或发布。

## 规格与记录

- [首批规格](.scratch/latticeui-compat/spec.md)、[01 工程与版本预检](.scratch/latticeui-compat/issues/01-template-and-version-preflight.md)。
- [NeoForge／KFF 版本依据](docs/research/neoforge-kff-preflight-20261022.md)。
- [本轮配置验证](docs/verification/issue-01-project-configuration.md)。

各目标的发行 jar、Kotlin provider 组合、可选加载和真实客户端／独服证据仍属于 issue 01 后续预检，不因工程可编译就自动结案。

模板许可保留在 `TEMPLATE_LICENSE.txt`；模组许可证为 `All Rights Reserved`。Mojang 映射名遵守其[独立许可](https://github.com/NeoForged/NeoForm/blob/main/Mojang.md)。
