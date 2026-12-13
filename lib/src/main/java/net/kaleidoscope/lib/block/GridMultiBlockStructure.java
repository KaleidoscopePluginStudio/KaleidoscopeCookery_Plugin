package net.kaleidoscope.lib.block;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.api.event.CustomBlockBreakEvent;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.entity.BlockEntity;
import net.momirealms.craftengine.core.block.entity.BlockEntityController;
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

    private final List<String> parts;
    private final BiFunction<String, String, int[]> offsetResolver;
    private final Predicate<ImmutableBlockState> memberPredicate;
    private final Consumer<BlockEntity> remoteValidator;
    private final StructureEdits placing = new StructureEdits();
    private final StructureEdits removing = new StructureEdits();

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
        return StructureNeighbors.facing(state).name().toLowerCase(Locale.ROOT);
    }

    public Location part(Location anchor, ImmutableBlockState state, String part) {
        int[] offset = this.offsetResolver.apply(facing(state), part);
        return anchor.clone().add(offset[0], 0, offset[1]);
    }

    public Location anchor(Location location, ImmutableBlockState state) {
        int[] offset = this.offsetResolver.apply(facing(state), state.get(state.<String>getProperty("part")));
        return location.clone().add(-offset[0], 0, -offset[1]);
    }

    public AutoCloseable placement(Location anchor) {
        return this.placing.enter(anchor);
    }

    public boolean placing(Location location, ImmutableBlockState state) {
        return this.placing.contains(anchor(location, state));
    }

    public static boolean known(Location location) {
        return BlockControllers.stored(location);
    }

    public ImmutableBlockState base(ImmutableBlockState state) {
        return state.with(state.<String>getProperty("part"), parts.getFirst());
    }

    public List<StructurePlacement.Cell> cells(Location anchor, ImmutableBlockState state) {
        return parts.stream().map(part -> new StructurePlacement.Cell(part(anchor, state, part),
                state.with(state.<String>getProperty("part"), part))).toList();
    }

    public boolean matches(ImmutableBlockState base, ImmutableBlockState candidate, String part) {
        return isMember(candidate)
                && base.owner() == candidate.owner()
                && StructureNeighbors.facing(base) == StructureNeighbors.facing(candidate)
                && part.equals(candidate.get(candidate.<String>getProperty("part")));
    }

    /**
     * Atomically verifies break permission across all member parts and re-validates that neither
     * the actor's location nor any part's block state changed during AntiGrief checks.
     */
    public boolean canBreak(Player actor, Location removed, ImmutableBlockState state) {
        if (removed == null || state == null || !known(removed)) return false;
        Location anchor = anchor(removed, state);
        var targets = parts.stream().map(part -> part(anchor, state, part)).toList();
        return StructureAccess.canBreak(actor, targets, GridMultiBlockStructure::known,
                (index, live) -> matches(state, live, parts.get(index)));
    }

    public void removeOthers(Location removed, ImmutableBlockState state, Plugin plugin) {
        if (placing(removed, state)) {
            return;
        }
        Location anchor = anchor(removed, state);
        if (this.removing.contains(anchor)) return;
        try (var ignored = this.removing.enter(anchor)) {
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
                        if (!known(target) || !matches(state, CraftEngineBlocks.getCustomBlockState(target.getBlock()), part)) {
                            return;
                        }
                        BlockEntity entity = BukkitAdaptor.adapt(target.getWorld()).storageWorld()
                                .getBlockEntityAtIfLoaded(BlockControllers.pos(target), false);
                        if (entity != null && entity.isValid()) {
                            this.remoteValidator.accept(entity);
                        }
                    });
                }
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
