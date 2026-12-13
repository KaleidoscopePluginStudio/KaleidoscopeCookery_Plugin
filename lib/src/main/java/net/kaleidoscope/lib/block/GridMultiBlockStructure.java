package net.kaleidoscope.lib.block;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.api.event.CustomBlockBreakEvent;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.plugin.Plugin;

/**
 * Shared horizontal multi-block structure helper (such as 2x2 tables) with atomic break permission
 * snapshot verification, Folia-safe cross-region revalidation, and CustomBlockBreakEvent protection.
 */
public final class GridMultiBlockStructure {
    public static final List<String> TABLE_2X2_PARTS = List.of("right_bottom", "left_bottom", "right_top", "left_top");

    private record Anchor(UUID world, int x, int y, int z) { }

    private final List<String> parts;
    private final BiFunction<String, String, int[]> offsetResolver;
    private final Predicate<ImmutableBlockState> memberPredicate;
    private final Consumer<BlockEntity> remoteValidator;
    private final ThreadLocal<Set<Anchor>> placing = ThreadLocal.withInitial(HashSet::new);
    private final ThreadLocal<Set<Anchor>> removing = ThreadLocal.withInitial(HashSet::new);

    public GridMultiBlockStructure(List<String> parts,
                                   BiFunction<String, String, int[]> offsetResolver,
                                   Predicate<ImmutableBlockState> memberPredicate,
                                   Consumer<BlockEntity> remoteValidator) {
        this.parts = List.copyOf(Objects.requireNonNull(parts, "parts"));
        this.offsetResolver = Objects.requireNonNull(offsetResolver, "offsetResolver");
        this.memberPredicate = Objects.requireNonNull(memberPredicate, "memberPredicate");
        this.remoteValidator = Objects.requireNonNull(remoteValidator, "remoteValidator");
    }

    public static <B, C extends BlockEntityController> GridMultiBlockStructure table2x2(
            Class<B> behaviorClass,
            Class<C> controllerClass,
            Consumer<C> validateAction) {
        Objects.requireNonNull(behaviorClass, "behaviorClass");
        Objects.requireNonNull(controllerClass, "controllerClass");
        Objects.requireNonNull(validateAction, "validateAction");
        return new GridMultiBlockStructure(
                TABLE_2X2_PARTS,
                GridMultiBlockStructure::offset2x2,
                state -> state != null && state.behavior().getFirst(behaviorClass) != null,
                entity -> {
                    C controller = entity.controller.get(controllerClass, 0);
                    if (controller != null) {
                        validateAction.accept(controller);
                    }
                }
        );
    }

    public static int[] offset2x2(String facing, String part) {
        int[] forward = switch (facing) {
            case "north" -> new int[] {0, -1};
            case "south" -> new int[] {0, 1};
            case "east" -> new int[] {1, 0};
            case "west" -> new int[] {-1, 0};
            default -> throw new IllegalArgumentException("Invalid table facing: " + facing);
        };
        int leftX = forward[1];
        int leftZ = -forward[0];
        return switch (part) {
            case "right_bottom" -> new int[] {0, 0};
            case "left_bottom" -> new int[] {leftX, leftZ};
            case "right_top" -> forward;
            case "left_top" -> new int[] {forward[0] + leftX, forward[1] + leftZ};
            default -> throw new IllegalArgumentException("Invalid table part: " + part);
        };
    }

    public List<String> parts() {
        return this.parts;
    }

    public boolean isMember(ImmutableBlockState state) {
        return this.memberPredicate.test(state);
    }

    public static String facing(ImmutableBlockState state) {
        return state.get(state.<Direction>getProperty("facing")).name().toLowerCase(Locale.ROOT);
    }

    public Location part(Location anchor, ImmutableBlockState state, String part) {
        int[] offset = this.offsetResolver.apply(facing(state), part);
        return anchor.clone().add(offset[0], 0, offset[1]);
    }

    public Location anchor(Location location, ImmutableBlockState state) {
        int[] offset = this.offsetResolver.apply(facing(state), state.get(state.<String>getProperty("part")));
        return location.clone().add(-offset[0], 0, -offset[1]);
    }

    private static Anchor key(Location anchor) {
        return new Anchor(anchor.getWorld().getUID(), anchor.getBlockX(), anchor.getBlockY(), anchor.getBlockZ());
    }

    public AutoCloseable placement(Location anchor) {
        Anchor key = key(anchor);
        if (!this.placing.get().add(key)) {
            throw new IllegalStateException("Nested multi-block placement");
        }
        return () -> {
            Set<Anchor> active = this.placing.get();
            active.remove(key);
            if (active.isEmpty()) {
                this.placing.remove();
            }
        };
    }

    public boolean placing(Location location, ImmutableBlockState state) {
        return this.placing.get().contains(key(anchor(location, state)));
    }

