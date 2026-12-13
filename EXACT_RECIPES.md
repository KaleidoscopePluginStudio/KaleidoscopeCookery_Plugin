# 多原料精确配方

新增 `pot_exact_foods` 与 `stock_exact_foods`，用于迁移原 Mod 的固定原料、固定产量配方。它们与旧 `accurate_foods`（单原料厨具）和 `pot_flex_foods` / `stock_flex_foods` 并存；完整命中精确配方时优先，否则沿用原 flex 匹配。

```yaml
pot_exact_foods:
  example:oil_one:
    ingredients:
      - example:lard_material
    result: kaleidoscopecookery:oil
    count: 4
    carrier: minecraft:air
    stir_fry_count: 5
    cooking_time: 200
  example:oil_two:
    ingredients:
      - example:lard_material
      - example:lard_material
    result: kaleidoscopecookery:oil
    count: 8
    stir_fry_count: 5
    cooking_time: 200

stock_exact_foods:
  example:fish_soup:
    ingredients:
      - minecraft:cod|minecraft:salmon
      - minecraft:potato
    liquid: [minecraft:water_bucket]
    result: example:fish_soup
    count: 3
    carrier: minecraft:bowl
    cooking_time: 300
```

- 每一行代表一个原料槽，最多9槽。重复原料写重复行，替代材料用 `|` 分隔；必须完全匹配数量，不接受多余材料。交叉替代组使用完整匹配，不会因贪心分配漏掉有效组合。
- 产物数量使用 `count`，不会按比例或品质再次缩放，也不会给精确配方附加 flex 品质。高汤锅当前最多9份，炒锅最多64份。
- `carrier` 缺省或为 `minecraft:air` 时为空手盛出；26.3 高汤锅控制器匹配实际投入的汤底载体 ID，例如 `minecraft:water_bucket`／`minecraft:lava_bucket`；鱼桶使用各自独立的物品 ID。
- 高汤锅使用 `cooking_time`；新开炒的精确炒锅配方独立计算加工时间和翻炒次数。倒油后计60秒有火备料时间，到期时若完整匹配精确配方便自动开炒，也可用锅铲提前开始；开炒的第一铲计入翻炒次数。备料结束时没有精确匹配则保留原灵活配方的手动开炒方式，不自动消耗空锅的油。
- 正式开炒后锁定原料，倒计时不受翻炒动画影响，动画也不作为精确配方连续翻炒的冷却；停火暂停，达到翻炒次数仍须等 `cooking_time` 结束。次数不足得到一份迷之炒菜，次数足够得到固定产量；两者都有原版40秒有火盛出窗口，随后进入20秒烧焦期。配方中的0次翻炒也有效。炒锅按整锅实际份数扣主手盛器，副手和背包库存不会补齐。
- 精确炒锅（含 `conditional_exact_foods`）可加 `carrier_tag: c:foods/cooked_rice`。`carrier` 仍提供食谱和提示的代表物品；盛出只看手中实际物品 ID 是否属于活动标签，不按底层材质或代表物品兜底。`item_tags`、CE 自定义标签与原生物品标签都参与；缺席的可选物品不会被注册或视为可用。批次/成品存档保留标签 ID，盛出和可取消事件之后都用当时的标签成员复核。旧配方/旧存档没有此字段时仍按单一 ID（或空手）。此字段不适用于高汤锅。
- 精确批次的剩余时间、翻炒要求与产物计划一同存档，配置重载不改变已开炒批次；时间数据损坏时暂停并保留原料。没有新计时字段的旧批次继续走原翻炒完成机制。原灵活配方的加工时长和出锅窗口保持现有配置。
- 配方参与现有不可变注册表快照、配置加载回滚和持久化 `CookingPlan`，不修改旧批次的已保存计划。所有可替代原料都会进入对应厨具白名单。
- 同时匹配的精确配方按ID排序选择。新类型暂不进入旧 flex 配方编辑菜单；可用CE配置和 `FoodRecipeRegistry.exactRecipes(type)` 查询，专用编辑界面仍待补充。

