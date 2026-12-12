# 06: 精妙背包真实库存与来源生命周期

Status: ready-for-human
Completion: completed
Completed: 2026-12-13
Blocked by: 05

**What to build:** 接入普通精妙背包的真实库存、动态容量／限额、携带来源及必要升级副作用。

依据：[规格](../spec.md)。联动[本体 21](../../../../latticeui-1.21.1/.scratch/latticeui-core/issues/21-extension-inventory-lifecycle.md)，测试 S1／S2／M1。

- [ ] 支持真实合法的主栏／快捷栏／Curios 功能槽／副手／胸槽来源；拒绝外观、嵌套、方块、他人和链接式端点。
- [ ] 真实 wrapper／持久内容与访问资格分开，来源移动前结束访问而非锁物品，不按旧槽或 UUID 缓存延续失效授权。
- [ ] 同步真实槽数、占列、阻塞槽和实际限额，不套用本体固定 27 格模型或复制库存数组。
- [ ] 选用符合手动 GUI 语义的真实视图，保留保存／slot-change／取出与放入规则，不把 I/O 过滤和物理 GUI 语义混用。
- [ ] 大堆叠拿取／拆分／拖放／交换／Shift 与 cursor 处理正确，容量变化不截断物品。
- [ ] 代表性过滤／记忆、压缩／GUI 销毁及 tick 升级验证；不重复 tick，不把普通 handler 可调用当全效果保证。
- [ ] handler／升级外部刷新、同库存别名和关闭后重开不会旧写覆盖；具备可供 10 使用的有效普通库存来源契约。
- [ ] 两布局真实槽操作、权限和多人隔离通过新证据，不把 07 升级安装管理提前记为已完成。

## Comments

### 2026-12-12：库存与来源开发验收

- 已按授权先接入 Curios 功能槽。[05](05-curios-dynamic-inventory.md) 的 Curios 9.5.1 外观槽缩减丢物仍单独阻塞结案；没有放开外观来源。依赖保留。
- `SophisticatedBackpackGameTests` 覆盖主栏／快捷栏／副手／胸槽／Curios 功能槽、移走放回与同 tick 停用、跨玩家同库互斥、真实登录恢复、不同容量、两种真实 Menu 下的大堆叠拆分／拖放／交换／Shift、记忆规则、GUI 销毁及上游 tick 压缩。原生别名跨占列保存的回归见 [三票复审与验证](14-backpack-scrollable-tabs.md#三票复审与验证)。
- 待用户在两种布局复验真实鼠标操作、来源移动和重连，双客户端核对授权及最终物品数。专服模拟玩家不代替这项验收。

### 2026-12-13：用户确认结案

[05](05-curios-dynamic-inventory.md) 已按上游限制结案。依据上述库存及来源生命周期回归、[三票复审与验证](14-backpack-scrollable-tabs.md#三票复审与验证)和用户确认，06 结案。双客户端逐项走查没有单独记录，按用户决定不再作为结案前置。
