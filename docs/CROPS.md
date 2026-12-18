# 作物平衡与种植参数（共享库 API 12+，当前 API 14）

全服只需要一份 `plugins/KaleidoscopeCookeryPlugin/crops.yml`（自共享库 API 12 起引入，当前 `26.12.20` 构建提供 API 14）。第一次安装或跨版本升级时，请先停服、备份并同步更新厨房与各种植附属，然后完整启动一次。以后只改本文件，执行 `/ce reload all`，等待配置与资源包工作流完成。不要用 Bukkit `/reload`。

## 快速调整

第一次 CE 加载后，所有已安装模块会把作物 ID 补到 `crops:` 下。**替换对应的 `ID: {}` 行，不要再建同名的键**。`{}` 表示继承，不代表禁用。以下仅演示如何压低水稻的收益，不是默认值：

```yaml
defaults:
  growth-multiplier: 1.0
  yield-multiplier: 1.0
  seed-multiplier: 1.0
  fortune-enabled: true
  right-click-harvest: true
  sickle-harvest: true
crops:
  kaleidoscopecookery:rice_crop:
    growth-multiplier: 0.8
    yield-multiplier: 0.5
    seed-multiplier: 0.5
    right-click:
      reset-age: 5
      min-drops: 1
      max-drops: 1
      drop-seeds: false
    break: {fortune-enabled: false}
    sickle: {yield-multiplier: 0.75, reset-age: 0}
  kaleidoscopecookery:lettuce_crop:
    right-click-harvest: false
sickle:
  bonus-drop-multiplier: 1.0
  fortune-enabled: false
  max-chain-blocks: 256
```

如果目标只是降低种子堆积，先只改 `seed-multiplier`；不想让手采出现空收获，就只改 `break` 和 `sickle` 的倍率。上例手采基础 1 个，乘 0.5 后每次有一半概率得到 1 个，另一半没有产物，**两种结果都会回退生长阶段**。仅调镰刀额外奖励用顶层 `sickle.bonus-drop-multiplier`；设为 0 不会关闭普通掉落。

## 规则与范围

1. `defaults` 是所有已声明作物的初值，`crops.<完整方块ID>` 逐字段覆盖。每个途径也逐字段继承。作物倍率和途径倍率相乘，**不是把 defaults 和 ID 再乘一次**。例如全局 2、番茄 3、番茄破坏 0.5，则番茄破坏按 1.5 倍算。
2. 倍率取值为 `0~16` 的有限数字；小数先保留整数部分，再按余数概率补 1。原表有多个掉落组时按组计算。每组有最多 16 个堆叠的保护上限。没有独立种子的作物只算成品，不重复叠乘种子倍率。
3. 禁止种植不会清除现有植株。禁止右键或镰刀会阻止对应采收；把数量设成 0 只关闭产物，不阻止采收。`break-drops` 不拦截破坏本身。非农产品（例如虫、木棍、架子本体、原版藤蔓）保留 CE 规则。未成熟作物的种植返还、直接拆回的树苗和藤苗不向上放大，以免即种即挖复制物品。
4. 关闭时运只去掉附魔等级贡献，仍保留原表的基础随机次数。手采默认按空工具；镰刀需同时允许顶层工具、作物和途径的时运。原版下界疣按原模组使用实际工具的例外规则。原版作物不是此文件的作物清单；原版镰刀收割仅共用工具设置。第三方插件、药水等额外收益不在本文件内。
5. 每种作物仍遵守原来的土壤、水体、支撑、亮度、生长阶段、事件和权限规则。开启开关并不会赋予原本没有的动作。例如部分作物只能用工具采收，果藤剪枝不是果实采收。生菜默认不能手采，只有在该 ID 下显式设置 `right-click-harvest: true` 才会开启。

### `defaults` 或 `crops.<ID>`

