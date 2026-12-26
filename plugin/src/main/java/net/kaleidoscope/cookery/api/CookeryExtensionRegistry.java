package net.kaleidoscope.cookery.api;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import net.kaleidoscope.cookery.block.entity.ChoppingBoardController;
import net.kaleidoscope.cookery.block.entity.PotController;
import net.kaleidoscope.cookery.block.entity.PotStage;
import net.kaleidoscope.cookery.block.entity.StockpotController;
import net.kaleidoscope.cookery.recipe.ChoppingBoardRecipe;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.InteractionResult;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.Vec3d;
import net.momirealms.craftengine.core.world.World;
import net.momirealms.craftengine.core.world.context.UseOnContext;
import net.momirealms.craftengine.libraries.nbt.CompoundTag;
import org.bukkit.Material;
import org.bukkit.plugin.Plugin;

/**
 * Typed public SPI allowing companion addons to extend Pot, Stockpot, ChoppingBoard,
 * FoodRecipeRegistry, SoilSeed placement, and Teapot cadence without ByteBuddy hooking.
 */
public final class CookeryExtensionRegistry {
    public enum TransferKind {
        ADD,
        LOAD,
        EXTRACT
    }

    public interface PotExtension {
        default void onCreated(PotController controller) { }

        default void onLoad(PotController controller) { }

        default void onUnload(PotController controller) { }

        default void onRemove(PotController controller) { }

        default void onTick(PotController controller) { }

        default void loadCustomData(PotController controller, CompoundTag tag) { }

        default void saveCustomData(PotController controller, CompoundTag tag) { }

        default InteractionResult beforeRecipe(UseOnContext context, PotController controller, Player player,
                                               InteractionHand hand, Item item, boolean hasHeatSource) {
            return null;
        }

        default InteractionResult beforeAddIngredient(UseOnContext context, PotController controller, Player player,
                                                      InteractionHand hand, Item item, boolean hasHeatSource) {
            return null;
        }

        default InteractionResult beforeTakeIngredient(PotController controller, Player player, InteractionHand hand) {
            return null;
        }

        default InteractionResult onUseFallback(UseOnContext context, PotController controller, Player player,
                                                ImmutableBlockState state, boolean hasHeatSource) {
            return null;
        }

        default boolean guardIngredientTransfer(PotController controller, TransferKind kind) {
            return false;
        }

        default void beforeAddOil(PotController controller, Item oilItem) { }

        default void afterAddOil(PotController controller, Item oilItem) { }

        default void afterReset(PotController controller) { }

        default Item transformCookedResult(PotController controller, Item result, PotStage stage) {
            return result;
        }

        default Item transformServedItem(PotController controller, Item item) {
            return item;
        }
    }

    public interface StockpotExtension {
        default void onCreated(StockpotController controller) { }

        default void onLoad(StockpotController controller) { }

        default void onUnload(StockpotController controller) { }

        default void onRemove(StockpotController controller) { }

        default void onTick(StockpotController controller) { }

        default void loadCustomData(StockpotController controller, CompoundTag tag) { }

        default void saveCustomData(StockpotController controller, CompoundTag tag) { }

        default InteractionResult beforeRecipe(StockpotController controller, Player player,
                                               InteractionHand hand, Item item) {
            return null;
        }

        default InteractionResult beforeIngredient(StockpotController controller, Player player,
                                                   InteractionHand hand, Item item) {
            return null;
        }

        default boolean guardIngredientTransfer(StockpotController controller, TransferKind kind) {
            return false;
        }

        default void afterReset(StockpotController controller) { }

        default Item transformCookedResult(StockpotController controller, Item result) {
            return result;
        }

        default Item transformServedItem(StockpotController controller, Item item) {
            return item;
        }
    }

    public interface ChoppingExtension {
        default Key resolveChopSound(World world, Vec3d pos, Key defaultSound, float pitch) {
            return defaultSound;
        }

        default ChoppingBoardRecipe transformRecipe(ChoppingBoardRecipe recipe) {
            return recipe;
        }

