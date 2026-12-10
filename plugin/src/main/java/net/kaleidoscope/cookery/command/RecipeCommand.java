package net.kaleidoscope.cookery.command;

import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import net.kaleidoscope.cookery.ui.RecipeMenus;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

// 食谱菜单入口指令 浏览权限默认关闭 由管理员按需下放
public final class RecipeCommand implements BasicCommand {
    public static final String PERMISSION_BROWSE = "kaleidoscopecookery.recipe.browse";
    public static final String PERMISSION_EDIT = "kaleidoscopecookery.recipe.edit";

    private static final String SUB_EDIT = "edit";

    @Override
    public void execute(CommandSourceStack source, String[] args) {
        CommandSender sender = source.getSender();
        if (!(sender instanceof Player player)) {
            sender.sendMessage("该指令只能由玩家执行");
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
        if (args.length > 1 || !sender.hasPermission(PERMISSION_EDIT)) {
            return List.of();
        }
        if (args.length == 0 || SUB_EDIT.startsWith(args[0].toLowerCase(Locale.ROOT))) {
            return List.of(SUB_EDIT);
        }
        return List.of();
    }
}
