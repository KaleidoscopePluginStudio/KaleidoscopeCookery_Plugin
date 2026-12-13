# 石磨单批与四格出料（CE-36 后续）

原版快照 `KaleidoscopeCookerySource`：`MillstoneBlockEntity.onPutItem` 在产物仓或活动输入占用时拒绝，从单一来源最多拆八件；同批每件独立结算随机产物。产物用四格 `ItemStackHandler` 先尝试同物同组件合栈，仓满时忽略余量。在世界 `gameTime % 20 == 9` **先**清空已有产物仓，朝方块正面相邻格中心（地面高度）投出，初速度为零，有默认拾取延迟，再推进研磨。因此在相位 `9` 刚完成的批次，必须等下一个 `9` 才落料。原版拆除也处理仓内产物。参考 `blockentity/kitchen/MillstoneBlockEntity.java`、`block/kitchen/MillstoneBlock.java`。

## CE 事务边界

- 一次主手交互或驴骡箱单槽最多投八件，不能混入下一批；不改变逐配方 `rotations`、概率或已有原料的冻结计划。旧档仍按逐槽读，可完成旧存量但不会混进新料。
- 研磨完成事件仍可改产物；取消时实际行为保持原料挂起可取回（CE 特有保全），不是抛出产物，也不是把取消的配方反复重试。正常研磨期间空手不取回。
- 四个产物格按带数据版本的 CE 物品 NBT 持久化，旧档没有新增字段时为空。缓冲只展示第一组（最多八个模型），真实可拾取实体在释放相位后才出现。
- 落料附近区块未加载或跨 Folia 区域时保留仓内物品，等后续同相位；不加载新区块、也不把掉落移动到不同的磨心位置。剪断绳的抛出仍走独立旧路线。
- 不代签原 Mod 的 Forge/Create 投料 capability，也不以服务端仓状态代签真人推磨与视觉。默认四圈的自定义方块回退未全局变更；外部附属配方如需自定义圈数，可在对应精确配方中显式配置 `rotations`。

## 验证

```sh
./gradlew :plugin:millstoneOutputContract :plugin:millstoneRecipeMenuContract :plugin:shadowJar -PserverDir=/path/to/initialized-26.3-server
```

无头合约覆盖四格同组件合栈、不同组件分格、物品本身堆叠上限、四格溢出、快照恢复、相位与逐槽释放无重复。冷装回归要独立记录服务端实物：`359°` 无缓冲／无掉落、`360°` 有仓／无掉落、新投料不扣手、非相位不出、相位 `9` 正面只出一次，取料完成后才接受第二批；另留一次存档重开读回和真人推磨／拾取。不用旧版立即出料验收替代这轮。
