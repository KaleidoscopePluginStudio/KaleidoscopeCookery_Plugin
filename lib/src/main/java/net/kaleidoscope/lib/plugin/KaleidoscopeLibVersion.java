package net.kaleidoscope.lib.plugin;

import net.momirealms.craftengine.core.plugin.config.Config;
import org.bukkit.plugin.Plugin;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Runtime ABI version contract and CraftEngine capacity checks shared across all Kaleidoscope plugins.
 */
public final class KaleidoscopeLibVersion {
    public static final int API_LEVEL = 2;
    public static final String VERSION = "26.12.9";
    public static final int RECOMMENDED_SERVER_SIDE_BLOCKS = 12_000;

    private static final AtomicBoolean WARNED_BLOCK_CAPACITY = new AtomicBoolean();

    private KaleidoscopeLibVersion() { }

    /**
     * Checks that the loaded {@code kaleidoscope-lib} satisfies {@code minApiLevel}.
     * Logs a clear Chinese upgrade message and returns {@code false} when incompatible.
     */
    public static boolean check(Plugin addon, int minApiLevel) {
        if (API_LEVEL >= minApiLevel) {
            return true;
        }
        if (addon != null) {
            addon.getLogger().severe(
                    addon.getName() + " 需要更新版本的 KaleidoscopeCookeryPlugin (kaleidoscope-lib API >= "
                            + minApiLevel + "，当前为 API " + API_LEVEL + " / " + VERSION
                            + ")。请先升级主插件 KaleidoscopeCookeryPlugin 后再启动服务器。");
        }
        return false;
    }

    /**
     * Throws {@link IllegalStateException} with a clear upgrade prompt if {@code minApiLevel} is not met.
     */
    public static void requireApiLevel(Plugin addon, int minApiLevel) {
        if (!check(addon, minApiLevel)) {
            String name = addon == null ? "Addon" : addon.getName();
            throw new IllegalStateException(
                    name + " requires kaleidoscope-lib API >= " + minApiLevel
                            + " (found API " + API_LEVEL + " / " + VERSION + ")");
        }
    }

    /**
     * Emits a once-per-boot warning if CraftEngine's {@code block.serverside-blocks} limit
     * is below the recommended threshold for the Kaleidoscope suite.
     */
    public static void warnIfServerSideBlocksLow(Plugin plugin) {
        warnIfServerSideBlocksLow(plugin, RECOMMENDED_SERVER_SIDE_BLOCKS);
    }

    public static void warnIfServerSideBlocksLow(Plugin plugin, int recommendedMinimum) {
        if (plugin == null || recommendedMinimum <= 0) {
            return;
        }
        int configured;
        try {
            configured = Config.serverSideBlocks();
        } catch (LinkageError | RuntimeException unavailable) {
            return;
        }
        if (configured <= 0 || configured >= recommendedMinimum) {
            return;
        }
        if (WARNED_BLOCK_CAPACITY.compareAndSet(false, true)) {
            plugin.getLogger().warning(
                    "[CraftEngine 容量提示] 当前 CraftEngine config.yml 中 block.serverside-blocks="
                            + configured + "，低于森罗套件推荐值 " + recommendedMinimum
                            + "。如同时安装多个森罗附属插件，可能触发 IdExhaustedException 导致部分方块无法放置。"
                            + "请在 plugins/CraftEngine/config.yml 中调高 block.serverside-blocks（建议 >= "
                            + recommendedMinimum + "）并重启服务器。");
        }
    }
}
