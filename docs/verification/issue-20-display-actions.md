# 本体20联动：JEI 浏览与 Curios 显示／渲染控制

日期：2026-10-25；更新：2026-10-31。**本体20、附属02／03按用户本轮决定结案；完整05仍未完成，04仅保留合并说明。** 本体实施、复审与UI改进三份记录已合并为[统一验证记录](../../../latticeui-1.21.1/docs/verification/issue-20.md)。用户已自主运行独立客户端并完成JEI加入前后的性能对照；翻页条受阻重排问题单独移交JEI上游，不声称已在本轮修复。

以下为各阶段原始证据与当时状态；其中“未结案／待重验／当前”不覆盖上述2026-10-31结案决定。未逐项回报的客户端检查保留为[回归参考](issue-20-client-checklist.md)，不补填通过，不扩大版本／平台名单。

2026-10-31当前源码已重新完整验证：附属38 JUnit、11 GameTest全部通过；本体446 discovered／442 passed／4既有symlink skip、139 GameTest通过。发行隔离、public消费、POM及runtime hash核对通过，旧外部性能探针及专用包装器未打包。完整命令、产物hash与本轮证据集中在[统一记录](../../../latticeui-1.21.1/docs/verification/issue-20.md#最终自动化与产物)，不重复沿用下文历史产物。

## 历史候选记录

2026-10-27：用户已提供GUI截图和关闭／hover反馈，说明当时已可进入界面，但未报告该截图的产物hash，也不代表其他验收通过。四变体、namespace tab与JEI避让的分片及最终修复见[统一UI记录](../../../latticeui-1.21.1/docs/verification/issue-20.md#ui改进)；以下17项等结果属于`098c100`历史候选，不复用于新工作树。

本轮UI候选已完成分片：四款共用布局、半透明白hover、原生搜索／清空改键与公开extra-areas接线。首轮`clean build test --rerun runGameTestServer`完整验证为22 JUnit／11 GameTest全通过；全量专服12个mod身份、localhost随机端口、Done及正常停止通过（保留四条既有BD loot错误，不声称零日志错误）。本体新389 passed／4既有skip与139 GameTest、发行审计和独立作者示例编译也已完成；但两轴独立复审发现焦点请求、跨tick翻页和取消清空捕获3条阻塞，已交回原实现代理修复，不因首轮全绿忽略。发现裁定、hash及完整命令集中记录在上述本轮文档，真实客户端仍按[清单](issue-20-client-checklist.md)待用户执行。

2026-10-28修复候选已交还并再次完整验证：附属**38 JUnit／11 GameTest全通过**，新增16项经真实共同host/runtime的焦点、跨tick导航及高层owner取消行为；本体再次389 passed／4既有skip、139 GameTest通过。全量专服、发行审计与独立作者例子重编译均通过，test-only host适配器未进入发行物。新附属jar SHA-256为`a3484bdfd2bc6a00e0d4f1c389ab8da75945869a81fbfdb180db5cd8bc4a0c1f`。Standards／Spec同代理第一轮定向核验均确认原阻塞解决，无相关新增阻塞，主代理接受自动化候选；这些不是客户端通过或任务结案。

## 当前汇总

- 已接实际初始化入口：common在Curios存在且metadata注册成功后安装服务端handlers；client-only MOD bus在FMLClientSetup主线程工作中注册JEI／Curios factories。没有render懒注册或本体内部对象旁路。
- JEI当前 **10项定点JUnit全通过**（Module9＋Availability1）；含独立编辑／分页、typed绘制与同几何输入、动态按键／鼠标动作、等待恢复、拖选、32×24原生尺寸及放不下时无命中。最终定点日志 `D:\Temp\latticeui-jei-browser-native-size-regression.log`。这些UI fixture不是实际引擎／GL／注册非物品／改键证据。
- Curios provider当前 **11条真实GameTest全通过**，日志 `D:\Temp\latticeui-issue20-curios-provider-regression.log`；客户端参数／回执4项通过。后续与布局／可用性合计 **6项JUnit全通过**，日志 `D:\Temp\latticeui-issue20-curios-client-availability-green.log`。统一完整验证见后。
- 原生视图借用既有同步数据，保留native页大小／顺序／功能与外观fallback及active/render/toggle flags；SET只设显式期望renders并走上游同步。异常可返回mayHaveApplied／refreshRequired，不重试；没有Slot取放、库存复制协议或材料源。
- 历史分片记录见下；其中“待GREEN／未实现”是当时状态，当前以本节为准。独立查询的正式运行支持名单仍为空，真实客户端由用户自主验收。
- 客户端注册修复后统一验证退出0：**17 JUnit全通过、11 required GameTest全通过**，日志 `D:\Temp\latticeui-issue20-client-subscriber-full-check.log`；新增真实EventBus注册回归，未沿用旧16项结果。固定12-mod全量专服再次Done并正常停止，日志 `D:\Temp\latticeui-issue20-client-subscriber-server-loadcheck.log`。这些仍不证明完整客户端启动通过。
- 发行jar／POM／common API及附属public边界审计再次通过，未打包目标库或测试输出；缺目标组合仍未实测。本体一次广度复审接受的两个输入BLOCKER已在两轮原代理定向核验后收敛，见[合并后的复审记录](../../../latticeui-1.21.1/docs/verification/issue-20.md#实现复审与裁定历史)。
- 真实客户端操作步骤另见[自主验收清单](issue-20-client-checklist.md)，未执行项保持未验。
- 历史保留：修复前`compat-full-check.log`及第一轮后`compat-post-review-full-check.log`均为16 JUnit／11 GameTest通过；第一轮成功后仍发现无焦点捕获取消通知漏测，未据此放行。早期专服Gradle退出0后附加PowerShell检查regex转义失败，后续只读核对原日志通过；首轮只读mod清单解析误包含表头的检查失败也已纠正，未重跑服务端冒充新证据。最终验证日志独立保留，不覆盖这些历史。

## 客户端实测装载崩溃与修复

### C20-R01：Kotlin object订阅器被错误编译为静态方法

- **原始证据**：用户的 `crash-2026-10-26_21.46.39-fml.txt`。KFF 5.12.0按`CompatClientIntegrations`单例注册，真实EventBus 8.0.5在`:124`拒绝`setup(FMLClientSetupEvent)`为static，报告`Expected @SubscribeEvent method ... to NOT be static because register() was called with an instance type`。这是实际客户端装载失败，不是环境猜测；此前专服按Dist过滤跳过该类，已有浏览fixture也不经过此注册边界，形成测试缺口。
- **裁定**：新增真实客户端 **BLOCKER → 代码层已修复，客户端待重验**。用户确认新增测试seam为“实际生产单例→真实NeoForge EventBus注册”，不启动GUI。无窗口RED取得同一完整异常，1 discovered／1 failed；只移除订阅函数的`@JvmStatic`后，同一测试GREEN 1／1，未删除订阅或改变CLIENT／MOD过滤、`enqueueWork`时序。
- **回归**：`CompatClientEventRegistrationTest`还验证真实`FMLClientSetupEvent`订阅存在，不能通过删订阅掩盖错误。日志 `D:\Temp\latticeui-issue20-client-subscriber-{red,green}.log`；RED／GREEN XML与冻结源码保存在 `/tmp/opencode/latticeui-issue20-client-subscriber-20261026/`。未增加依赖、未修改上游包或本体代码。
- **补充定向核验**：原1次广度＋2轮定向的历史及预算保持不变。因用户给出新真实装载证据，主代理重新评估，仅复用原Spec代理 `ses_e8902cbd9ffe048ozS5XgO4CfB` 对本条修复作补充定向核验，不新增代理或广度扫描。结论：对象注册模式匹配、订阅与时序未丢失、残留／新增阻塞0；主代理接受代码修复。此核验不证明完整KFF客户端启动或setup工作已执行。
- **完整验证**：沿原完整命令实际重跑，17 JUnit／11 required GameTest全通过，退出0；固定全量专服再次核对12个mod身份、localhost随机端口、Done和正常停止。发行jar／POM／common API与public引用审计通过。本体jar未变化，本轮不把旧本体362项结果重计为新执行。
- **最新附属产物**：`build/libs/latticeui_compat-1.0.0.jar`，176,246 bytes；SHA-256 `8d103be2c83a4af43b6011a426d951c213f5ef9dbf1dca810e3c88741677fa5b`。配套本体仍为下节的`f0c2930b…`；runtime artifacts与实际jar匹配。
- **仍待用户执行**：重新启动实际客户端，确认不再出现本次注册异常，再继续原[客户端清单](issue-20-client-checklist.md)。没有把失败启动追认为成功，也不以EventBus回归或专服通过代替GUI／引擎／网络验收。

## 原候选完整验证与产物（d33385d，历史）

- Windows串行命令：`clean build test --rerun runGameTestServer writeCompatRuntimeArtifacts generatePomFileForMavenJavaPublication --offline --no-daemon --console=plain`。JUnit为16 discovered／16 passed／0 failures/errors/skipped，GameTest有完整11项结束及全部required通过标记，实际退出0。
- 固定全量专服用 `runServer -Pcompat_load_check=true --no-configuration-cache --offline --no-daemon --console=plain`：localhost随机端口、12个正确mod身份、Done与正常停止均已核对，实际退出0。不是缺目标矩阵或图形客户端功能证据。
- 同批本体最终为362 JUnit发现／358 passed／4既有symlink skip，139 GameTest全过；独立作者例子原样、无friend且仅依发行jar编译通过。各阶段证据及人工门槛见[合并记录](../../../latticeui-1.21.1/docs/verification/issue-20.md#最终自动化与产物)。
- 附属 `build/libs/latticeui_compat-1.0.0.jar`：176,255 bytes；SHA-256 `3d7f9c0f430c3aec63238045b3f0d98146e6fc50eb8a4aace196aa1fb5e6d573`。
- 配套本体 `build/libs/latticeui-1.0.0.jar`：1,251,600 bytes；SHA-256 `f0c2930b813be66594572779d9889ac762424e966572b21ca1bfa27c0053a275`。runtime artifacts清单与实际jar匹配；正式查询运行支持名单仍为空。

## 范围与证据边界

- 消费本体公共定义、声明设置、客户端内容与宿主命令 Interface，不使用本体 internal、友元或本体私有反射。JEI 固定版本 internal 查询桥仅留在附属。
- 采用01确认的固定开发全量组合；本次不增加缺目标装载矩阵，不把旧启动记录当成功能验证。
- Curios 本片只提供真实聚合显示／允许的渲染状态控制，不交付21动态真实库存、不拦截物品取放、不新增材料源。05仍须完整真实取放、外观缩减与生命周期验证后才能结案。
- 图形客户端、GUI／改键／缩放和双客户端交由用户自主验收；代理不操作客户端或现有存档。

## 已执行

### query 设置

`CompatLayoutTest` 从公开 `LayoutStore`／布局编辑会话观察多实例原始 query 的保存、重开、分享与两布局隔离。

- RED：设置提交断言失败，1 test／1 failed，退出1。`D:\Temp\latticeui-issue20-compat-layout-red.log`。
- GREEN：给 `jeiBrowser` 声明 schema1 的 `SHARED_DISPLAY` 字符串 `query`（最多1024 UTF-16单位）；1 passed、0 failed/errors/skipped，退出0。`D:\Temp\latticeui-issue20-compat-layout-green.log`。
- 分享导入在另一环境的同类背包布局进行，未修改产品的布局种类校验；公共层 query 仍独立。页码、焦点和 runtime 信息不是声明设置。

### Curios 真实目标首条RED

- 独立 `run/gameTestServer` 开发目录已获用户 EULA 授权；fixture／槽类型数据仅在 `src/gameTest`，不进入发行 main。
- 首次运行在测试泛型参数处编译失败；第二次真实服务端启动后，fixture 未声明模组网络通道导致 `curios:sync_data` 拒发。这两次不算行为 RED，不改上游或生产网络检查兜底。
- fixture 改用 NeoForge 官方 GameTest `NetworkRegistry.configureMockConnection` 后，真实 ServerPlayer、原生 `ICuriosItemHandler`／两格 `CurioStacksHandler` 初始化成功。1个 required GameTest 在“the real player's controls are available”断言失败，退出1。`D:\Temp\latticeui-issue20-curios-control-behavior-red.log`。
- 首片最小提供者实现已GREEN：显式设定真实renders后发上游sync，不移动功能／外观物品，Menu／cursor不变；1 required passed、退出0。日志 `D:\Temp\latticeui-issue20-curios-control-green.log`。
- 下一片同尺寸同内容handler替换的真实RED为2 tests／1 required failed，日志 `D:\Temp\latticeui-issue20-curios-replacement-red.log`。弱目标身份修复后，原两条真实Curios测试均GREEN；与定点query设置／浏览输入一起运行，退出0，日志 `D:\Temp\latticeui-issue20-compat-provider-green.log`。
- 原生分页RED为3 tests／1 required failed（`curios-pages-red.log`），失败于“每页48但不截断70个总格数”的断言；实现后 **3 required GameTests全通过**，并验证真实组内index不被分页位置替代。与显示选择测试一起运行退出0，日志 `D:\Temp\latticeui-issue20-curios-pages-module-green.log`。
- 客户端功能／外观显示选择首条也已RED→GREEN：RED为首tick读取展示视图失败（`curios-module-behavior-red.log`）；最小实现后1 JUnit通过，见上述GREEN日志。原生显示Adapter／绘制／公共命令消费仍未完成。第二条公共命令刷新／拒绝不重试测试与有界codec声明仅已准备，尚未运行。

### JEI桥

- `.456` 查询桥／typed helpers 在 query 设置定点测试时实际编译，尚无图形客户端运行证据。
- 固定主源显示 runtime 回调不在所有重启路径保证 player／connection就绪；候选区分 `WaitingForClient` 与真实桥失败，同失败 identity不轮询重试。
- 反射合法性、完整原生查询对照／侧栏隔离、reload／runtime变更、typed renderer／改键及宿主往返仍未验收；独立查询的正式运行支持名单仍为空。

### JEI 浏览首条行为RED

`JeiBrowserModuleTest` 经公开context/input/tick和真实LayoutStore设置端口运行，编译成功后失败于Enter保存原文query断言；1 test／1 failed、退出1，日志 `D:\Temp\latticeui-issue20-jei-browser-behavior-red.log`。最小实现已在上述 `compat-provider-green.log` 中重跑成功，覆盖每实例草稿、tick查询、Enter／普通失焦保存原文。空目录fixture仅验证输入／调度，不是引擎／renderer／原生页证据。

下一条当前pointer／动态动作／host页面作用域测试已取得真实RED：2 tests／1 failed于125行，日志 `D:\Temp\latticeui-issue20-jei-pointer-behavior-red.log`。使用同一固定JEI发行包的typed值作UI fixture，不代表真实注册ingredient、改键或原生GUI证据。最小行为候选待GREEN。

## 验收状态（自动化不替代客户端）

这里保留逐项证据状态，未勾选表示没有该项直接回报，不表示本体20或附属02／03仍未结案。任务完成按用户2026-10-31决定记录，不将该决定改写成每项GUI检查均已执行。

- [x] 真实目标GameTest：Curios read／显式渲染命令、陈旧结构／非法目标／两玩家隔离；不代表真实GUI走查完成。
- [x] 自动化：原生分页／可见性／功能与外观选择，不因有界codec截断整个玩家类型或总格数；游戏内显示仍待验。
- [x] 发行审计／无窗口测试：仅依本体公开API，实例query／页码独立、tick查询、render只读、Enter／普通失焦提交与保存失败提示。
- [ ] 用户运行固定`.456`，对比模块A／B／原侧栏的原始query、typed顺序、空结果与高级语法；侧栏文本／页码／焦点不被模块改写。
- [ ] 用户验证实际非物品ingredient、移动／resize后的tooltip与点击、键盘／适用鼠标改键、文本焦点与编辑隔离。
- [ ] 用户验证两宿主的原生配方／用途页打开、返回后新宿主资格，以及菜单关闭／死亡／断连后拒绝旧parent。
- [x] 一次实现广度复审＋两轮原代理定向核验、最终完整自动化、实际发行包隔离与固定全量专服启动；均非客户端运行支持声明。
