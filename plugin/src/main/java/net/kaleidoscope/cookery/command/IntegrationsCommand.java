package net.kaleidoscope.cookery.command;

import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.kaleidoscope.cookery.recipe.FoodRecipeRegistry;
import net.kaleidoscope.lib.block.CropRegistry;
import net.kaleidoscope.lib.plugin.AddonPlugin;
import net.kaleidoscope.lib.plugin.IntegrationStatus;
import net.kaleidoscope.lib.plugin.KaleidoscopeLibVersion;
import net.kaleidoscope.lib.recipe.RecipeHub;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.Plugin;

/** Read-only: no CE reload, world lookup or item construction. */
public final class IntegrationsCommand implements BasicCommand {
    private static final String PERMISSION = "kaleidoscopecookery.admin.integrations";
    @Override public boolean canUse(CommandSender sender) { return sender.hasPermission(PERMISSION); }
    @Override public Collection<String> suggest(CommandSourceStack source, String[] args) {
        if (!canUse(source.getSender()) || args.length > 1) return List.of();
        return args.length == 0 || "integrations".startsWith(args[0].toLowerCase(Locale.ROOT))
                ? List.of("integrations") : List.of();
    }
    @Override public void execute(CommandSourceStack source, String[] args) {
        var sender = source.getSender();
        if (!canUse(sender)) return;
        if (args.length != 1 || !args[0].equalsIgnoreCase("integrations")) {
            sender.sendMessage("用法：/kc integrations");
            return;
        }
        if (CraftEngine.instance().isReloading()) {
            sender.sendMessage("CraftEngine 正在重载，请稍后再查询。");
            return;
        }
        var core = KaleidoscopeCookeryPlugin.instance();
        var plugins = Arrays.stream(core.getServer().getPluginManager().getPlugins())
                .filter(p -> p == core || p instanceof AddonPlugin).sorted(Comparator.comparing(Plugin::getName)).toList();
        sender.sendMessage("森罗物语 · 附属联动 | API " + KaleidoscopeLibVersion.API_LEVEL);
        var details = new ArrayList<String>();
        for (Plugin owner : plugins) {
            if (!owner.isEnabled()) {
                sender.sendMessage(owner.getName() + " · 未启用");
                continue;
            }
            var fields = new ArrayList<String>();
            String crops = CropRegistry.status(owner, sender);
            if (!crops.isEmpty()) fields.add(crops);
            if (owner instanceof AddonPlugin addon) {
                fields.add("图鉴站点 " + RecipeHub.stationIds(addon.namespace()).size());
                if (addon.recipes() != null) {
                    var status = addon.recipes().status();
                    fields.add("设备配方 " + status.active() + "，未激活 " + status.inactive().size());
                    status.inactive().forEach((id, missing) -> details.add(id + " 缺少 " + String.join(", ", missing)));
                    status.missing().forEach(id -> details.add("未解析：" + id));
                }
            }
            long providers = net.kaleidoscope.lib.world.TreasureTargetRegistry.instance().providerCount(owner);
            if (providers > 0) fields.add("寻宝来源 " + providers);
            fields.addAll(IntegrationStatus.snapshot(owner, sender));
            sender.sendMessage(owner.getName() + " · 已启用 · " + String.join(" · ", fields));
        }
        for (var row : FoodRecipeRegistry.instance().missingIngredients()) {
            details.add(row.recipeId() + " 缺少 " + String.join(", ", row.missing()));
        }
        sender.sendMessage("烹饪与设备配方缺失项：" + details.size() + "（未安装的可选食材不会阻止其他配方加载）");
        details.stream().sorted().limit(12).forEach(line -> sender.sendMessage("  " + line));
        if (details.size() > 12) sender.sendMessage("另有 " + (details.size() - 12) + " 项未列出。");
    }
}
