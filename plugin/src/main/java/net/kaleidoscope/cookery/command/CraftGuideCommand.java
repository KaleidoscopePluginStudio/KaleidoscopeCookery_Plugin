package net.kaleidoscope.cookery.command;

import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import java.util.Collection;
import java.util.List;
import net.kaleidoscope.lib.recipe.CraftCatalog;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

// 森罗全系列工作台合成图鉴入口命令，权限按玩家可见森罗模块动态校验
public final class CraftGuideCommand implements BasicCommand {
    @Override
    public void execute(CommandSourceStack source, String[] args) {
        CommandSender sender = source.getSender();
        if (!(sender instanceof Player player)) {
            sender.sendMessage("该指令只能由玩家执行");
            return;
        }
        if (!CraftCatalog.canOpenAnyCatalog(player)) {
            player.sendMessage("你没有权限打开合成图鉴");
            return;
        }
        if (args.length == 0 || args[0].isBlank()) {
            CraftCatalog.openCatalogHome(player, null);
            return;
        }
        String addonId = CraftCatalog.resolveAddonId(player, args[0]);
        if (addonId == null) {
            List<String> available = CraftCatalog.catalogSuggestions(player, "");
            String hint = available.isEmpty() ? "" : "（可用模块：" + String.join(", ", available) + "）";
            player.sendMessage("未找到可浏览的模块：" + args[0] + hint);
            return;
        }
        CraftCatalog.openAddonCatalog(player, addonId, null);
    }

    @Override
    public Collection<String> suggest(CommandSourceStack source, String[] args) {
        if (args.length > 1 || !(source.getSender() instanceof Player player)
                || !CraftCatalog.canOpenAnyCatalog(player)) {
            return List.of();
        }
        return CraftCatalog.catalogSuggestions(player, args.length == 0 ? "" : args[0]);
    }
}
