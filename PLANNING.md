# LatticeUI 兼容附属：工程与规划入口

此同级目录按用户 2026-10-21 指示建立。**用户模板已于 2026-10-22 到位，并授权接线配置、完成后初始化独立本地 Git 和提交；不创建远端或推送。** 模板现已统一为 `latticeui_compat`，沿用本体 Kotlin/KFF 基线，通过 composite build 使用同级本体源码。构建与运行方式见 [README](README.md)，本轮证据见[配置验证记录](docs/verification/issue-01-project-configuration.md)。

- [首批规格](.scratch/latticeui-compat/spec.md)
- [01 模板与版本预检](.scratch/latticeui-compat/issues/01-template-and-version-preflight.md)是入口；其余配套任务见规格末尾。
- [本体 P5 规格](../latticeui-1.21.1/.scratch/latticeui-core/spec.md)
- [共享领域术语](../latticeui-1.21.1/CONTEXT.md)

附属长期接入更多模组；JEI、Curios、精妙背包、超越维度只是首批。保留用户模板与规划文件，不创建远端或擅自发布；当前没有目标适配功能，不能把配置验证等同于目标版本已加载。

任务暂沿用本体的[本地 Markdown 跟踪规则](../latticeui-1.21.1/docs/agents/issue-tracker.md)与[triage 词汇](../latticeui-1.21.1/docs/agents/triage-labels.md)。规格和旧票中“等待模板”的文字反映模板到位前状态，以此处和 01 最新记录为准；triage 不代表完成状态。2026-10-23 已接入固定目标依赖，按用户选择仅验证一个全量组合；2026-10-24 用户确认客户端重试正常，结合专服与自动化证据，**01 已记录 `Completion: completed`**，见[装载验证](docs/verification/issue-01-mod-loading.md)。01 的依赖门可据此解除，不自动开工其他票，也不将缺目标矩阵、其他版本或尚未实现的功能写成通过。跨仓库相对链接适用于本同级工作区，后续确知在线仓库／任务地址后再补真实链接，不猜 URL。
