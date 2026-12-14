package net.kaleidoscope.cookery.plugin;

import io.papermc.paper.plugin.bootstrap.BootstrapContext;
import io.papermc.paper.plugin.bootstrap.PluginBootstrap;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.util.List;
import net.kaleidoscope.cookery.command.CraftGuideCommand;
import net.kaleidoscope.cookery.command.IntegrationsCommand;
import net.kaleidoscope.cookery.command.RecipeCommand;
import net.kaleidoscope.lib.plugin.SourceDataBootstrap;

/**
 * Paper PluginBootstrap registering the version-adapted tool enchantments datapack
 * and the /kcrecipe (/kcfood) command via Paper LifecycleEvents.
 */
public final class KitchenBootstrap implements PluginBootstrap {
    @Override
    public void bootstrap(BootstrapContext context) {
        SourceDataBootstrap.register(context, "kaleido-kitchen-tool-enchantments.zip", "tool_enchantments");
        context.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            event.registrar().register(
                    "kcrecipe",
                    "打开食谱菜单，带 edit 参数进入编辑模式，带 craft 参数打开合成图鉴",
                    List.of("kcfood"),
                    new RecipeCommand()
            );
            event.registrar().register(
                    "kcguide",
                    "打开森罗工作台合成图鉴",
                    List.of("kguide", "kccraft"),
                    new CraftGuideCommand()
            );
            event.registrar().register("kc", "检查当前已加载的附属联动", List.of(), new IntegrationsCommand());
        });
    }
}