    public static boolean known(Location location) {
        return location.getBlockY() >= location.getWorld().getMinHeight()
                && location.getBlockY() < location.getWorld().getMaxHeight()
                && location.getWorld().isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4)
                && Bukkit.isOwnedByCurrentRegion(location)
                && BukkitAdaptor.adapt(location.getWorld()).storageWorld()
                        .getChunkAtIfLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4) != null;
    }

    public boolean matches(ImmutableBlockState base, ImmutableBlockState candidate, String part) {
        return isMember(candidate)
                && base.owner() == candidate.owner()
                && base.get(base.<Direction>getProperty("facing")) == candidate.get(candidate.<Direction>getProperty("facing"))
                && part.equals(candidate.get(candidate.<String>getProperty("part")));
    }

    /**
     * Atomically verifies break permission across all member parts and re-validates that neither
     * the actor's location nor any part's block state changed during AntiGrief checks.
     */
    public boolean canBreak(Player actor, Location removed, ImmutableBlockState state) {
        if (actor == null || removed == null || state == null
                || !Bukkit.isOwnedByCurrentRegion(actor)
                || actor.getWorld() != removed.getWorld()) {
            return false;
        }
        Location actorBefore = actor.getLocation();
        Location anchor = anchor(removed, state);
        Map<Location, ImmutableBlockState> checked = new HashMap<>(this.parts.size());
        for (String part : this.parts) {
            if (!Bukkit.isOwnedByCurrentRegion(actor) || !actorBefore.equals(actor.getLocation())) {
                return false;
            }
            Location target = part(anchor, state, part);
            if (!known(target)) {
                return false;
            }
            ImmutableBlockState live = CraftEngineBlocks.getCustomBlockState(target.getBlock());
            if (matches(state, live, part)
                    && !BukkitCraftEngine.instance().antiGriefProvider().test(actor, Flag.BREAK, target)) {
                return false;
            }
            checked.put(target, live);
        }
        if (!Bukkit.isOwnedByCurrentRegion(actor) || !actorBefore.equals(actor.getLocation())) {
            return false;
        }
        for (Map.Entry<Location, ImmutableBlockState> entry : checked.entrySet()) {
            Location target = entry.getKey();
            if (!known(target) || CraftEngineBlocks.getCustomBlockState(target.getBlock()) != entry.getValue()) {
                return false;
            }
        }
        return true;
    }

    public void removeOthers(Location removed, ImmutableBlockState state, Plugin plugin) {
        if (placing(removed, state)) {
            return;
        }
        Location anchor = anchor(removed, state);
        Anchor key = key(anchor);
        if (!this.removing.get().add(key)) {
            return;
        }
        try {
            for (String part : this.parts) {
                Location target = part(anchor, state, part);
                if (target.equals(removed)) {
                    continue;
                }
                if (known(target)) {
                    if (matches(state, CraftEngineBlocks.getCustomBlockState(target.getBlock()), part)) {
                        CraftEngineBlocks.remove(target.getBlock(), null, false, false, false);
                    }
                } else if (plugin.isEnabled()
                        && target.getWorld().isChunkLoaded(target.getBlockX() >> 4, target.getBlockZ() >> 4)) {
                    // Revalidate live structure on its owner region; never blindly delete across regions.
                    Bukkit.getRegionScheduler().execute(plugin, target, () -> {
                        if (!known(target)) {
                            return;
                        }
                        BlockEntity entity = BukkitAdaptor.adapt(target.getWorld()).storageWorld()
                                .getBlockEntityAtIfLoaded(new BlockPos(
                                        target.getBlockX(), target.getBlockY(), target.getBlockZ()));
                        if (entity != null) {
                            this.remoteValidator.accept(entity);
                        }
                    });
                }
            }
        } finally {
            Set<Anchor> active = this.removing.get();
            active.remove(key);
            if (active.isEmpty()) {
                this.removing.remove();
            }
        }
    }

    /**
     * Creates a Bukkit listener enforcing atomic multi-block break permission checks on both
     * {@link CustomBlockBreakEvent} and {@link BlockBreakEvent}.
     */
    public Listener createBreakListener() {
        return new Listener() {
            @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
            public void onCustomBreak(CustomBlockBreakEvent event) {
                ImmutableBlockState state = event.blockState();
                if (isMember(state) && !canBreak(event.getPlayer(), event.location(), state)) {
                    event.setCancelled(true);
                }
            }

            @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
            public void onVanillaBreak(BlockBreakEvent event) {
                ImmutableBlockState state = CraftEngineBlocks.getCustomBlockState(event.getBlock());
                if (isMember(state) && !canBreak(event.getPlayer(), event.getBlock().getLocation(), state)) {
                    event.setCancelled(true);
                }
            }
        };
    }
}
