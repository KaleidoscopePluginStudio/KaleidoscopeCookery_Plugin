package net.kaleidoscope.cookery.command;

import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import net.kaleidoscope.lib.lang.LibLang;
import org.bukkit.command.CommandSender;

public final class KitchenAdminCommand implements BasicCommand {
    private final IntegrationsCommand integrations = new IntegrationsCommand();

    @Override
    public boolean canUse(CommandSender sender) {
        return integrations.canUse(sender) || EffectCommand.canUse(sender);
    }

    @Override
    public Collection<String> suggest(CommandSourceStack source, String[] args) {
        var sender = source.getSender();
        if (args.length > 1) {
            return args[0].equalsIgnoreCase("effect") && EffectCommand.canUse(sender)
                    ? EffectCommand.suggest(sender, args) : List.of();
        }
        var choices = new ArrayList<>(integrations.suggest(source, args));
        if (EffectCommand.canUse(sender) && (args.length == 0 || "effect".startsWith(args[0].toLowerCase(Locale.ROOT)))) {
            choices.add("effect");
        }
        return choices;
    }

    @Override
    public void execute(CommandSourceStack source, String[] args) {
        var sender = source.getSender();
        if (args.length > 0 && args[0].equalsIgnoreCase("effect")) {
            if (EffectCommand.canUse(sender)) EffectCommand.execute(sender, args);
            else sender.sendMessage(LibLang.text(sender, "cmd.no_admin_perm"));
            return;
        }
        if (args.length > 0 && args[0].equalsIgnoreCase("integrations")) {
            if (integrations.canUse(sender)) integrations.execute(source, args);
            else sender.sendMessage(LibLang.text(sender, "cmd.no_admin_perm"));
            return;
        }
        if (integrations.canUse(sender)) sender.sendMessage("/kc integrations");
        if (EffectCommand.canUse(sender)) sender.sendMessage(LibLang.text(sender, "cmd.effect_usage"));
    }
}
