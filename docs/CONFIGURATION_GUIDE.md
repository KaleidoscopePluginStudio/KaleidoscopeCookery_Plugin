# 📘 森罗物语 · 厨房 配置与开发手册

> **服主入口**：[配置字段表、默认值、范围与重载方式](SETTINGS.md) · [本模块作物 ID 与产量设置](SETTINGS.md#planting)。下文保留 CE 行为与配方的详细写法。

> 返回主说明文档：[README.md](../README.md) · [开发者 API 手册](DEVELOPER_API.md) · 相关技术文档：[多原料精确配方](EXACT_RECIPES.md) · [炉灶与悬挂串兼容](BLOCK_COMPAT.md) · [分口盘菜](source-dishes.md) · [茶杯托盘](source-tea-trays.md) · [石磨出料契约](MILLSTONE_OUTPUT_CONTRACT.md) · [镰刀区域安全](sickle-region-safety.md)

## 基本标识与权限

| 项目 | 说明 |
| --- | --- |
| **包名** | `net.kaleidoscope.cookery` |
| **主类** | `net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin`（Paper Bootstrap：`KitchenBootstrap`） |
| **运行环境** | Minecraft **`1.21.1–26.3`**（Paper / Folia）、**CraftEngine `26.11`**、Java **21+**（构建使用 **JDK 25**，统一输出 Java 21 字节码） |
| **共享核心库** | `net.kaleidoscope:kaleidoscope-lib`（API 级别 **`14`** / 版本 `26.12.20`，随主插件内置且不重定位，供全部森罗系列附属插件共用） |
| **客户端增强** | 可选安装统一开源模组 [`KaleidoscopeClientEnhanced_Mod`](https://github.com/KaleidoscopePluginStudio/KaleidoscopeClientEnhanced_Mod)（MC `1.21–26.3`，整合状态效果 HUD、注视方块 HUD 卡片 `ict_kaleidoscope:block_hud/v1` 与客户端表现预测，替代旧版单一用途配套模组） |
| **物品命名空间** | 主物品 `kaleidoscopecookery:` · 纯展示模型 `show:` |
| **行为类型命名空间** | `kaleidoscopecookery:` |

> ⚠️ 修改物品 / 行为 Key 的命名空间时，CraftEngine 端对应的资源与配置（`.yml`）必须同步修改，否则运行时找不到物品或行为。

### 🧱 烹饪台与核心交互方块一览

| 设备 / 方块 | 行为 Key | 玩法 |
| --- | --- | --- |
| 🥘 炒锅 | `kaleidoscopecookery:cooking_pot` | 倒油 → 投料 → 翻炒 → 盛出，可记录食谱 |
| 🍲 高汤锅 | `kaleidoscopecookery:stockpot` | 加汤底 → 投料 → 盖盖炖煮 → 盛出，并支持 `syrup: true` 熬制糖浆裹糖串 |
| 🫔 蒸笼 | `kaleidoscopecookery:steamer` | 放料蒸制，可叠层，失去支撑会掉落 |
| 🪨 石磨 | `kaleidoscopecookery:millstone` | 玩家推磨 / 生物拉磨，研磨食材 |
| 🔪 砧板 | `kaleidoscopecookery:chopping_board` | 手持菜刀逐刀切割，切满产出加权成品，支持发射器自动切配 |
| 🍢 沙威玛烤架 | `kaleidoscopecookery:shawarma_spit` | 红石控制旋转，炭火慢烤肉类 |
| 🫕 搪瓷盆 | `kaleidoscopecookery:cooking_enamel_basin` | 储油、加油 / 取油、厨铲沾油 |
| 🔥 炉灶 | `kaleidoscopecookery:stove` | 打火石点火、铲子 / 降雨熄火 |
| 🫖 茶壶 / 茶杯托盘 | `kaleidoscopecookery:teapot` / `source_teacup` | 煮茶、按份倒茶与多杯茶盘堆叠 |
| 🗄️ 厨架 | `kaleidoscopecookery:kitchen_shelf` | 横向拼接单种 256 格存储、相邻容器自动补货、红石同步发射与手持菜谱逐架发射（可选按需配料） |
| 🎋 竹匾 | `kaleidoscopecookery:bamboo_tray` | 四槽晾晒与发射器交互 |
| 🍡 裹糖水果串 | `kaleidoscopecookery:candied_skewer_block` | 立式 / 侧式可堆叠摆放的糖葫芦与水果串 |

### 🛡️ 指令、领地保护与权限

| 指令 / 权限节点 | 默认值 | 说明 |
| --- | --- | --- |
| `/kcrecipe [edit\|craft [module]]`（别名 `/kcfood`） | `op` | 打开总食谱中心、GUI 配方编辑器（`edit`）或工作台合成图鉴（`craft`） |
| `/kcguide [module]`（别名 `/kguide`、`/kccraft`） | `op` | 直接打开指定模块或全套工作台合成图鉴（`CraftCatalog`） |
| `/kc effect list <玩家>` | OP | 列出当前森罗效果的完整 ID、有效等级和剩余秒数。 |
| `/kc effect give <玩家> <效果ID> <秒数> <等级>` | OP | 使用在线玩家名与完整效果 ID；秒数 1–1000000，等级 1–256（1 是 I 级）。沿用效果开关、免疫、叠加和时长限制。 |
| `/kc effect clear <玩家> [效果ID]` | OP | 清除指定森罗效果及隐藏层；省略 ID 清除全部森罗效果，保留原版药水。 |
| `kaleidoscopecookery.admin.effect` | OP | 管理在线玩家的森罗效果，独立于联动诊断权限。 |
| `/kc integrations` | `op` | 只读查看已接入附属模块、工坊注册数量、作物注册状态与缺失配方诊断 |
| `kaleidoscopecookery.recipe.browse` | `op` | 浏览厨房食谱与工作台合成图鉴 |
| `kaleidoscopecookery.recipe.browse.all` | `op` | 浏览厨房及全部已接入附属的食谱与图鉴（被单独显式拒绝 `<命名空间>.recipe.browse` 的模块除外） |
| `kaleidoscopecookery.recipe.edit` | `op` | 使用 `/kcrecipe edit` 在游戏内可视化增删改查配方 |
| `kaleidoscopecookery.admin.integrations` | `op` | 执行 `/kc integrations` 查看联动与缺失依赖诊断 |
| `kaleidoscopecookery.antigrief.bypass` | 无（显式授予） | 绕过内置 AntiGriefLib（Dominion、WorldGuard 等）领地交互与破坏保护 |
| `kaleidoscope.update.notify` | `op` | 在 `update-checker.notify-op: true` 时接收套件版本更新提醒 |

### 🏆 成就系统集成（UltimateAdvancementAPI）

- 可选安装 **UltimateAdvancementAPI**（推荐兼容 Pro 版本）自动注册「森罗厨房」成就树；未安装成就插件时原有玩法与肉包投掷等功能正常运作。
- `config.yml` 中 `advancements.enabled` 控制集成开关，`advancements.disabled` 可填写需要禁用的成就节点名（例如 `dangerous_chef`）。执行 `/ce reload all` 后自动重建成就树并保留已有进度。
- 其他插件可通过 `KaleidoscopeAdvancements.recordEvent(player, event)` 在操作成功后触发对应模组事件；成就目录位于 `src/main/resources/advancements/kaleidoscope.json`。

### 📦 多包联装、拆包部署与资源升级提示

- **服务端方块容量**：多款森罗插件联装时，建议在 `plugins/CraftEngine/config.yml` 的 `block` 节设置 `serverside-blocks: 16000`（`KaleidoscopeLibVersion.RECOMMENDED_SERVER_SIDE_BLOCKS`，已有更高值请勿下调），停服备份后修改并冷启动。
- **拆包部署（`-slim.jar` + 外置资源包）**：若使用精简版，请从 GitHub Releases 同步下载 `KaleidoscopeCookeryPlugin-<版本>-slim.jar` 与 **`KaleidoscopeCookeryPlugin-<版本>-resourcepack.zip`**，将 `-slim.jar` 放入 `plugins/`，并将 `*-resourcepack.zip` 解压至 `plugins/CraftEngine/resources/`（本地源码构建精简版可传入 `-PincludeResourcePack=false`）。升级前请备份自定义配置，对照 `.new` 合并改动后执行 `/ce reload all` 重新生成下发资源包。
- **原版载体与 MC `26.3` 版本守卫**：厨房基础资源在 `configuration/crop/block_state_mappings.yml` 中提供共享原版载体的 `block_state_mappings` 回退；屏障和光源本身不可见，不要额外添加 `transparent: true`。`minecraft:cooking_fuel` 与 `minecraft:compostable` 组件自 **MC `26.3`** 起引入，自定义物品配置中务必使用 `$$>=26.3` / `$$<26.3` 进行版本条件守卫。

---

## 📁 配置目录结构

插件的常规配置为 `plugins/KaleidoscopeCookeryPlugin/config.yml`，跨模块制作和效果规则另见下文 `gameplay.yml`，统一种植产量另见 `crops.yml`。常规配置包括：玩法开关 `features`、区块/展示渲染 `rendering`、界面与控制台语言 `language` / `console.language`、成就开关 `advancements`、食谱菜单外观 `recipe_menu`、统计与更新检查 `metrics` / `update-checker`、饱腹代偿参数 `satiated-shield` 以及百分比减伤叠加规则 `effect-stacking`。

`features` 是运行时玩法开关，旧配置缺项保持开启，不会改写已有配置文件。除自定义附魔和村庄厨房生成需完整重启外，修改后执行 `/ce reload all`。

```yaml
features:
  custom-enchantments: true  # 森罗全系列自定义附魔；完整重启生效，保留已有附魔数据。
  millstone-animal-pulling: true  # 动物拉磨总开关。关闭后释放已绑定动物、退还托管拴绳，仍可手推。
  millstone-auto-attach: true  # 允许靠近磨盘的动物自动接杆；关闭后仍可用拴绳手动绑定。
  millstone-auto-feed: true  # 拉磨时从驴骡箱子或磨盘上方的掉落物自动取料。
  millstone-spawn-eggs: true  # 允许在石磨上用刷怪蛋直接绑定动物。
  millstone-force-leash: true  # 允许按物种档案强制拴住原版不可拴的生物。
  baozi-throwing: true  # 潜行右键投掷包子，不影响普通食用。
  food-effects: true  # 厨房食用与摆盘的效果、魔法伤害和清除负面效果；不关闭营养、额外掉落及容器返还。
  straw-hat-drops: true  # 戴草帽打草时额外获得厨房种子。
  appliance-particles: true  # 炉灶、汤锅、蒸笼、茶壶与石磨的持续粒子；声音、动画和加工不变。
  furniture-seating: true  # 厨房椅凳、长凳和垃圾桶藏身入口；不强制踢出已入座的玩家。
  village-kitchen-worldgen: true  # 仅对已配置原生村庄厨房的 26.3 服生效。控制新增结构，需完整重启；不会自动安装或删除结构。
```

附加食物效果位于 `plugins/CraftEngine/resources/kaleidoscopecookery_effects/configuration/food/source_effects.yml`。原生食物组件、容器返还、动态配方算法与自定义状态实现不是同一条配置链。

CE 战利品等支持通用条件 `<插件命名空间>:feature_enabled`。例如在厨房 `loot/straw_hat.yml` 的原有 `conditions` 中增加如下条件；`key` 对应本插件 `features` 下的单个键，`default` 指旧配置缺项的默认值。若已有自定义文件，请合并 `.new` 中的条件，不要删掉原有装备校验。

```yaml
- type: kaleidoscopecookery:feature_enabled
  key: straw-hat-drops
  default: true
```

只想阻止路过的动物自动拉磨，请仅关闭 `millstone-auto-attach`。若禁用 `millstone-animal-pulling`，将同时停用自动接杆、拴绳绑定、强制拴绳、刷怪蛋绑定和自动取料；已运行的石磨在所属区域下次更新时解绑，保留磨盘物料和进度，玩家仍能手推。每种生物的许可、速度和半径仍以 `millstone_animals` 档案为准。

**物品定义和常规配方放在 CraftEngine 内容包里**，仓库内主包位于 `Kaleidoscope/kaleidoscopecookery/`，部署到 `plugins/CraftEngine/resources/` 后目录名可以自定义，但包根必须有声明固定命名空间的 `pack.yml`：

```yaml
namespace: kaleidoscopecookery
```

```
Kaleidoscope/kaleidoscopecookery/
├── pack.yml                    固定 namespace，插件依靠它定位资源包
├── configuration/              ← 所有 yml 配置都在这里
│   ├── advancements.yml        成就树配置
│   ├── template/               公共模板 改一处全体生效 先看这里
│   │   ├── block_settings.yml    方块属性模板 硬度 抗性 挖掘工具
│   │   ├── display_item.yml      展示物品与物品骨架模板
│   │   ├── furniture.yml         家具通用设置 音效 掉落 摆放规则
│   │   ├── hitbox.yml            碰撞箱模板
│   │   └── dish.yml              可摆放菜品模板
│   ├── tag/                    标签 把"一类东西"声明一次到处引用
│   │   ├── kitchenware.yml       物品标签 菜刀 锅铲 油壶 范围收割工具
│   │   ├── food_groups.yml       等效食物与调味品分组
│   │   └── blocks.yml            方块标签 水田可开垦方块
│   ├── appliance/              核心厨具 炒锅 汤锅 蒸笼 石磨 砧板 炉灶 烤肉塔 搪瓷盆 厨具架 菜谱板
│   ├── block/                  可放置茶杯托盘与空杯堆叠（source_teacups.yml）
│   ├── furniture/              家具 椅子 凳子 餐桌 茶壶/茶杯垫 果篮 垃圾桶 稻草人
│   ├── crop/                   作物 番茄 生菜 辣椒 水稻 茶树 及原版载体 block_state_mappings.yml
│   ├── item/                   物品 食材 熟食 茶饮 厨具 草帽/护甲 悬挂串
│   ├── dish/                   可摆放的菜
│   │   ├── dishes.yml            每道菜一条 口数 营养 碰撞箱 掉落
│   │   ├── dish_models.yml       每道菜每一口的展示模型
│   │   └── dish_carrier.yml      吃完退还容器表
│   ├── recipe/                 配方 合成 烧制 锻造 以及各厨具的专属配方
│   ├── sound/                  自定义音效
│   ├── loot/                   生物额外掉落与草帽割草种子
│   ├── font/                   字体图片 茶壶液体进度条与生成物品图标
│   ├── entity/                 生物相关 石磨拉磨生物表
│   ├── gui/                    CraftEngine 物品浏览器分类目录与品质提示图标
│   └── lang/                   12 种语言的翻译文本
└── resourcepack/               资源包 模型 贴图 音频
    └── assets/minecraft/
        ├── models/block/custom/cook/   方块与展示模型
        ├── textures/                   贴图
        └── sounds/custom/cook/         音频
```

此外，插件启动时自动托管一份内置补充包 `kaleidoscopecookery_effects`（源码位于 `plugin/src/effects/v26_3/pack`）及厨具附魔数据包 `kaleido-kitchen-tool-enchantments.zip`（提供 `quick_knife` / `sweep` 附魔），承载 12 种内置厨房效果、糖葫芦/水果串与糖浆配方、厨架、竹匾、八仙桌、长板凳、茶旗、红灯笼、附加茶饮、砂锅奶茶与高汤锅阶段液面模型。

普通 CE 内容改完执行 `/ce reload all`。自定义附魔的总开关和逐项开关均需**完整重启**。在厨房插件目录的 `enchantments.yml` 中分别控制 `kaleidoscope_cookery:quick_knife` 和 `kaleidoscope_cookery:sweep`，详情见[服主手册](SETTINGS.md#自定义附魔)。

---

## 📛 命名规范

配置里所有 id 都是 `<命名空间>:<名字>` 的形式，**只能用小写字母、数字和下划线**。
中文不能写进 id——这些 id 会变成资源包里的文件路径和 Bukkit 的 `NamespacedKey`，Minecraft 只认 `[a-z0-9_.-/]`，写中文会直接导致客户端加载失败。
所以每个 id 上面都加了一行 `#中文名` 注释，看名字就知道是什么。

| 命名空间 | 用途 | 例子 |
| -------- | ---- | ---- |
| `kaleidoscopecookery:` | 真正的物品 / 方块 / 家具 / 音效 / 配方 | `kaleidoscopecookery:pot` |
| `show:` | 纯展示用的模型物品，没有任何功能，玩家拿不到 | `show:pot_has_oil` |
| `minecraft:` | 原版物品 / 方块 | `minecraft:bowl` |
| `craftengine:<命名空间>:<名字>` | 在**行为配置**里指代一个 CraftEngine 自定义物品 | `craftengine:kaleidoscopecookery:sickle` |
| `#<命名空间>:<名字>` | 物品标签，见下文 | `#kaleidoscopecookery:kitchen_knife` |

模板 id 统一写成 `kaleidoscopecookery:<类别>/<名字>`，类别固定就这几种：

| 类别 | 装什么 |
| ---- | ------ |
| `settings/` | 方块属性（硬度、抗性、挖掘工具、透光） |
| `appearance/` | 方块外观（借哪个原版方块状态、挂哪个展示模型） |
| `display/` | 展示物品（`show:` 那一族） |
| `item/` | 物品骨架（模型写法、食物组件） |
| `block/` | 方块骨架 |
| `furniture/` | 家具骨架（音效、掉落、摆放规则） |
| `hitbox/` | 碰撞箱 |
| `dish/` | 可摆放菜品 |
| `recipe/` | 配方 |
| `sound/` | 音效 |

`config_factory#` 后面的名字用复数，表示"批量生成一批同类东西"，例如 `config_factory#chairs`、`config_factory#millstone_recipes`。

---

## 🧩 模板与工厂

这两个是 CraftEngine 自带的功能，本配置里到处都在用。**看懂这两个，配置就看懂一大半。**

### 模板 `templates:` —— 把重复的写法抽出来

模板就是一段可以被别处引用的配置。定义时用 `${参数名}` 留空位，引用时用 `arguments:` 填。

```yaml
# template/block_settings.yml 里定义
templates:
  #金属厨具方块属性
  kaleidoscopecookery:settings/metal_appliance:
    template:
      - default:sound/metal          # 模板本身还能套模板
    overrides:
      hardness: ${hardness:-1.0}     # :- 后面是默认值 不填就用它
      resistance: ${resistance:-4.5}
      is_redstone_conductor: ${solid:-true}
      tags:
        - minecraft:mineable/pickaxe
```

```yaml
# appliance/pot.yml 里引用 只写与默认值不同的那两项
settings:
  template: kaleidoscopecookery:settings/metal_appliance
  arguments:
    resistance: 1.0
    solid: false
```

三个关键字：

| 关键字 | 作用 |
| ------ | ---- |
| `template:` | 要套用的模板，可以写一个，也可以写成列表套多个（按顺序深度合并） |
| `arguments:` | 给模板里的 `${}` 填值 |
| `merges:` | 在模板结果的基础上**追加**内容（map 深度合并，list 追加） |
| `overrides:` | 直接**替换**模板结果里的同名项 |

> ⚠️ 参数是从外往里传的，**外层已经定义过的参数名，内层再写同名的会被忽略**。所以嵌套模板里要另起一个参数名，例如菜品模板里每一口的高度参数叫 `stage_height` 而不是 `height`。

内置参数 `${__ID__}` 会自动替换成当前这条配置的 id（不含命名空间），例如 `kaleidoscopecookery:braised_fish` 里的 `${__ID__}` 就是 `braised_fish`。

### 工厂 `config_factory#` —— 一次生成一批

结构完全相同、只差几个值的东西（11 种木材的椅子、16 种颜色的桌布、51 道菜的展示模型）不用一条条抄，写一份蓝图加一张表就行：

```yaml
config_factory#chairs:
  instances:                       # 表 每行生成一份
    #橡木
    - wood: oak
    #云杉木
    - wood: spruce
  blueprint:                       # 蓝图 instances 里的字段当参数用
    items:
      #各木材椅子
      kaleidoscopecookery:chair_${wood}:
        template: kaleidoscopecookery:item/chair
```

**加一种新木材的椅子，只要往 `instances` 里加两行**（一行 `#中文名`，一行 `- wood: xxx`），再补上模型、贴图和翻译。

`blueprint` 下面可以放任何顶层配置段：`items:`、`blocks:`、`furniture:`、`recipes:`、`sounds:`、`images:` 都行。

---

## 🏷️ 物品标签 `item_tags`

菜刀这种**一类东西**不要在每个行为里重复列一遍，统一在 `configuration/tag/` 下声明一次，行为里用 `#标签名` 引用。

```yaml
# configuration/tag/kitchenware.yml
item_tags:

  #菜刀
  kaleidoscopecookery:kitchen_knife:
    - craftengine:kaleidoscopecookery:iron_kitchen_knife
    - craftengine:kaleidoscopecookery:gold_kitchen_knife
    - minecraft:iron_sword                     # 原版物品直接写 id
    - othermod:steel_knife                     # 别的模组/插件的物品也行

  #全部厨具
  kaleidoscopecookery:kitchenware:
    - "#kaleidoscopecookery:kitchen_knife"     # 标签里还能套标签
    - craftengine:kaleidoscopecookery:stockpot_lid
```

行为里这样用：

```yaml
behaviors:
  - type: kaleidoscopecookery:chopping_board
    knives:
      - "#kaleidoscopecookery:kitchen_knife"
```

成员写法与命名规范表一致：`craftengine:命名空间:名字` 指 CraftEngine 自定义物品，其余按原版 / 模组 id 写。

**目前用到的标签：**

| 标签 | 用在哪 |
| ---- | ------ |
| `kaleidoscopecookery:kitchen_knife` | 砧板认哪些东西算菜刀 |
| `kaleidoscopecookery:kitchen_shovel` | 锅铲 |
| `kaleidoscopecookery:oil_pot` | 油壶 |
| `kaleidoscopecookery:range_harvest_tool` | 哪些工具走范围收割、因而不触发右键单点收割 |
| `kaleidoscopecookery:kitchenware` | 以上全部 |

标签是**运行时查的**，改完 `/ce reload all` 立刻生效，不用重载引用它的方块。
新加一把菜刀，只要往 `kaleidoscopecookery:kitchen_knife` 里加一行，砧板那边一个字都不用动。

---

## 🧱 方块标签 `block_tags`

和 `item_tags` 是两套，一套管物品一套管方块，别写串了。写法一样，也放在 `configuration/tag/` 下。

```yaml
# configuration/tag/blocks.yml
block_tags:

  # 锄头能在水下开成耕地的方块（水田）
  kaleidoscopecookery:tillable:
    - "#minecraft:dirt"        # # 开头 = 原版方块标签，把里面的方块全拉进来
    - minecraft:dirt_path      # 也可以直接写方块 id
    - minecraft:farmland
```

**这里只管原版方块。** CraftEngine 自定义方块不看这个段，改在它自己的定义里加：

```yaml
settings:
  tags:
    - kaleidoscopecookery:tillable
```

两边**用的是同一个标签名**，插件查的时候会自动分流——因为 CE 自定义方块的 `getType()` 返回的是伪装用的视觉方块，拿它查材质会误判。

**目前用到的标签：**

| 标签 | 用在哪 |
| ---- | ------ |
| `kaleidoscopecookery:tillable` | 锄头能在水下开成耕地的方块（种水稻用） |

写成**空列表**表示"原版方块一个都不匹配"，和不写这个标签的效果不同——想彻底关掉水下开垦就把成员清空。

> **1.0.5 起：** 这份配置原来在 `config.yml` 的 `paddy.tillable`，已迁到这里。老配置**不再被读取**，如果你改过它，请把内容搬到 `block_tags` 下。好处是现在支持 `/ce reload all` 热重载，不用重启了。

---

## 📐 家具食物的碰撞箱

可摆放的菜（`dish/dishes.yml`）碰撞箱。菜品展示模型挂在 `position: 0,0.5,0` 的展示实体上，模型的 1 像素 = 1/16 格，所以：

```
高度 height = 模型最高的那个像素 ÷ 16
宽度 width  = 2 × max(|模型边界像素 − 8|) ÷ 16      向上取整到 1/16
```

- **高度按每一口分别算**，写成 `h0`、`h1`… 一口一个。吃到最后只剩个空盘子时，盘子只有 2 像素高，碰撞箱也就跟着降到 `0.125`，不会还杵着半格高的空气墙。
- **宽度取所有阶段里最宽的那一个**，因为盘子本身不会随着吃而变小。
- 交互箱是以家具原点为中心的正方体，所以宽度取的是"能盖住模型最远那一侧"的对称尺寸，而不是简单的 `最大 − 最小`。
- 双盘菜（红烧排骨、冷肉炙、油泼鱼）两个模型分别偏移 ±0.45 格，宽度计算里已经算进这个偏移。

```yaml
  #红烧鱼
  kaleidoscopecookery:braised_fish:
    template: kaleidoscopecookery:dish/stages_5
    arguments:
      width: 1.0        # 模型 x/z 从 1 到 16 像素 离中心最远 8 像素 → 16/16
      h0: 0.3125        # 模型最高 5 像素 → 5/16
      h1: 0.3125
```

改了模型就要跟着改这几个数，否则点不到或者点到空气。

---

## 🛠️ 常见改动怎么做

### 加一道可摆放的菜

1. 把每一口的模型放进 `resourcepack/.../models/block/custom/cook/block/food/`，命名 `<菜名>_0.json` 到 `<菜名>_<口数-1>.json`；物品图标放进 `textures/item/custom/cook/food/<菜名>.png`。
2. `dish/dish_models.yml` 里找到对应口数的工厂（例如 5 口就是 `config_factory#food_fwd_5`），往 `instances` 里加两行。
3. `dish/dishes.yml` 里加一条：

```yaml
  #红烧鱼
  kaleidoscopecookery:braised_fish:
    template: kaleidoscopecookery:dish/stages_5      # 几口就用 stages_几
    arguments:
      texture: minecraft:item/custom/cook/food/braised_fish
      color: "#FFA500"                # 物品名颜色
      hit_times: 4                    # 打几下拆掉
      food: 3                         # 每一口回多少饱食
      saturation: 1.5                 # 每一口回多少饱和度
      leftover: minecraft:bowl        # 没吃完被打掉时掉的容器
      width: 1.0                      # 碰撞箱 按上一节算
      h0: 0.3125
      h1: 0.3125
      h2: 0.3125
      h3: 0.3125
      h4: 0.3125
      extra_effects: []               # 下面三项没有内容也要写成空列表 不能省
      eaten_pools: []
      broken_pools: []
```

4. `lang/*.yml` 里加 `item.kaleidoscopecookery.braised_fish` 的翻译。
5. 想让它进物品浏览器，往 `gui/categories.yml` 对应分类的 `list` 里加一行。

**这三项要填内容时长这样：**

```yaml
      # 吃下去额外给的效果 会追加在回饱食之后
      extra_effects:
        - type: potion_effect
          potion-effect: "minecraft:levitation"
          duration: 200
          amplifier: 0
      # 吃完最后一口额外掉的东西
      eaten_pools:
        - template: kaleidoscopecookery:dish/byproduct
          arguments:
            byproduct: minecraft:bone
      # 没吃完被打掉时额外掉的东西
      broken_pools:
        - template: kaleidoscopecookery:dish/byproduct_when_bitten
          arguments:
            byproduct: minecraft:bone
```

一道菜占两格宽时（红烧排骨、冷肉炙、油泼鱼）另外加一行，模型名要带 `_left_` / `_right_`：

```yaml
      plate: kaleidoscopecookery:dish/plate_wide
```

### 加一种茶壶液面（液体）

茶壶能烧的液体、烧的时候壶身液面进度条长什么样，都在 `recipe/teapot.yml` 的 `teapot_liquid` 段里。**加一种新液面分三步：**

**第一步**，在 `font/bar.yml` 里加满格图片。进度条是一族字体图片，`instances` 加一行就生成一张：

```yaml
config_factory#tea_bar_images:
  instances:
    #空茶格
    - id: tea_empty
      file: empty
    #满岩浆茶格
    - id: tea_lava_full
      file: lava_full
    #满蜂蜜茶格
    - id: tea_honey_full          # ← 新加这两行
      file: honey_full            #    对应 textures/font/bar/honey_full.png
```

**第二步**，在 `recipe/teapot.yml` 的 `teapot_liquid` 段里把液体和图片对上。键名就是液体方块的 id：

```yaml
teapot_liquid:
  #水
  minecraft:water:
    display_name: "kaleidoscopecookery.message.teapot.liquid.water"
    bar_left: kaleidoscopecookery:tea_left      # 进度条左端封口
    bar_right: kaleidoscopecookery:tea_right    # 进度条右端封口
    bar_empty: kaleidoscopecookery:tea_empty    # 还没烧到的那几格
    bar_water: kaleidoscopecookery:tea_water_full   # 已经烧好的那几格
  #蜂蜜
  minecraft:honey_block:
    display_name: "kaleidoscopecookery.message.teapot.liquid.honey"
    bar_left: kaleidoscopecookery:tea_left
    bar_right: kaleidoscopecookery:tea_right
    bar_empty: kaleidoscopecookery:tea_empty
    bar_honey: kaleidoscopecookery:tea_honey_full   # 键名 bar_<随便起> 用哪个都行
```

**第三步**，`lang/*.yml` 里补上 `display_name` 指向的翻译键。

想让这种液面能煮出东西，再往 `teapot_result` 里加配方，`fluid` 填液体 id：

```yaml
teapot_result:
  #蜂蜜柚子茶
  honey_citron_tea:
    template: kaleidoscopecookery:recipe/teapot
    arguments:
      fluid: "'minecraft:honey_block'"     # 带冒号的默认值要套单引号
      require: minecraft:sweet_berries
      result: honey_citron_tea
```

### 加一层搪瓷盆油量（另一种"液面"）

搪瓷盆的油面是**方块状态**做的，不是字体图片。它有 `oil_level` 0～4 五档，每档一个模型。加一档要动三处（`appliance/enamel_basin.yml`）：

```yaml
# 1. 把 oil_level 的上限调大
oil_level:
  type: int
  default: 0
  min: 0
  max: 5                       # 4 → 5

# 2. 四个朝向各加一个外观 level 就是模型名
appearances:
  full_north:
    template: kaleidoscopecookery:appearance/enamel_basin
    arguments:
      level: full
      yaw: 180
  # full_south / full_east / full_west 同理

# 3. 四个朝向各加一条状态映射
variants:
  facing=north,oil_level=5:
    appearance: full_north
  # 其余三向同理
```

最后在文件底部的 `config_factory#enamel_basin_displays` 里加一行 `- level: full`，展示模型就自动生成了，模型文件放 `models/block/custom/cook/block/enamel_basin/full.json`。

炒锅（`has_oil`）、汤锅（`has_lid` / `mount`）也是同一套写法：**加一个视觉状态 = 属性加一档 + 外观加一条 + variants 映射加一条 + 展示模型加一行**。

### 加一种木材的椅子 / 凳子 / 餐桌

只要往对应文件的工厂 `instances` 里加两行，再补模型贴图和翻译：

```yaml
# furniture/chairs.yml
config_factory#chairs:
  instances:
    #远古木
    - wood: ancient
```

需要的模型是 `models/block/custom/cook/block/chair/ancient.json`，翻译键是 `item.kaleidoscopecookery.chair_ancient`。
凳子在 `furniture/stool.yml`、餐桌在 `furniture/tables.yml`（餐桌还要七个端型的模型：`single` / `left` / `middle` / `right` 和三个 `_rot` 版本）。
合成配方分别在 `recipe/crafting_stools.yml` 和 `recipe/tables.yml`，也是往 `instances` 加一行。

### 加一段自定义音效

```yaml
# sound/cook.yml
sounds:
  #油炸声
  kaleidoscopecookery:deep_fry:
    template: kaleidoscopecookery:sound/loop
    arguments:
      subtitle: block.deep_fry            # 翻译键 subtitles.kaleidoscopecookery.block.deep_fry
      name: custom/cook/block/deep_fry    # 音频路径 sounds/custom/cook/block/deep_fry.ogg
      volume: 0.8                         # 可选 默认 1
      distance: 8                         # 可选 衰减距离 默认 5
```

一组随机播放的循环音（石磨、汤锅、茶壶就是这样）用工厂批量生成，`instances` 里 `- n: 0` 到 `- n: 5` 各一行。

### 加一种作物

`crop/crops.yml` 的 `blocks:` 段里加一条，套 `kaleidoscopecookery:block/crop_8stage` 模板：

```yaml
  #示例作物
  example:radish_crop:
    template: kaleidoscopecookery:block/crop_8stage
    arguments:
      crop: radish                         # 模型目录名
      crop_item: example:radish          # 收获物
      crop_seed: example:radish_seed     # 种子
      visual_state: minecraft:potatoes[age=6]  # 借用的原版方块状态
      harvest_entries:
        - type: item
          item: example:radish
```

再往文件底部 `config_factory#crop_stage_displays` 的 `instances` 加一行（八个阶段的展示模型自动生成），种子往 `item/generated_full_items.yml` 的 `config_factory#crop_seeds` 加一行。
可选参数：`grow_speed`（默认 0.125）、`light_requirement`（默认 9）、`bone_meal_min` / `bone_meal_max`（骨粉催熟的随机阶段数，默认 2～5）、`hand_harvest`（允许手采，默认 true）、`harvest_reset_age`（右键收割后退回第几阶段，默认 5）。新作物还需由提供方声明产物与种子，单独添加 CE 方块不会自动进入平衡表。

### 改石磨能被哪些生物拉

`entity/millstone_animals.yml`：

```yaml
millstone_animals:
  #熊猫
  panda:
    seconds: 35              # 拉完一圈要几秒 越大越慢
    allowed: true            # 能不能拉
    force_leash: false       # 原版拴不住的生物要不要强行允许拴绳
    interaction_disabled: true   # 拉磨时禁止右键交互 可选 默认 true
    orbit_radius: 2.5            # 绕磨盘走的半径 可选 默认 2.5
```

键名就是 Bukkit 的 `EntityType`，小写。玩家推磨固定 7.5 秒一圈，被打时会临时加速到骡子的速度。

### 改厨具的方块属性

不要在单个厨具里抄一份 `settings`，改 `template/block_settings.yml` 里的模板，全体生效；只想改一个的话在那个厨具里传参数：

```yaml
settings:
  template: kaleidoscopecookery:settings/metal_appliance
  arguments:
    hardness: 2.5        # 只有这台变硬 其余不受影响
```

| 模板 | 参数 |
| ---- | ---- |
| `settings/metal_appliance` | `hardness`（1.0）、`resistance`（4.5）、`solid`（true，是否挡红石与闷人） |
| `settings/wood_appliance` | `hardness`（1.0）、`resistance`（1.0） |
| `settings/wood_furniture` | `item`（必填）、`hardness`（2.0）、`resistance`（3.0） |
| `settings/hanging_string` | `map_color`（15） |
| `settings/crop` | `seed`（必填，挖掉时掉的种子） |

### 改家具的音效与掉落

同理，改 `template/furniture.yml`：

| 模板 | 参数 | 用在哪 |
| ---- | ---- | ------ |
| `furniture/metal_base` | `item`（必填）、`hit_times`（3） | 石磨、垃圾桶、菜谱板 |
| `furniture/wood_base` | 同上 | 椅子、凳子 |
| `furniture/armor_stand_base` | 同上 | 稻草人 |
| `furniture/base` | 上面三个的底座，另需 `break_sound` / `place_sound` / `hit_sound` | 自定义音效时用 |

摆放规则也有现成的：`furniture/rule_ground_four`（地上四向）、`furniture/rule_ground_any`（地上任意角度）、`furniture/rule_wall`（挂墙）。

### 改碰撞箱

`template/hitbox.yml` 提供三种：

| 模板 | 参数 | 说明 |
| ---- | ---- | ---- |
| `hitbox/shulker` | `scale`（必填）、`position`（0,0,0）、`peek`（0）、`direction`（up）、`blocks_building`（false）、`interactive`（false）、`interaction_entity`（true）、`can_use_item_on`（true）、`can_be_hit_by_projectile`（true） | 有真实碰撞，人穿不过去 |
| `hitbox/shulker_seat` | 同上，另加 `seat`（0,-0.05,0） | 上面那个 + 可以坐 |
| `hitbox/interaction` | `width`、`height`（都必填），其余同上 | 只能点，没有碰撞 |

潜影贝最矮也是一整格，只能靠 `scale` 缩小、`peek`（0～100）往上撑；想拼出不规则形状就叠几个，椅子的坐面和靠背就是这么拼的。


---

## 🌐 多语言

物品名、分类名、菜品描述全部走翻译键（`<lang:...>`），基础资源包在 `configuration/lang/` 提供 **12 种**客户端语言（与 `config.yml` 中 `console.language` 支持列表一致）：

| 语言 | locale |
| --- | --- |
| 简体中文 | `zh_cn` |
| 繁體中文（中国香港） | `zh_hk` |
| 繁體中文（中国臺灣） | `zh_tw` |
| 文言 | `lzh` |
| English | `en_us` |
| 日本語 | `ja_jp` |
| 한국어 | `ko_kr` |
| Deutsch | `de_de` |
| Español | `es_es` |
| Français | `fr_fr` |
| Italiano | `it_it` |
| Русский | `ru_ru` |

玩家把客户端语言切到对应语言即可看到对应翻译，无需任何额外操作。

---

## 🔌 PlaceholderAPI 变量

服务器安装 PlaceholderAPI 时，插件会自动注册内置 expansion。变量前缀为 `kaleidoscopecookery`，可直接在菜单、计分板、聊天格式等支持 PAPI 的插件中使用。

| 变量 | 含义 |
| ---- | ---- |
| `%kaleidoscopecookery_version%` | 当前插件版本 |
| `%kaleidoscopecookery_enabled%` | 插件是否已启用，返回 `true` / `false` |
| `%kaleidoscopecookery_loaded%` | `enabled` 的同义变量 |
| `%kaleidoscopecookery_recipes_total%` | 已加载的烹饪配方总数 |
| `%kaleidoscopecookery_recipes_flex_total%` | 已加载的动态配方总数，主要用于炒锅 / 高汤锅 |
| `%kaleidoscopecookery_recipes_accurate_total%` | 已加载的单输入精准配方总数，主要用于蒸笼 / 石磨 / 沙威玛 |
| `%kaleidoscopecookery_recipes_chopping_total%` | 已加载的砧板配方数量 |
| `%kaleidoscopecookery_recipes_teapot_total%` | 已加载的茶壶配方数量 |
| `%kaleidoscopecookery_teapot_liquids_total%` | 已注册的茶壶液体类型数量 |
| `%kaleidoscopecookery_tea_cups_total%` | 已注册的茶杯展示定义数量 |

也可以按厨具查询配方数量：

| 变量 | 含义 |
| ---- | ---- |
| `%kaleidoscopecookery_recipes_pot_total%` | 炒锅配方数量 |
| `%kaleidoscopecookery_recipes_stockpot_total%` | 高汤锅配方数量 |
| `%kaleidoscopecookery_recipes_steamer_total%` | 蒸笼配方数量 |
| `%kaleidoscopecookery_recipes_shawarma_total%` | 沙威玛烤架配方数量 |
| `%kaleidoscopecookery_recipes_millstone_total%` | 石磨配方数量 |
| `%kaleidoscopecookery_recipes_chopping_board_total%` | 砧板配方数量 |
| `%kaleidoscopecookery_recipes_teapot_total%` | 茶壶配方数量 |

变量名中的 `recipe_...` 单数写法也兼容，例如 `%kaleidoscopecookery_recipe_total%`。

---

## 🧩 API / 事件

插件在 `net.kaleidoscope.cookery.api.event` 下提供 CraftEngine 风格的 Bukkit 事件，可被其它插件监听（玩法触发器）。事件通过 `net.kaleidoscope.cookery.util.EventUtils` 触发，可取消的事件被取消后会跳过对应行为，未取消时行为与原版一致。

| 事件                          | 触发时机                                              | 可取消                      |
| ----------------------------- | ----------------------------------------------------- | --------------------------- |
| `PotStirFryEvent`             | 玩家翻炒炒锅一次（`count` = 累计翻炒次数）            | ✅（取消则本次翻炒无效）     |
| `PotExtractDishEvent`         | 玩家从炒锅盛出成品（可改写 `dish`）                   | ✅                           |
| `StockpotExtractDishEvent`    | 玩家从高汤锅盛出成品（可改写 `dish`）                 | ✅                           |
| `ShawarmaExtractEvent`        | 玩家从沙威玛烤架取出成品（可改写 `product`）          | ✅                           |
| `SteamerBreakFullEvent`       | 玩家打破装满成品的蒸笼（`products` = 即将掉落的成品） | ✅（取消则跳过成品特殊掉落） |
| `MillstoneGrindCompleteEvent` | 石磨磨完一批产出成品（`player` 为空表示生物拉磨）     | ✅                           |
| `SickleHarvestEvent`          | 镰刀范围收割扫过单个候选方块（详见 [镰刀区域安全](sickle-region-safety.md)） | ✅（取消后可由第三方接管并设置 `costDurability`） |

```java
@EventHandler
public void onExtract(PotExtractDishEvent event) {
    event.setDish(event.dish());  // 可改写成品
    // event.setCancelled(true);  // 或阻止盛出
}
```

### 运行时注册表

`net.kaleidoscope.cookery.api.KaleidoscopeCookeryAPI` 是给别的插件用的唯一入口，**不要去 import controller / behavior 包里的类**。
下面这些注册表由插件与配置共用，别的插件可以在自己 `onEnable` 阶段往里加东西。

| 入口 | 返回 | 能做什么 |
| ---- | ---- | -------- |
| `KaleidoscopeCookeryAPI.plugin()` | `Plugin` | 拿到插件实例 |
| `KaleidoscopeCookeryAPI.itemTags()` | `ItemTags` | 读写物品标签，就是配置里 `#kaleidoscopecookery:xxx` 那一套 |
| `KaleidoscopeCookeryAPI.blockTags()` | `BlockTags` | 读写方块标签，如水田的 `kaleidoscopecookery:tillable` |
| `KaleidoscopeCookeryAPI.entityProperties()` | `EntityProperties` | 给 `entity_properties` 战利品条件注册自定义实体状态 |
| `KaleidoscopeCookeryAPI.choppingBoardKnives()` | `ChoppingBoardKnives` | 运行时往砧板加 / 删菜刀 |
| `KaleidoscopeCookeryAPI.millstoneAnimals()` | `MillstoneAnimals` | 注册能拉磨的生物，或挂一个 `Provider` 动态判定（MythicMobs 之类） |
| `KaleidoscopeCookeryAPI.potCookConditions()` | `PotCookConditions` | 追加炒锅的开火判定 |
| `KaleidoscopeCookeryAPI.foodRecipes()` | `FoodRecipeRegistry` | 查已加载的全部烹饪配方 |
| `KaleidoscopeCookeryAPI.applianceFoods()` | `ApplianceFoodRegistry` | 查 / 改各厨具的可下锅食材白名单 |
| `KaleidoscopeCookeryAPI.soupBases()` | `SoupBaseRegistry` | 查 / 改高汤锅的汤底表 |
| `KaleidoscopeCookeryAPI.recipeMenuStyle()` | `RecipeMenuStyle` | 换食谱菜单的按钮材质 / 标题 / 厨具名 |
| `KaleidoscopeCookeryAPI.recipeMenuHooks()` | `RecipeMenuHooks` | 用自己的界面整个接管食谱菜单 |

```java
import net.kaleidoscope.cookery.api.KaleidoscopeCookeryAPI;
import net.momirealms.craftengine.core.util.Key;

// 往"菜刀"标签里加一把自己插件的刀 砧板立刻认它
KaleidoscopeCookeryAPI.itemTags().add(
        Key.of("kaleidoscopecookery:kitchen_knife"),
        java.util.List.of("craftengine:myplugin:obsidian_knife"));

// 让熊猫也能拉磨
KaleidoscopeCookeryAPI.millstoneAnimals()
        .register(org.bukkit.entity.EntityType.PANDA, 35, true, false);

// 注册其它插件的实体状态 注册后重载 CE 配置即可在战利品条件中使用
KaleidoscopeCookeryAPI.entityProperties().register(
        "myplugin:is_special",
        entity -> entity.getScoreboardTags().contains("special"));
```

实体状态条件使用本插件命名空间，未写命名空间的 flag 按 `minecraft` 处理：

```yaml
- type: kaleidoscopecookery:entity_properties
  predicate:
    flags:
      is_on_fire: true
      myplugin:is_special: false
```

内置 flag 包括燃烧、潜行、疾跑、游泳、幼年/成年、着地、水下、岩浆、雨中、细雪、冰冻、隐身、发光、无敌、静音、重力、乘坐、死亡、有效、持久化、视觉火焰、滑翔、激流、睡眠、攀爬、AI、碰撞、拴绳、跳跃、使用物品、繁殖、年龄锁定、感知、攻击性、左利手、拾取物品、日光、驯服、坐下、飞行与格挡状态。未知 flag 会在配置解析期直接报错。

> `itemTags()` 与配置文件里的 `item_tags` 段共用同一个注册表。执行 `/ce reload all` 会先清空再按配置重建，**代码里注册的内容会被冲掉**——所以要在重载后重新注册，或干脆写进 `configuration/tag/` 的 yml 里。

### 普通玩家看不到附属配方？

`/kcfood` 是 `/kcrecipe` 的别名。浏览权限默认仅 OP 拥有，不包含配方编辑或管理权限。

- **一次开放全部：** `kaleidoscopecookery.recipe.browse.all` 允许浏览厨房及已接入配方中心的附属。后续接入的新模块也会自动可见。使用 LuckPerms 时可在控制台执行 `lp group default permission set kaleidoscopecookery.recipe.browse.all true`。
- **按模块开放：** 只给 `kaleidoscopecookery.recipe.browse` 时只能看厨房；再给 `<附属命名空间>.recipe.browse` 才能从厨房首页进入该附属。没有可见附属时，不显示「附属配方」按钮。
- **排除个别模块：** 给全局权限后，把相应 `<附属命名空间>.recipe.browse` 显式设为 `false`。取消此单独设置即可恢复继承；只把全局节点设为 `false` 不会撤销单独授予的模块权限。

首页、全局查询、`/kcfood craft`、`/kcguide`、附属快捷命令与命令补全均按当前浏览权限过滤。更改授权后请重新打开菜单。编辑仍须单独授予 `kaleidoscopecookery.recipe.edit`。

在 `/kcrecipe`、`/kcfood` 和 `/kcguide` 的浏览页，创造模式玩家同时拥有物品所属模块的浏览权限与 `craftengine.browser.get_item` 时，可以对带领取提示的物品按 **Shift + 左键** 取一个、**Shift + 右键** 取一组。按物品定义生成，不复制预览名称、配方说明或临时状态。生存模式、仅浏览权限以及编辑按钮不提供此操作。

### 🎨 改食谱菜单（`/kcrecipe`）

有三种改法，从简单到彻底：**改配置** → **调 API 换皮** → **自己写整个界面**。三者可以混用。

#### 一、只改外观：写 `config.yml`（不用写代码）

打开 `plugins/KaleidoscopeCookeryPlugin/config.yml`，找到 `recipe_menu` 段：

```yaml
recipe_menu:
  # 按钮材质 原版 id 与 CraftEngine 自定义 id 都行
  buttons:
    back: "minecraft:barrier"
    next_page: "minecraft:feather"
    filler: "minecraft:black_stained_glass_pane"
    quality_hint: "kaleidoscopecookery:recipe_quality_hint"

  # 厨具图标与名字 两项都可以只写一个
  appliances:
    pot:
      icon: "minecraft:cauldron"
      name: "铁锅"
    millstone:
      name: "磨盘"

  # 界面标题 支持 MiniMessage 标签
  titles:
    home_browse: "<gold><bold>菜谱大全"
    list_browse: "<yellow><appliance></yellow> 共 <count> 道"
```

改完执行 `/ce reload all` 生效，**不用重启**。写错的按钮名、界面名或物品 id 会在控制台打一条警告并跳过那一条，不会影响其它项。

可用的名字：

| 类别 | 可用名 |
| ---- | ------ |
| `buttons` | `filler` `invalid` `back` `previous_page` `next_page` `create` `save` `delete` `add` `count` `mode` `rotation` `liquid` `carrier_none` `equivalent_foods` `seasonings` `quality_hint` |
| `appliances` | `pot` `stockpot` `steamer` `shawarma` `millstone` `chopping_board` `teapot` |
| `titles` | `home_browse` `home_edit` `list_browse` `list_edit` `create_pick_type` `detail_accurate` `detail_flex` `detail_chopping` `detail_teapot` `soup_base` `food_group` |

标题占位符：`<appliance>` 厨具名、`<count>` 条目数、`<recipe>` 成品物品名。不写颜色标签时保持内置的深灰色。键名同时支持下划线与连字符（`next_page` 与 `next-page` 等价）。

#### 二、插件换皮：`RecipeMenuStyle`

和上面能改的东西一样，只是从代码里改。适合做成"主题包"随插件分发。

```java
import net.kaleidoscope.cookery.api.KaleidoscopeCookeryAPI;
import net.kaleidoscope.cookery.api.ui.*;
import net.kaleidoscope.cookery.recipe.ApplianceType;
import net.momirealms.craftengine.core.util.Key;

RecipeMenuStyle style = KaleidoscopeCookeryAPI.recipeMenuStyle();
style.icon(MenuButton.BACK, Key.of("myplugin:fancy_arrow"));
style.applianceIcon(ApplianceType.POT, Key.of("minecraft:cauldron"));
style.applianceName(ApplianceType.POT, "铁锅");
style.title(MenuScreen.LIST_BROWSE, "<gold><appliance></gold> 共 <count> 条");

// 自定义菜单显示具体液体时用这个：water/lava 与 water_bucket/lava_bucket 都支持
Key liquidIcon = style.liquidIcon(recipe.fluid());

style.icon(MenuButton.BACK, null);  // 传 null 还原这一项
style.reset();                      // 还原全部 API 设置
```

> **优先级：API > config.yml > 内置默认。**
> 两层是分开存的，所以 `/ce reload all` 重读配置**不会**冲掉插件设的值；反过来 `reset()` 也只清 API 那一层，配置里写的照常生效。

#### 三、整个接管：`RecipeMenuProvider`

想完全自己画界面就用这个。三个可接管点各自独立，**默认全部返回 `false` 表示不接管**，只重写想换掉的那个。

```java
KaleidoscopeCookeryAPI.recipeMenuHooks().provider(new RecipeMenuProvider() {
    @Override
    public boolean openHome(Player player, boolean editable) {
        if (editable) {
            return false;          // 编辑模式仍走内置菜单
        }
        myBrowseMenu.open(player);
        return true;               // 浏览模式我自己来
    }

    @Override
    public boolean openDetail(Player player, ApplianceType cook, Key recipeId) {
        myDetailMenu.open(player, recipeId);
        return true;
    }
});
```

| 方法 | 什么时候调 |
| ---- | ---------- |
| `openHome(player, editable)` | 玩家执行 `/kcrecipe`，选厨具那一屏 |
| `openList(player, cook, editable)` | 点进某个厨具的配方列表 |
| `openDetail(player, cook, recipeId)` | 点开某条配方的详情 |

要用的数据从 `KaleidoscopeCookeryAPI.foodRecipes()` 拿，别去 import `ui` 包里的类。接管方显示配方的实际液体时应调用 `KaleidoscopeCookeryAPI.recipeMenuStyle().liquidIcon(liquid)`；茶壶配方给的是 `minecraft:water` / `minecraft:lava` 这类流体 ID，高汤锅给的是 `minecraft:water_bucket` / `minecraft:lava_bucket` 这类桶物品 ID。`icon(MenuButton.LIQUID)` 只表示通用入口或尚未选择液体时的默认图标，不能拿它画每条配方，否则岩浆也会显示成水桶。

回调运行在**触发菜单的那个线程**，也就是拥有该玩家的 region 线程，直接 `player.openInventory(...)` 即可，不要自己切线程。

外部实现如果抛异常，插件会打一条警告并**自动回落到内置菜单**，不会把玩家卡在没有界面的状态。同一时刻只能有一个 provider，重复注册会替换掉前一个；传 `null` 即撤销。

### 📚 共享核心库 `kaleidoscope-lib` 与扩展 SPI

`KaleidoscopeCookeryPlugin` 内置共享运行库 **`net.kaleidoscope:kaleidoscope-lib`**（不进行包名重定位，完整接口签名与接入示例详见 **[开发者 API 手册](DEVELOPER_API.md)**），所有森罗系列附属插件在编译期以 `compileOnly` 依赖、运行期直接共享以下核心契约：

| 核心类 | 包路径 | 职责与核心能力 |
| --- | --- | --- |
| `FeatureSwitches` | `net.kaleidoscope.lib.plugin` | 每个插件独立持有 `features()`；`enabled("key")` 缺项默认开启，`enabled("key", false)` 可指定缺省值，`bind("key")` 返回随热重载更新的 `BooleanSupplier`。在监听器创建时绑定，不要在每次 tick 重新绑定或缓存布尔值。 |
| `KaleidoscopeLibVersion` | `net.kaleidoscope.lib.plugin` | 运行时 ABI 契约（当前 `API_LEVEL = 14`、`VERSION = "26.12.20"`、`RECOMMENDED_SERVER_SIDE_BLOCKS = 16000`），提供 `check(...)`、`requireApiLevel(...)` 与 `warnIfServerSideBlocksLow(...)` 容量自检 |
| `AddonPlugin` | `net.kaleidoscope.lib.plugin` | 系列附属插件统一基类，封装托管资源包安装（`ContentInstaller`）、受管配置解析器生命周期（`ManagedConfigParser`）、Paper/Bukkit 命令注册、可选工作台/食谱书/效果配置/玩偶/菜刀/战利品装配、`ClientEnhancedHandshake` 握手及关服自动清理 |
| `SourceFoodEffectProfiles` | `net.kaleidoscope.lib.effect` | 统一的 `<namespace>:food_effects` 配置段解析器（继承 `RetainingSectionParser`，重载失败自动保留旧快照），支持 `source_quality` 品质时长缩放（`SCALE_FINITE` / `STRICT`）、原版药水与 `EffectService` 本地优先效果分发及保鲜效果联动 |
| `GridMultiBlockStructure` | `net.kaleidoscope.lib.block` | 共享水平多方块结构辅助（内置 2×2 餐桌 `TABLE_2X2_PARTS` 工厂），提供原子化多格破坏权限快照校验（同时拦截 `CustomBlockBreakEvent` 与 `BlockBreakEvent`）与 Folia 跨区域安全重验证 |
| `SourceRecipeDiscovery` | `net.kaleidoscope.lib.recipe` | 统一的 CraftEngine 配方书解锁桥接，支持静态 `inputs` 与动态 `item`/`tag` + `fallback_items` 规则、按玩家 `BitSet` 缓存（退出即清理）与 CE 重载时自动重建标签索引 |
| `CraftEngineRecipeEntries` | `net.kaleidoscope.lib.recipe` | 将 CraftEngine 的熔炉/烟熏/营火/高炉、有序/无序合成及锻造配方统一转换为 `RecipeEntry`，供 `RecipeHub` 与各附属食谱指南展示 |
| `BlockHudProvider` | `net.kaleidoscope.lib.hud` | 面向 [`KaleidoscopeClientEnhanced_Mod`](https://github.com/KaleidoscopePluginStudio/KaleidoscopeClientEnhanced_Mod) 的注视方块 HUD 卡片扩展点（协议频道 `ict_kaleidoscope:block_hud/v1`，配合 `BlockHudService` / `BlockHudSnapshot` / `BlockHudAccess`）。主方块权限在玩家所属区域线程统一校验；厨房通过 `CookeryBlockHudProvider` 为炒锅、高汤锅、蒸笼、厨架、油壶、搪瓷盆、茶壶、茶杯垫、砧板、果篮、厨具架、烤肉架、竹匾、垃圾桶、石磨、菜谱板提供实时卡片 |

在厨房主插件侧，**`net.kaleidoscope.cookery.api.CookeryExtensionRegistry`** 还提供面向附属插件的类型化扩展 SPI（无需字节码 Hook，插件卸载时调用 `unregisterAll(plugin)` 自动注销）：

- `registerPotExtension(plugin, PotExtension)` / `registerStockpotExtension(plugin, StockpotExtension)`：挂接炒锅与高汤锅的生命周期、自定义 NBT 存取、投料/配方前拦截、成品与盛出物品转换。
- `registerChoppingExtension(plugin, ChoppingExtension)`：定制砧板切割音效、配方转换与切割前钩子。
- `registerIngredientAlias(plugin, alias, canonical)`：为配方匹配注册原料等价别名。
- `registerSoilSeedOverride(plugin, seedItem, soils, alternateBlock)`：为 `kaleidoscopecookery:soil_seed` 种子行为按土壤类型重定向种植方块。
- `registerTeapotCadencePrefix(plugin, prefix)`：为指定 ID 前缀的茶壶配方启用原版茶包熬煮节奏。

### 自定义配置段

插件向 CraftEngine 注册了多个自定义配置段，可以出现在资源包的任意 yml 里：

| 配置段 | 内容 | 现在写在哪 |
| ------ | ---- | ---------- |
| `item_tags` | 物品标签 | `configuration/tag/kitchenware.yml` |
| `block_tags` | 方块标签 | `configuration/tag/blocks.yml` |
| `millstone_animals` | 能拉磨的生物与转速 | `configuration/entity/millstone_animals.yml` |
| `pot_food_raw` / `stock_food_raw` | 炒锅 / 高汤锅的可下锅食材白名单与汤底表 | `configuration/recipe/pot.yml`、`stockpot.yml` |
| `pot_flex_foods` / `stock_flex_foods` | 炒锅 / 高汤锅的模糊配方 | `configuration/recipe/` |
| `pot_exact_foods` / `stock_exact_foods` | 炒锅 / 高汤锅的固定多原料精确配方（含高汤锅 `syrup: true` 糖浆配方） | `configuration/recipe/`（详见 [EXACT_RECIPES.md](EXACT_RECIPES.md)） |
| `stock_visuals` | 高汤锅特定配方的炖煮中 / 完成阶段液面展示模型 | 托管包 `configuration/recipe/source_stockpot_visuals.yml`、`source_sugar_syrup.yml` |
| `source_fuzzy_foods` / `conditional_exact_foods` / `ingredient_models` | 原版风格模糊配方、条件精确配方与锅内食材展示模型映射 | 托管包 `configuration/recipe/`、`render/` |
| `accurate_foods` | 蒸笼 / 石磨 / 烤肉塔的精准配方 | `configuration/recipe/generated_*.yml` |
| `chopping_board_raws` | 砧板配方 | `configuration/recipe/generated_chopping_board.yml` |
| `teapot_liquid` / `tea_cup` / `teapot_result` | 茶壶液体、杯中展示、茶配方 | `configuration/recipe/teapot.yml` 等 |
| `dish_carrier` | 吃完退还什么容器 | `configuration/dish/dish_carrier.yml` |
| `equivalent_foods` / `seasonings` | 等效食物表与调味品表 | `configuration/tag/food_groups.yml` |
| `kaleidoscopecookery:source_food_effects` | 厨房食物/盘菜/茶饮的原版与自定义效果配置 | 托管包 `configuration/food/source_effects.yml` |

---

## 🥣 退还容器 `dish_carrier`

吃完一道菜退还碗、茶杯、竹筒这类容器。物品菜与家具菜两条进食路径查同一张表，不往物品里存 NBT，所以改完 `/ce reload all` 老物品也跟着走。

容器**掉在吃完的位置**，不直接进背包：手持物品吃完掉在玩家脚下，摆盘家具菜掉在家具处——和同一段 `eat_functions` 里 `drop_loot` 掉 `eaten_pools` 的位置一致，所以碗会和骨头、竹子这类副产物落在一起。

炒锅与高汤锅的模糊配方自带 `carrier`，会自动进表，**不用在这里重复写**。合成、蒸笼、茶壶这三条路没有 `carrier` 字段，只能在这里补：

```yaml
# configuration/dish/dish_carrier.yml
dish_carrier:
  kaleidoscopecookery:barley_tea: kaleidoscopecookery:empty_cup
  kaleidoscopecookery:bamboo_tube_rice: minecraft:bamboo
  kaleidoscopecookery:braised_beef_rice_bowl: minecraft:bowl
```

键是成品 id，值是退还的物品 id，两边都支持原版与 CraftEngine 自定义物品。同一个成品在这里和模糊配方里都写了的话，**以这里为准**。

> ⚠️ 自带 `use_remainder` 的原版物品（谜之炖菜等）别写进来，原版已经会退一个，写了就退两个。炒锅的失败与烧糊产物（谜之炒菜、黑暗料理）是自定义物品，没有这层，需要在这里补。

---

## 🧱 核心方块状态契约（v26.12.14）

为大幅压缩 CraftEngine 内部方块状态占用（配合多包联装推荐 `serverside-blocks: 16000`），多个核心方块采用了精简状态属性与 BlockEntity NBT 持久化设计。自定义配置或覆写资源包时请严格遵循下表属性契约：

| 方块 / 行为 | 方块状态属性 | 持久化与视觉实现要点 |
| --- | --- | --- |
| **可摆放盘菜** `kaleidoscopecookery:source_dish` | `facing`（4-direction）、`bites`（int）——**不再声明 `quality` 方块状态属性** | 品质（`0..4`，默认 `4`）由轻量非 tick `SourceDishController` 存入 BlockEntity NBT（`quality` 键），节省 1,744+ 内部方块状态；破坏掉落通过 `kaleidoscopecookery:source_dish_quality` 掉落函数还原品质标签；支持 `wide: true` 双格盘菜与红石比较器信号 |
| **茶杯托盘** `kaleidoscopecookery:source_teacup` | 盛茶方块：`facing` + 压缩字符串 `cups`（`max-cups: 4` 时为 `1_1..4_4` 共 10 态；`max-cups: 6` 时支持 `1_1..6_6` 有效组合，代码亦兼容 `cup_count`+`tea_count` 拆分写法）；空杯堆 `empty_cup_stack`（`empty: true`）：`facing` + 整数 `cup_count`（`1..4`） | 盛满茶壶右键可直接向空杯或未满托盘倒茶，空手/潜行右键逐杯取回；空杯堆达到 4 杯上限，取走最后一杯有茶的杯子时自动切回 `empty_cup_stack` |
| **蒸笼** `kaleidoscopecookery:steamer` | `type: string`（仅 `bottom` / `double`）、`has_lid`、`has_base`、`facing` | 默认半格共用 `soul_campfire[facing=north,lit=false,signal_fire=true,waterlogged=false]`，整格共用干铜格栅，笼体由静态展示绘制。仅 `rendering.steamer-terrain: true` 使用半格感测体 16 槽（载体光级 1，实际发光 0）和整格 `auto_state: non_tintable_leaves`；保留 `crop/block_state_mappings.yml` 中的感测体映射 |
| **水稻** `kaleidoscopecookery:rice_crop` | 单属性 21 态 `stage`：`down_0..down_7`、`middle_0..middle_7`、`up_hidden`、`up_4..up_7` | 下段挂载共享透明海带槽（`auto_state: kelp / kaleidoscope/hidden_kelp_wet`）实现水田含水表现，中段使用透明作物/甘蔗槽，隐藏顶段使用 `minecraft:light[level=0,waterlogged=false]`；支持周围鱼类/蝌蚪/美西螈加速生长与网格合并夜间蛙鸣 |
| **高汤锅** `kaleidoscopecookery:stockpot` | `facing`、`has_lid`、`mount`（`none` / `base` / `chains`） | 支架与吊链合并为互斥 `mount` 属性；支持 `stock_exact_foods` 中的 `syrup: true` 熬糖浆与 `stock_visuals` 阶段展示模型 |
| **茶壶** `kaleidoscopecookery:teapot` | 单属性 `mount`（`none` / `north_base` / `south_base` / `east_base` / `west_base` / `chains`） | 与油壶共用熄灭的透明灵魂营火载体，服务端与增强端按壶身选取，行走碰撞与无模组客户端一致；壶身与盖子动画由 BlockEntity 展示元素驱动 |
| **长板凳** `kaleidoscopecookery:long_bench` | `bench_axis`（`x` / `z`）、`position`（`0..3`，对应 `single`/`left`/`middle`/`right`） | 共 8 态自动沿同轴拼接，配合 `seat_block` 提供坐姿交互与原生半高碰撞箱 |
| **茶旗** `kaleidoscopecookery:tea_banner` | 仅 `wall`（boolean，`false` 落地 / `true` 挂墙） | 水平朝向 `facing`、16 色底布与 9 种旗帜图案全部存于 `TeaBannerController` BlockEntity NBT；透明藤蔓载体无实体碰撞，破坏时由 `kaleidoscopecookery:tea_banner_state` 掉落函数保留外观到物品 |
| **厨架** `kaleidoscopecookery:kitchen_shelf` | `facing`（4-direction）、`part`（`single` / `left` / `middle` / `right`） | 单种物品最高存 256 件、潜行独立放置标记（不拼接）与红石边沿状态全部存于 `KitchenShelfController` BlockEntity NBT；支持非正面相邻容器每 83 tick 自动补货（单次最多 16 件）、红石上升沿 4 tick 延迟整排发射、以及手持已记录菜谱右键通过 `KitchenShelfDispense` 跨整排厨架按需全量配料发射 |
| **糖葫芦/裹糖串** `kaleidoscopecookery:candied_skewer_block` | `facing`（4-direction）、`count`（int，依串类上限如 `1..5` / `1..4` / `1..12`） | 无碰撞（`sugar_cane` 透明载体），右键方块顶面放立式方块、侧面放侧式方块，支持叠加与 `kaleidoscopecookery:candied_skewer_drop` 按 `count` 全量掉落 |
| **八仙桌 / 竹匾 / 茶树** | 八仙桌：`facing` + `part`（2×2 四格）；竹匾：`stand`（boolean）；茶树：`age`（`0..5`） | 八仙桌基于 `kaleidoscope-lib` 的 `GridMultiBlockStructure` 实现原子化 2×2 放置与破坏权限保护；竹匾由 BlockEntity 管理 4 槽晾晒；茶树支持骨粉催熟与采摘茶叶 |

---

## 🎛️ 行为（behaviors）配置参考

下列配置写在 CraftEngine 的方块 / 家具 / 物品定义里的 `behaviors:` 段。键名同时支持下划线与连字符两种写法（`stir_fry_count` 与 `stir-fry-count` 等价）。下面列出的都是**默认值**，只写与默认不同的那几项即可。

> **文案不在这里配。** 所有玩家可见的提示语都走翻译键，翻译键定义在 `net.kaleidoscope.cookery.util.MessageKeys`，文案本体在 `configuration/lang/*.yml`。想改提示语就去改 lang 文件，行为段里写 `msg_xxx` 是没用的。

> **`animation_view_distance`**（仅**有动画**的机型：炒锅、高汤锅、沙威玛、石磨、垃圾桶、茶壶）：动画帧发包的区块视距，切比雪夫距离，默认 `1`。离机型超过该区块距离的玩家不再收到动画包——反正太远也渲染不出来。想更远可见就调大，想进一步省发包就调小。
>
> **粒子发包不受此项控制**：所有机型的粒子统一只发给粒子点约 8 格球形范围内的玩家（Paper `ParticleBuilder.receivers`），固定不可配。所以纯出粒子、无动画的机型（炉灶、蒸笼、砧板）**没有** `animation_view_distance` 这一项。

### 🥘 炒锅 `kaleidoscopecookery:cooking_pot`

倒油、翻炒、投料、盛出、记录食谱。长按锅铲可以连续翻炒，翻炒动画期间不会重复计次或扣耐久。定时配方达到所需次数后仍需保持热源，等待倒计时结束；出锅后按配方空手或用容器盛出。

空手取回锅里的原料与盛出成品是两种操作。炒锅已有油时取回原料会尝试造成 2 点伤害，不是随机触发；正常盛出成品不会触发这段伤害。

```yaml
behaviors:
  - type: kaleidoscopecookery:cooking_pot
    stir_fry_count: 6            # 出锅所需翻炒次数
    cook_done_time: 200          # 出锅后多少 tick 进入烧焦阶段（-1 = 永不烧焦）
    burnt_to_charcoal_time: 400  # 烧焦后多少 tick 变成木炭
    animation_view_distance: 1   # 翻炒动画发包视距（区块）
    stir_fry_damage_chance: 0.25 # 每次翻炒磨损锅铲的概率（0 = 不磨损，创造模式恒不磨损）
    stir_fry_damage: 1           # 磨损时扣多少点耐久
    # 配不出菜时的产物，以及盛它要拿什么。容器写 minecraft:air 表示空手就能盛
    failed_result_item: kaleidoscopecookery:suspicious_stir_fry
    failed_result_carrier: minecraft:bowl
    # 出锅后过了盛出窗口烧糊的产物
    burnt_result_item: kaleidoscopecookery:dark_cuisine
    burnt_result_carrier: minecraft:bowl
    oil_item: kaleidoscopecookery:oil
    shovel_item: kaleidoscopecookery:kitchen_shovel_no_oil          # 锅铲物品，油状态存在物品上
    shovel_oil_model: kaleidoscopecookery:kitchen_shovel_has_oil    # 沾油时切到的 item_model
    oil_pot_item: kaleidoscopecookery:oil_pot
    oil_pot_empty_item: kaleidoscopecookery:oil_pot_empty
    recipe_item_no_recipe: kaleidoscopecookery:recipe_item_no_recipe
    recipe_item_has_recipe: kaleidoscopecookery:recipe_item_has_recipe
    bowl_item: minecraft:bowl    # 只是默认盛具 每道菜实际用什么由配方的 carrier 决定
```

### 🔥 炉灶 `kaleidoscopecookery:stove`

放置时沿用 `states.properties.lit.default`（默认 `true`），已有方块不变。打火石 / 火焰弹点火，铲子、降雨或上方水流熄火；光级随 `lit` 在 13 和 0 之间切换。

```yaml
behaviors:
  - type: kaleidoscopecookery:stove
    extinguish_kitchen_shovel_item: kaleidoscopecookery:kitchen_shovel_no_oil  # 原版各种铲子始终可熄火，沾了油的锅铲不能
    shovel_oil_model: kaleidoscopecookery:kitchen_shovel_has_oil               # 判断锅铲沾没沾油，与锅保持一致
    particle_interval: 20        # 每隔多少 tick 出一次火焰/烟雾 越大发包越少
    particle_count: 3            # 一个包内塞几颗粒子 越大越密但不增发包
```

### 🫕 搪瓷盆 `kaleidoscopecookery:cooking_enamel_basin`

右键开合、加油 / 取油、厨铲沾油。

```yaml
behaviors:
  - type: kaleidoscopecookery:cooking_enamel_basin
    max_oil: 16                  # 盆的油容量上限
    oil_item: kaleidoscopecookery:oil
    shovel_item: kaleidoscopecookery:kitchen_shovel_no_oil
    shovel_oil_model: kaleidoscopecookery:kitchen_shovel_has_oil
```

> 锅铲已合并成一个物品，沾没沾油存在物品上，靠切 `item_model` 换外观。
> `shovel_oil_model` 指向的模型由 `kitchen_shovel_has_oil` 这个物品定义生成，
> 旧沾油锅铲的同名模型条目用于兼容现有物品；移除该模型会导致沾油铲显示为缺失模型。

### 🍲 高汤锅 `kaleidoscopecookery:stockpot`

盖 / 揭锅盖、加 / 舀汤底、加 / 取食材、盛出成品。

```yaml
behaviors:
  - type: kaleidoscopecookery:stockpot
    cooking_time: 400            # 盖盖后多少 tick 炖煮完成
    particle_interval: 20
    particle_count: 3
    animation_view_distance: 1
    lid_item: kaleidoscopecookery:stockpot_lid
    bowl_item: minecraft:bowl
    recipe_item_no_recipe: kaleidoscopecookery:recipe_item_no_recipe
    recipe_item_has_recipe: kaleidoscopecookery:recipe_item_has_recipe
    # 配不出菜时的产物，以及盛它要拿什么。容器写 minecraft:air 表示空手就能盛
    failed_result_item: minecraft:suspicious_stew
    failed_result_carrier: minecraft:bowl
```

> 高汤锅的失败产物默认是原版**谜之炖菜**，它自带 `use_remainder`，吃完原版会自己退一个碗，所以**别**再写进 `dish_carrier`。换成自定义物品的话就需要在那边补一条。

### 🫔 蒸笼 `kaleidoscopecookery:steamer`

右键放料 / 取料、盖盖子、堆叠蒸笼，失去支撑时掉落。

```yaml
behaviors:
  - type: kaleidoscopecookery:steamer
    cooking_time: 200            # 每个食材蒸熟所需 tick
    campfire_stack_height: 8     # 在篝火等热源上最多叠几层
    stove_stack_height: 16       # 在炉灶上最多叠几层
    particle_interval: 20
    particle_count: 3
```

### 🔪 砧板 `kaleidoscopecookery:chopping_board`

右键放原料、手持菜刀逐刀切割、切满产出加权成品、空手取回未切完的料。

```yaml
behaviors:
  - type: kaleidoscopecookery:chopping_board
    # 不写这一项时默认就认 #kaleidoscopecookery:kitchen_knife 这个标签
    knives:
      - "#kaleidoscopecookery:kitchen_knife"
      - "craftengine:otherplugin:custom_knife"
      - othermod:steel_knife
      - minecraft:iron_sword
```

> 想加一把新菜刀，正常做法是往 `configuration/tag/kitchenware.yml` 的 `kaleidoscopecookery:kitchen_knife` 里加一行，砧板这边不用动。见 [物品标签](#-物品标签-item_tags)。

### 🍢 沙威玛烤架 `kaleidoscopecookery:shawarma_spit`

右键放料 / 取料，红石信号控制旋转，上下两半联动。

```yaml
behaviors:
  - type: kaleidoscopecookery:shawarma_spit
    grill_time: 300              # 每个食材烤熟所需 tick
    animation_view_distance: 1
```

### 🪨 石磨 `kaleidoscopecookery:millstone`

玩家推磨或拴绳牵生物拉磨研磨食材。**研磨按圈数产出**：转满所需圈数产出一批，真实耗时由拉磨者的转速（秒/圈）决定——转得慢就产得慢。转速见下方 `millstone_animals`；玩家与村民被打时会临时加速到骡子的速度。每种食材的所需圈数默认取 `grind_rotations`，精准配方可用 `rotations` 各自覆盖。

```yaml
behaviors:
  - type: kaleidoscopecookery:millstone
    grind_rotations: 4                       # 每批产出所需圈数 精准配方可用 rotations 覆盖
    animation_view_distance: 1
    stick_item: show:new_millstone_stick     # 中心自转棍展示模型
    stick2_item: show:new_millstone_stick2   # 公转支架展示模型
    stone_item: show:new_millstone_stone     # 横向滚动磨石展示模型
```

玩家推磨的手感调参（除非要改推磨判定，否则别动）：

```yaml
    push_bar_length: 2.5         # 推杆长度 也就是玩家绕磨心走的半径 默认同 orbit_radius
    push_contact_tolerance: 20   # 玩家角度与推杆角度差多少度以内算贴着推杆
    push_lead_tolerance: 60      # 玩家最多能领先推杆多少度 超了就断开
    push_max_seconds: 3.5        # 玩家离开推杆多久后判定为停止推磨（秒）
    push_shove_strength: 0.45    # 推杆推着玩家走的力度
    push_resist_strength: 0.3    # 玩家推超前时的回拽力度
    push_angle_offset: 0         # 推杆视觉角与判定角的偏移（度）模型换了才需要改
```

#### 拉磨生物 `millstone_animals`

独立配置段，现在放在 `configuration/entity/millstone_animals.yml`。键名是 Bukkit 的 `EntityType`，小写。不写这个文件就用内置默认值。

```yaml
millstone_animals:
  #牛
  cow:
    seconds: 40                 # 拉一圈所需秒数 数值越小越快
    allowed: true               # 是否允许该生物拉磨
    force_leash: false          # 原版不能被拴的生物 设 true 后手持拴绳右键可强制拴上
    interaction_disabled: true  # 拉磨时是否禁用对它的右键 驴骡开箱加料始终放行
    orbit_radius: 2.5           # 绕磨半径 即起始与行走位置离磨心的距离
```

内置默认（秒每圈）：骡 6、村民 7.5、驴 10、马 / 骷髅马 25、羊驼 / 行商羊驼 30、牛 / 哞菇 40、绵羊 / 山羊 50。村民 `force_leash: true`，其余为 false。

想接入 MythicMobs 等插件的自定义生物，注册一个 Provider 即可：

```java
import net.kaleidoscope.cookery.api.MillstoneAnimals;

// Profile(秒每圈, 是否允许, 是否强制拴绳, 是否禁右键, 绕磨半径)
MillstoneAnimals.instance().addProvider(entity ->
        isMyCustomMob(entity) ? new MillstoneAnimals.Profile(20, true, true, false, 3.0) : null);
```

石磨支持的生物的刷怪蛋右键石磨即可直接生成并开始拉磨。

### 🫖 茶壶 `kaleidoscopecookery:teapot`

壶身与盖子由假实体渲染，烧水动画与蒸汽粒子由这个行为发。

```yaml
behaviors:
  - type: kaleidoscopecookery:teapot
    animation_view_distance: 1
    particle_interval: 20
    particle_count: 3
```

### ☕ 茶杯垫 `kaleidoscopecookery:teacup_coaster`

右键放杯 / 倒茶 / 取茶。杯中茶水的展示模型由 `tea_cup` 配方段决定，这里只配空杯。

```yaml
behaviors:
  - type: kaleidoscopecookery:teacup_coaster
    empty_cup_display_model: show:empty_cup      # 空杯的展示模型
    empty_cup_item: kaleidoscopecookery:empty_cup # 取回时给玩家的物品
    cup_y_offset: 0.5            # 杯子相对垫子的高度
    cup_scale: 1.0               # 杯子缩放
```

### 🪑 椅子 `kaleidoscopecookery:chair`

家具行为。坐下由碰撞箱的 `seats` 提供，这个行为只管椅垫（右键地毯铺 / 换色，空手取回）。

```yaml
behaviors:
  - type: kaleidoscopecookery:chair
    carpet_offset: 0,0.5,0       # 椅垫相对家具原点的偏移
    carpet_scale: 1.0            # 椅垫缩放
    yaw_offset: 0                # 椅垫朝向偏移（度）
```

### 🗑️ 垃圾桶 `kaleidoscopecookery:trashcan`

家具行为。支持投放、取出与进入桶内躲藏。

- 手持物品右键投放，最多存 3 件，满了挤掉最旧的一件。
- 空手右键取出（倒序返还）。
- 跳起落到桶顶、落差大于 1 自动进入桶内：切旁观并把视角固定到桶口的相机实体，戴头盔由客户端渲染遮罩，潜行退出。
- 投放、取出、进入分别播放桶盖开合、进入摆动与占用待机动画；有玩家在里面时禁止投放取出，桶内掉落物对所有人隐藏（仍保存）。

```yaml
behaviors:
  - type: kaleidoscopecookery:trashcan
    animation_view_distance: 1
    helmet_item: kaleidoscopecookery:trashcan_helmet  # 躲进去时给玩家戴的头盔 遮罩靠它
    allow_hiding: true           # 躲桶会把玩家切成旁观 等于无冷却避难所 PvP 服可整个关掉
    hide_permission: ""          # 留空表示所有人都能躲 填权限节点则只放给有权限的人
```

> 遮罩复用装备遮盖层：资源包的 `assets/minecraft/textures/misc/zhezhao.png` 就是垃圾桶遮罩（透明缝隙版），由 `trashcan_helmet` 的 `camera_overlay` 指向。

### 🌾 稻草人 `kaleidoscopecookery:scarecrow`

家具行为。范围内耕地不被踩坏、鹦鹉停肩、三个装备槽（头 / 主手 / 副手）。

```yaml
behaviors:
  - type: kaleidoscopecookery:scarecrow
    protection_radius: 16        # 耕地保护半径
    parrot_perch: true           # 是否允许鹦鹉停在肩上
    parrot_scan_interval: 40     # 多少 tick 扫一次附近鹦鹉
    parrot_pickup_range: 2.0     # 鹦鹉被吸附上肩的距离
    shoulder_offset: 0.72,1.62,0 # 鹦鹉停肩的位置
    lantern_light: 15            # 手上挂灯笼时的发光等级
    interact_cooldown: 5         # 右键冷却 tick 防止一次点击触发两次
    body_offset: 0,0.5,0         # 身体展示模型的偏移
    slots:                       # 三个槽各自的展示参数与交互箱
      head:
        position: 0,2.25,0
        scale: 1.125
        item_transform: 5        # ItemDisplayContext 序号 0=NONE 2=三人称右手 5=头部
        yaw_offset: 180
        hitbox:
          template: kaleidoscopecookery:hitbox/scarecrow
          arguments:
            position: 0,1.65,0
            width: 0.7
```

`main_hand` 与 `off_hand` 写法相同，默认值见 `configuration/furniture/scarecrow.yml`。

### 🌶️ 悬挂串 `kaleidoscopecookery:hanging_string`

辣椒串、蘑菇串这类挂着的串。右键采摘一次，采过的段换成 `sheared` 外观，再摘整段消失。

```yaml
behaviors:
  - type: kaleidoscopecookery:hanging_string
    harvest_item: kaleidoscopecookery:red_chili   # 采摘掉什么 必填
    harvest_amount: 3                             # 一次掉几个
    harvest_sound: minecraft:block.sweet_berry_bush.pick_berries
```

### 🌱 作物收割 `kaleidoscopecookery:crop_harvest`

挂在作物方块上，成熟后右键直接收一茬并退回指定生长阶段，不用破坏重种。

```yaml
behaviors:
  - type: kaleidoscopecookery:crop_harvest
    hand_harvest: true           # 生菜在出厂模板中为 false
    reset_age: 5                 # 收割后退回第几阶段
    sound: minecraft:block.crop.break
    blacklist:                   # 手持这些东西时不走右键收割 免得和范围收割掉两份
      - "#kaleidoscopecookery:range_harvest_tool"
    loot:                        # 收割掉落 不写则用方块自己的掉落表
      pools:
        - rolls: 1
          entries:
            - type: item
              item: kaleidoscopecookery:tomato
```

### 🌾 水稻 `kaleidoscopecookery:rice_crop`

三段共用根部。手采默认只取一个稻穗，不给种子；镰刀使用成熟根部掉落表。生长倍率和手采数量请优先改 [crops.yml](CROPS.md)，以下为 CE 的底层行为示例。

```yaml
behaviors:
  - type: kaleidoscopecookery:rice_crop
    grow_speed: 0.0625           # 每次随机刻的生长概率
    light_requirement: 9         # 生长所需最低光照
    max_light_requirement: 15    # 生长所需最高光照
    bone_meal_age_bonus:         # 骨粉一次催熟几个阶段
      type: uniform
      min: 1
      max: 2
    booster_entities:            # 附近有这些生物时加速生长
      - minecraft:cod
      - minecraft:axolotl
    booster_radius: 1            # 加速生物的搜索半径
    booster_cache_ticks: 2000    # 生物扫描结果缓存多少 tick
    night_sound: kaleidoscopecookery:paddy   # 夜间蛙鸣音效 不写则不放
    night_sound_cell_size: 8     # 按多大的格子合并蛙鸣 避免一片稻田几百个声源
    night_sound_cooldown: 40     # 同一格子多少 tick 内只响一次
    night_sound_volume_step: 0.15  # 格子里每多一株音量加多少
    night_sound_max_bonus: 0.4     # 音量加成上限
    harvest_reset_age: 5         # 普通采摘回到 5/7；镰刀默认回到 0/7
    loot:                        # 普通采摘表与方块破坏表分开，避免手采额外获得种子
      pools:
        - rolls: 1
          entries:
            - type: item
              item: kaleidoscopecookery:rice_panicle
    harvest_blacklist:
      - "#kaleidoscopecookery:range_harvest_tool"
```

### 🪣 油壶 `kaleidoscopecookery:oil_pot` / `kaleidoscopecookery:oil_pot_item`

放地上的油壶方块（空手右键取油、手持油脂右键加油）与手上的油壶物品（耐久就是剩余油量）。**三处 `max_oil` 与物品的 `max_damage` 必须一致**，对不上会让耐久与油量的换算错位。

```yaml
# 物品行为 放下时把耐久换算成方块里的油量
behavior:
  type: kaleidoscopecookery:oil_pot_item
  max_oil: 256
  block:
    behaviors:
      # 方块行为
      - type: kaleidoscopecookery:oil_pot
        max_oil: 256
        oil_item: kaleidoscopecookery:oil
        pot_item: kaleidoscopecookery:oil_pot
        empty_pot_item: kaleidoscopecookery:oil_pot_empty
```

### 🌿 镰刀 `kaleidoscopecookery:sickle_range_harvest`

物品行为。右键范围收割作物。

```yaml
behavior:
  type: kaleidoscopecookery:sickle_range_harvest
  horizontal_radius: 2         # 水平半径 最大 8
  cooldown_ticks: 10           # 两次收割的冷却
  damage_item: true            # 是否扣耐久
  durability_per_use: 1        # 每次扣多少耐久
  crops:                       # 额外算作作物的方块 不写则用内置判定
    - minecraft:wheat
  bushes:                      # 额外算作灌木的方块
    - minecraft:sweet_berry_bush
  blacklist:                   # 不收割这些方块
    - minecraft:pitcher_crop
```

### 📦 叠放额外掉落 `kaleidoscopecookery:stacked_extra_drop`

给"一个方块其实是两层"的机型补掉落，例如整格蒸笼打掉要掉两个半格蒸笼。

```yaml
behaviors:
  - type: kaleidoscopecookery:stacked_extra_drop
    extra_drops:
      - property: type         # 看哪个方块状态属性
        value: double          # 等于这个值时
        item: kaleidoscopecookery:steamer   # 额外掉这个
        amount: 1
```

### 🗄️ 厨架 `kaleidoscopecookery:kitchen_shelf`

方块行为（无额外必填行为参数，需配合 `facing` 与 `part` 两个状态属性）。

- **自动拼接与独立放置**：普通放置会与左右同朝向的厨架自动拼接（`single` / `left` / `middle` / `right`，单排最多扫描 64 格）；**潜行放置**的厨架在 BlockEntity NBT 中记录 `sneak_placed`，始终保持 `single` 且不与两侧联动。
- **存取与自动补货**：普通右键存入/取出 1 件，潜行右键整组存入/取出（单格上限 `256` 件，完整保留物品组件与 NBT）；每 83 tick（按坐标错峰）自动从非正面相邻原版容器补货同种物品，单次最多补 16 件。
- **红石与菜谱配料发射（`KitchenShelfDispense`）**：
  - 红石上升沿触发 4 tick 延迟后，整排相连厨架同步向前发射 1 件物品；
  - **手持已记录食谱的菜谱物品右键任意一格相连厨架**时，默认每个匹配的厨架各发射一件。若设 `features.shelf-exact-quantities: true`，`KitchenShelfDispense` 会先聚合食谱中全部原料的精确需求量（包含重复原料），再跨整排相连厨架按库存依次分配并按合法最大堆叠数拆堆弹出全部所需原料。

### 🍡 糖葫芦与裹糖水果串 `kaleidoscopecookery:candied_skewer_item` / `kaleidoscopecookery:candied_skewer_block`

对准方块右键放置，对空气长按右键食用，并可附加近战命中药水效果；方块行为支持同款叠加、空手单根取回与破坏按 `count` 全量掉落（配合掉落函数 `kaleidoscopecookery:candied_skewer_drop`）。

```yaml
# 物品行为
behavior:
  type: kaleidoscopecookery:candied_skewer_item
  upright_block: kaleidoscopecookery:candied_apple_skewer_upright
  side_block: kaleidoscopecookery:candied_apple_skewer_side
  attack_effect: minecraft:poison      # 可选 近战攻击附加效果
  attack_effect_duration: 100          # 可选 效果时长（tick，默认 100）
  attack_effect_amplifier: 0           # 可选 效果等级（默认 0）

# 方块行为
behavior:
  type: kaleidoscopecookery:candied_skewer_block
  item: kaleidoscopecookery:candied_apple_skewer   # 对应物品 id（必填）
  max_count: 5                                     # 单格最大堆叠数（默认取 count 属性上限）
  count_property: count                            # 计数状态属性名（默认 count）
```

### 🧩 其它行为

无必填自定义参数或仅需极简参数的常用行为：

| 行为 | 用在哪 | 说明 |
| ---- | ------ | ---- |
| `kaleidoscopecookery:kitchenware_racks` | 厨具架 | 左右双槽挂架 |
| `kaleidoscopecookery:recipe_furniture` | 菜谱板家具 | 展示已记录食谱 |
| `kaleidoscopecookery:fruit_basket` | 果篮 | 8 槽收纳，支持与午餐袋双向转移与猫咪互动 |
| `kaleidoscopecookery:table` | 餐桌 | 餐桌拼接与 16 色桌布 |
| `kaleidoscopecookery:transmutation_lunch_bag` | 嬗变饭袋 | 24 槽混合食物与药水便携袋 |
| `kaleidoscopecookery:teapot_item` | 茶壶物品 | 手持茶壶优先倒茶，否则右键放置 |
| `kaleidoscopecookery:source_dish` / `source_dish_item` | 原版风格盘菜方块与物品 | 参数：`bites`、`nutrition`、`saturation-modifier`、`always-edible`、`wide`、`effects`、`shape`；品质存于 BE NBT |
| `kaleidoscopecookery:source_teacup` / `source_teacup_item` | 茶杯托盘方块与物品 | 参数：`item`、`max-cups`（4 或 6）、`empty` |
| `kaleidoscopecookery:source_milk_tea` | 砂锅奶茶方块 | 可摆放与饮用的砂锅奶茶 |
| `kaleidoscopecookery:long_bench` | 长板凳 | 沿 `bench_axis` 自动拼接并与 `seat_block` 联动 |
| `kaleidoscopecookery:tea_banner` | 茶旗方块与物品 | BE 持久化 `facing`、16 色染色与 9 种旗帜图案 |
| `kaleidoscopecookery:eight_immortals_table` | 八仙桌方块与物品 | 2×2 多方块餐桌（`GridMultiBlockStructure`） |
| `kaleidoscopecookery:bamboo_tray` | 竹匾方块与物品 | 4 槽晾晒与发射器交互 |
| `kaleidoscopecookery:tea_tree` / `soil_seed` | 茶树与土壤种子 | 6 阶段茶树生长与自定义土壤种植 |

---

## 🍳 配方（recipes）配置参考

> 推荐使用游戏内菜单 `/kcrecipe edit`（别名 `/kcfood edit`）调整常见配方，避免手改 YAML 出错。

配方由 `FoodRecipeManager` 解析，注册到对应的注册表中。每种配方是一个独立的顶层配置段，可以出现在资源包的任意 yml 里。

**通用约定：**

- `require` / `result` 这类"物品加数量"的项写作 `"物品id 数量"`，数量缺省为 1。
- 精准配方与砧板配方的 `result` 可以是单个标量，也可以是 `"物品id 数量 权重"` 的列表。
- 配方 id 随便起，只要不重复；它会显示在 `/kcrecipe` 菜单里，也是重载时定位来源文件的依据。

### 🥬 可下锅食材白名单

决定什么东西**能被放进锅里**，与"放进去能出什么菜"是两回事（后者看模糊配方）。

```yaml
# 炒锅
pot_food_raw:
  items:
    - minecraft:beef
    - minecraft:potato

# 高汤锅
stock_food_raw:
  liquid:                        # 汤底表 只有这一段有特殊含义
    #水桶
    - item: minecraft:water_bucket
      show: show:stove_water     # 锅里的液面模型 不写默认画成水
    #岩浆桶
    - item: minecraft:lava_bucket
      show: show:stove_lava
  items:
    - minecraft:beef
    - minecraft:cod
```

> **`items` 这个键名本身没有含义。** 除了高汤锅的 `liquid` 之外，这一段下面所有子键的列表都会被合并成同一张白名单，键名只当注释用。老配置里 `meat:` / `vegetable:` 那种分组照样能读——分类轴早就废除了，引擎只关心并集里有哪些 id。
>
> 另外，**模糊配方 `perfect` 里出现过的食材会自动进白名单**，不用再手动列一遍。这里主要用来放那些"能下锅但配不出菜"的料（下去只能出迷之炒菜）。

### 🔀 模糊配方 `pot_flex_foods` / `stock_flex_foods`

炒锅与高汤锅用。**匹配走并集余弦取最近邻，不是条件判定**——你不需要写"至少要几个肉"这种门槛，只要给出这道菜的**理想配比** `perfect`，引擎会拿锅里实际投料的向量跟每道菜的理想向量算夹角，取最接近的那道。

```yaml
pot_flex_foods:
  #红烧鱼
  kaleidoscopecookery:braised_fish_from_cod:
    result: kaleidoscopecookery:braised_fish
    carrier: minecraft:bowl      # 盛具 写 minecraft:air 表示空手就能盛
    perfect:                     # 理想配比 6 条鳕鱼配 1 个红辣椒
      minecraft:cod: 6
      kaleidoscopecookery:red_chili: 1

stock_flex_foods:
  #番茄牛腩汤
  kaleidoscopecookery:tomato_beef_brisket_soup:
    result: kaleidoscopecookery:tomato_beef_brisket_soup
    carrier: minecraft:bowl
    liquid:                      # 仅高汤锅 当前汤底须命中其一 不写表示不限汤底
      - minecraft:water_bucket
    perfect:
      minecraft:beef: 3
      kaleidoscopecookery:tomato: 4
```

**字段：**

| 字段 | 必填 | 含义 |
| ---- | ---- | ---- |
| `result` | ✅ | 成品物品 id |
| `perfect` | ✅ | 理想配比，`物品id: 份量`。份量只有**相对比例**有意义，`{牛肉:3, 番茄:4}` 与 `{牛肉:6, 番茄:8}` 是同一个方向 |
| `carrier` | | 盛具。省略或写 `minecraft:air` = 空手就能盛出 |
| `liquid` | | 仅高汤锅。当前汤底桶 id 须命中列表里的其一，不写表示任何汤底都行 |
| `use_equivalent_foods` | | 这道菜认不认[等效食物表](#-等效食物表与调味品表)，默认 `true` |
| `use_seasonings` | | 这道菜认不认[调味品表](#-等效食物表与调味品表)，默认 `true` |

`perfect` 也可以写成字符串列表（老写法，等价）：

```yaml
    perfect:
      - "minecraft:beef 3"
      - "kaleidoscopecookery:tomato 4"
```

**匹配是怎么算的：**

1. 把锅里的投料数成一个向量（`{牛肉:2, 番茄:3}`），把每道菜的 `perfect` 也当向量。
2. 对每道菜算两个向量的余弦（并集维度）。**缺料**会让理想向量的那一维落空，**乱加料**会让实际向量多出无用模长，两种偏差都只会拉低余弦。
3. 取余弦最高的那道菜。**同分时按配置里的先后顺序取先者。**
4. 最高分低于 `0.15` 就干脆不出菜，由炒锅产出迷之炒菜。

**份数与手艺（1.8.0）**：旧配比路由先按能凑齐的完整套数确定基础份数，按配比偏差定档。`source_fuzzy_foods` 则按配置的 `count` 取基础份数，以世界种子和原版配方 ID 计算品质。精确配方与糖浆批次不参与增产。

| 档位 | 原版模糊评分下限 | 产量倍率 | 颜色 |
| ---- | ---- | ---- | ---- |
| 极佳 `SUPERB` | 0.95 | ×3 | 金 |
| 优秀 `EXCELLENT` | 0.82 | ×2 | 绿 |
| 普通 `STANDARD` | 0.55 | ×1 | 白 |
| 生疏 `POOR` | 0 | ×1 | 深灰 |

炒锅按物品最大堆叠数封顶，汤锅最多九份。新菜品不再降低营养和效果时间；已保存的批次只读取已定份数，不会重复增产。

> ⚠️ **两道菜的理想配比方向不能相同。** 余弦是尺度无关的，`{牛肉:1}` 和 `{牛肉:2}` 方向完全一致，会永远打平。加载期就会检出来并报错跳过后注册的那条。高汤锅里汤底不重叠的两条配方不算冲突（水底饺子和岩浆底生煎馒头就是同一个向量，但永远碰不到一起）。

### 🧂 等效食物表与调味品表 `equivalent_foods` / `seasonings`

两张表都只列 `item_tags` 里的标签，成员由标签自己定义。模糊配方默认两张都认，单条配方可以关掉。**只对炒锅和高汤锅有意义**，精准配方是一进一出，不走这套。

```yaml
# configuration/tag/food_groups.yml
item_tags:
  kaleidoscopecookery:equivalent_red_meat:
    - minecraft:beef
    - minecraft:porkchop
    - minecraft:mutton
  kaleidoscopecookery:seasoning:
    - minecraft:sugar

equivalent_foods:            # 同一标签内的食材互相顶替
  tags:
    - "#kaleidoscopecookery:equivalent_red_meat"
seasonings:                  # 只占位 不参与任何计算
  tags:
    - "#kaleidoscopecookery:seasoning"
```

> `tags:` 这层**不能省**。CraftEngine 只把值是映射的顶层键分发给解析器，顶层直接写成列表会被**静默跳过**——不报错也不加载。子键叫什么不重要，同一段下所有子键的列表会并起来。

**等效食物**：配方 `perfect` 里照常写具体物品。开着这个开关时，写牛肉的菜用猪肉羊肉一样能做出来，且同组食材的数量**合并计算**——牛肉 1 块加猪肉 1 块，对只要 2 份红肉的配方来说就是刚好齐了。一个食材落在多个等效标签里时取 `equivalent_foods` 里**先声明**的那个。

**调味品**：加进锅里只占一格，不进理想配比、不算杂料、不影响品质，也不参与选菜。

两类食材都**不需要**手动加进[下锅白名单](#-可下锅食材白名单)：调味品进了表就能下锅；等效组里只要有一个成员已在白名单里（通常是被某条配方的 `perfect` 带进去的），整组都能下锅。所以给 `minecraft:egg` 加上棕蛋蓝蛋这种事，只改标签就够了，配方和白名单都不用动。

关掉某条配方的开关后，那条配方退回按具体物品严格匹配，调味品对它就是普通杂料，会拉低品质：

```yaml
pot_flex_foods:
  kaleidoscopecookery:strict_dish:
    result: kaleidoscopecookery:strict_dish
    use_equivalent_foods: false
    use_seasonings: false
    perfect:
      minecraft:beef: 2
```

> 两张表**一填上就对所有没关开关的配方立刻生效**。两段都删掉或留空即关闭该功能——插件不会自己生成配置，读不到就是空表。

**菜单里管理分组**：`/kcrecipe edit` → 首页底排「食材分组」。列表里能新建 / 编辑 / 删除，编辑页设标签 id、加减物品、左键切换用途（等效食材 ↔ 调味品），保存即写回 `food_groups.yml` 并立刻生效。手改文件与菜单改效果一致，同一个文件。

**单条配方的两个开关**：`/kcrecipe edit` → 选厨具 → 选配方，编辑页底排两个按钮左键切换，保存时只有关掉的那项会写进 yml。

> 菜单写入的成员一律存成纯 id（不带 `craftengine:` 前缀）。这两张表按物品 id 精确匹配，不走原版材质回退，所以纯 id 就够；手写的 `craftengine:` 前缀在被菜单编辑后会被归一成纯 id，匹配结果不变。

### ⏱️ 每条配方的加工时间与次数

每条配方可单独设置加工量，沿用各厨具原有玩法。新字段是可选的：没有覆盖值时，仍使用原厨具配置；已有资源包无需批量补字段，也无需调整方块状态、屏障用法或模型。

| 厨具 | 配方段 | 配方字段 | 未设置时 |
| ---- | ---- | ---- | ---- |
| 蒸笼 | `accurate_foods`，`cook: steamer` | `cooking_time` / `cooking-time` | 厨具行为的 `cooking_time` |
| 沙威玛烤架 | `accurate_foods`，`cook: shawarma` | `cooking_time` / `cooking-time` | 厨具行为的 `grill_time` |
| 高汤锅 | `stock_flex_foods` | `cooking_time` / `cooking-time` | 厨具行为的 `cooking_time` |
| 茶壶 | `teapot_result` | `cooking_time` / `cooking-time` / 原有 `time` | 模板中的值；均未提供时为 200 tick |
| 炒锅 | `pot_flex_foods` | `stir_fry_count` / `stir-fry-count` | 厨具行为的 `stir_fry_count` |
| 石磨 | `accurate_foods`，`cook: millstone` | 原有 `rotations` | 厨具行为的 `grind_rotations` |
| 砧板 | `chopping_board_raws` | 原有 `stage` | 模板中的值；均未提供时为 1 刀 |

`cooking_time` 和 `stir_fry_count` 必须是正整数。时间在 YAML 中以 **tick** 为单位，20 TPS 时 20 tick 约等于 1 秒；多个别名同时存在时，值必须相同。零、负数、小数、超出整数范围或用在不对应厨具上的新字段会报配置错误。不要填 `0` 表示立即完成，删除局部字段即可恢复继承；石磨原有 `rotations: 0` 仍保留其旧的继承含义。

```yaml
accurate_foods:
  kaleidoscopecookery:steamer_fast_mantou:
    require: kaleidoscopecookery:raw_dough
    result: kaleidoscopecookery:mantou
    cook: steamer
    cooking_time: 47                 # 47 tick，正常 TPS 下约 2.35 秒

pot_flex_foods:
  kaleidoscopecookery:pot_quick_beef:
    result: minecraft:cooked_beef
    perfect:
      minecraft:beef: 1
    stir_fry_count: 3                # 翻炒 3 次，不额外添加秒数门槛
```

茶壶的时间字段只控制**熬煮段**。投料后原有的 200 tick 准备段仍然存在；例如 `time: 47` 表示准备 200 tick，再熬煮 47 tick。断火、开盖、冷却等条件继续按各厨具原有规则处理，时间不是脱离这些条件的现实时间倒计时。

**菜单修改**：`/kcrecipe edit` → 选厨具 → 选配方。时间按钮输入正数秒数，必须是 0.05 秒的整数倍，换算后不得超过 `2147483647` tick（`107374182.35` 秒）；保存时不做四舍五入。翻炒、刀数、圈数按钮继续输入次数，翻炒允许完整正整数范围，刀数与圈数沿用原编辑菜单范围。专用编辑按钮显示当前值和简短继承来源，默认值按标准厨具显示，自定义厨具以自身设置为准。右键按钮恢复继承，并删除该配方的局部设置；如果配方套用了含时间或次数的模板，恢复的是该模板的实际值。模板局部覆盖在保存前显示“保存后确认”，避免为了预览重复执行模板参数。保存写回原文件，连续点击保存只发起一次写入。

**修改从下一批次生效**：蒸笼、烤架和石磨在投料时，砧板在放料时，炒锅在首次有效翻炒时，高汤锅在开始炖煮时，茶壶在投料时冻结配方计划。当前批次的目标时间/次数、已选成品 ID、数量、品质、lore 和容器会随进度保存，重载及读档后继续使用；重新投料、改变炒锅/汤锅的原料等操作会重新开始批次。旧存档没有计划时沿用原进度，并在首次恢复时补齐计划。

食谱列表、详情和编辑页中的物品预览直接保留 CraftEngine 生成的原名称、原始 lore 与颜色，不追加配方说明、加工时间或来源信息；物品本身没有 lore 时不添加 lore。编辑页的操作说明放在独立按钮中。加工时间与次数在专用设置按钮中查看和修改，按钮仅显示数值、继承来源和操作说明。

炒锅和高汤锅的模糊配方详情在成品左侧显示黄色注意图标。鼠标悬停即可查看“投料越接近理想配比 品质越高”“多放杂料会拉低品质”，该图标只展示提示。图标配置和贴图位于 `Kaleidoscope/kaleidoscopecookery/configuration/gui/recipe_menu_hint.yml` 与 `resourcepack/assets/kaleidoscopecookery/textures/gui/recipe_quality_hint.png`；复制这两个新增文件到现有森罗包后，重载 CE 并重新分发资源包即可。未安装图标资源时使用原版黄色染料，提示仍可显示；`recipe_menu.buttons.quality_hint` 可替换图标。

计划保存的是配方结果数据，成品物品仍在完成时按 CraftEngine 的物品定义构建。若产物已被删除或计划损坏，厨具保留原料并暂停完成，不会重新匹配或重抽产物。

**模板与工厂保存**：普通配方只修改相关字段；模板保留 `template` 和其他参数，写局部 `overrides`。工厂中能安全定位的独立参数只改该实例；其余情况在原位置拆分实例并保留完整蓝图，其他配方、展示物品及生成顺序保持一致。无法唯一定位来源、原文件已变化或参数无法安全验证时，保存失败并提示重新打开菜单或手动编辑，不会把工厂实例删掉再物化成单条食谱。YAML 排版可能被规范化。

保存会检查引用模板的完整依赖链：模板必须有唯一、静态可定位的定义，参数类型须可安全重复解析；动态模板名、工厂生成模板、状态型或未知参数会拒绝自动保存。模板文件须与最近一次成功加载的定义一致；手动修改模板后先成功重载 CraftEngine，再打开菜单编辑。检查及文件读取在异步保存阶段进行，浏览菜单不会读取配置文件或重新执行模板。

同一原文件内的配方按原 YAML 的位置保持顺序，包括工厂实例及其蓝图条目；保存拆分和 CraftEngine 重载后，菜单及运行时仍沿用这一顺序。

**开发接口**：精准和模糊配方保留原构造器及 `FlexFoodRecipe.of(...)` 重载，新参数的内部 `0` 表示继承。读配方使用已发布的不可变快照；批次使用 `CookingPlan`，完成时才在厨具所属线程创建物品。YAML 读写与纯配置处理走串行异步队列，重载整代完成后再一次发布，不为每条配方新增定时任务。

### 🎯 精准配方 `accurate_foods`

蒸笼、石磨、沙威玛烤架用。一进一出，不做模糊匹配。

```yaml
accurate_foods:
  #蒸笼蒸馒头
  kaleidoscopecookery:steamer_mantou:
    require: kaleidoscopecookery:raw_dough     # 原料 输入
    result: kaleidoscopecookery:mantou         # 成品 标量 = 100% 出这个
    cook: steamer                              # steamer / millstone / shawarma
    result_count: 1                            # 一次产出几份 默认 1
    lore:                                      # 可选 显示在 /kcrecipe 菜单里
      - "<gray><lang:lore.kaleidoscopecookery.recipe.accurate.mantou>"
```

`result` 写成列表时按权重随机出一个，每项 `"物品id 权重"`，权重缺省 100：

```yaml
accurate_foods:
  #石磨磨铁矿石
  kaleidoscopecookery:millstone_iron_ore:
    require: minecraft:iron_ore
    cook: millstone
    rotations: 6                  # 转满 6 圈产出 仅石磨可用 不写则用 grind_rotations
    result:
      - minecraft:iron_ingot 45
      - minecraft:gold_ingot 45
```

> `rotations` **只有石磨能用**，写在其它机型的配方上会在控制台报错并跳过整条配方。
> `require` 的物品会自动进对应机型的白名单，不用另外写。

### 🔪 砧板配方 `chopping_board_raws`

```yaml
chopping_board_raws:
  #菜板切鳕鱼
  kaleidoscopecookery:cod:
    require: minecraft:cod        # 原料 只有 require 里出现过的物品能放上砧板
    stage: 5                      # 切几刀 放上去是第 0 阶段 每切一刀 +1 切满产出
    values: cb:block/custom/cook/block/chopping_board/cod   # 阶段模型前缀
    mode: single                  # single / single_extra / multi_random
    result: minecraft:cooked_cod 1
```

- `values` 是**模型 id 前缀**，按 `stage` 自动派生 `前缀/0` 到 `前缀/(stage-1)`。省略则不做分阶段模型，砧板上直接展示放上去的东西本身，切的刀数与产出照常。
- 加载时会校验实际存在的模型数与 `stage` 是否一致，对不上只在控制台提示，不阻断注册。

**三种产出模式：**

| `mode` | `result` | 行为 |
| ---- | ---- | ---- |
| `single`（默认） | 只能一个 | 固定产出。配多个会报错并跳过整条配方 |
| `single_extra` | 只能一个 | 固定产出主产物，再让 `extra` 列表每项各自按权重当百分比独立判定是否附带掉落 |
| `multi_random` | 可多个 | 每项把权重当百分比独立判定，全部没命中时再按权重保底出一个 |

产物写作 `"物品id 数量 权重"`，数量缺省 1，权重缺省 100。

```yaml
chopping_board_raws:
  #菜板切生牛肉
  kaleidoscopecookery:beef:
    require: minecraft:beef
    stage: 4
    mode: single_extra
    result: kaleidoscopecookery:raw_cow_offal 2
    extra:
      - minecraft:bone 1 25        # 25% 概率附带一根骨头
```

### 🫖 茶壶 `teapot_liquid` / `tea_cup` / `teapot_result`

三段配合使用，缺一条茶就出不来。

**`teapot_liquid`** —— 壶里能装什么液体，以及烧的时候进度条长什么样。键名是液体方块 id。

```yaml
teapot_liquid:
  #水
  minecraft:water:
    display_name: kaleidoscopecookery.message.teapot.liquid.water   # 翻译键
    bar_left: kaleidoscopecookery:tea_left       # 进度条左端封口
    bar_right: kaleidoscopecookery:tea_right     # 进度条右端封口
    bar_empty: kaleidoscopecookery:tea_empty     # 还没烧到的格子
    bar_water: kaleidoscopecookery:tea_water_full  # 已经烧好的格子
```

> 满格字形那个键名可以随便起，只要是 `bar_` 开头、且不是 `bar_left` / `bar_right` / `bar_empty`——解析时取第一个符合的。所以岩浆写 `bar_lava`、蜂蜜写 `bar_honey` 都行。

**`tea_cup`** —— 成品倒进杯子里长什么样。键名是**成品 id**。

```yaml
tea_cup:
  #乌龙茶
  kaleidoscopecookery:oolong:
    item: kaleidoscopecookery:oolong    # 手持它右键杯垫可直接放茶 缺省取成品自身
    display_model:                      # 杯中展示模型 多个则随机取一个
      - show:oolong_1
      - show:oolong_2
```

**`teapot_result`** —— 真正的配方。

```yaml
teapot_result:
  #大麦茶
  barley_tea_from_wheat_seeds:
    fluid: minecraft:water              # 用哪种液体 必须已在 teapot_liquid 里注册
    require: minecraft:wheat_seeds 12   # 原料 数量
    result: kaleidoscopecookery:barley_tea 1   # 成品 数量
    time: 240                           # 处理 tick 默认 200
```

> 加载期有两道校验：`fluid` 没在 `teapot_liquid` 里注册、或 `result` 没在 `tea_cup` 里定义展示模型，都会在控制台报错并跳过该配方。

**产量是按投料比例算的。** 茶壶满液体条 = 8 份（可倒 8 杯）。放的原料越少，产量按比例减少：

```
份数 = 向下取整( 8 × 实际放入量 / require 要求量 )     结果不足 1 时按 1 算
```

以上面 `require: minecraft:wheat_seeds 12` 为例：放满 12 个 → 8 份；放 6 个 → `8×6/12 = 4` 份；放 1 个 → `8×1/12 = 0.67 → 1` 份。
放料上限就是 `require` 的数量，放再多也只按满产量算。之后每往杯垫的空杯里倒一杯消耗 1 份、液体条减一格，倒空则恢复空壶。
`result` 后面的数量是**每一份给几个成品**，与份数是两码事。

需要固定产量的附属配方可增加 `fixed_servings: 12`（1..64），例如原版茶包每壶十二杯。此时必须一次投入足够的 `require` 数量，产量不按比例缩减；未配置该字段仍使用上面的八份比例规则。份数会随批次和拿起后的茶壶保存，旧存档继续使用原来的份数，八格液体条按实际容量显示比例。配方编辑器会保留该字段，暂不提供单独的数值编辑按钮。

茶壶支持牛奶桶倒入和空桶取回；牛奶配方仍需在 `teapot_liquid` 中登记逻辑液体 `minecraft:milk`。配套资源包已提供该登记。


---

## 📖 固定多材料食谱浏览

`pot_exact_foods` 和 `stock_exact_foods`（详见 [EXACT_RECIPES.md](EXACT_RECIPES.md)）已接入 `/kcrecipe` 的厨具列表，首页与占位符统计均包含这些配方。编辑模式下固定精确配方入口保持只读，避免误入单材料或模糊配方编辑器。

- 详情沿用五行菜单，展示最多九组原料、可轮换替代食材、固定产量、容器、汤底、烹饪时间与翻炒次数；外部 `RecipeMenuProvider` 的列表/详情接管接口继续有效。
- 茶壶列表、详情与编辑页区分「每份成品数量」与「整壶份数」：固定份数配方标注整壶固定份数（如 `fixed_servings: 12`），普通配方标注满料 8 份、少量投料按比例；编辑数量后预览即时更新。

---

## ✨ 内置 12 种厨房效果与原版食物机制

厨房内置 12 种原版自定义状态效果提供者：**寒地行者、阻碍、温暖、活力、保鲜、弹射物闪避、芥末、硫磺、胀气、饱腹代偿、瞬间熔炼、生机**，由随插件自动管理的 `kaleidoscopecookery_effects` 内容包提供图标字体、原版 RGB 粒子映射与音效资源：

- **食物效果配置（`configuration/food/source_effects.yml`，配置段 `kaleidoscopecookery:source_food_effects`）**：按原版直接物品、盘菜整份物品和茶杯配置药水/自定义效果，旧物品仍按存量品质数据处理时长，新批次只调整产量，以及 `magic_damage`（红/青辣椒伤害）与 `clear_harmful`（砂锅奶茶清除有害效果、保留正面效果）等行为。饱腹代偿的伤害吸收与饥饿消耗参数可在 `config.yml` 的 `satiated-shield` 段调整。
- **盘菜家具函数**：提供 `kaleidoscopecookery:source_dish_effects` 与 `source_dish_bite` 家具函数，按原版注册表处理逐口营养、品质饱和度、份数及容器/副产物掉落。
- **生机与瞬间熔炼**：生机在击杀成年 `AgeableMob` 或成年僵尸时按原版规则生成幼体（僵尸含 1/20 概率变为小村民）；瞬间熔炼基于当前原生熔炉配方索引转换方块掉落，保留物品数据与事件可取消性。
- **茶壶默认与回退**：茶壶默认支持原版茶包与高花配方（每件原料 200+240 tick 得 12 杯）及牛奶桶倒入/取回；无匹配配方时按原版回退煮出 4 杯谜之茶。
- **午餐袋与果篮**：午餐袋支持 24 槽混合收纳食物与药水，进食态逐项按原生 `finishUsingItem` 消费并保留物品组件、品质与容器返还；果篮支持与午餐袋双向转移食材。
- **统一客户端增强体验**：玩家安装开源 [`KaleidoscopeClientEnhanced_Mod`](https://github.com/KaleidoscopePluginStudio/KaleidoscopeClientEnhanced_Mod) 后，上述自定义状态效果将自动同步至原版右上角 24×24 状态效果 HUD 与物品栏效果面板，并启用厨房设备的注视方块 HUD 卡片（`ict_kaleidoscope:block_hud/v1`）与寒地行者客户端细雪行走预测。

### 可选 CE 物品的设备配方（`require_available_items`）

`accurate_foods` 和 `chopping_board_raws` 支持可选布尔字段 `require_available_items: true`（默认关闭）。开启后，仅当原料及全部主/额外产出物品均由当前 CraftEngine 环境提供时，该配方才会进入注册表、`/kcrecipe` 菜单与设备白名单；CE 重载时会动态重新判定，已有加工计划保留原产物快照。适用于外部附属插件的可选跨插件材料，不会自动注册缺失物品。

### 厨房主包与托管内容包

随插件自动管理的 `kaleidoscopecookery_effects` 内容包虽使用 `kaleidoscopecookery` 命名空间提供效果与补充资源，但不会被选作生成物品图标或菜单写入新建食谱的目标主包目录。存在唯一可用主包时可自定义目录名；若同时存在多个同命名空间内容包，插件优先匹配标准目录名 `kaleidoscopecookery`，避免歧义。

食谱提示直接使用 CraftEngine 注册字形组成图标（缺少索引或字体时自动回退显示物品名称）；新增物品贴图后重启并重新生成下发资源包即可更新图标映射。

## 分模块物品、配方和效果开关

CE 加载后，本插件目录自动生成三份文件。**优先在本插件目录改，执行 `/ce reload all`**。单独重载本插件的 `config.yml` 不会重新编译 CE 配方或食物表。

| 文件 | 改法 |
| --- | --- |
| `items.yml` | 找到完整物品 ID，把 `craftable` 改为 `false` 禁止新制作；`food-effects: false` 禁用插件食用效果。不会创建原本不存在的配方，不回收库存。 |
| `recipes.yml` | 找到完整配方 ID，把 `true` 改为 `false`，仅限制这条路线。若已有旧版 `recipes:` 工作站配置，原文件保留，开关写入 `recipe-switches.yml`。 |
| `effects.yml` | 每个食品 ID 默认是 `[]`，沿用 CE。需要覆盖时替换成列表，字段为 `effect` 和 `duration-ticks`、`amplifier`、`probability` 中的至少一项；分档表可指定 `quality: 1..6`。支持的状态看条目前注释与原表。 |

本地文件顶层直接写完整 ID，不要加 `items:` 等外层节点。新增 ID 在 CE 重新加载后自动追加，不重排旧项，不清除退役 ID。`items.yml` 旧条目会补齐缺少的开关（默认 `true`），保留原有值和注释。重载遇到非法字段或值时，只保留出错文件上次有效的规则；首次启动没有有效历史时按默认规则处理。删除整份文件会恢复该文件的默认值。不要把旧的全局列表格式直接复制到模块文件。

### 单件物品的七个开关

以下为格式示例，实际使用时修改已生成的对应 ID，不要重复添加同名条目：

```yaml
example:food:
  enabled: true          # 整件物品的插件功能总开关
  craftable: true        # 新制作，不影响库存
  usable: true           # 手持右键使用，也控制下面的食用、放置、主动能力
  consumable: true       # 允许食用或饮用
  placeable: true        # 允许玩家放置方块、家具和已接入的摆盘
  food-effects: true     # 插件食用效果，不改原版食物组件
  special-effects: true  # 已接入的额外能力，不等同于食用效果表
```

所有字段默认 `true`。只禁制作时改 `craftable`；允许摆放但不准食用时只关 `consumable`；保留饮食和摆放、仅关闭额外能力时改 `special-effects`。`enabled: false` 同时关闭制作、右键、食用、摆放和插件效果，**不会**注销 CE 的 ID、清空库存、删除世界内已有方块或移除玩家已有状态。取回已有成品不属于新制作。通用开关不拦截第三方直接改世界、命令发放、原版装备属性、普通近战或全部自动化；没有对应能力的物品不会因为 `true` 得到新玩法。

`special-effects` 只对使用了共享判定的特殊机制生效，例如包子投掷、烤串特殊被动、酒品溅射、玩偶投掷。已放置的容器与设备继续按各自规则处理库存与取回。`usable: false` 不会自动禁止新制作；不需要两个功能时请同时关闭 `craftable` 或使用 `enabled: false`。全局 `gameplay.yml` 的 `items` 列表也支持相同七项，但仍使用 `- id: ...` 列表格式。修改后执行 `/ce reload all`。

厨房 `gameplay.yml` 中已有的全局配置不需要迁移。任一禁令都生效，`true` 不会重新开启另一个文件已禁止的功能。效果先匹配精确品质，再匹配无档位；完全相同的目标以全局覆盖为准。原料、产量、加工时间、原版食用组件和新增状态仍在 CE 修改。

## 单件物品能否制作、食用效果怎么调

从厨房插件首次启动释放的 `plugins/KaleidoscopeCookeryPlugin/gameplay.yml` 修改。已有文件不覆盖。**修改后执行 `/ce reload all`**，使 CE 注册、设备匹配、食物表和配方查询一起刷新；只重载单个附属不够。配置项使用完整 ID，不用显示名。以下是示例，不是默认禁用列表：

```yaml
items:
  - id: kaleidoscopecookery:new_millstone
    craftable: false
  - id: kaleidoscopecookery:caterpillar
    food-effects: false
crafting:
  enabled: true
  disabled-results: ["kaleidoscopecookery:flour"]
  disabled-recipes: []
effects:
  enabled: true
  disabled-items: []
  disabled-effects: []
  duration-multiplier: 1.0
  probability-multiplier: 1.0
  amplifier-offset: 0
  overrides:
    - item: kaleidoscopecookery:caterpillar_skewer
      effect: minecraft:nausea
      duration-ticks: 100
      amplifier: 0
      probability: 0.25
```

- 默认 `items: []`，两项 `enabled` 均为 `true`，列表为空，倍率为 `1`，等级偏移为 `0`。每个物品只写一条记录，可同时指定物品的七个开关。`false` 等同加入相应禁用列表；`true` 不能越过禁令、模块开关或给没有配方的物品添加配方。
- **禁用某条路线**：填 `crafting.disabled-recipes`（配方 ID）。**禁用某件产物**：填 `crafting.disabled-results` 或写 `craftable: false`（物品 ID）。针对本系列接入的 CE 配方、条件合成及设备加工；不禁止其他包的配方、交易、掉落、管理员发放或已有物品的使用。不是清除存档的工具，已完成的产物仍可取回。
- **禁用某个状态**：`effects.disabled-effects` 填状态 ID；`effects.disabled-items` 填食品 ID。只针对插件管理的食用效果，不会清空玩家已有状态，也不关闭基础营养、退还容器、原生 `on_consume_effects`、技能或装备。新增状态、改原料及产量仍在对应的 CE 配置表编辑。
- **改已有表项**：`overrides` 按物品和效果匹配，分档表可选 `quality: 1..6`。精确档整条优先于无档项；没填写的字段使用原表和全局倍率，显式填写的字段不再乘倍率。单位先换成 tick，食品自身的品质机制仍可能再次调整。时长 `1..20000000` tick，等级 `0..255`（0 表示 I），概率 `0..1`；全局倍率 `0..100`，等级偏移 `-255..255`。要彻底禁掉一个状态请用禁用列表。
- 未知字段、重复记录、数值越界等校验失败时保留上一次成功加载的整份 `gameplay.yml`，首次启动无历史则使用默认规则。合法格式不代表目标 ID 一定存在；请对照实际加载的配置核查。旧 `config.yml` 不会被覆盖，新增键按默认值运行；合并时不要重复写顶层键。
