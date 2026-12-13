package net.kaleidoscope.cookery.ui;

import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;

// 菜单回调统一切回玩家所属 region 线程再碰容器（委托 kaleidoscope-lib MenuTasks）
@Deprecated(forRemoval = true)
public final class MenuTasks {
    private MenuTasks() { }

    public static void runFor(org.bukkit.entity.Player player, Runnable task) {
        net.kaleidoscope.lib.ui.MenuTasks.runFor(KaleidoscopeCookeryPlugin.instance(), player, task);
    }

    public static void reopenFor(org.bukkit.entity.Player player, Runnable task) {
        net.kaleidoscope.lib.ui.MenuTasks.reopenFor(KaleidoscopeCookeryPlugin.instance(), player, task);
    }
}
