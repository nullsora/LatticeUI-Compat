# 02: JEI 独立完整查询桥与版本探针

Status: ready-for-agent
Completion: completed
Completed: 2026-10-31
Blocked by: 01

**What to build:** 对有效 JEI 引擎建立不改侧栏 query 的窄查询 Adapter，验证实际发行版本而非先复制搜索实现。

依据：[规格](../spec.md)。联动[本体 20](../../../../latticeui-1.21.1/.scratch/latticeui-core/issues/20-extension-display-actions.md)，测试 J1／V1。

- [ ] 验证真实 runtime／wrapper 形状和合法访问手段；不能仅凭字段签名相同声明运行兼容。
- [ ] 跟随各版原生规范化、dirty 刷新、可见性／排序和有效后端，不临时 set 全局文本或替换原 filter。
- [ ] 查询流在有效客户端状态下物化，不跨 tick／线程保留惰性结果；多 query 共享索引而非复制引擎。
- [ ] 数据、类型隐藏、语言／资源／配置变更后结果更新，runtime 失效后清理绑定和缓存。
- [ ] 原生 query、分页／焦点与正常行为没有被额外查询擅自重置；区分允许的缓存刷新和不允许的 UI 状态改变。
- [ ] 按实际支持的发行组合做原生结果对照；没有运行的版本不入白名单，填充按钮能力也单列检查。
- [ ] 替换型 runtime、桥失败和不支持版本安全停用额外能力，不崩溃、不每帧重试、不破坏原侧栏。
- [ ] 不达标报告并重新讨论，不偷偷降成共享／基础搜索；记录成本而不估造复用比例或工期。

本票可独立探针，但模块消费 20 候选 Interface；不以 20 completed 作为启动前置。

## Comments

### 2026-10-31：随本体20按用户决定结案

用户明确接受本体20及对应附属交付并授权结案。本票按该决定完成，Status保留原triage分类；查询桥、失败停用与消费者证据见[统一验证记录](../../../../latticeui-1.21.1/docs/verification/issue-20.md)及[附属阶段记录](../../../docs/verification/issue-20-display-actions.md)。原验收定义保留，未逐项回报的客户端对照不补填为已执行，不将候选版本扩大为任意版本／平台白名单。

翻页条受阻后的JEI共用重排性能问题独立交用户在JEI上游修复并提PR，本轮不把它写成已修复查询引擎。附属03同批结案，完整Curios05及其他集成票不随之完成。