        default Runnable beforeChop(ChoppingBoardController controller) {
            return null;
        }
    }

    private record AliasEntry(Plugin owner, Key alias, Key canonical) { }

    private record PotEntry(Plugin owner, PotExtension extension) { }

    private record StockpotEntry(Plugin owner, StockpotExtension extension) { }

    private record ChoppingEntry(Plugin owner, ChoppingExtension extension) { }

    private record SoilOverrideEntry(Plugin owner, Key seedItem, Set<Material> soils, Key alternateBlock) { }

    private record TeapotPrefixEntry(Plugin owner, String prefix) { }

    private static final CookeryExtensionRegistry INSTANCE = new CookeryExtensionRegistry();

    private final CopyOnWriteArrayList<AliasEntry> aliases = new CopyOnWriteArrayList<>();
    private volatile Map<Key, Key> aliasCache = Map.of();
    private final CopyOnWriteArrayList<PotEntry> potExtensions = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<StockpotEntry> stockpotExtensions = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<ChoppingEntry> choppingExtensions = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<SoilOverrideEntry> soilOverrides = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<TeapotPrefixEntry> teapotPrefixes = new CopyOnWriteArrayList<>();

    private CookeryExtensionRegistry() { }

    public static CookeryExtensionRegistry instance() {
        return INSTANCE;
    }

    public void registerIngredientAlias(Plugin owner, Key alias, Key canonical) {
        Objects.requireNonNull(alias, "alias");
        Objects.requireNonNull(canonical, "canonical");
        this.aliases.add(new AliasEntry(owner, alias, canonical));
        rebuildAliasCache();
    }

    public void registerPotExtension(Plugin owner, PotExtension extension) {
        Objects.requireNonNull(extension, "extension");
        this.potExtensions.add(new PotEntry(owner, extension));
    }

    public void registerStockpotExtension(Plugin owner, StockpotExtension extension) {
        Objects.requireNonNull(extension, "extension");
        this.stockpotExtensions.add(new StockpotEntry(owner, extension));
    }

    public void registerChoppingExtension(Plugin owner, ChoppingExtension extension) {
        Objects.requireNonNull(extension, "extension");
        this.choppingExtensions.add(new ChoppingEntry(owner, extension));
    }

    public void registerSoilSeedOverride(Plugin owner, Key seedItem, Set<Material> soils, Key alternateBlock) {
        Objects.requireNonNull(seedItem, "seedItem");
        Objects.requireNonNull(soils, "soils");
        Objects.requireNonNull(alternateBlock, "alternateBlock");
        this.soilOverrides.add(new SoilOverrideEntry(owner, seedItem, Set.copyOf(soils), alternateBlock));
    }

    public void registerTeapotCadencePrefix(Plugin owner, String prefix) {
        Objects.requireNonNull(prefix, "prefix");
        this.teapotPrefixes.add(new TeapotPrefixEntry(owner, prefix));
    }

    public void unregisterAll(Plugin owner) {
        if (owner == null) {
            return;
        }
        boolean aliasChanged = this.aliases.removeIf(entry -> entry.owner() == owner);
        if (aliasChanged) {
            rebuildAliasCache();
        }
        this.potExtensions.removeIf(entry -> entry.owner() == owner);
        this.stockpotExtensions.removeIf(entry -> entry.owner() == owner);
        this.choppingExtensions.removeIf(entry -> entry.owner() == owner);
        this.soilOverrides.removeIf(entry -> entry.owner() == owner);
        this.teapotPrefixes.removeIf(entry -> entry.owner() == owner);
    }

    private void rebuildAliasCache() {
        Map<Key, Key> next = new HashMap<>();
        for (AliasEntry entry : this.aliases) {
            if (isActive(entry.owner())) {
                next.put(entry.alias(), entry.canonical());
            }
        }
        this.aliasCache = next.isEmpty() ? Map.of() : Map.copyOf(next);
    }

    private static boolean isActive(Plugin owner) {
        return owner == null || owner.isEnabled();
    }

