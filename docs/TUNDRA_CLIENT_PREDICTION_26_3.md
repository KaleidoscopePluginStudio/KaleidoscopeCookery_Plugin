# 寒带疾行：26.3 可选客户端预测

> **⚠️ 演进提示（Deprecated）**：本独立预测组件已被统一的客户端增强模组 [**KaleidoscopeClientEnhanced_Mod**](https://github.com/KaleidoscopePluginStudio/KaleidoscopeClientEnhanced_Mod)（支持 Minecraft `1.21–26.3`、单 JAR 即插即用、无需 Fabric API）替代。新部署请直接使用统一客户端模组；本文档仅保留用于历史协议与实现参考。

目前是候选实现，未作为默认插件或通用客户端依赖交付。插件继续在饮用者连接的实体类型标签同步里附加 `ict_kaleidoscope:tundra_prediction/v1`。它开启本地玩家的地面预测。若原始细雪标签没有 Player，插件同时追加 Player（留给纯原版客户端做本地碰撞），并以 `ict_kaleidoscope:tundra_prediction/synthetic_snow_v1` 明确标明该成员是插件临时追加的。两枚标记都不加入服务端注册表、不入存档。原始数据包实际允许 Player 时不标成临时成员；恢复按最新原始快照，不清真正的数据包成员。

Fabric 客户端按原 Mod 的**受判定实体是否具有效果**判断细雪。自己的效果由连接标记决定；远端效果由服务端按原生追踪关系下发 `ict_kaleidoscope:tundra_prediction/tracked_v1`，只发开启／清除和已生效实体刚进入追踪时的状态，包内带实体 ID 和 UUID。客户端只接受当前游戏连接和当前世界中对应的真实实体，移除、跨世界或换连不继承。纯原版客户端忽略这个未知的客户端包。没有客户端回包、命令、常驻属性或逐刻位置修正。

对于无效果的远端 Player，Fabric 只绕过插件临时附加的类型成员，仍执行皮革靴判断并尊重真正的数据包成员。已同步的本地／远端生效实体都在 `Entity.getBlockSpeedFactor` 入口读取真实支撑块：七种原 Mod 冷地使用 `1.1f + max(1 - friction, 0) * .5f`，其余分支保留游戏原值。不修改速度属性、空气阻力、Y 轴或移动包，双端共享其 Java 公式。

## 酒馆微醺与公开附属联动

本公开组件仅包含公开模块（厨房、烧烤、酒馆）的客户端预测与表现（如寒带疾行、酒馆微醺镜头滚转 `ict_kaleidoscope:tipsy_prediction/tracked_v1`、草丛潜行、画作形状、烧烤麻痹准星、烤串 HUD/音效与榨油机动作）。

安装对应酒馆插件时，`ict_kaleidoscope:tipsy_prediction/tracked_v1` 只让受到效果的本地玩家获得镜头滚转。按原 Forge `CameraAnglesEvent`，在相机已经对准实体、视图矩阵与剔除体尚未生成时加入 `sin(t/19)×0.6 + cos(t/13)×0.3 + sin(t/9)×0.1` 度，`t` 为本地角色年龄加渲染插值。角色的朝向、位置和输入不变。纯原版客户端不处理该消息。

## 产物与验证

服务器仍构建 `shadowJar`，组件由独立的 `tundraPredictionClientJar` 生成，只包含 Fabric 元数据、公开客户端 Mixin、受控载荷解码器和预测类；不把客户端类放进插件，也不内嵌 Minecraft、Fabric Loader、Mixin 或 Fabric API。`tundraClientClasspathFile` 是 Java 25 使用的 26.3 客户端依赖类路径文本（使用构建系统的路径分隔符），`tundraClientMixinJar` 是编译使用的 Mixin JAR。若无需组件，不配置这两个参数即可正常构建插件。

```sh
./gradlew :plugin:shadowJar :plugin:tundraPredictionClientJar :plugin:verifyTundraPredictionWire :plugin:verifyTundraSnowProjection \
  -PserverDir=/path/to/initialized-26.3-server \
  -PtundraClientClasspathFile=<本地26.3类路径文本> \
  -PtundraClientMixinJar=<本地Mixin JAR>
```

纯原版本人的细雪落点不依赖组件，远端逐人表现和冰面加速依赖组件。真实数据包重载以及多人场景实机复演仍需独立验证。