来源对照：[原 Mod 1.21.1 NeoForge 分支](https://github.com/KaleidoscopeMods/KaleidoscopeCookery/tree/4d39e36cfa749939ba5f9d6d3b715ef9a984cb9c)，重点是 `PotRecipe`、`StockpotRecipe`、`BaseRecipe` 的9槽精确匹配和固定结果。该扩展没有用比例缩放代替这些规则。

验证源码按本仓库约定放在外部：`../KaleidoscopeAddons_Plugin/tools/kitchen_checks/`。使用 `gradlew -I ../KaleidoscopeAddons_Plugin/tools/kitchen_checks/kitchen-checks.init.gradle exactRecipeCheck exactPotCookingCheck exactProbeJar` 可运行规则检查并生成临时探针；探针不进入厨房正式JAR。`kitchenexactprobe`核对来源配方；`kitchenpotprobe`仅允许在带验证标记、23366端口的空白本地实例由控制台执行，在所属区域测试临时炒锅并清理。它不是玩家操作、真正区块卸载或跨区域压力测试。


## 26.3 内置的基础食材配方

`source_vanilla_pot.yml` 随 26.3 兼容 JAR 的 `kitchen-effects-pack.zip` 安装。它来自上述固定原版提交的 90 个 JSON：牛肉、鸡肉、紫颂果、鳕鱼、海带、羊肉、猪排、马铃薯、兔肉和鲑鱼，每组 1–9 个同种原料。源默认值为 200 个有火游戏刻、3 次翻炒、空手收取；输出是源固定数量，不赋予模糊配方品质。旧模糊配方没有删除；不完整精确匹配仍走原有逻辑。检查生成文件可用 `python ../KaleidoscopeAddons_Plugin/tools/generate_kitchen_vanilla_pot.py --check`。此清单不含厨房自有原料、Tag 配方或其他附属的精确配方。

### 其余原版精确炒锅配方

`source_kitchen_pot.yml` 补上 70 条固定物品和 29 条含食材标签的精确配方。与上一节的 90 条、基础 CE 包 `source_tea_leaves.yml` 的 9 条合计 198 条，对应固定原 Mod 的 `recipe/pot`；不包含高汤锅、模糊配方或附属。标签条目保留 `#tag` 和固定原版 / NeoForge 21.1.230 的默认成员，兼容服务端没有 NeoForge 公共标签的情况；未安装的可选物品不会被凭空视为存在。生成/复核工具在 Addons 仓 `tools/generate_kitchen_source_pot.py`。

如果隔离服曾用热重载把同名文件临时放进基础包 `kaleidoscopecookery/configuration/recipe/`，之后更换含此数据的厨房兼容 JAR 时，先核对内容，只保留一个活动副本。JAR 管理的落点在 `kaleidoscopecookery_effects/configuration/recipe/`；不要移除不相同的用户自定义文件。

### 原版精确高汤锅数据

`source_kitchen_stockpot.yml` 根据同一固定原版提交补全 68 条：38 条固定物品、30 条含标签。已有 `source_milk_tea.yml` 的 9 条奶茶按原 JSON 逐项核对后保留，不重复注册。保留默认水底、300 刻和碗；空容器列表接空手。鱼桶按桶身份匹配，熔岩和水不互相替代。9 条米饭将每批的实际用时与专用完成纹理绑到精确配方，1–9 份分别为 100–900 刻，原有 flex 路径和旧存档状态不动。

配置生成/核对：`python ../KaleidoscopeAddons_Plugin/tools/generate_kitchen_source_stockpot.py --neoforge <pinned-jar> --yaml-lib <ruamel-dir> --check`。米饭原版额外的气泡颜色字段仍单列，不以通用粒子冒充；同服中式豆汁的三种子标签也包含三份稻米，和厨房三份米饭同输入，合装选择另验。

### 原版模糊炒锅和高汤锅

`source_kitchen_fuzzy.yml` 从同一固定原版导入 27 条模糊炒锅、28 条模糊高汤锅。沿用 `source_fuzzy_foods`，不是旧 CE 配比相似度路由：精确配方先匹配，原版模糊配方按食材种类匹配，重复份数仅影响按世界种子及**原版配方 ID**计算的品质，固定产量不随品质变化。炒锅时长/翻炒数为 200 刻/3 次，高汤锅默认 300 刻。旧模糊路由不删除，作为更后面的兼容回退。

每格的 `ingredients` 保留固定源标签的可用成员，`ingredient_tags` 是可选的平行列表（无标签格用空字符串，同格可用 `|` 保留各原/嵌套标签），运行时在原有配方重载中合并活动标签成员。旧不含 `ingredient_tags` 的附属定义不变；旧 JAR 只会读取固定成员。不要更改配方 ID 的 `kaleidoscope_cookery` 命名空间来做排版，因为它参与品质随机种子。生成检查：`python ../KaleidoscopeAddons_Plugin/tools/generate_kitchen_source_fuzzy.py --neoforge <pinned-jar> --check`。
