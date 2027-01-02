# 森罗厨房 · 开发者 API 与共享核心库（`kaleidoscope-lib` API 18）手册

[返回首页](../README.md) · [服主配置字段表](SETTINGS.md) · [CE 内容与配置手册](CONFIGURATION_GUIDE.md) · [种植参数说明](CROPS.md)

本文档面向基于 `KaleidoscopeCookeryPlugin` 开发附属插件或生态联动的 Java 开发者，涵盖共享运行库 **`net.kaleidoscope:kaleidoscope-lib`**（当前 **`API_LEVEL = 18`**、版本 **`27.1.2`**）与主插件公开接口 **`net.kaleidoscope.cookery.api.*`** 的完整接入契约。

## 1. Maven 坐标、类加载契约与 `paper-plugin.yml`

`KaleidoscopeCookeryPlugin` 在运行期内置且**不重定位（non-relocated）** `net.kaleidoscope.lib.**` 与 `net.kaleidoscope.cookery.api.**`。下游插件必须使用 `compileOnly` 依赖，**严禁将 `kaleidoscope-lib` 阴影打包进附属 JAR**，以确保跨插件共享单例服务（`EffectService`、`ConsumptionService`、`BlockHudService`、`ClientEnhancedHandshake`、`RecipeHub`、`CropRegistry`）。

### 1.1 Gradle 依赖示例

```kotlin
repositories {
    mavenLocal()
}

dependencies {
    compileOnly("net.kaleidoscope:kaleidoscope-lib:27.1.2")
    compileOnly("net.kaleidoscope:kaleidoscope-cookery:27.1.2")
}
```

> 在厨房仓库根目录执行 `./gradlew publishToMavenLocal -PserverDir=/path/to/initialized-26.3-server` 即可将上述两个构件安装至本地 Maven 仓库。

### 1.2 `paper-plugin.yml` 类路径加入声明

Paper 插件必须在 `bootstrap`（若在 Bootstrap 阶段做 ABI 自检）与 `server` 阶段声明 `join-classpath: true`：

```yaml
name: ExampleAddonPlugin
version: '1.0.0'
main: com.example.addon.ExampleAddonPlugin
bootstrapper: com.example.addon.ExampleAddonBootstrap
api-version: '1.21'
folia-supported: true
dependencies:
  bootstrap:
    CraftEngine:
      load: BEFORE
      required: true
      join-classpath: false
    KaleidoscopeCookeryPlugin:
      load: BEFORE
      required: true
      join-classpath: true
  server:
    CraftEngine:
      load: BEFORE
      required: true
      join-classpath: true
    KaleidoscopeCookeryPlugin:
      load: BEFORE
      required: true
      join-classpath: true
permissions:
  example_addon.admin:
    default: op
  example_addon.recipe.browse:
    default: op
```

## 2. ABI 版本校验与 `AddonPlugin` 统一基类

### 2.1 `KaleidoscopeLibVersion`（`net.kaleidoscope.lib.plugin`）
- `KaleidoscopeLibVersion.API_LEVEL`：当前整数 ABI 等级（`18`）。
- API 17 的 `net.kaleidoscope.lib.ui.input.SignTextPrompt.tryOpen(owner, player, initial, submit)` 提供原版四行短文本输入。仅向编辑者显示临时告示牌，不写世界或申请方块状态；支持时使用 CE 26.12.2+ 的编辑器发包接口，较早的 CE 改用 Paper 虚拟告示牌。没有可用的 Paper 事件、附近没有空气格或原文不适合四行输入时返回 `false`，调用方应打开原编辑器，不得截断原文。回调仅传纯文本，实际写入前仍须检查区块归属、编辑权限、版本号及长度。
- API 16 提供 `net.kaleidoscope.lib.compat.PacketTransport.send(user, packet)` 和 `sendAll(user, packets)`，在加载时适配 CE 26.12.3 前后的发包接口。使用这些接口的附属需将 `requiredLibApiLevel()` 设为 16 或更高。
- `AddonPlugin.managedPackFilter(base)` 只在启动时处理内置资源，先调用 `base.apply` 并保留其返回的 `null`；请勿直接覆盖服主维护的文件。
- `KaleidoscopeLibVersion.RECOMMENDED_SERVER_SIDE_BLOCKS`：推荐的 CraftEngine `block.serverside-blocks` 配额（`16000`）。
- `KaleidoscopeLibVersion.requireApiLevel(plugin, minApiLevel)`：在 Bootstrap 或 `onLoad` 中校验运行期共享库版本，不满足时抛出带明确升级指引的异常。

