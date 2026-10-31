# 03: 多实例 JEI 浏览模块

Status: ready-for-agent
Completion: completed
Completed: 2026-10-31
Blocked by: 02

**What to build:** 通过本体公开绘制／输入／设置接入可调大小的浏览模块，保留原生侧栏。

依据：[规格](../spec.md)。联动[本体 20](../../../../latticeui-1.21.1/.scratch/latticeui-core/issues/20-extension-display-actions.md)，测试 L1／J1／J2。

- [ ] 两布局注册、摆放、调整允许尺寸、隐藏／恢复、保存和分享符合声明设置；多实例 query／页码／输入状态互不串用。
- [ ] 获取 typed 可见目录，不把非物品强转 ItemStack、不把图标当库存 Slot 或玩家拥有数量。
- [ ] 网格／裁剪／命中、分页／滚动在空结果和 resize 后有效；renderer 异常不伪造物品操作。
- [ ] tooltip、改键后的配方／用途查询、文本焦点和原 GUI 输入消费正确，R/U 不误触搜索输入。
- [ ] 原生配方页返回时有真实有效宿主或按契约重新授权；不凭 parent Screen 引用延长已结束访问。
- [ ] 使用 02 的完整独立查询桥，失败清楚停用额外模块，原侧栏和其文本保留。
- [ ] 经布局编辑会话验证状态与持久化，用户走查真实绘制／焦点；不加入作弊、书签或 ghost 功能。

与 20 候选接口共同开发，本票真实证据是 20 门槛，不先等待 20 结案。

## Comments

### 2026-10-31：随本体20按用户决定结案

用户明确要求标记本体20与对应附属任务完成。本票多实例浏览、设置／尺寸变体、共同布局与输入、焦点／跨tick导航／取消修复及公开extra-areas接入按该决定结案；证据归并于[统一验证记录](../../../../latticeui-1.21.1/docs/verification/issue-20.md)。Status保留原triage分类。未逐项回报的客户端步骤继续保留在[回归清单](../../../docs/verification/issue-20-client-checklist.md)，不补写执行记录或扩大支持声明。

用户已确认左右翻页条受阻均会卡顿、避开时不卡；这是JEI共用RECTANGULAR重排慢路径，另交用户在上游处理，不改成隐藏控制模块或关闭侧栏的产品行为，也不声称本轮修复该性能问题。完整Curios05、本体21／22和额外版本矩阵保持独立。