    public Key normalizeIngredient(Key id) {
        Map<Key, Key> cache = this.aliasCache;
        if (id == null || cache.isEmpty()) {
            return id;
        }
        return cache.getOrDefault(id, id);
    }

    public List<Key> normalizeIngredients(List<Key> ids) {
        Map<Key, Key> cache = this.aliasCache;
        if (ids == null || ids.isEmpty() || cache.isEmpty()) {
            return ids;
        }
        List<Key> normalized = null;
        for (int index = 0; index < ids.size(); index++) {
            Key current = ids.get(index);
            Key mapped = current == null ? null : cache.get(current);
            if (mapped != null) {
                if (normalized == null) {
                    normalized = new ArrayList<>(ids);
                }
                normalized.set(index, mapped);
            }
        }
        return normalized == null ? ids : normalized;
    }

    public void firePotCreated(PotController controller) {
        for (PotEntry entry : this.potExtensions) {
            if (isActive(entry.owner())) {
                entry.extension().onCreated(controller);
            }
        }
    }

    public void firePotLoad(PotController controller) {
        for (PotEntry entry : this.potExtensions) {
            if (isActive(entry.owner())) {
                entry.extension().onLoad(controller);
            }
        }
    }

    public void firePotUnload(PotController controller) {
        for (PotEntry entry : this.potExtensions) {
            if (isActive(entry.owner())) {
                entry.extension().onUnload(controller);
            }
        }
    }

    public void firePotRemove(PotController controller) {
        for (PotEntry entry : this.potExtensions) {
            if (isActive(entry.owner())) {
                entry.extension().onRemove(controller);
            }
        }
    }

    public void firePotTick(PotController controller) {
        if (this.potExtensions.isEmpty()) {
            return;
        }
        for (PotEntry entry : this.potExtensions) {
            if (isActive(entry.owner())) {
                entry.extension().onTick(controller);
            }
        }
    }

    public void loadPotCustomData(PotController controller, CompoundTag tag) {
        if (this.potExtensions.isEmpty()) {
            return;
        }
        for (PotEntry entry : this.potExtensions) {
            if (isActive(entry.owner())) {
                entry.extension().loadCustomData(controller, tag);
            }
        }
    }

    public void savePotCustomData(PotController controller, CompoundTag tag) {
        if (this.potExtensions.isEmpty()) {
            return;
        }
        for (PotEntry entry : this.potExtensions) {
            if (isActive(entry.owner())) {
                entry.extension().saveCustomData(controller, tag);
            }
        }
    }

    public Item transformPotCookedResult(PotController controller, Item result, PotStage stage) {
        Item current = result;
        for (PotEntry entry : this.potExtensions) {
            if (isActive(entry.owner())) {
                current = entry.extension().transformCookedResult(controller, current, stage);
            }
        }
        return current == null ? Item.empty() : current;
    }

    public InteractionResult beforePotRecipe(UseOnContext context, PotController controller, Player player,
                                             InteractionHand hand, Item item, boolean hasHeatSource) {
        for (PotEntry entry : this.potExtensions) {
            if (!isActive(entry.owner())) {
                continue;
            }
            InteractionResult result = entry.extension().beforeRecipe(context, controller, player, hand, item, hasHeatSource);
            if (result != null) {
                return result;
            }
        }
        return null;
    }

    public InteractionResult beforePotAddIngredient(UseOnContext context, PotController controller, Player player,
                                                    InteractionHand hand, Item item, boolean hasHeatSource) {
        for (PotEntry entry : this.potExtensions) {
            if (!isActive(entry.owner())) {
                continue;
            }
            InteractionResult result = entry.extension().beforeAddIngredient(context, controller, player, hand, item, hasHeatSource);
            if (result != null) {
                return result;
            }
        }
        return null;
    }