### 2.2 `AddonPlugin`（`net.kaleidoscope.lib.plugin`）

继承 `AddonPlugin` 可自动获得托管 CraftEngine 内容包安装（`.kaleidoscope-managed.properties` 哈希比对与 `.new` 冲突保护）、受管配置段解析器生命周期、通用指令（`/<cmd> status|recipes|give|reload` 及 Tab 补全）、逐件开关文件（`items.yml` / `recipes.yml` / `effects.yml`）生成、客户端增强握手与 `onDisable()` 全自动注销清理：

```java
package com.example.addon;

import java.util.List;
import net.kaleidoscope.lib.plugin.AddonPlugin;

public final class ExampleAddonPlugin extends AddonPlugin {
    @Override
    public String namespace() {
        return "example_addon";
    }

    @Override
    public String commandName() {
        return "exa";
    }

    @Override
    protected int requiredLibApiLevel() {
        return 17;
    }

    @Override
    protected List<String> requiredBlockPaths() {
        return List.of("custom_stove");
    }
}
```

- **热重载安全开关 `FeatureSwitches`**：调用 `features().bind("my-switch")` 获取随 `reloadConfig()` 即时更新的 `BooleanSupplier`（缺省为 `true`，或用 `enabled("my-switch", false)` 指定缺省值）。请在监听器构造时绑定 `BooleanSupplier`，避免每 tick 重新查表或将布尔值静态缓存死。

## 3. `kaleidoscope-lib` 核心共享服务速查

| 包与核心类 | 单例 / 入口 | 职责与关键方法 |
| --- | --- | --- |
| `plugin.GameplaySettings` · `recipe.CraftingPolicy` · `item.ItemPolicy` | 静态策略门面 | 汇总厨房全局 `gameplay.yml` 与各模块 `items.yml` / `recipes.yml` / `effects.yml`：`CraftingPolicy.allowed(recipeId, resultId)` 校验制作许可；自定义机器必须在**投料/开始制作前**和**配方指南展示处**接入判定，切勿拦截已完成产物的取回 |
| `effect.EffectService` · `LivingEffects` · `SourceFoodEffectProfiles` | `EffectService.instance()` | 跨插件自定义状态效果注册与分发：`register(owner, definition, handler/backend)` 自动向 CraftEngine 注册条件与函数；`registerReduction(owner, id, rule)` 与 `reduction(target, source, id, own)` 统一裁决百分比减伤叠加（受厨房 `effect-stacking.multiply-reductions` 控制）；`refreshHud(player)` 推送 `effect_sync/v1` |
| `consumption.ConsumptionService` · `ConsumptionGuards` | `ConsumptionService.instance()` | 统一的 `finishUsingItem` 进食/饮用生命周期钩子，支持按优先级注册 `registerGate`、`registerReplacement`、`registerBefore`、`registerConsume`、`registerAfter`、`registerNestedFood`，无需跨插件反射 |
| `block.CropRegistry` · `FruitVineBehavior` · `NativeCropGrowth` | `CropRegistry.register(...)` / `registerAge(...)` | 注册跨 CE 重载稳定的逻辑作物定义（严禁跨代数缓存旧 `ImmutableBlockState`），自动接入全服 `plugins/KaleidoscopeCookeryPlugin/crops.yml` 倍率、镰刀收割与 `/kc integrations` / `/<cmd> status` 诊断 |
| `hud.ClientEnhancedHandshake` | `ClientEnhancedHandshake.instance()` | 管理 `ict_kaleidoscope:client_enhanced/v1` 与 `client_enhanced_no_hud/v1` 握手：`isEnhanced(player)`、`onEnhanced(owner, callback)`、`sendPayload(player, path, bytes)`、`sendIfEnhanced(...)` |
| `hud.BlockHudService` · `BlockHudProvider` · `BlockHudSnapshot` | `BlockHudService.instance()` | `register(owner, priority, provider)` 为已握手的增强客户端提供 2-tick Folia 区域线程准星方块卡片（对未安装模组的原版玩家零射线开销） |
| `block.ClientShapes` · `FixedBlockShape` · `StateBlockShape` | `ClientShapes` | 向已完成 `shape/offer/v1` 协商的增强客户端同步 `16×16×16` 区段级自定义轮廓盒与碰撞盒 |
| `block.WorkstationBehavior` · `WorkstationController` · `GridMultiBlockStructure` | 基类与工厂 | Folia 安全的工作站方块实体抽象与水平多方块结构（内置 `TABLE_2X2_PARTS` 2×2 餐桌原子拆毁保护校验） |
| `combat.DamageArmorHooks` | 静态伤害钩子 | 在 `ARMOR` 与 `MAGIC` 减伤阶段按优先级注册穿甲或部分穿甲规则 |
| `recipe.RecipeHub` · `CraftCatalog` · `RecipePermissions` · `SourceRecipeDiscovery` | 静态注册中心 | 将附属自定义工坊接入 `/kcrecipe` 总食谱中心与 `/kcguide` 工作台合成图鉴，统一遵循 `RecipePermissions.canBrowse(viewer, namespace)` 权限继承，并按玩家 `BitSet` 缓存自动解锁原版配方书 |
| `scheduler.SafeScheduler` · `util.DeferredItemReturns` · `PreparedPlayerOutput` | Folia 调度工具 | `SafeScheduler.runEntity` / `runRegion` / `runGlobal` 封装 Paper 与 Folia 双端调度；容器返还与副产物发放统一走区域线程安全队列 |
| `compat.*`（`NmsCompat`、`ItemCompat`、`DataComponentCompat`、`RegistryCompat`、`InputCompat` 等） | 跨版本兼容层 | 屏蔽 MC `1.21.1–26.3`（含 `26.1+` 原生去混淆映射）的 NMS、数据组件、注册表与输入包差异 |

