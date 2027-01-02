<p align="center">
  <img src="docs/assets/banner.jpg" alt="森罗物语 · 厨房" width="100%" />
</p>

<p align="center">
  <a href="https://github.com/KaleidoscopePluginStudio/KaleidoscopeCookery_Plugin/actions/workflows/ci-release.yml"><img src="https://github.com/KaleidoscopePluginStudio/KaleidoscopeCookery_Plugin/actions/workflows/ci-release.yml/badge.svg" alt="CI" /></a>
  <a href="https://github.com/KaleidoscopePluginStudio/KaleidoscopeCookery_Plugin/releases"><img src="https://img.shields.io/github/v/release/KaleidoscopePluginStudio/KaleidoscopeCookery_Plugin?logo=github&label=Release&color=1bd96a" alt="Release" /></a>
  <a href="https://github.com/KaleidoscopePluginStudio/KaleidoscopeCookery_Plugin/releases"><img src="https://img.shields.io/github/downloads/KaleidoscopePluginStudio/KaleidoscopeCookery_Plugin/total?logo=github&label=Downloads&color=6366f1" alt="Downloads" /></a>
  <a href="https://bstats.org/plugin/bukkit/KaleidoscopeCookeryLib/36055"><img src="https://img.shields.io/bstats/servers/36055?label=bStats%20Servers&color=3b82f6" alt="bStats Servers" /></a>
  <a href="https://bstats.org/plugin/bukkit/KaleidoscopeCookeryLib/36055"><img src="https://img.shields.io/bstats/players/36055?label=bStats%20Players&color=10b981" alt="bStats Players" /></a>
  <img src="https://img.shields.io/badge/Paper%20%2F%20Folia-1.21.1%E2%80%9326.3-orange" alt="Paper & Folia 1.21.1-26.3" />
  <img src="https://img.shields.io/badge/CraftEngine-26.12%2B-4c8bf5" alt="CraftEngine 26.12+" />
  <img src="https://img.shields.io/badge/License-BSD--3--Clause%20%2F%20CC%20BY--NC--SA%204.0-blue" alt="License" />
  <a href="https://qun.qq.com/universal-share/share?ac=1&authKey=rzHoizd0h%2BAuWJN7lwcG3o2ieMDa9maHpgJz%2FdN%2FHTm4il746sC%2FbXaWkqIcxLhv&busi_data=eyJncm91cENvZGUiOiI3MTM3NDc0NDMiLCJ0b2tlbiI6IlpJUnY3aDJqZG5nQW1wb1dTQ0NRQ1ZzeFdWTU9ORTZxS0JmWXNKa0kveDh0a2JKc1Q4TjdnaE1UbjJkTHAyejgiLCJ1aW4iOiI0MzQ5NTAxNzkifQ%3D%3D&data=dQuaM0mZNOJwbKHC59aPMnwt1lSEKDOqkdczg9aPVj1FAbnVqHm-IXs5e0Lc6XUWayEUNTlsURh2ZSFG4_76NA&svctype=4&tempid=h5_group_info"><img src="https://img.shields.io/badge/QQ%20%E4%BA%A4%E6%B5%81%E7%BE%A4-713747443-12B7F5?logo=tencentqq&logoColor=white" alt="QQ 交流群 713747443" /></a>
</p>

<p align="center">
  <a href="https://github.com/KaleidoscopePluginStudio/KaleidoscopeCookery_Plugin/releases"><img src="https://img.shields.io/badge/%E4%B8%8B%E8%BD%BD%E5%8F%91%E5%B8%83%E7%89%88-2563eb?style=flat" alt="下载发布版" /></a>
  <a href="docs/CONFIGURATION_GUIDE.md"><img src="https://img.shields.io/badge/%E9%85%8D%E7%BD%AE%E6%89%8B%E5%86%8C-64748b?style=flat" alt="配置手册" /></a>
  <a href="https://www.minebbs.com/resources/kaleidoscope-cookery-craftengine.19361/"><img src="https://img.shields.io/badge/MineBBS-64748b?style=flat" alt="MineBBS" /></a>
  <a href="https://www.mcmod.cn/class/20850.html"><img src="https://img.shields.io/badge/MC%E7%99%BE%E7%A7%91-64748b?style=flat" alt="MC百科" /></a>
  <a href="https://modrinth.com/mod/kaleidoscope-cookery"><img src="https://img.shields.io/badge/Modrinth-64748b?style=flat" alt="Modrinth" /></a>