    public InteractionResult beforePotTakeIngredient(PotController controller, Player player, InteractionHand hand) {
        for (PotEntry entry : this.potExtensions) {
            if (!isActive(entry.owner())) {
                continue;
            }
            InteractionResult result = entry.extension().beforeTakeIngredient(controller, player, hand);
            if (result != null) {
                return result;
            }
        }
        return null;
    }

    public InteractionResult onPotUseFallback(UseOnContext context, PotController controller, Player player,
                                              ImmutableBlockState state, boolean hasHeatSource) {
        for (PotEntry entry : this.potExtensions) {
            if (!isActive(entry.owner())) {
                continue;
            }
            InteractionResult result = entry.extension().onUseFallback(context, controller, player, state, hasHeatSource);
            if (result != null) {
                return result;
            }
        }
        return null;
    }

    public boolean isPotIngredientTransferGuarded(PotController controller, TransferKind kind) {
        for (PotEntry entry : this.potExtensions) {
            if (isActive(entry.owner()) && entry.extension().guardIngredientTransfer(controller, kind)) {
                return true;
            }
        }
        return false;
    }

    public void beforePotAddOil(PotController controller, Item oilItem) {
        for (PotEntry entry : this.potExtensions) {
            if (isActive(entry.owner())) {
                entry.extension().beforeAddOil(controller, oilItem);
            }
        }
    }

    public void afterPotAddOil(PotController controller, Item oilItem) {
        for (PotEntry entry : this.potExtensions) {
            if (isActive(entry.owner())) {
                entry.extension().afterAddOil(controller, oilItem);
            }
        }
    }

    public void afterPotReset(PotController controller) {
        for (PotEntry entry : this.potExtensions) {
            if (isActive(entry.owner())) {
                entry.extension().afterReset(controller);
            }
        }
    }

    public Item transformPotServedItem(PotController controller, Item item) {
        Item current = item;
        for (PotEntry entry : this.potExtensions) {
            if (isActive(entry.owner())) {
                current = entry.extension().transformServedItem(controller, current);
            }
        }
        return current;
    }

    public void fireStockpotCreated(StockpotController controller) {
        for (StockpotEntry entry : this.stockpotExtensions) {
            if (isActive(entry.owner())) {
                entry.extension().onCreated(controller);
            }
        }
    }

    public void fireStockpotLoad(StockpotController controller) {
        for (StockpotEntry entry : this.stockpotExtensions) {
            if (isActive(entry.owner())) {
                entry.extension().onLoad(controller);
            }
        }
    }

    public void fireStockpotUnload(StockpotController controller) {
        for (StockpotEntry entry : this.stockpotExtensions) {
            if (isActive(entry.owner())) {
                entry.extension().onUnload(controller);
            }
        }
    }

    public void fireStockpotRemove(StockpotController controller) {
        for (StockpotEntry entry : this.stockpotExtensions) {
            if (isActive(entry.owner())) {
                entry.extension().onRemove(controller);
            }
        }
    }

    public void fireStockpotTick(StockpotController controller) {
        if (this.stockpotExtensions.isEmpty()) {
            return;
        }
        for (StockpotEntry entry : this.stockpotExtensions) {
            if (isActive(entry.owner())) {
                entry.extension().onTick(controller);
            }
        }
    }

    public void loadStockpotCustomData(StockpotController controller, CompoundTag tag) {
        if (this.stockpotExtensions.isEmpty()) {
            return;
        }
        for (StockpotEntry entry : this.stockpotExtensions) {
            if (isActive(entry.owner())) {
                entry.extension().loadCustomData(controller, tag);
            }
        }
    }

    public void saveStockpotCustomData(StockpotController controller, CompoundTag tag) {
        if (this.stockpotExtensions.isEmpty()) {
            return;
        }
        for (StockpotEntry entry : this.stockpotExtensions) {
            if (isActive(entry.owner())) {
                entry.extension().saveCustomData(controller, tag);
            }
        }
    }

    public void afterStockpotReset(StockpotController controller) {
        for (StockpotEntry entry : this.stockpotExtensions) {
            if (isActive(entry.owner())) {
                entry.extension().afterReset(controller);
            }
        }
    }