### 通用流体接口（API 18）

液量单位为 mB。`net.kaleidoscope.lib.fluid.FluidPort` 是方块实体的读写契约，`FluidPort.Storage` 表示明确允许接收附近机器被动输出的储罐；加工设备只实现 `FluidPort`。`FluidTank` 是不访问世界的单液体实现，可用于自定义控制器。无需额外流体插件。

```java
var port = BlockControllers.existing(world, pos, FluidPort.Storage.class);
if (port != null && port.insertExact("minecraft:water", FluidPort.BUCKET, true)) {
    // 重验来源、权限和双方归属，只有实际提交成功才扣除来源。
    boolean accepted = port.insertExact("minecraft:water", FluidPort.BUCKET, false);
}
```

只有已加载且归当前区域线程的方块可以访问，不跨 tick 缓存控制器。调用方负责领地、角色、机器状态和对侧事务。`simulate=true` 不改变存量、库存和存档。`false` 代表整批拒绝，不会部分接受。主动处理潜行交互的机器可在检查区域归属、交互权限和设备入口后调用 `PortableFluidItem.sneaking(context)`，若非空则用 `transferToPort(context, root, port)` 转发，避免多方块外壳吞掉交互。`serving()` 表示手持容器的默认转移单位，不是允许舍入的单位。高汤锅仅接收或输出已炼成的纯糖浆，每份 250 mB；其他配方不能借此跳过烹饪。

通过 `AddonPlugin` 自动注册的 `<命名空间>:fluid_containers` 声明可逆物品映射，键为装满的物品，`rgb` 是十进制 24 位颜色。例如：

```yaml
example_addon:fluid_containers:
  example_addon:pear_juice:
    fluid: example_addon:pear_juice
    empty: minecraft:glass_bottle
    amount: 250
    label: 梨汁
    rgb: 14994258
```

