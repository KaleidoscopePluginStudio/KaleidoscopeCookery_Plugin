# 炉灶和被动悬挂串

本说明记录厨房炉灶与被动悬挂串的通用扩展机制，供外部附属插件复用现有厨房 behavior，无需重复实现同类加工设备。

- 炉灶按放置朝向转向，点火工具只点燃未点燃状态。打火石/灭火铲调用标准耐久消耗，带油锅铲灭火会去油。火焰弹扣1，含创造模式，与参考Mod一致。
- 随机tick启用的炉灶按原生`isRainingAt`灭火；上方水可灭火。燃烧投射物通过原生交互权限和Bukkit点火事件后点火，进度记录走射手实体调度器。未启用随机tick的旧配置保留降雨回调兼容。
- 未点燃状态返回空异步ticker，CE在状态变化时替换/移除ticker；只有点燃状态保留粒子工作。粒子间隔仍可配置。
- `kaleidoscopecookery:hanging_string`新增`harvest_enabled: false`。禁用后不要求`harvest_item`，保留支撑/连接/坍塌；默认仍启用采摘并要求原料ID，防止配置遗漏悄悄变成无交互物品。

参考：[原版炉灶](https://github.com/KaleidoscopeMods/KaleidoscopeCookery/blob/4d39e36cfa749939ba5f9d6d3b715ef9a984cb9c/src/main/java/com/github/ysbbbbbb/kaleidoscopecookery/block/kitchen/StoveBlock.java)。采用玩法规则，不要求照搬Mod的性能实现。

相关契约校验由独立校验脚本负责执行，不包含在厨房正式 JAR 中。
