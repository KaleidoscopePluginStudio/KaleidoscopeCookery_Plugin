# 寒带疾行：原版客户端细雪碰撞投影

> 提示：安装统一客户端增强模组 [**KaleidoscopeClientEnhanced_Mod**](https://github.com/KaleidoscopePluginStudio/KaleidoscopeClientEnhanced_Mod)（支持 MC `1.21–26.3`）的玩家可获得完整的本地与远端实体细雪行走及冰面加速预测；未安装客户端模组的纯原版客户端仍由本文所述的服务端标签投影机制提供本人细雪站立预测。

服务器仍通过既有原生钩子计算寒带疾行和速度。本机制只补「细雪可以站立」的纯原版客户端预测：本身有寒带疾行的玩家，通过自己的连接收到当时 `entity_type` 标签快照；只在 `minecraft:powder_snow_walkable_mobs` 追加该玩家对应的 **Player 类型网络 ID**。不改服务器注册表、方块、装备、耐久、移动包或其它连接，也不要求客户端组件。

- 无效果时不安装连接处理器。生效和清除是边沿变化，不按刻重复发包。
- 生效期间服务器若下发新的实体类型标签，该连接保留新的原始快照并只给当前收件端重新叠加补丁；其他标签和同包的其它注册表均保留。
- 牛奶、自然结束、玩家离开或插件停用会拆掉处理器；还能发送的连接恢复最新原版快照。潜行仍由原生下降逻辑决定，不能强行托住玩家。
- 标签实际作用范围仍是整个原版客户端的实体类型，不是一个渲染实体。对安装 [KaleidoscopeClientEnhanced_Mod](https://github.com/KaleidoscopePluginStudio/KaleidoscopeClientEnhanced_Mod) 的客户端，额外标明临时类型成员并下发按实体的追踪状态，避免仅标签方案影响远端实体或与完整寒带疾行表现不一致。

构建与包结构契约（`:plugin:verifyTundraSnowProjection` 已接入 `:plugin:check`）：

```sh
./gradlew :plugin:shadowJar :plugin:verifyTundraSnowProjection -PserverDir=/path/to/initialized-26.3-server
```
