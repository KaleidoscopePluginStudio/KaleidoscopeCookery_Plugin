# 原版茶盘与附属联动

新增逻辑位于 `ict.minesunshineone.cookery.teacup`，工厂沿用 `plugin/BlockBehaviors`、`plugin/ItemBehaviors` 注册；茶壶沿用现有 `TeapotItemBehavior` 和份数数据。没有第四个运行时插件。

- `TeaTrayRules`：杯数、茶数、容量和取杯守恒。
- `TeaTrayBehavior`：CE 方块交互、保护检查、添杯/取杯/倒茶。
- `TeaTrayItemBehavior`：满茶杯潜行放置、空杯普通放置、取消回滚和单物品单杯限制。
- `TeaTrayShapes`：CE 加载/重载时绑定原版薄形状，停用还原。

资源由同级 `kaleidoscopecookery_plugin_ce_pack` 的 `source_teacups.yml`、`source_teacup_models.yml`、两个已有茶物品配置及配套模型贴图提供。附属茶盘配置随 ChineseFood/End 的 CE 内容包提供；通用空杯盘由厨房资源包提供，必须一起更新。原有混放茶托继续使用自己的物品存储逻辑。

四杯是普通容量，末影龙茶为六杯。取走六杯盘最后一份茶时，留下四只空杯并返还多出的空杯，避免原 Mod 超出空杯方块属性上限。原版茶盘在创造模式下添杯和倒茶也消耗物品/份数，现有混放茶托保持原有创造规则。

执行只发生在交互、放置和 CE 加载事件；每个茶盘不创建计时器，也不扫描周围家具。显示交给 CE 的单个模型渲染器。Folia 交互先检查玩家与目标位置的区域所有权，保护回调后重新检查持物与方块状态。

当前整套隔离验证资源需要 `CraftEngine/config.yml` 中 `block.serverside-blocks: 3000` 并冷启动；2000 槽位不足。仅增加现有值，不缩减已使用的槽位；新增其他包时重新核对容量。

普通客户端使用 barrier 载体，碰撞/选框与服务端薄形状仍有差异；外观、真实网络点击路由、跨区/存档、满背包和多人负载还需验收。原客户端常驻烹饪粒子未移植，倒茶粒子使用原版 CLOUD 近似。
