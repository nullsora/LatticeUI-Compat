# LatticeUI Compat

简体中文 · [English](README.en.md) · [官网指南](https://latticeui.nullsora.com/guide/) · [兼容附属](https://latticeui.nullsora.com/guide/compat)

为 LatticeUI 添加 JEI 浏览与书签、Curios 饰品、精妙背包和超越维度模块。你可以一边查配方，一边从随身背包取材，也可以让多个存储窗口分别连接不同的维度网络。

## 安装组合

使用 **Minecraft 1.21.1 · NeoForge 21.1.264 或更高版本 · Java 21**。Curios 9.6.0 和 9.6.1 要求 NeoForge 至少为 **21.1.265**。将以下文件放进 `mods/`。多人游戏请在客户端和服务端使用相同的模组和版本。

- `kotlinforforge-5.12.0-all.jar`
- `latticeui-0.1.0-beta.1.jar`
- `latticeui_compat-0.1.0-beta.1.jar`

**同一份附属 JAR 可以搭配下表中的新旧版本。** 只装你需要的模组及其依赖，每个模组只选一版，按同一行配对。公开预发布版 [0.1.0-beta.1](https://github.com/nullsora/LatticeUI-Compat/releases/tag/v0.1.0-beta.1) 请搭配同版的 [LatticeUI 本体](https://github.com/nullsora/LatticeUI)，升级前备份存档与 `config/latticeui/`。

| 想使用的功能 | 目标模组及配套版本 | 额外依赖 |
| --- | --- | --- |
| 搜索、书签、配方填充 | JEI `19.76.1.484` | 独立 MezzConfig `0.7.1` 或 `0.7.6` |
| 保留旧整合包的 JEI 组合 | JEI `19.69.0.456` | 已内嵌 MezzConfig `0.6.6` |
| 饰品槽与外观切换 | Curios `9.6.1`、`9.6.0` 或 `9.5.1`（均为 `+1.21.1`） | — |
| 背包库存与升级 | 精妙背包 `3.26.27.2292` 或 `3.26.26.2281` | 精妙核心 `1.5.53.2551`、`1.5.52.2544` 或 `1.5.51.2541` |
| 保留旧整合包的背包组合 | 精妙背包 `3.26.13.2214` | 仅配精妙核心 `1.5.16.2422` |
| 网络存储与合成 | 超越维度 `0.9.1` | CompixelUI `0.3.4` |
| 保留旧整合包的超越维度组合 | 超越维度 `0.8.0` | CompixelUI `0.1.12` |

**JEI 只选一个版本**。使用 `19.76.1.484` 时，请另装一个 [MezzConfig](https://modrinth.com/mod/mezzconfig/versions) 的 `mezz_config-1.21.1-neoforge-<版本>-standalone.jar`。MezzConfig GUI 可选，不能代替 MezzConfig。使用 `19.69.0.456` 或不装 JEI 时，附属无需另装配置库。

**精妙背包与核心**均选择 `1.21.1-` 开头的版本，按同一行配对，核对末尾构建号。新安装优先选用新版组合。Curios 和精妙背包可独立安装。上表列出附属启用这些集成的版本；其他版本即使能启动游戏，对应的附属库存也会停用。

**使用超越维度时**，客户端和服务端都选用表中同一行的组合，并保留 Kotlin for Forge。[超越维度 0.9.1](https://github.com/Frostbite-time/BeyondDimensions/releases/tag/v0.9.1-1.21.1-neoforge) 搭配 [CompixelUI 0.3.4](https://github.com/Frostbite-time/CompixelUI/releases/tag/v0.3.4)，超越维度 0.8.0 搭配 [CompixelUI 0.1.12](https://github.com/Frostbite-time/CompixelUI/releases/download/v0.1.12/compixel-neoforge-1.21.1-0.1.12.jar)。使用普通发行包，已内嵌运行库。请勿叠装 `with-kotlin` 版、Maven 薄包或独立的 Compixel 运行库。

## 打开模块

在生存背包或标准容器界面点击 **齿轮 → 添加模块 → 附属**。两套布局分别设置。精妙背包直接从随身物品打开。

附属窗口也能重叠。点标题栏图钉切换始终置顶，点 `−` 最小化，点 `×` 关闭整窗。每个窗口都有任务栏图标；被盖住时点图标激活，仍被置顶窗口挡住时右键图标选「移动到…」。点齿轮右侧的空白窄条临时隐藏全部展开窗口，再点恢复。「齿轮 → 界面配色」调整本体控件，不会重新着色第三方自绘内容。

### JEI 浏览与书签

可以添加多个「JEI 浏览」窗口，分别搜索和翻页。退出搜索框后，悬停条目并按 JEI 的配方键、用途键或书签键。

「JEI 书签」与原生 JEI 共用材料和配方书签。拖动条目可以排序，拖动时用滚轮翻页。每套布局可添加一个书签窗口。

在「模组 → LatticeUI Compat → 配置 → JEI」中，可以分别隐藏背包和公共叠加层的原生侧栏。以上功能均无需安装 JEI Improvements，该模组的修正仅针对 JEI `19.69.0.456`。

### Curios 饰品

**卸下增加槽位的饰品前，请先取出即将消失的外观槽中的物品。** Curios 9.5.1、9.6.0 和 9.6.1 在槽位缩减时可能丢失这些物品。该问题在原生 Curios 中也会发生，附属不会自动补回物品。

右键标题栏切换横向或纵向布局，悬停展开同类饰品槽。展开的饰品槽和精妙背包升级栏都跟随所属窗口，只能操作露出的部分。切换功能与外观视图时，若按钮在可见区域之外，按住 `Shift` 滚动查找。可用槽位和装备规则由 Curios 决定。

### 精妙背包

悬停随身背包并按 `V`。当前界面看不到来源槽时，在空白处按 `V`，从列表中选择背包。

- 右键标题栏调整列数，滚轮浏览库存。把单个标签拖到兼容背包露出的标签栏即可合组，拖到空白处可拆出一页。拖整组抓手只移动窗口。
- 左侧升级栏可装卸和启停升级。收起升级栏后，已启用的升级继续工作。
- 右上角可排序或打开原生背包界面。持物时，黄色 `+` 表示有空间，绿色 `+` 表示有同类物品或匹配的记忆槽。

### 超越维度

添加「维度网络存储」，凭网络成员资格或有效绑定的便携终端选网。每个窗口可独立选网，不改变原生 `O` 键打开的主网络。按名称、ID 或 `@模组` 搜索，右键清空。遮挡不影响订阅，最小化或临时隐藏会暂停相应窗口的订阅，还原时会重新核验权限。使用超越维度 `0.9.1` 时，终端的槽位和数量文字跟随超越维度的主题配色。

每套布局可添加一个「维度网络合成」，单独选网即可使用。它和原生终端共用你的九格输入区，切网不会另开一份，同网玩家各有自己的九格。原生终端占用九格时，请在原生终端操作。

最小化、临时隐藏或往返 JEI 配方页都会保留材料。正常关闭整个界面时，是否保留材料、优先退到背包还是网络，取决于超越维度的设置。不装 JEI 也能手动合成和持续补料。

## 从 JEI 填入配方

1. 展开背包的 2×2 合成格，或为「维度网络合成」的 3×3 合成格选网。公共叠加层只支持后者。
2. 在 JEI 的有序或无序物品合成配方页点击「填入 LatticeUI」填一份，`Shift` 点击填最大数量。多个目标都能容纳配方时，先选择目标。原生「＋」仍使用 JEI 的规则。
3. 检查输入格，补齐缺少的材料，再取出合成结果。若操作结果尚未确认，先核对库存，避免重复提交。

被盖住的展开合成窗口仍能接收材料，全部或部分填入后会激活，但不会越过置顶窗口。最小化或临时隐藏的窗口不能作为目标。

填充优先使用目标自己的材料。不足时，按打开顺序从参与取材的潜影盒、末影箱和精妙背包普通库存补充。遮挡不影响取材，默认只用各组当前页。最小化或临时隐藏的容器组暂停收集、取材和持续补料。装备、饰品、升级槽和其他网络不会自动供料。

> **换配方前请检查退料规则。** 即使只填入部分材料，超越维度网络也可能按存入规则销毁被换出的物品。网络拒收且背包已满时，余物可能掉在身边。请先取走贵重物品，并留出背包空间。

## 常见问题

- **找不到模块**：检查目标模组及依赖是否安装、两端版本是否一致，再查看 `logs/latest.log`。缺少目标时，对应布局记录会休眠，恢复依赖后可重新使用。
- **找不到随身来源**：检查主物品栏、快捷栏、副手、胸槽或 Curios 功能槽。外观槽和嵌套物品不提供访问。移动背包或更换终端后，请重新打开或选网。

## 开发

使用 JDK 21。将本体源码放在同级目录 `../latticeui-1.21.1/`，[Gradle 组合构建](settings.gradle)会直接使用该工程。各集成的实现位于 [integration/](src/main/kotlin/com/nullsora/latticeui_compat/integration/)，配套版本见 [gradle.properties](gradle.properties)。

在附属仓库根目录执行以下 PowerShell 命令。macOS / Linux 将 `.\gradlew.bat` 换成 `sh ./gradlew`。

```powershell
.\gradlew.bat build       # 生成 build/libs/latticeui_compat-0.1.0-beta.1.jar
.\gradlew.bat runClient   # 启动带配套模组的开发客户端
.\gradlew.bat test        # 运行附属 JUnit 测试
.\gradlew.bat fullCheck   # 运行完整测试并检查发布包
```

完整验证时，先在本体仓库运行 `fullCheck`，再运行附属的 `fullCheck`。两者都会启动 GameTest 服务端。请先阅读并同意 [Minecraft EULA](https://aka.ms/MinecraftEULA)，在各自的 `run/gameTestServer/eula.txt` 中设置 `eula=true`。

默认开发环境使用 JEI `19.69.0.456`。验证新版时，在附属的 `fullCheck` 或 `runClient` 后加 `-Pjei_version=19.76.1.484`，默认配套 MezzConfig `0.7.1`；追加 `-Pmezz_config_version=0.7.6` 可切换配置库。两版使用同一份附属发布包。

超越维度默认使用 `0.8.0` 和 CompixelUI `0.1.12`。验证新版时，在 `fullCheck` 或 `runClient` 后同时加 `-Pbeyonddimensions_version=0.9.1 -Pcompixel_version=0.3.4`。两套组合使用同一份附属发布包，可独立选择 JEI 版本。

仅在旧版 JEI 环境对照网格修正效果时，将 JEI Improvements 源码放在 `../jei-improvements-1.21.1/`，使用 `runClient -Pwith_jei_improvements=true` 启动。

## 许可

本项目采用 [MIT 许可证](LICENSE)。另见 [NeoForged 模板许可](TEMPLATE_LICENSE.txt)和 [Mojang 映射许可](https://github.com/NeoForged/NeoForm/blob/main/Mojang.md)。
