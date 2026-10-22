# 11: 外部保护范围与四目标真实共存

Status: ready-for-agent
Blocked by: 03, 05, 07, 08, 10; ../../../../latticeui-1.21.1/.scratch/latticeui-core/issues/21-extension-inventory-lifecycle.md

**What to build:** 通过公开范围 Interface 协调原 GUI、原 JEI、外部模块及控件，验证两布局的组合输入／库存行为。

依据：[规格](../spec.md)。共同开发[本体 22](../../../../latticeui-1.21.1/.scratch/latticeui-core/issues/22-extension-regions-complete-example.md)候选，测试 P1／J2／M1。

- [ ] 原界面主体、原版扩展、外伸管理区和模块范围随显隐／移动／缩放更新撤除，坐标和输入归属一致。
- [ ] 原 JEI 侧栏与多个浏览模块、Curios 聚合区、SB 库存／升级管理、BD 多存储＋单合成共同显示／操作。
- [ ] 布局稳定、无互相避让抖动；冲突只影响运行时展示，不改保存位置，收起结束访问、不保留隐形供料源。
- [ ] tooltip／滚轮／文本焦点／改键／捕获及唯一 cursor 不重复消费，不使用旧区域，不抢原生“＋”。
- [ ] 配方页往返、原配方书开关、窗口／GUI 缩放和宿主切换均有真实走查；特殊宿主无法证明安全时明确拒绝，不承诺任意自绘 GUI。
- [ ] 不恢复已撤销的旧 17 清单要求；保持模块自身避让、管理入口可达和来源失效规则。
- [ ] 专服／双玩家、失效／重连与可选依赖缺失组合有新证据；真实客户端由用户操作。

本票不等 22 completed 才接入范围接口，真实证据与本体 22 同批收口。
