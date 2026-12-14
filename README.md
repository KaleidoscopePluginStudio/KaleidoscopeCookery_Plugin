<div align="center">

<img src="docs/assets/banner.jpg" width="780" alt="森罗物语 · 厨房" />

# 🍳 森罗物语 · 厨房（Kaleidoscope Cookery）

**基于 [CraftEngine](https://github.com/Xiao-MoMi/craft-engine) 的 Minecraft Java 服务端移植插件**

[![CI & Release](https://github.com/KaleidoscopePluginStudio/KaleidoscopeCookery_Plugin/actions/workflows/ci-release.yml/badge.svg)](https://github.com/KaleidoscopePluginStudio/KaleidoscopeCookery_Plugin/actions/workflows/ci-release.yml)
[![Release](https://img.shields.io/github/v/release/KaleidoscopePluginStudio/KaleidoscopeCookery_Plugin?style=flat-square&label=Release)](https://github.com/KaleidoscopePluginStudio/KaleidoscopeCookery_Plugin/releases)
![Minecraft](https://img.shields.io/badge/Minecraft-1.21.1--26.3-4CAF50?style=flat-square)
![Platform](https://img.shields.io/badge/Paper%20%7C%20Folia-Java%2021-EF6C00?style=flat-square)
![CraftEngine](https://img.shields.io/badge/CraftEngine-26.11-4C8BF5?style=flat-square)
![License](https://img.shields.io/badge/License-BSD--3--Clause%20%2F%20CC%20BY--NC--SA%204.0-blue?style=flat-square)
[![QQ 交流群](https://img.shields.io/badge/QQ%E4%BA%A4%E6%B5%81%E7%BE%A4-713747443-12B7F5?style=flat-square&logo=tencentqq&logoColor=white)](https://qun.qq.com/universal-share/share?ac=1&authKey=rzHoizd0h%2BAuWJN7lwcG3o2ieMDa9maHpgJz%2FdN%2FHTm4il746sC%2FbXaWkqIcxLhv&busi_data=eyJncm91cENvZGUiOiI3MTM3NDc0NDMiLCJ0b2tlbiI6IlpJUnY3aDJqZG5nQW1wb1dTQ0NRQ1ZzeFdWTU9ORTZxS0JmWXNKa0kveDh0a2JKc1Q4TjdnaE1UbjJkTHAyejgiLCJ1aW4iOiI0MzQ5NTAxNzkifQ%3D%3D&data=dQuaM0mZNOJwbKHC59aPMnwt1lSEKDOqkdczg9aPVj1FAbnVqHm-IXs5e0Lc6XUWayEUNTlsURh2ZSFG4_76NA&svctype=4&tempid=h5_group_info)
[![MineBBS](https://img.shields.io/badge/MineBBS-%E5%AE%98%E6%96%B9%E5%8F%91%E5%B8%83%E5%B8%96-FF8F00?style=flat-square)](https://www.minebbs.com/resources/kaleidoscope-cookery-craftengine.19361/)
[![bStats Servers](https://img.shields.io/bstats/servers/36055?style=flat-square&label=Servers&color=1565C0)](https://bstats.org/plugin/bukkit/KaleidoscopeCookeryLib/36055)
[![bStats Players](https://img.shields.io/bstats/players/36055?style=flat-square&label=Players&color=2E7D32)](https://bstats.org/plugin/bukkit/KaleidoscopeCookeryLib/36055)

[📦 下载发布版](https://github.com/KaleidoscopePluginStudio/KaleidoscopeCookery_Plugin/releases) · [🎨 外置资源包 (`external-pack`)](https://github.com/KaleidoscopePluginStudio/KaleidoscopeCookery_Plugin/tree/external-pack) · [📘 配置与开发手册](docs/CONFIGURATION_GUIDE.md) · [📊 bStats 统计](https://bstats.org/plugin/bukkit/KaleidoscopeCookeryLib/36055) · [🟠 MineBBS](https://www.minebbs.com/resources/kaleidoscope-cookery-craftengine.19361/) · [💬 QQ 交流群 (713747443)](https://qun.qq.com/universal-share/share?ac=1&authKey=rzHoizd0h%2BAuWJN7lwcG3o2ieMDa9maHpgJz%2FdN%2FHTm4il746sC%2FbXaWkqIcxLhv&busi_data=eyJncm91cENvZGUiOiI3MTM3NDc0NDMiLCJ0b2tlbiI6IlpJUnY3aDJqZG5nQW1wb1dTQ0NRQ1ZzeFdWTU9ORTZxS0JmWXNKa0kveDh0a2JKc1Q4TjdnaE1UbjJkTHAyejgiLCJ1aW4iOiI0MzQ5NTAxNzkifQ%3D%3D&data=dQuaM0mZNOJwbKHC59aPMnwt1lSEKDOqkdczg9aPVj1FAbnVqHm-IXs5e0Lc6XUWayEUNTlsURh2ZSFG4_76NA&svctype=4&tempid=h5_group_info) · [📖 MC百科 #20850](https://www.mcmod.cn/class/20850.html) · [🌐 Modrinth 原版模组](https://modrinth.com/mod/kaleidoscope-cookery)

</div>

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
| [CraftEngine](https://github.com/Xiao-MoMi/craft-engine) | **必需前置** | `26.11` | 自定义方块、物品与资源包核心框架 |
| 本插件（内置 `kaleidoscope-lib`） | **系列核心** | 与其余森罗插件同版本 | 全部森罗物语系列附属插件的必需前置基础插件 |
| Dominion / WorldGuard / PlaceholderAPI / UltimateAdvancementAPI | 可选联动 | — | 内置 AntiGriefLib 自动适配领地保护；安装 PAPI / UAA 自动启用变量与成就树 |
| [KaleidoscopeClientEnhanced_Mod](https://github.com/KaleidoscopePluginStudio/KaleidoscopeClientEnhanced_Mod) | 可选增强 | MC `1.21–26.3` | 统一 Fabric 客户端增强模组（状态效果 HUD、方块注视卡片与表现预测，无需 Fabric API） |

**安装方式（二选一）**：

1. **完整版（推荐，开箱即用）**：从 [Releases](https://github.com/KaleidoscopePluginStudio/KaleidoscopeCookery_Plugin/releases) 下载 `KaleidoscopeCookeryPlugin-<版本>.jar`（内置 CraftEngine 资源包），放入 `plugins/` 重启即可。
2. **精简版 + 外置资源包**：从 [Releases](https://github.com/KaleidoscopePluginStudio/KaleidoscopeCookery_Plugin/releases) 同时下载 `KaleidoscopeCookeryPlugin-<版本>-slim.jar` 与 **`KaleidoscopeCookeryPlugin-<版本>-resourcepack.zip`**，将 `-slim.jar` 放入 `plugins/`，并将 `*-resourcepack.zip` 解压至 `plugins/CraftEngine/resources/` 后重启（源码构建或查看未打包配置可参考 [`external-pack`](https://github.com/KaleidoscopePluginStudio/KaleidoscopeCookery_Plugin/tree/external-pack) 分支）。

> 多款森罗插件联装时，建议在 `plugins/CraftEngine/config.yml` 中将 `block.serverside-blocks` 调至 `16000` 及以上并冷启动（已有更高值请勿下调）。

## 常用指令与配置

- `/kcrecipe` / `/kcrecipe edit`：打开游戏内食谱浏览器或配方编辑器（菜单外观与接管配置见手册）。
- `kaleidoscopecookery.antigrief.bypass`：绕过领地保护交互检查的管理员权限节点。
- 插件主配置位于 `plugins/KaleidoscopeCookeryPlugin/config.yml`，玩法配置位于 CraftEngine 资源包，修改后执行 `/ce reload all` 生效。

## 版本与构建

- **运行要求**：Minecraft **`1.21.1–26.3`**（Paper / Folia）、Java **21+**（构建使用 **JDK 25**，统一输出 Java 21 字节码）。
- **对标上游版本**：`Kaleidoscope Cookery` **`1.7.0-neoforge+mc1.21.1`**（Modrinth 官方 NeoForge 正式版）。
- **仓库结构**：
  - `lib/` —— 共享核心库 `net.kaleidoscope:kaleidoscope-lib`，为全系列插件提供通用契约与跨版本适配基础。
  - `plugin/` —— 主插件 `KaleidoscopeCookeryPlugin`（`kaleidoscopecookery`）与内置效果资源模块。
  - `Kaleidoscope/` —— CraftEngine 配置与外置资源包源目录（同步发布至 `external-pack` 分支）。
- **本地构建**：
  ```sh
  ./gradlew build -PserverDir=/path/to/initialized-26.3-server
  ```
  > 产物输出至 `plugin/build/libs/`（共享库位于 `lib/build/libs/`）。

## 进阶文档

- [配置与开发手册（`docs/CONFIGURATION_GUIDE.md`）](docs/CONFIGURATION_GUIDE.md) —— 目录结构、方块状态契约、模板与工厂、标签、行为参数、配方规则、PAPI、`kaleidoscope-lib` 与 `/kcrecipe` 菜单 API
- [多原料精确配方（`docs/EXACT_RECIPES.md`）](docs/EXACT_RECIPES.md) —— `pot_exact_foods` / `stock_exact_foods`、糖浆锅配方与原版配方数据说明
- [炉灶与被动悬挂串（`docs/BLOCK_COMPAT.md`）](docs/BLOCK_COMPAT.md) —— 炉灶与 `hanging_string` 通用扩展行为说明
- [原版分口盘菜与茶杯托盘（`docs/source-dishes.md`](docs/source-dishes.md) · [`docs/source-tea-trays.md`）](docs/source-tea-trays.md) —— `source_dish`（NBT 品质）、`source_teacup`（`cups` / `cup_count`）与旧档升级说明
- [石磨出料与镰刀区域安全（`docs/MILLSTONE_OUTPUT_CONTRACT.md`](docs/MILLSTONE_OUTPUT_CONTRACT.md) · [`docs/sickle-region-safety.md`）](docs/sickle-region-safety.md) —— 石磨四格出料相位、Folia 区域校验与 `SickleHarvestEvent` 扩展约定
- [寒带疾行细雪投影说明（`docs/TUNDRA_SNOW_PROJECTION_CONTRACT.md`）](docs/TUNDRA_SNOW_PROJECTION_CONTRACT.md) —— 纯原版客户端细雪站立标签投影契约（完整客户端增强由 [`KaleidoscopeClientEnhanced_Mod`](https://github.com/KaleidoscopePluginStudio/KaleidoscopeClientEnhanced_Mod) 提供）
- [兼容迁移与实验特性（`docs/LEGACY_SICKLE_MIGRATION.md`](docs/LEGACY_SICKLE_MIGRATION.md) · [`docs/VILLAGE_KITCHENS_COLD.md`）](docs/VILLAGE_KITCHENS_COLD.md) —— 旧版镰刀延迟迁移与实验性村庄厨房冷启动说明

## 版权、许可与致谢

- **服务端移植维护**：[KaleidoscopePluginStudio](https://github.com/KaleidoscopePluginStudio)（`MineSunshineOne`）
- **早期插件基础参考**：基于 [**Nicoppara/KaleidoscopeCookery_Plugin**](https://github.com/Nicoppara/KaleidoscopeCookery_Plugin)（CraftEngine 插件版 `1.3.0`，感谢原作者 `Nicoppara` 及早期贡献者 `ydxc2009`、`33444_dirge` 等）持续重构与扩展
- **原版模组与版权归属**：[**森罗物语：厨房 (Kaleidoscope Cookery)**](https://modrinth.com/mod/kaleidoscope-cookery) · 作者：`ysbbbbbb`, `tartaric_acid`, `Azumic`（Kaleidoscope Official Production Team）· [上游源码](https://github.com/KaleidoscopeMods/KaleidoscopeCookery) · [MC百科 #20850](https://www.mcmod.cn/class/20850.html)
- **许可协议**：遵循上游双许可——代码采用 `BSD-3-Clause`，原版美术、文本与音效资源采用 `CC BY-NC-SA 4.0`；完整许可与声明文件随 `plugin/src/main/resources/licenses/` 及产物 JAR 内 `licenses/` 附带。

### 蒸笼的渲染选择

默认共用两个原版外观状态，使用 CraftEngine 静态展示显示笼体。若同屏集中放置很多蒸笼，可在插件 `config.yml` 中设置 `rendering.steamer-terrain: true`，让笼体使用区块地形模型；食物仍随库存变化展示。地形模式多用 16 个自动树叶键、净增 14 个固定载体。两种模式的物品、方向、盖子、底座、层数与加工进度相同。切换前请停服备份并核对外观池容量，重启并重新生成、下发同版本资源包；手改过的 `steamer.yml` 不自动替换，需手工比对 `.new`。不要清空世界使用的真实方块 ID 缓存。