    public Item transformStockpotCookedResult(StockpotController controller, Item result) {
        Item current = result;
        for (StockpotEntry entry : this.stockpotExtensions) {
            if (isActive(entry.owner())) {
                current = entry.extension().transformCookedResult(controller, current);
            }
        }
        return current == null ? Item.empty() : current;
    }

    public InteractionResult beforeStockpotRecipe(StockpotController controller, Player player,
                                                  InteractionHand hand, Item item) {
        for (StockpotEntry entry : this.stockpotExtensions) {
            if (!isActive(entry.owner())) {
                continue;
            }
            InteractionResult result = entry.extension().beforeRecipe(controller, player, hand, item);
            if (result != null) {
                return result;
            }
        }
        return null;
    }

    public InteractionResult beforeStockpotIngredient(StockpotController controller, Player player,
                                                      InteractionHand hand, Item item) {
        for (StockpotEntry entry : this.stockpotExtensions) {
            if (!isActive(entry.owner())) {
                continue;
            }
            InteractionResult result = entry.extension().beforeIngredient(controller, player, hand, item);
            if (result != null) {
                return result;
            }
        }
        return null;
    }

    public boolean isStockpotIngredientTransferGuarded(StockpotController controller, TransferKind kind) {
        for (StockpotEntry entry : this.stockpotExtensions) {
            if (isActive(entry.owner()) && entry.extension().guardIngredientTransfer(controller, kind)) {
                return true;
            }
        }
        return false;
    }

    public Item transformStockpotServedItem(StockpotController controller, Item item) {
        Item current = item;
        for (StockpotEntry entry : this.stockpotExtensions) {
            if (isActive(entry.owner())) {
                current = entry.extension().transformServedItem(controller, current);
            }
        }
        return current;
    }

    public Key resolveChopSound(World world, Vec3d pos, Key defaultSound, float pitch) {
        Key current = defaultSound;
        for (ChoppingEntry entry : this.choppingExtensions) {
            if (isActive(entry.owner())) {
                Key next = entry.extension().resolveChopSound(world, pos, current, pitch);
                if (next != null) {
                    current = next;
                }
            }
        }
        return current;
    }

    public ChoppingBoardRecipe transformChoppingRecipe(ChoppingBoardRecipe recipe) {
        ChoppingBoardRecipe current = recipe;
        for (ChoppingEntry entry : this.choppingExtensions) {
            if (isActive(entry.owner())) {
                ChoppingBoardRecipe next = entry.extension().transformRecipe(current);
                if (next != null) {
                    current = next;
                }
            }
        }
        return current;
    }

    public List<Runnable> beforeChop(ChoppingBoardController controller) {
        if (this.choppingExtensions.isEmpty()) {
            return List.of();
        }
        List<Runnable> callbacks = null;
        for (ChoppingEntry entry : this.choppingExtensions) {
            if (!isActive(entry.owner())) {
                continue;
            }
            Runnable callback = entry.extension().beforeChop(controller);
            if (callback != null) {
                if (callbacks == null) {
                    callbacks = new ArrayList<>();
                }
                callbacks.add(callback);
            }
        }
        return callbacks == null ? List.of() : callbacks;
    }

    public Key resolveSoilSeedOverride(Key seedItem, Material soil) {
        if (seedItem == null || soil == null || this.soilOverrides.isEmpty()) {
            return null;
        }
        for (SoilOverrideEntry entry : this.soilOverrides) {
            if (isActive(entry.owner()) && entry.seedItem().equals(seedItem) && entry.soils().contains(soil)) {
                return entry.alternateBlock();
            }
        }
        return null;
    }

    public boolean matchesTeapotCadencePrefix(String id) {
        if (id == null || this.teapotPrefixes.isEmpty()) {
            return false;
        }
        for (TeapotPrefixEntry entry : this.teapotPrefixes) {
            if (isActive(entry.owner()) && id.startsWith(entry.prefix())) {
                return true;
            }
        }
        return false;
    }
}
