package net.kaleidoscope.cookery.entity.cat;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import org.bukkit.Bukkit;
import org.bukkit.entity.Cat;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;

// 给进入世界的猫注入趴果篮 AI Paper 的自定义 Goal 不会持久化 需在每次实体加载时重新注入
public final class FruitBasketCatListener implements Listener {

    private final Plugin plugin;
    // 每只猫上次注入的目标 目标引用着猫 用弱引用存 否则卸载的猫无法回收
    private final Map<Cat, WeakReference<FruitBasketCatGoal>> injected = Collections.synchronizedMap(new WeakHashMap<>());

    public FruitBasketCatListener(Plugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onEntityAdd(EntityAddToWorldEvent event) {
        if (!(event.getEntity() instanceof Cat cat)) {
            return;
        }
        FruitBasketCatGoal.restoreIfUnclaimed(cat, plugin);
        FruitBasketCatGoal goal = new FruitBasketCatGoal(cat, plugin);
        WeakReference<FruitBasketCatGoal> previous = injected.put(cat, new WeakReference<>(goal));
        FruitBasketCatGoal old = previous == null ? null : previous.get();
        // 不用 MobGoals#hasGoal：它会把这只猫的所有目标都转成 Paper 目标，遇到其他插件用 NMS 写的生物或目标会抛异常
        // 换维度后还是同一个 Bukkit 实体 但目标列表是新的 所以每次都重新注入
        if (old != null) {
            Bukkit.getMobGoals().removeGoal(cat, old);
        }
        Bukkit.getMobGoals().addGoal(cat, 4, goal);
    }

    @EventHandler
    public void onEntityRemove(EntityRemoveFromWorldEvent event) {
        if (event.getEntity() instanceof Cat cat) {
            FruitBasketCatGoal.releaseClaimsByCat(cat.getUniqueId());
        }
    }
}