Java 提供端也可用 `manage(FluidContainers.registerStorage(this))` 持有注册，调用 `replace(List<FluidContainers.Mapping>)` 原子发布完整快照，关闭后撤销。`FluidContainers.storage()` 合并储存专用映射和已有共享映射，后者优先；`shared()` 仍只含允许额外设备使用的旧式共享项。每个装满物品只能有一种含义，相同液体和空容器请保持唯一输出。不要为附带品质、年份、库存等非默认数据的物品声明有损转换。`FluidTank.plan()` 生成的兑换只能提交一次，库存、流体版本或注册快照变化后必须重新规划。缺少定义时保留原始流体 ID 与数量，禁止按空罐处理。

注册表的两种快照用途不同：

- `storage()` 每次成功发布都会换成新对象，即使内容相同，之前的 `Exchange` 也不能再提交。`plan()` 只验证液体与容器映射，调用者仍需校验实际物品组件及物品栏版本，并负责失败时回滚对侧库存。
- `shared()` 只有可共享的映射内容或顺序变化时才换对象。仅储存类配方重载不必重建酿造索引。多个提供者声明同一满容器时，共享组优先，各组内按注册顺序取第一项；关闭前一个提供者后恢复下一个定义。
- 同一物品模型只改变大小、位置或旋转时，可用 `ItemDisplaySlots.publishScaled(draw)` 更新一个显示槽。新观察者会收到基础模型与当前变换；替换物品、显示模式或亮度仍发送完整外观。调用者不能在发布后修改同一物品或向量实例。

## 4. 厨房主插件公开 API（`KaleidoscopeCookeryAPI`）

`net.kaleidoscope.cookery.api.KaleidoscopeCookeryAPI` 是访问厨房运行时注册表的唯一稳定入口（请勿直接引用 `controller` 或 `behavior` 内部实现包）：

| 静态方法 | 返回类型 | 用途 |
| --- | --- | --- |
| `KaleidoscopeCookeryAPI.plugin()` | `Plugin` | 获取运行中的 `KaleidoscopeCookeryPlugin` 实例 |
| `KaleidoscopeCookeryAPI.itemTags()` | `ItemTags` | 运行时读写 `#kaleidoscopecookery:*` 等行为配置物品标签（如追加自定义菜刀到 `kitchen_knife`） |
| `KaleidoscopeCookeryAPI.blockTags()` | `BlockTags` | 运行时读写原版方块标签（如 `tillable`、`heat_source`） |
| `KaleidoscopeCookeryAPI.entityProperties()` | `EntityProperties` | 注册供战利品表 `entity_properties` 条件使用的布尔实体属性断言 |
| `KaleidoscopeCookeryAPI.choppingBoardKnives()` | `ChoppingBoardKnives` | 动态增删砧板认可的切菜刀具 |
| `KaleidoscopeCookeryAPI.millstoneAnimals()` | `MillstoneAnimals` | 注册可拉磨生物转速/半径档案，或挂载动态 `Provider`（适配自定义实体插件） |
| `KaleidoscopeCookeryAPI.potCookConditions()` | `PotCookConditions` | 追加炒锅自定义热源或环境开火条件 |
| `KaleidoscopeCookeryAPI.foodRecipes()` | `FoodRecipeRegistry` | 只读查询已加载的炒锅、高汤锅、蒸笼、石磨、沙威玛、砧板与茶壶配方 |
| `KaleidoscopeCookeryAPI.applianceFoods()` | `ApplianceFoodRegistry` | 查询或扩展各厨具允许投入的食材白名单 |
| `KaleidoscopeCookeryAPI.soupBases()` | `SoupBaseRegistry` | 查询或扩展高汤锅汤底容器与流体映射 |
| `KaleidoscopeCookeryAPI.recipeMenuStyle()` | `RecipeMenuStyle` | 代码级定制 `/kcrecipe` 的 17 类 `MenuButton` 图标、厨具名/图标及 11 类 `MenuScreen` 标题（优先级：`API > config.yml > 内置默认`），并提供 `liquidIcon(Key)` 解析流体或桶图标 |
| `KaleidoscopeCookeryAPI.recipeMenuHooks()` | `RecipeMenuHooks` | 注册 `RecipeMenuProvider` 按需接管 `openHome`、`openList`、`openDetail` 任一界面（抛异常时自动安全回退内置菜单） |

## 5. 厨具深度扩展 SPI（`CookeryExtensionRegistry`）