| 字段 | 默认 / 范围 | 作用 |
|---|---|---|
| `planting-enabled` | `true` | 玩家放置作物或在架子上种藤；仍受物品可用、可放置开关限制 |
| `growth-multiplier` | `1.0`，0~16 | 自然随机刻成长、结果或延伸；0 停止自然成长，不停骨粉、不停树叶腐烂。概率型生长单次最多 100% |
| `min-light` | 沿用原表，0~15 | 只覆盖原有自然生长光照门槛，不改存活/放置条件，不为原本不看光照的作物增加判定 |
| `bone-meal-enabled` | `true` | 允许既有骨粉行为，含走同一原生骨粉判定的催熟路径 |
| `bone-meal-min`、`bone-meal-max` | 原表，1~7，必须成对且最小值不大于最大值 | 单次骨粉增长阶段，成熟封顶。只适用于阶段型作物及葡萄果实，不把藤蔓或树木改成普通作物 |
| `yield-multiplier`、`seed-multiplier` | 各 `1.0` | 成品和独立种子倍率 |
| `bonus-rolls`、`bonus-probability` | 原表，0~32、0~1 | CE 二项增产的基础尝试次数、每次成功率。作用于原表指定的那件产物，可能是种子或果实，不改保底数量 |
| `fortune-enabled` | `true` | 是否允许受时运影响的原表获得附魔加成 |
| `right-click-harvest`、`sickle-harvest`、`break-drops` | 均 `true` | 右键采摘、镰刀、破坏农产品掉落三条独立途径 |
| `booster-multiplier` | `1.0`，0~16 | 水稻鱼群的额外增速，0 仅关鱼群增速。实体名单、统计半径等仍读 CE 的 `configuration/crop/rice.yml` |
| `fruit-chance` | 0~1，留空沿用原表 | 已接入的结果或变种几率，具体作用由提供方定义 |
| `bone-meal-success` | 0~1 | 已接入的树苗催生成功率；仍需合法土壤与生长空间 |

### `right-click`、`break`、作物内的 `sickle`

- 三者都接受 `yield-multiplier`、`seed-multiplier`、`fortune-enabled`、`drop-seeds`。倍率默认 1，时运手采默认关，其他途径默认允许但受总开关限制。`drop-seeds` 不写沿用来源；`false` 过滤独立种子，手采设 `true` 且原表未给种子时补 1 颗基础种子，再计算倍率。没有独立种子的作物不会凭空生成种子。
- `right-click.min-drops` 和 `max-drops` 必须成对，0~64，覆盖一次手采主产物的基础总数，之后再应用倍率。多种可选主产物按本次原表首个命中的主产物计，不为每一组重复发放。使用固定数量会取代原有主产物数量随机性。
- `right-click.reset-age`、`sickle.reset-age` 用于能原位再生的阶段型作物，茶树 0~4、七阶段成熟作物 0~6。不要填成熟值。剪下即移除的果实、枝叶开关、果藤没有该阶段参数。

### 顶层 `sickle`（不是作物内的同名分组）

| 字段 | 范围 | 含义 |
|---|---|---|
| `bonus-drop-multiplier` | 0~16，默认 1 | 原工具已有的额外收获倍率。原本的半数奖励先单独抽取并按每组向下取半，再调倍率。不会给普通镰刀增加奖励 |
| `fortune-enabled` | 默认 `false` | 默认空工具抽取；开启后，仍需作物及镰刀途径允许，且工具实际带有时运 |
| `max-chain-blocks` | 0~256，默认 256 | 一次使用在基础扫描以外最多额外收获的连通作物数量。0 关闭连锁，不改变基础范围 |
| `radius`、`height` | 0~8、1~8 | 不写沿用工具定义，通常为 2 和 2。半径还会加入横扫等级，最后不超过 8 |
| `cooldown-ticks`、`durability-per-use` | 0~1200、0~100 | 不写沿用工具定义，通常 10 刻和 1 点。耐久仍受横扫和工具是否扣耐久影响 |

## 安装与升级

[返回厨房字段表](SETTINGS.md) · [查看出厂模板](../plugin/src/main/resources/crops.yml)

核心提供番茄、生菜、辣椒、水稻、茶树五项。其他作物由已安装模块声明，藤身等多段方块可能共用同一条规则。请使用自动补齐的完整方块 ID；`crops:` 独占一行，下面用两个空格缩进。重载会保留已有值和注释，已卸载模块的条目不删除。重复键、越界、类型错误或上下限颠倒会拒绝本次配置并保留上次有效规则。首次启动没有历史时使用默认规则。

升级时检查旧 CE 表旁边的 `.new`，手动合并 `field_growth`、手采表及掉落池中的 `crop_bonus`、`crop_table_bonus`、`crop_drops`。每个受控掉落池只应用一次 `crop_drops`，不要同时挂在整张表上。未按新版模板合并的自定义表可能绕过部分参数。
