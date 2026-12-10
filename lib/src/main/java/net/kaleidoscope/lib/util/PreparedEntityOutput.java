package net.kaleidoscope.lib.util;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.kaleidoscope.lib.plugin.AddonPlugin;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Item;
import org.bukkit.inventory.ItemStack;

/**
 * Prepares world item drops before a single authoritative source commit, rolling back on failure.
 */
public final class PreparedEntityOutput {
    public record Output(Location location, ItemStack item, Consumer<Item> initialize) {
        public Output {
            location = Objects.requireNonNull(location).clone();
            if (item == null || item.isEmpty()) {
                throw new IllegalArgumentException("Missing world output");
            }
            item = item.clone();
            Objects.requireNonNull(initialize);
        }
    }

    private PreparedEntityOutput() { }

    public static boolean give(Location location, ItemStack expected, AddonPlugin plugin,
                               Consumer<Item> initialize, BooleanSupplier sourceValid, BooleanSupplier commit) {
        return giveAll(List.of(new Output(location, expected, initialize)), plugin, sourceValid, commit);
    }

    public static boolean giveAll(List<Output> outputs, AddonPlugin plugin,
                                  BooleanSupplier sourceValid, BooleanSupplier commit) {
        if (outputs.isEmpty()) {
            throw new IllegalArgumentException("Missing world outputs");
        }
        List<Output> prepared = outputs.stream()
                .map(output -> new Output(output.location(), output.item(), output.initialize()))
                .toList();
        long activation = plugin.activation();
        long generation = plugin.contentGeneration();
        BooleanSupplier active = () -> plugin.isEnabled()
                && plugin.activation() == activation
                && plugin.contentGeneration() == generation
                && !CraftEngine.instance().isReloading();
        List<Item> offered = new ArrayList<>();
        boolean done = false;
        try {
            if (!active.getAsBoolean()
                    || prepared.stream().anyMatch(output -> !known(output.location()))
                    || !sourceValid.getAsBoolean()
                    || !active.getAsBoolean()) {
                return false;
            }
            for (Output output : prepared) {
                if (!active.getAsBoolean() || !known(output.location())) {
                    return false;
                }
                int index = offered.size();
                Item dropped = output.location().getWorld().dropItem(output.location(), output.item(), item -> {
                    offered.add(item);
                    output.initialize().accept(item);
                });
                if (!active.getAsBoolean() || offered.size() != index + 1
                        || offered.get(index) != dropped || !matches(dropped, output.item())) {
                    return false;
                }
            }
            if (!active.getAsBoolean() || !valid(offered, prepared)
                    || !sourceValid.getAsBoolean() || !active.getAsBoolean() || !valid(offered, prepared)) {
                return false;
            }
            done = commit.getAsBoolean();
            return done;
        } finally {
            if (!done) {
                for (Item item : offered) {
                    OwnedEntityCleanup.discard(item, plugin.getLogger());
                }
            }
        }
    }

    private static boolean known(Location location) {
        return location.getWorld() != null
                && location.getWorld().isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4)
                && Bukkit.isOwnedByCurrentRegion(location);
    }

    private static boolean valid(List<Item> offered, List<Output> expected) {
        if (offered.size() != expected.size()) {
            return false;
        }
        for (int index = 0; index < offered.size(); index++) {
            if (!known(expected.get(index).location()) || !matches(offered.get(index), expected.get(index).item())) {
                return false;
            }
        }
        return true;
    }

    public static boolean matches(Item entity, ItemStack expected) {
        return entity != null
                && Bukkit.isOwnedByCurrentRegion(entity)
                && entity.isValid()
                && entity.getItemStack().equals(expected);
    }
}