</p>

---

## 简介

`KaleidoscopeCookeryPlugin` 将原版模组 **森罗物语：厨房（Kaleidoscope Cookery）** 的整套中式烹饪、农作与餐饮玩法完整迁移至 **Paper / Folia + CraftEngine** 服务端。玩家仅使用原版客户端配合服务端资源包即可体验切菜、炒菜、炖汤、蒸笼、磨粉、煮茶与摆盘上桌；如需原版级状态效果 HUD、方块注视卡片与客户端表现预测，可选装统一客户端增强模组。

本插件内置共享核心库 **`kaleidoscope-lib`**（`net.kaleidoscope:kaleidoscope-lib`），作为全部森罗物语系列附属插件的**必需前置基础**运行。

## 核心特性

- **完整烹饪厨具与交互体系**：覆盖炒锅、高汤锅、蒸笼、石磨、砧板、沙威玛烤架、搪瓷盆、炉灶、茶壶、糖浆锅与厨具架，各自具备独立动画、音效与配方逻辑。
- **丰富食材、摆盘菜肴与 12 种原生效果**：包含 100+ 食材与成品、逐口可摆放盘菜、水果串 / 糖葫芦、农作物与水田生态，以及内置 12 种原版自定义状态效果。
- **系列核心库与开放扩展 API**：内置 `kaleidoscope-lib` 与 `KaleidoscopeCookeryAPI`，提供可取消事件、运行时标签 / 配方 / 拉磨生物注册表、PlaceholderAPI 变量与可换皮 / 可接管的 `/kcrecipe` 食谱菜单。
- **多语言与生态兼容**：支持 12 种客户端语言（简/繁中、文言、英、日、韩、德、法、西、意、俄），内置 [AntiGriefLib](https://github.com/Xiao-MoMi/AntiGriefLib) 自动接入主流领地保护插件，并可选集成成就树系统。

## 依赖与安装

| 依赖项 | 类型 | 版本要求 | 说明 |
| --- | --- | --- | --- |
| [CraftEngine](https://github.com/Xiao-MoMi/craft-engine) | **必需前置** | `26.12+` | 自定义方块、物品与资源包核心框架 |
| 本插件（内置 `kaleidoscope-lib`） | **系列核心** | 与其余森罗插件同版本 | 全部森罗物语系列附属插件的必需前置基础插件 |
| Dominion / WorldGuard / PlaceholderAPI / UltimateAdvancementAPI | 可选联动 | — | 内置 AntiGriefLib 自动适配领地保护；安装 PAPI / UAA 自动启用变量与成就树 |
| [KaleidoscopeClientEnhanced_Mod](https://github.com/KaleidoscopePluginStudio/KaleidoscopeClientEnhanced_Mod) | 可选增强 | MC `1.21–26.3` | 统一 Fabric 客户端增强模组（状态效果 HUD、方块注视卡片与表现预测，无需 Fabric API） |

**安装方式（二选一）**：

1. **完整版（推荐，开箱即用）**：从 [Releases](https://github.com/KaleidoscopePluginStudio/KaleidoscopeCookery_Plugin/releases) 下载 `KaleidoscopeCookeryPlugin-<版本>.jar`（内置 CraftEngine 资源包），放入 `plugins/` 重启即可。
2. **精简版 + 外置资源包**：从 [Releases](https://github.com/KaleidoscopePluginStudio/KaleidoscopeCookery_Plugin/releases) 同时下载 `KaleidoscopeCookeryPlugin-<版本>-slim.jar` 与 **`KaleidoscopeCookeryPlugin-<版本>-resourcepack.zip`**，将 `-slim.jar` 放入 `plugins/`，并将 `*-resourcepack.zip` 解压至 `plugins/CraftEngine/resources/` 后重启（本地源码构建精简版可传入 `-PincludeResourcePack=false`）。

> 多款森罗插件联装时，建议在 `plugins/CraftEngine/config.yml` 中将 `block.serverside-blocks` 调至 `16000` 及以上并冷启动（已有更高值请勿下调）。

## 常用指令与配置

- `/kcfood`（`/kcrecipe [edit|craft [module]]`）：打开总食谱中心、可视化配方编辑器（需 `kaleidoscopecookery.recipe.edit`）或工作台合成图鉴。授予 `kaleidoscopecookery.recipe.browse.all` 即可浏览厨房和所有已接入附属的配方（单个模块的 `<命名空间>.recipe.browse` 显式拒绝优先）。
- `/kcguide [module]`（别名 `/kguide`、`/kccraft`）：直接打开工作台合成图鉴（`CraftCatalog`）。
- `/kc effect list|give|clear`：查看、发放或清除在线玩家的自定义效果，保留原版药水（需 `kaleidoscopecookery.admin.effect`，默认 `op`），参数见[配置手册](docs/SETTINGS.md)。
- `/kc integrations`：只读诊断已加载附属模块、工坊配方数、作物状态与缺失依赖（需 `kaleidoscopecookery.admin.integrations`，默认 `op`）。
- `kaleidoscopecookery.antigrief.bypass`：绕过领地保护交互检查的权限节点；`kaleidoscope.update.notify`：接收套件版本更新提醒的权限节点。
- 插件主配置位于 `plugins/KaleidoscopeCookeryPlugin/config.yml`，全局制作与效果规则位于 `gameplay.yml`，统一种植配置位于 `crops.yml`，修改后执行 `/ce reload all` 生效。

## 版本与构建

- **运行要求**：Minecraft **`1.21.1–26.3`**（Paper / Folia）、Java **21+**（构建使用 **JDK 25**，统一输出 Java 21 字节码）。
- **对标上游版本**：`Kaleidoscope Cookery` **`1.8.0-neoforge+mc1.21.1`**（Modrinth 官方 NeoForge 正式版）。
- **26.12.24**：模糊配方按极佳、优秀、普通、生疏分别产出 3、2、1、1 倍；精确配方不变。背包内右键菜谱夹收纳或取回已记录菜谱，手持左键打开，滚轮切换、再次左键确认。用书和油脂合成厨房指南。灯笼串依次点击两个支撑面，最多 16 格。果篮空手取物、持物放入、潜行让出放置。炒锅红石上升沿翻炒，汤锅上升沿弹盖；发射器将菜送至锅的另一侧。
- **仓库结构**：
  - `lib/` —— 共享核心库 `net.kaleidoscope:kaleidoscope-lib`，为全系列插件提供通用契约与跨版本适配基础。
  - `plugin/` —— 主插件 `KaleidoscopeCookeryPlugin`（`kaleidoscopecookery`）与内置效果资源模块。
  - `Kaleidoscope/` —— CraftEngine 配置与外置资源包源目录（通过 `-PincludeResourcePack=false` 可构建精简版 JAR，随 GitHub Releases 一并发布 `*-slim.jar` 与 `*-resourcepack.zip`）。
- **本地构建**：
  ```sh
  ./gradlew build -PserverDir=/path/to/initialized-26.3-server
  ```
  > 产物输出至 `plugin/build/libs/`（共享库位于 `lib/build/libs/`）。

## 进阶文档

- [客户端目录、配方权限和瞄准提示](docs/CLIENT_GUIDE.md)

- [服主配置字段表（`docs/SETTINGS.md`）](docs/SETTINGS.md) —— `config.yml` 默认值、取值范围、命令权限速查、逐件开关与作物设置
- [作物平衡与种植参数（`docs/CROPS.md`）](docs/CROPS.md) —— 全服共用 `crops.yml` 所有字段、倍率叠乘顺序与数值范围
- [配置与开发手册（`docs/CONFIGURATION_GUIDE.md`）](docs/CONFIGURATION_GUIDE.md) —— CE 目录结构、方块状态契约、模板与工厂、标签、行为参数、配方规则与 PAPI 变量
- [开发者 API 手册（`docs/DEVELOPER_API.md`）](docs/DEVELOPER_API.md) —— `kaleidoscope-lib`（API 18）核心服务、`AddonPlugin`、`KaleidoscopeCookeryAPI`、`CookeryExtensionRegistry`、菜单扩展与 Bukkit 事件参考
- [多原料精确配方（`docs/EXACT_RECIPES.md`）](docs/EXACT_RECIPES.md) —— `pot_exact_foods` / `stock_exact_foods`、糖浆锅配方与原版配方数据说明
- [炉灶与被动悬挂串（`docs/BLOCK_COMPAT.md`）](docs/BLOCK_COMPAT.md) —— 炉灶与 `hanging_string` 通用扩展行为说明
- [原版分口盘菜与茶杯托盘（`docs/source-dishes.md`](docs/source-dishes.md) · [`docs/source-tea-trays.md`）](docs/source-tea-trays.md) —— `source_dish`（NBT 品质）、`source_teacup`（`cups` / `cup_count`）与旧档升级说明
- [石磨出料与镰刀区域安全（`docs/MILLSTONE_OUTPUT_CONTRACT.md`](docs/MILLSTONE_OUTPUT_CONTRACT.md) · [`docs/sickle-region-safety.md`）](docs/sickle-region-safety.md) —— 石磨四格出料相位、Folia 区域校验与 `SickleHarvestEvent` 扩展约定
- [寒带疾行细雪投影说明（`docs/TUNDRA_SNOW_PROJECTION_CONTRACT.md`）](docs/TUNDRA_SNOW_PROJECTION_CONTRACT.md) —— 纯原版客户端细雪站立标签投影契约（完整客户端增强由 [`KaleidoscopeClientEnhanced_Mod`](https://github.com/KaleidoscopePluginStudio/KaleidoscopeClientEnhanced_Mod) 提供）
- [兼容迁移与实验特性（`docs/LEGACY_SICKLE_MIGRATION.md`](docs/LEGACY_SICKLE_MIGRATION.md) · [`docs/VILLAGE_KITCHENS_COLD.md`）](docs/VILLAGE_KITCHENS_COLD.md) —— 旧版镰刀延迟迁移与实验性村庄厨房冷启动说明

## 统计数据

<p align="center">
  <a href="https://bstats.org/plugin/bukkit/KaleidoscopeCookeryLib/36055">
    <img src="https://bstats.org/signatures/bukkit/KaleidoscopeCookeryLib.svg" alt="bStats 统计曲线" />
  </a>
</p>

## 版权、许可与致谢

- **服务端移植维护**：[KaleidoscopePluginStudio](https://github.com/KaleidoscopePluginStudio)（`MineSunshineOne`）
- **早期插件基础参考**：基于 [**Nicoppara/KaleidoscopeCookery_Plugin**](https://github.com/Nicoppara/KaleidoscopeCookery_Plugin)（CraftEngine 插件版 `1.3.0`，感谢原作者 `Nicoppara` 及早期贡献者 `ydxc2009`、`33444_dirge` 等）持续重构与扩展
- **原版模组与版权归属**：[**森罗物语：厨房 (Kaleidoscope Cookery)**](https://modrinth.com/mod/kaleidoscope-cookery) · 作者：`ysbbbbbb`, `tartaric_acid`, `Azumic`（Kaleidoscope Official Production Team）· [上游源码](https://github.com/KaleidoscopeMods/KaleidoscopeCookery) · [MC百科 #20850](https://www.mcmod.cn/class/20850.html)
- **许可协议**：遵循上游双许可——代码采用 `BSD-3-Clause`，原版美术、文本与音效资源采用 `CC BY-NC-SA 4.0`；完整许可与声明文件随 `plugin/src/main/resources/licenses/` 及产物 JAR 内 `licenses/` 附带。

### 农夫套装

普通草帽或缀花草帽搭配农夫上衣、裤子和靴子，入水后每 20 刻续上 25 刻的海豚的恩惠 I。离水或换下任一件后停止续期，不清除海豚或其他来源施加的效果。上游设置隐藏状态图标，水中移动加速仍生效。无需客户端增强模组。

### 农场渲染与兼容模式

默认不使用会自动连接的绊线显示耕地作物，不需要安装客户端模组。修改 `config.yml` 现有的 `rendering.profile`，不要重复添加 `rendering:` 节。

| 模式 | 适用情况 |
| --- | --- |
| `balanced`（默认） | 茶树和果藤分配后，耕地作物按整株使用空闲甘蔗槽，容量不足时使用静态展示。水稻水下段保留海带模型，干段使用展示。 |
| `performance`（兼容旧名 `terrain`） | 大量放置设备、吊灯时使用。取消上述安全余量；容量足够时，受支持的整方块本体和吊灯也随区块渲染，动态物品仍单独展示。 |
| `shared` | 混装排障用。绕开绊线和甘蔗池，增加静态展示数量；不建议密集农场常开。 |
| `compact` | 旧版展示方案，部分内容仍需绊线和甘蔗。 |

前两档默认 `rendering.crops.tripwire: false`。如需恢复旧的高密度地形渲染可显式设为 `true`，代价是连续收割时邻株可能因原版客户端预测短暂变样。前两档会检查 CE 的现有映射、历史占位和已声明的预算，空间不足时按整株或整组退回展示，不用可攀爬的藤替代普通耕地作物。`rendering.crops` 下原有分组支持 `auto`、`true`、`false`；`compact` 和 `shared` 优先于分组设置。水稻保留水体、隐藏顶段和所有阶段。共享底板使用厨房已有的 `minecraft:potatoes[age=6]` → `age=4` 原版回退；若其他包也覆写该状态，先排除冲突。增强端可同步精确选框，原版客户端按载体选取。确保 CE 的 `restore-custom-blocks-on-chunk-load` 已开启。

**不使用 CE 示例内容的新服**：停服后将 `plugins/CraftEngine/resources/default_assets/pack.yml` 的顶层 `enable` 设为 `false`（没有该项就新增）。保留 `internal` 和 `default_templates`，后者提供掉落、声音等模板；示例地物包 `default_feature_populator` 保持关闭。厨房会读取开关，不会替服主改动 CE 文件。旧服须先排查世界、物品、配方和其他包对示例内容的依赖，停服完整备份，在副本验证后再切换。关闭示例包不会自动释放历史占位。

切换前停服备份，重启并重新生成、下发资源包。不要删除 `custom_block_states.json`。预检只知道当前映射、旧视觉缓存和已声明的需求；安装新第三方包前，请按池预留（如 `rendering.reserve: {tripwire: 12}`），容量不足的作物回到展示模式。修改过种植配置时检查 `.new`；外置自定义贴图若让原先相同的生长阶段有了不同外观，请关闭对应分组，保留分阶段展示。

**升级后出现 `Crop carrier budget: keeping displays`**：该组暂时使用展示渲染，不是作物注册失败。旧外观即使不再使用，CE 也会保留槽位。确认所有预期插件和资源包都已加载且无注册错误，备份后执行 `/ce clean-cache visual_block_states`，正常停服再启动，最后重新生成并下发资源包。不能省略 `visual_block_states` 参数，不要清理真实方块 ID。仅 `/ce reload` 不会重新选择渲染方式。如果没有闲置缓存，请检查该池的实际占用和 `rendering.reserve`，无需反复清理。

### 蒸笼的渲染选择

默认共用两个原版外观状态，使用 CraftEngine 静态展示显示笼体。半格使用 CE 已映射的干燥下半 `cut_copper_slab`，整格使用铜格栅；两者均不发光。请保留 CE 的切制铜台阶到对应涂蜡台阶的原版映射。

若同屏集中放置很多蒸笼，可在插件 `config.yml` 中设置 `rendering.steamer-terrain: true`，让笼体使用区块地形模型；食物仍随库存变化展示。地形模式多用 16 个自动树叶键、净增 14 个固定载体；其半格仍使用 16 个感测体状态，普通客户端可能看到 1 级弱光。两种模式的物品、方向、盖子、底座、层数与加工进度相同。切换前请停服备份并核对外观池容量，重启并重新生成、下发同版本资源包；手改过的 `steamer.yml` 不自动替换，需手工比对 `.new`。不要清空世界使用的真实方块 ID 缓存。
