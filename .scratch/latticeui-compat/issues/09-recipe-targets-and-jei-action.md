# 09: 独立合成、双目标与 JEI 填充动作

Status: ready-for-human
Completion: completed
Completed: 2026-12-15
Blocked by: 02, 08

**What to build:** BD 独立单实例合成模块和目标 Adapter，联动本体 2×2 目标；用独立 JEI 动作进入通用权威填充并验证扩展性。

依据：[规格](../spec.md)、[ADR 0008](../../../../docs/adr/0008-generic-recipe-fill-and-jei-entry.md)。联动[本体 21](../../../../latticeui-1.21.1/.scratch/latticeui-core/issues/21-extension-inventory-lifecycle.md)，测试 B3／F1／F3／F4。

- [ ] 每布局一个 BD 合成视图，独立选合法网络，不依赖存储面板展开，不新增共享九格以外库存。
- [ ] 真实输入、结果重算、消费／余物／奖励／补料回调保留；非当前原生 BD Menu 不能直接借其命令权限。
- [ ] 本体 2×2 与 BD 3×3 作为正式目标，形状／空白／替代材料／组件和单份／最大填充正确；非物品与不支持配方明确拒绝。
- [ ] 2×2 仅在真实可用的背包宿主使用，不在机器宿主后台填玩家网格，不给 2×2 新增持续补料。
- [ ] 额外“填入 LatticeUI”动作使用公开候选入口，原生“＋”的目标／材料范围不变；不覆盖同键 handler，不假造 JEI context。
- [ ] 一个合法匹配目标自动选，多个明确选择与显示，旧选择／网络不能被延迟请求转用；模拟、请求中、完整／部分／拒绝反馈准确。
- [ ] 配方页往返不凭 parent Screen 延续过期会话，目标和来源由服务器当前有效上下文核验。
- [ ] 正常关闭宿主按 keep 统一处理真实共享格一次，视图显隐／单存储模块关闭不清格；失效网络不改投别网，余物按真实回退处理。
- [ ] 新增真实验证用目标 Adapter，在不改本体 Interface 条件下验证扩展性；不把验证目标加入正式名单，fixture 不进入发布 jar。

本票先用原材料池证明目标与执行；额外存储和补料扩展由 10 组合验证。两票均消费 21 候选，不等待 21 completed。

## Comments

### 2026-12-13：开发验收

- 一份 `PlayerCraftingGrid`，按合成模块独立选网。`BdCraftingGameTests` 验证两类宿主、真实产物／奖励回调、蛋糕余桶、带空格的配方、单份／最大／部分填充、拒收与销毁、旧票据、keep 和正常关闭。当前原生 `DimensionsCraftMenu` 不再投影第二套合成槽。
- JEI 19.69.0.456 通过 `addRecipeButtonFactory` 添加独立动作。`JeiFillSessionTest` 使用实际 JEI 鼠标按下／释放，覆盖探测无写、Shift、目标选择、确认和迟到结果；`NativePageLifecycleTest` 约束原生往返。复用本体 `RecipeFillGameTests` 的真实工作台 Adapter 验证扩展，发布目标仍为背包 2×2 与 BD 3×3。
- **待用户走查 B3／F1／F3／F4**：从两类宿主打开 JEI，对比原生“＋”和额外“L”。分别检查单目标、双目标、Shift 最大、预览后失去网络及保留／清空共享格。机器宿主不应出现背包 2×2；只浏览配方后返回不应清格。

### 联合复审与验证

2026-12-13，联合 [08](08-bd-network-storage.md)、本票和 [10](10-automatic-material-sources.md)。基线本体 `45b9464`、附属 `13b6fc1` 至两仓工作树，含新增源码。一次独立广度复审，沿用原审查者定向核验。

- `BLOCKER B1`：网络提取回调关闭 Menu，放置前的已扣实物丢失。失去旧宿主时按实测提取量退回玩家；真实火把合成在扣煤回调关闭，木棍与煤各退一件，重放拒绝。第一轮定向确认解决。
- `BLOCKER B2`：原生子页退役提前清空共享格。拆分命令展示与原生 Menu 生命周期，展示结束撤权并退订，真实关闭才按 keep 和最后仍合法的凭据结算。背包与箱子均验证重复退役、返回重授权和实际关闭。第一轮定向确认解决。
- `BLOCKER B3`（第一轮定向新增）：存储恢复抢占 2×2 预览的下一条序号。`BdViews.restoring` 等待当前宿主全部 BD 视图恢复；`JeiStorageReturnTest` 覆盖首次查询预热、选网回执、预览、确认的顺序，服务端票据校验保持严格。第二轮定向确认解决，未发现新增阻塞。
- 两仓串行 Windows `.\gradlew.bat fullCheck --offline --console=plain` 均成功。本体 JUnit 748 通过、4 项符号链接测试跳过，GameTest 182/182；附属 JUnit 133/133，GameTest 41/41；发布 JAR 隔离通过。日志：`D:/Temp/latticeui-0810-core.log`、`D:/Temp/latticeui-0810-compat.log`。自动化不代替用户实机或双客户端验收。

### 2026-12-14：合成模块外观

- 保留宿主为真实槽绘制的标准底图，结果槽与九格中行对齐；合成箭头通过 `ModuleSlotSheet.craftingArrow` 复用本体图集。选网、清空及共享格说明使用 BD 像素图标。见 [08 外观验证](08-bd-network-storage.md#2026-12-14终端外观)。
- **待用户实机复验**：切换网络选择页后返回，检查真实槽、箭头、清空按钮和鼠标高亮的对齐。

### 2026-12-14：跟随 BD 动态配色

- 后续改为由 BD 配色绘制九格和结果槽，关闭本体标准槽底；沿用真实槽投影与库存交互。箭头采用 BD 像素图标，结果槽使用主题强调色描边。底板与装饰外沿同步换色，验证见 [08 动态配色](08-bd-network-storage.md#2026-12-14跟随-bd-动态配色)。

### 2026-12-15：直接填入

- 用户反馈其他部分正常，要求去掉二次确认。单目标点击直接填入，Shift 点击填入最大数量；多目标只选择一次。服务端预览仍在后台执行，下一次有效宿主 tick 核验原目标后提交一次。结果短提示自动消失，不拦截后续输入。
- 独立复审通过。两仓 Windows `fullCheck` 通过：本体 JUnit 758 通过、4 跳过，GameTest 185/185；附属 JUnit 139/139、GameTest 41/41。两仓发布包隔离通过。日志：`D:/Temp/latticeui-direct-fill-core.log`、`D:/Temp/latticeui-direct-fill-compat.log`。

### 2026-12-15：用户确认结案

依据上述共享合成格、双目标、JEI 直接填入及原生页面往返回归和用户确认，09 结案。原生“＋”保留原行为。用户未逐项报告的双客户端操作不另记为已执行。
