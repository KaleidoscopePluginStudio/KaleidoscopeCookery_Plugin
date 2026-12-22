# 厨房 · 服主配置字段表

[返回首页](../README.md) · [默认 config.yml](../plugin/src/main/resources/config.yml) · [CE 内容、配方、权限与开发手册](CONFIGURATION_GUIDE.md) · [开发者 API 手册](DEVELOPER_API.md)

编辑 **`plugins/KaleidoscopeCookeryPlugin/config.yml`**。表中点号表示 YAML 层级，例如 `features.food-effects` 是 `features:` 下的 `food-effects:`，不是带点号的键。布尔值写 `true` 或 `false`，不要加引号。20 tick 约为 1 秒。

这份说明对应共享库 **API 14** 的 `26.12.20` 同版本更新。首次升级请停服备份，配套更换核心和所用附属，完整重启。旧版同名文件不保证包含种植配置。日常修改执行 `/ce reload all` 并等待工作流完成；表中注明重启的设置除外。旧配置不会自动补齐所有新键；缺项可对照上方默认文件手动合并。

**只想调产量？** 请改厨房目录的 [crops.yml](#planting)，不是本模块的 CE 模型或配方文件。

## config.yml 逐项说明

### 玩法开关

| 字段路径 | 出厂值 | 类型或范围 | 作用与限制 |
|---|---|---|---|
| `features.custom-enchantments` | `true` | 布尔 | 全系列自定义附魔总开关。关闭后停用森罗附魔效果和内置获取途径，保留注册 ID、已有装备和附魔书，不影响原版附魔。需完整重启。 |
| `features.millstone-animal-pulling` | `true` | 布尔 | 动物拉磨总开关。关闭后释放已绑定动物、退还托管拴绳，仍可手推。 |
| `features.millstone-auto-attach` | `true` | 布尔 | 允许靠近磨盘的动物自动接杆；关闭后仍可用拴绳手动绑定。 |
| `features.millstone-auto-feed` | `true` | 布尔 | 拉磨时从驴骡箱子或磨盘上方的掉落物自动取料。 |
| `features.millstone-spawn-eggs` | `true` | 布尔 | 允许在石磨上用刷怪蛋直接绑定动物。 |
| `features.millstone-force-leash` | `true` | 布尔 | 允许按物种档案强制拴住原版不可拴的生物。 |
| `features.baozi-throwing` | `true` | 布尔 | 潜行右键投掷包子，不影响普通食用。 |
| `features.food-effects` | `true` | 布尔 | 厨房食用与摆盘的效果、魔法伤害和清除负面效果；不关闭营养、额外掉落及容器返还。 |
| `features.straw-hat-drops` | `true` | 布尔 | 戴草帽打草时额外获得厨房种子。 |
| `features.appliance-particles` | `true` | 布尔 | 炉灶、汤锅、蒸笼、茶壶与石磨的持续粒子；声音、动画和加工不变。 |
| `features.furniture-seating` | `true` | 布尔 | 厨房椅凳、长凳和垃圾桶藏身入口；不强制踢出已入座的玩家。 |
| `features.village-kitchen-worldgen` | `true` | 布尔 | 仅对已配置原生村庄厨房的 26.3 服生效。控制新增结构，需完整重启；不会自动安装或删除结构。 |

### `rendering`

| 字段路径 | 出厂值 | 类型或范围 | 作用与限制 |
|---|---|---|---|
| `rendering.steamer-terrain` | `false` | 布尔 | 蒸笼改用区块渲染，需额外预留 30 个原版外观状态。只影响显示，不改蒸制。 |
| `rendering.profile` | `balanced` | 枚举 | `balanced` 预留余量；`terrain` 尽量使用可用槽；`compact` 保持展示方案，忽略分组。容量不足会回退。 |
| `rendering.crops.farmland` | `auto` | auto / 布尔 | 田地作物的区块模型；自动模式按版本与剩余容量选择。 |
| `rendering.crops.rice` | `auto` | auto / 布尔 | 水稻三段统一切换，不改水体或生长。 |
| `rendering.crops.tea-tree` | `auto` | auto / 布尔 | 茶树外观方案，不改采叶量。 |
| `rendering.crops.fruit-vines` | `auto` | auto / 布尔 | 果藤头部和藤身的显示方式。 |
| `rendering.crops.trellis` | `auto` | auto / 布尔 | 干藤架自动在 26.1+ 尝试地形模型；湿藤架保留展示。 |
| `rendering.reserve` | `{}` | 映射 | 按载体池额外预留的槽数，如 `{tripwire: 8}`。非负整数，不能增加实际容量。 |

### 基础设置与名单

| 字段路径 | 出厂值 | 类型或范围 | 作用与限制 |
|---|---|---|---|
| `language` | `auto` | 语言码 | `auto` 跟随玩家；可固定 `zh_cn`、`zh_tw`、`en_us`。只控制已接入的文字，不改原版客户端语言。 |

### `console`

| 字段路径 | 出厂值 | 类型或范围 | 作用与限制 |
|---|---|---|---|
| `console.language` | `zh_cn` | 语言码 | 控制台消息语言，支持范围见下文；不会覆盖玩家手动选择。 |

### `advancements`

| 字段路径 | 出厂值 | 类型或范围 | 作用与限制 |
|---|---|---|---|
| `advancements.enabled` | `true` | 布尔 | 在存在兼容的 UltimateAdvancementAPI 时启用成就树；不安装不影响制作。 |
| `advancements.disabled` | `[]` | 字符串列表 | 隐藏指定成就节点，如 `[dangerous_chef]`。填节点名，不填显示名。 |

### `recipe_menu`

| 字段路径 | 出厂值 | 类型或范围 | 作用与限制 |
|---|---|---|---|
| `recipe_menu.buttons` | `{}` | 映射 | 按钮名 → 原版或 CE 物品 ID，单项未写时保留默认图标。 |
| `recipe_menu.appliances` | `{}` | 映射 | 每个厨具可分别设 `icon`（物品 ID）和 `name`（显示名）。 |
| `recipe_menu.titles` | `{}` | 映射 | 界面名 → MiniMessage 标题。仅覆盖所写界面，优先级低于 API。 |

### 统计与版本提示

| 字段路径 | 出厂值 | 类型或范围 | 作用与限制 |
|---|---|---|---|
| `metrics.enabled` | `true` | 布尔 | 是否在启用插件时启动 bStats 匿名统计。改后重启。 |
| `update-checker.enabled` | `true` | 布尔 | 整个套件的版本检查总开关。只查询和提示，不下载或安装。改后重启。 |
| `update-checker.notify-op` | `true` | 布尔 | 整个套件的管理员更新通知总开关（面向 OP 或拥有 `kaleidoscope.update.notify` 权限的玩家）；不影响控制台提示。改后重启。 |

### `satiated-shield`

| 字段路径 | 出厂值 | 类型或范围 | 作用与限制 |
|---|---|---|---|
| `satiated-shield.enabled` | `true` | 布尔 | 是否启用饱食护盾结算；不直接赋予该状态。 |
| `satiated-shield.absorb-excess` | `true` | 布尔 | 开启时允许吸收超出食物容量的部分；关闭则把超出容量的部分计回伤害。 |
| `satiated-shield.disable-when-hungry` | `true` | 布尔 | 具有饥饿状态时暂停护盾，独立于食物值门槛。 |
| `satiated-shield.min-food` | `4` | 整数 1～20 | 生效所需最低食物值，等于门槛也能生效。 |
| `satiated-shield.exhaustion-per-damage` | `2.0` | 数值 0～40 | 每抵消 1 点伤害增加的消耗度，不是直接扣的饥饿格数。 |
| `satiated-shield.reduction-percent` | `1.0` | 数值 0～1 | 减免比例；0.5 表示一半，1 表示全部，不要填 50 或 100。 |
| `satiated-shield.max-reduction` | `64.0` | 数值 0～2147483647 | 单次最多减免的伤害点数。 |
| `satiated-shield.min-damage` | `0.0` | 数值 0～2147483647 | 原伤害高于此值时，减免后至少保留的伤害；不会把小伤害补到这个值。 |
| `satiated-shield.weakness-multiplier` | `2.0` | 数值 1～2147483647 | 虚弱时增加消耗，并在不吸收超额时降低可抵消容量。 |

### `effect-stacking`

| 字段路径 | 出厂值 | 类型或范围 | 作用与限制 |
|---|---|---|---|
| `effect-stacking.multiply-reductions` | `false` | 布尔 | 多个已接入百分比减伤同时命中时是否连乘；`false` 仅取减伤最强一项，`true` 各自连乘。 |

活力只免除疾跑及疾跑跳跃产生的消耗，不会清空已有消耗或抵消饱腹代偿、自然回血等消耗。饱腹代偿按实际抵消的伤害增加消耗度，保留小数，由原版累计后优先消耗饱和度，因此受伤时饥饿条不一定立刻下降。关闭 `absorb-excess` 时，单次可用额度按当前食物值 × 4 计算，虚弱倍率计入每点抵伤的成本。

`/minecraft:effect clear <目标>` 会同时清除原版及本系列插件的自定义状态；指定单个原版效果时不会清除其他状态。牛奶仍遵守各效果的可治愈规则。

只想清除森罗状态时用 `/kc effect clear 玩家名`。例如 `/kc effect give Steve kaleidoscopecookery:warmth 60 2` 施加 60 秒温暖 II，`/kc effect clear Steve kaleidoscopecookery:warmth` 只清除温暖。用 Tab 补全本服已注册的效果 ID。瞬时效果只触发一次，不出现在持续状态列表中。

## 自定义附魔

在厨房主配置 `features:` 下设置 `custom-enchantments: false`，配套更新所有已安装模块后完整重启。关闭后不再向原版附魔台、随机战利品和村民交易池追加森罗附魔，厨房刀具与镰刀不再获得额外附魔加成。已生成的物品和交易不回收，管理员指令或外部数据包仍可写入附魔 ID。重新开启后已有装备能再次生效。

只关某一项时，保留总开关为 `true`，修改 `plugins/KaleidoscopeCookeryPlugin/enchantments.yml`。每个完整 ID 独占一行，**没有 `features:` 外层**。例如只禁用快刀手、保留清扫：

```yaml
kaleidoscope_cookery:quick_knife: false
kaleidoscope_cookery:sweep: true
```

- 首次启动按已安装的森罗数据包生成，后续只追加缺少的 ID，保留原值与注释。所有开关默认开启；总开关关闭时，单项 `true` 不能强制开启。改动后请完整重启。
- 快刀手的附魔台与铁砧共用 `kaleidoscopecookery:enchantable/kitchen_knives` 物品标签。自定义菜刀可在自己的 `item_tags` 下向该标签追加 `craftengine:命名空间:物品ID`。切菜资格由 `kaleidoscopecookery:kitchen_knife` 等规则单独决定，不会因共用原版剑材质而获得附魔资格。
- 快刀手影响手动和发射器切菜；清扫影响范围与额外磨损。关闭其中之一不会移除同一附魔池内的另一项。
- 附魔值须为布尔值，不要加引号。非法值会记录警告并停用对应项；无法解析整个文件时本次启动停用自定义附魔，保留注册 ID 及原文件。修正后重启。

旧版 Paper 若使用手动安装的世界数据包，插件不会覆盖已有文件。请停服备份，对照插件 `.generated` 中新生成的对应数据包手动更新后再启动，以同步获取池。

## 命令与权限速查

| 命令 / 权限节点 | 默认归属 | 说明 |
|---|---|---|
| `/kcrecipe [edit\|craft [module]]`（别名 `/kcfood`） | OP | 打开总食谱中心、GUI 配方编辑器（`edit`）或工作台合成图鉴（`craft`）。 |
| `/kcguide [module]`（别名 `/kguide`、`/kccraft`） | OP | 直接打开指定模块或汇总的工作台合成图鉴（`CraftCatalog`）。 |
| `/kc effect list <玩家>` | OP | 列出当前森罗效果的完整 ID、有效等级和剩余秒数。 |
| `/kc effect give <玩家> <效果ID> <秒数> <等级>` | OP | 使用在线玩家名与完整效果 ID；秒数 1–1000000，等级 1–256（1 是 I 级）。沿用效果开关、免疫、叠加和时长限制。 |
| `/kc effect clear <玩家> [效果ID]` | OP | 清除指定森罗效果及隐藏层；省略 ID 清除全部森罗效果，保留原版药水。 |
| `kaleidoscopecookery.admin.effect` | OP | 管理在线玩家的森罗效果，独立于联动诊断权限。 |
| `/kc integrations` | OP | 只读诊断已接入附属模块、工坊注册数量、作物状态与缺失配方。 |
| `kaleidoscopecookery.recipe.browse` | OP | 允许浏览厨房食谱与合成图鉴（各附属独立浏览权限为 `<附属命名空间>.recipe.browse`）。 |
| `kaleidoscopecookery.recipe.browse.all` | OP | 允许浏览已安装的全部模块食谱与合成图鉴。 |
| `kaleidoscopecookery.recipe.edit` | OP | 允许使用 `/kcrecipe edit` 在游戏内可视化增删改查食谱并落盘。 |
| `kaleidoscopecookery.admin.integrations` | OP | 允许执行 `/kc integrations` 查看联动诊断摘要。 |
| `kaleidoscopecookery.antigrief.bypass` | 无（需显式授予） | 绕过厨具、餐桌、摆盘、镰刀等交互的 AntiGriefLib 领地保护检查。 |
| `kaleidoscope.update.notify` | OP | 登录时接收套件版本更新提醒（需 `update-checker.notify-op: true`）。 |

## 菜单、语言和渲染

- `language` 作用于共享菜单、通用命令及已接入的界面。`lang/zh_cn.yml`、`lang/zh_tw.yml`、`lang/en_us.yml` 首次导出后可覆盖；保留 `{0}`、`{1}` 等占位符及多行列表。先查对应语言的磁盘词条，再查内置词条；香港繁中可回退繁中，其他英语地区回退美式英语，最终回退简中和键名。CE 物品名与客户端资源翻译仍归各资源包。
- `console.language` 支持 `zh_cn`、`zh_tw`、`zh_hk`、`lzh`、`en_us`、`es_es`、`ja_jp`、`ko_kr`、`fr_fr`、`ru_ru`、`it_it`、`de_de`。厨房原控制台表有 12 种；共享库内置三种，缺项按上述路径回退。
- `rendering.*` 都是启动期设置。修改前备份，检查容量，重启并重新生成、下发资源包。`rendering.reserve` 可用池：`tripwire`、`sapling`、`sugar_cane`、`kelp`、`twisting_vines`、`weeping_vines`、`non_tintable_leaves`。不要删除真实方块 ID 缓存。
- `recipe_menu` 优先级为 API 自定义 > 配置 > 内置。`list_browse` 和 `detail_accurate` 默认跟随查看者；固定模板会替代自动翻译。标题中 `<appliance>` 是厨具名，`<count>` 是条目数，`<recipe>` 是成品名，按界面可用值填写。

| 分组 | 可用子键 |
|---|---|
| `recipe_menu.buttons` | `filler` 边框、`invalid` 无效物品、`back` 返回、`previous_page` / `next_page` 翻页、`create` / `save` / `delete` / `add` 编辑操作、`count` 数量、`mode` 模式、`rotation` 圈数、`liquid` 液体、`carrier_none` 空手盛出、`equivalent_foods` 等效食材、`seasonings` 调味品、`quality_hint` 品质提示 |
| `recipe_menu.appliances` | `pot` 炒锅、`stockpot` 高汤锅、`steamer` 蒸笼、`shawarma` 沙威玛烤架、`millstone` 石磨、`chopping_board` 砧板、`teapot` 茶壶；每项均支持 `icon` / `name` |
| `recipe_menu.titles` | `home_browse` / `home_edit` 主页、`list_browse` / `list_edit` 列表、`create_pick_type` 类型选择、`detail_accurate` / `detail_flex` / `detail_chopping` / `detail_teapot` 四种详情、`soup_base` 汤底表、`food_group` 食材分组 |

```yaml
recipe_menu:
  buttons:
    back: minecraft:arrow
  appliances:
    pot: {icon: minecraft:cauldron, name: 铁锅}
  titles:
    list_browse: "<gold><appliance></gold> · <count> 道"
```

## 全局 `gameplay.yml`

[默认文件](../plugin/src/main/resources/gameplay.yml)与逐件表的格式不同。以下路径都相对本文件，列表默认为 `[]`。仅影响已接入的规则。

| 字段 | 默认 / 范围 | 作用 |
|---|---|---|
| `items` | 列表 | 每行以 `id` 指定物品，并至少写一个下文逐件表中的七项布尔开关。同一个 ID 只能出现一次。 |
| `crafting.enabled` | `true` | 总制作开关，涉及接入的合成、设备、酿造。 |
| `crafting.disabled-recipes` | 配方 ID 列表 | 禁用指定路线。 |
| `crafting.disabled-results` | 物品 ID 列表 | 禁用产出该物品的制作路线。 |
| `effects.enabled` | `true` | 插件食物效果总开关，不影响原生组件。 |
| `effects.disabled-items` | 食品 ID 列表 | 按食品去掉表内效果。 |
| `effects.disabled-effects` | 效果 ID 列表 | 按状态在全部接入表中屏蔽。 |
| `effects.duration-multiplier` | `1.0`，0～100 | 调整有限时长。 |
| `effects.probability-multiplier` | `1.0`，0～100 | 缩放概率，最终不超过 100%。 |
| `effects.amplifier-offset` | `0`，整数 −255～255 | 在等级上加减，按有效等级范围限制。 |
| `effects.overrides` | 列表 | 比模块效果表多一个必填的 `item`；其余为 `effect`、`quality`、`duration-ticks`、`amplifier`、`probability`。显式指定的字段不再使用全局倍率或偏移。 |

```yaml
effects:
  overrides:
    - item: kaleidoscopecookery:caterpillar
      effect: minecraft:nausea
      duration-ticks: 100
      amplifier: 0
      probability: 0.25
```

只改上面这一条时，把列表合并到已有 `effects.overrides`。保留其余字段，不能重复添加第二个 `effects:`。

## 逐件调整：三个自动生成的文件

首次加载 CraftEngine 后在本插件目录生成。顶层直接写完整 ID，不要加 `items:`、`recipes:` 或 `effects:`。改完执行 `/ce reload all`。新条目会补齐，原有值、注释和退役 ID 保留；本地存在旧结构 `recipes.yml` 时，开关表改用 `recipe-switches.yml`。不要重复声明同名键。

| 文件 / 字段 | 默认 | 改动范围 |
|---|---|---|
| `items.yml` → `enabled` | `true` | 单件总开关。关闭会限制制作、主动使用及表内效果，不清理库存、不注销物品。 |
| `craftable` | `true` | 是否允许新制作该产物，不改变管理员发放、既有库存或取回已完成的产物。 |
| `usable` | `true` | 右键使用的上级开关，关闭时也禁止食用、放置及已接入的主动能力。 |
| `consumable` | `true` | 只开关食用或饮用。 |
| `placeable` | `true` | 只开关放置方块、家具和已接入的摆盘。 |
| `food-effects` | `true` | 控制插件发放的食物效果，不移除基础营养、容器返还或原版物品组件。 |
| `special-effects` | `true` | 已接入的额外能力；没有此能力的物品不会因此新增能力。 |
| `recipes.yml` → `<配方ID>` | `true` | 布尔值。`false` 仅禁一条制作路线，不是禁整个产物。 |
| `effects.yml` → `<物品ID>` | `[]` | 效果覆盖列表；空列表沿用原表，并非禁用。 |

`effects.yml` 的每行覆盖写在目标物品下面：`effect` 是必填的已有状态 ID；`quality` 可选，仅分档表使用 1～6。`duration-ticks`（1～20000000）、`amplifier`（0～255，0 为 I 级）、`probability`（0～1）至少填一个。这里**不写** `item`。同一物品、效果和档位不要重复；精确档整条优先于无档项。修改已有表项不会新增状态机制。

```yaml
# items.yml：只禁制作，保留已有物品的使用；保留同 ID 下其他现有字段。
kaleidoscopecookery:tomato:
  craftable: false
```

出现禁令时，模块、物品和全局中任一处的禁止都会生效，其他位置的 `true` 不能绕过。全局规则位于 `plugins/KaleidoscopeCookeryPlugin/gameplay.yml`，同一目标同一档位的全局效果覆盖优先。文件校验失败时保留该文件上次有效的规则，首次无历史时用默认值。

<a id="planting"></a>

## 种植与采收：厨房目录的 crops.yml

全服共用 `plugins/KaleidoscopeCookeryPlugin/crops.yml`。下表是本模块自动补齐的**方块 ID**。只需把已有行的 `{}` 替换为对应设置；不必复制整份默认值。详见[所有字段、计算顺序与数值范围](CROPS.md)。

| 作物 | `crops` 下的键 | 成品 | 独立种子或返还物 | 可重置阶段 |
|---|---|---|---|---|
| 番茄 | `kaleidoscopecookery:tomato_crop` | `kaleidoscopecookery:tomato` | `kaleidoscopecookery:tomato_seed` | 0～6 |
| 生菜 | `kaleidoscopecookery:lettuce_crop` | `kaleidoscopecookery:lettuce` | `kaleidoscopecookery:lettuce_seed` | 0～6 |
| 辣椒 | `kaleidoscopecookery:chili_crop` | `kaleidoscopecookery:red_chili`、`kaleidoscopecookery:green_chili` | `kaleidoscopecookery:chili_seed` | 0～6 |
| 水稻 | `kaleidoscopecookery:rice_crop` | `kaleidoscopecookery:rice_panicle` | `kaleidoscopecookery:wild_rice` | 0～6 |
| 茶树 | `kaleidoscopecookery:tea_tree` | `kaleidoscopecookery:fresh_tea_leaves` | `kaleidoscopecookery:tea_seed` | 0～4 |

水稻普通右键默认只有 1 个稻穗、无种子，整株回到 5/7；镰刀按根部破坏表结算一次，回到 0/7。番茄和辣椒手采默认回到 5/7，茶树回到 3/5。生菜默认不接受手采；仅在该 ID 下显式设 `right-click-harvest: true` 可启用。

`defaults` 提供全局初值，单个 ID 逐字段覆盖。`growth-multiplier` 控制自然生长；`yield-multiplier`、`seed-multiplier` 分别控制成品与独立种子。`right-click`、`break`、`sickle` 可再分途径乘一次，默认倍率均为 1。小数部分按概率补 1；将数量调为 0 仍会完成采收。要阻止采收，请关 `right-click-harvest` 或 `sickle-harvest`。

例如，只让水稻自然生长速度降为 80%，不改变单次收获量：

```yaml
crops:
  kaleidoscopecookery:rice_crop:
    growth-multiplier: 0.8
```

## 修改原料、配方和资源

CE 内容目录：`plugins/CraftEngine/resources/kaleidoscopecookery/configuration/`。配方在 `recipe/`，作物在 `crop/`。厨房效果表另在 `plugins/CraftEngine/resources/kaleidoscopecookery_effects/configuration/food/source_effects.yml`。

原料、产物和耗时改对应 CE 原表；只禁路线改 `recipes.yml`。先备份，保留 `$$` 版本条件。升级留下 `.new` 时应手动合并，尤其是作物行为和掉落池；修改模型、字体或语言资源还需重新生成并下发资源包。注册和数据包变更按开发手册冷启动。重载后查看控制台并使用新物品、新批次或新植株验收。

## 百分比减伤叠加（config.yml）

`effect-stacking.multiply-reductions` 默认 `false`：同一击有多个已接入的百分比减伤时，只应用其中减伤最强的一项。只比较本次伤害实际适用的效果，保留各自的其他能力、伤害加成及吸收值结算。不改原版护甲、抗性或第三方插件的减伤。设为 `true` 可恢复各自连乘。两项均减伤 80% 时，默认剩余 20%，开启连乘后剩余 4%。任一模式下，饱腹代偿都按实际吸收量累计小数消耗。
