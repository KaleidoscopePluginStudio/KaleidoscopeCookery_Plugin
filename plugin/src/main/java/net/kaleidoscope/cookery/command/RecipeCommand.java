package net.kaleidoscope.cookery.command;

import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import net.kaleidoscope.cookery.item.ItemKeys;
import net.kaleidoscope.cookery.ui.RecipeMenus;
import net.kaleidoscope.lib.recipe.CraftCatalog;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

// 食谱菜单入口指令 浏览权限默认关闭 由管理员按需下放
public final class RecipeCommand implements BasicCommand {
    public static final String PERMISSION_BROWSE = "kaleidoscopecookery.recipe.browse";
    public static final String PERMISSION_EDIT = "kaleidoscopecookery.recipe.edit";

    private static final String SUB_EDIT = "edit";
    private static final String SUB_CRAFT = "craft";

    @Override
    public void execute(CommandSourceStack source, String[] args) {
        CommandSender sender = source.getSender();
        if (!(sender instanceof Player player)) {
            sender.sendMessage("该指令只能由玩家执行");
            return;
        }
        if (args.length > 0 && SUB_CRAFT.equalsIgnoreCase(args[0])) {
            if (!player.hasPermission(PERMISSION_BROWSE)) {
                player.sendMessage("你没有权限使用该指令 缺少 " + PERMISSION_BROWSE);
                return;
            }
            if (args.length == 1 || args[1].isBlank()) {
                CraftCatalog.openAddonCatalog(player, ItemKeys.NAMESPACE, null);
                return;
            }
            String addonId = CraftCatalog.resolveAddonId(player, args[1]);
            if (addonId == null) {
                List<String> available = CraftCatalog.catalogSuggestions(player, "");
                String hint = available.isEmpty() ? "" : "（可用模块：" + String.join(", ", available) + "）";
                player.sendMessage("未找到可浏览的模块：" + args[1] + hint);
                return;
            }
            CraftCatalog.openAddonCatalog(player, addonId, null);
            return;
        }
        boolean edit = args.length > 0 && SUB_EDIT.equalsIgnoreCase(args[0]);
        String permission = edit ? PERMISSION_EDIT : PERMISSION_BROWSE;
        if (!player.hasPermission(permission)) {
            player.sendMessage("你没有权限使用该指令 缺少 " + permission);
            return;
        }
        // 指令本身就跑在该玩家所属的 region 线程上 直接开容器即可
        RecipeMenus.openHome(player, edit);
    }

    @Override
    public Collection<String> suggest(CommandSourceStack source, String[] args) {
        CommandSender sender = source.getSender();
        if (args.length <= 1) {
            String prefix = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>(2);
            if (sender.hasPermission(PERMISSION_BROWSE) && SUB_CRAFT.startsWith(prefix)) {
                out.add(SUB_CRAFT);
            }
            if (sender.hasPermission(PERMISSION_EDIT) && SUB_EDIT.startsWith(prefix)) {
                out.add(SUB_EDIT);
            }
            return out;
        }
        if (args.length == 2 && SUB_CRAFT.equalsIgnoreCase(args[0])
                && sender instanceof Player player && player.hasPermission(PERMISSION_BROWSE)) {
            return CraftCatalog.catalogSuggestions(player, args[1]);
        }
        return List.of();
    }
}
