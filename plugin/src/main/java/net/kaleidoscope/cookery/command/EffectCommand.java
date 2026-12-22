package net.kaleidoscope.cookery.command;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;
import java.util.stream.Stream;
import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.kaleidoscope.lib.effect.EffectCategory;
import net.kaleidoscope.lib.effect.EffectClock;
import net.kaleidoscope.lib.effect.EffectService;
import net.kaleidoscope.lib.lang.LibLang;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** /kc effect operates only on registered custom effects, never arbitrary CE functions. */
final class EffectCommand {
    private EffectCommand() { }

    static boolean canUse(CommandSender sender) {
        return sender.hasPermission("kaleidoscopecookery.admin.effect");
    }

    static Collection<String> suggest(CommandSender sender, String[] args) {
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        String action = args[1].toLowerCase(Locale.ROOT);
        Stream<String> choices = switch (args.length) {
            case 2 -> Stream.of("list", "give", "clear");
            case 3 -> Bukkit.getOnlinePlayers().stream()
                    .filter(p -> !(sender instanceof Player viewer) || viewer.canSee(p)).map(Player::getName);
            case 4 -> action.equals("give") || action.equals("clear")
                    ? Stream.of(EffectCategory.values()).flatMap(c -> EffectService.instance().idsByCategory(c).stream())
                    : Stream.empty();
            case 5 -> action.equals("give") ? Stream.of("30", "60", "300") : Stream.empty();
            case 6 -> action.equals("give") ? Stream.of("1", "2", "3") : Stream.empty();
            default -> Stream.empty();
        };
        return choices.filter(s -> s.toLowerCase(Locale.ROOT).startsWith(prefix)).sorted().toList();
    }

    static void execute(CommandSender sender, String[] args) {
        String action = args.length < 2 ? "" : args[1].toLowerCase(Locale.ROOT);
        boolean valid = switch (action) {
            case "list" -> args.length == 3;
            case "clear" -> args.length == 3 || args.length == 4;
            case "give" -> args.length == 6;
            default -> false;
        };
        if (!valid) {
            sender.sendMessage(LibLang.text(sender, "cmd.effect_usage"));
            return;
        }
        Player target = Bukkit.getPlayerExact(args[2]);
        if (target == null || sender instanceof Player player && !player.canSee(target)) {
            sender.sendMessage(LibLang.text(sender, "cmd.player_offline"));
            return;
        }
        String id = args.length >= 4 ? args[3].toLowerCase(Locale.ROOT) : null;
        int seconds = args.length == 6 ? parse(args[4]) : 0;
        int level = args.length == 6 ? parse(args[5]) : 0;
        if (action.equals("give") && (seconds < 1 || seconds > 1_000_000 || level < 1 || level > 256)) {
            sender.sendMessage(LibLang.text(sender, "cmd.effect_range"));
            return;
        }
        String offlineMessage = LibLang.text(sender, "cmd.player_offline");
        Runnable offline = () -> sender.sendMessage(offlineMessage);
        Runnable task = () -> {
            if (!target.isOnline()) offline.run();
            else run(sender, target, action, id, seconds, level);
        };
        if (Bukkit.isOwnedByCurrentRegion(target)) task.run();
        else if (!SafeScheduler.runEntity(KaleidoscopeCookeryPlugin.instance(), target, task, offline)) offline.run();
    }

    private static int parse(String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private static void run(CommandSender sender, Player target, String action, String id, int seconds, int level) {
        var service = EffectService.instance();
        String name = target.getName();
        if (id != null && (service.definition(id) == null || !service.isRegistered(id))) {
            sender.sendMessage(LibLang.text(sender, "cmd.effect_unknown", id));
            return;
        }
        switch (action) {
            case "list" -> {
                var active = new TreeMap<>(service.activeDurations(target));
                sender.sendMessage(LibLang.text(sender, "cmd.effect_list", name, active.size()));
                active.forEach((key, ticks) -> sender.sendMessage(LibLang.text(sender, "cmd.effect_row",
                        key, service.amplifier(target, key) + 1, (ticks + 19L) / 20)));
            }
            case "clear" -> {
                boolean removed;
                if (id == null) {
                    removed = service.clearByCommand(target);
                } else {
                    removed = service.activeDurations(target).containsKey(id);
                    if (removed) service.remove(target, id);
                }
                if (removed) service.refreshHud(target);
                sender.sendMessage(LibLang.text(sender, !removed ? "cmd.effect_absent"
                        : id == null ? "cmd.effect_clear_all" : "cmd.effect_clear", name, id == null ? "" : id));
            }
            case "give" -> {
                boolean applied;
                try {
                    applied = service.applyRegistered(target, id, seconds * 20, level - 1);
                } catch (EffectClock.LayerLimitException limit) {
                    // EffectClock rejects more than 128 active and hidden layers.
                    applied = false;
                }
                sender.sendMessage(LibLang.text(sender, applied ? "cmd.effect_give" : "cmd.effect_rejected", name, id));
            }
        }
    }
}