当附属需要在不修改厨房源码、不使用字节码注入的前提下挂接锅具/砧板生命周期、自定义 NBT 或转换出锅成品时，使用 `CookeryExtensionRegistry.instance()`（插件卸载时调用 `unregisterAll(this)` 一键清理）：

```java
import java.util.Set;
import net.kaleidoscope.cookery.api.CookeryExtensionRegistry;
import net.kaleidoscope.cookery.block.entity.PotController;
import net.kaleidoscope.cookery.block.entity.PotStage;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Material;

CookeryExtensionRegistry ext = CookeryExtensionRegistry.instance();

// 1. 注册原料等价别名（配方匹配时将 alias 视为 canonical）
ext.registerIngredientAlias(this,
        Key.of("example_addon:wild_scallion"),
        Key.of("kaleidoscopecookery:lettuce"));

// 2. 挂接炒锅出锅成品转换（例如附加自定义新鲜度或品质组件）
ext.registerPotExtension(this, new CookeryExtensionRegistry.PotExtension() {
    @Override
    public Item transformServedItem(PotController controller, Item item) {
        return item;
    }

    @Override
    public Item transformCookedResult(PotController controller, Item result, PotStage stage) {
        return result;
    }
});

// 3. 按土壤方块重定向 kaleidoscopecookery:soil_seed 种植出的目标作物方块
ext.registerSoilSeedOverride(this,
        Key.of("kaleidoscopecookery:chili_seed"),
        Set.of(Material.SOUL_SAND, Material.SOUL_SOIL),
        Key.of("example_addon:soul_chili_crop"));

// 4. 为指定前缀的茶壶配方启用原版茶包熬煮节奏
ext.registerTeapotCadencePrefix(this, "example_addon:");
```

除 `PotExtension` 外，还提供对称的 **`StockpotExtension`**（高汤锅生命周期、自定义 `CompoundTag` 读写、投料前拦截、成品与盛出转换）以及 **`ChoppingExtension`**（`resolveChopSound` 切菜音效定制、`transformRecipe` 配方转换、`beforeChop` 切割前回调）。

## 6. Bukkit 事件列表（`net.kaleidoscope.cookery.api.event`）

所有事件均在触发该交互的 **Folia 区域线程**同步派发，均实现 `Cancellable`：

| 事件类名 | 触发时机与可读写属性 | 取消效果 |
| --- | --- | --- |
| `PotStirFryEvent` | 玩家手持厨铲翻炒炒锅一次（可读 `player`、`location`、累计翻炒次数 `count`） | 本次翻炒不计入次数且不推进翻炒阶段 |
| `PotExtractDishEvent` | 玩家从炒锅盛出菜肴（可通过 `dish()` / `setDish(ItemStack)` 读取或替换成品） | 阻止盛出，保留锅内成品与手持容器 |
| `StockpotExtractDishEvent` | 玩家从高汤锅盛出汤菜或裹糖串（可通过 `dish()` / `setDish(ItemStack)` 改写成品） | 阻止盛出，保留汤锅内剩余份数 |
| `ShawarmaExtractEvent` | 玩家从沙威玛烤架削下熟肉（可通过 `product()` / `setProduct(ItemStack)` 改写产物） | 阻止取肉，烤架上物品保持原状 |
| `SteamerBreakFullEvent` | 玩家破坏装有熟食的蒸笼（可读即将掉落的 `products` 列表） | 跳过熟食特殊掉落分支 |
| `MillstoneGrindCompleteEvent` | 石磨完成单批研磨（`player()` 可能为 `null` 表示拉磨动物触发；可改写 `product`） | 取消本次成品产出 |
| `SickleHarvestEvent` | 镰刀范围收割扫描到单个候选方块（详见 [镰刀区域安全契约](sickle-region-safety.md)） | 跳过内置收割逻辑；第三方接管收割后可设 `setCostDurability(true)` 扣减镰刀耐久 |

## 7. 成就树触发钩子（`KaleidoscopeAdvancements`）

当服务器安装了兼容的 UltimateAdvancementAPI 且启用了 `advancements.enabled: true` 时，附属插件可通过 `KaleidoscopeAdvancements.recordEvent(player, eventKey)` 安全上报成就触发动作；未安装成就前置时该调用为空操作，无需额外判空或软依赖反射。
