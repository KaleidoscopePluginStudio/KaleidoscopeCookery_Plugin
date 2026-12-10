package ict.minesunshineone.cookery.effect;

import ict.minesunshineone.cookery.dish.SourceDishQuality;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import net.kaleidoscope.cookery.recipe.DishQuality;
import net.kaleidoscope.lib.compat.DataComponentCompat;
import net.kaleidoscope.lib.effect.EffectCategory;
import net.kaleidoscope.lib.effect.EffectService;
import net.kaleidoscope.lib.effect.FoodPreservation;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.pack.Pack;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.plugin.config.IdSectionConfigParser;
import net.momirealms.craftengine.core.plugin.config.ResourceException;
import net.momirealms.craftengine.core.plugin.config.lifecycle.LoadingStage;
import net.momirealms.craftengine.core.plugin.config.lifecycle.LoadingStages;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/** Source defaults are CE data; successful native consumption applies one current immutable profile. */
public final class KitchenFoodEffects extends IdSectionConfigParser {
    private record Effect(String id, PotionEffectType vanilla, int duration, int amplifier, double probability) { }

    private record Profile(List<Effect> effects, List<String> declared, List<Effect> placed, List<String> placedDeclared,
                           List<Key> extraLoot, int magicDamage, boolean clearHarmful, boolean quality) { }

    private static final DamageSource MAGIC = DamageSource.builder(DamageType.MAGIC).build();

    private final JavaPlugin plugin;
    private final KitchenEffects effects;
    private final LoadingStage stage = new LoadingStage("Kitchen source food effects");
    private final Map<String, Profile> pending = new LinkedHashMap<>();
    private volatile Map<String, Profile> profiles = Map.of();
    private boolean failed;

    public KitchenFoodEffects(JavaPlugin plugin, KitchenEffects effects) {
        this.plugin = plugin;
        this.effects = effects;
    }

    @Override
    public Key type() {
        return Key.of("kaleidoscopecookery:source_food_effects");
    }

    @Override
    public String[] sectionId() {
        return new String[]{this.type().asString()};
    }

    @Override
    public LoadingStage loadingStage() {
        return this.stage;
    }

    @Override
    public List<LoadingStage> dependencies() {
        return List.of(LoadingStages.ITEM);
    }

    @Override
    public int count() {
        return this.pending.size();
    }

    @Override
    public void preProcess() {
        this.pending.clear();
        this.clearIdToPath();
        this.failed = false;
    }

    @Override
    public void setErrorHandler(Consumer<ResourceException> handler) {
        super.setErrorHandler(error -> {
            this.failed = true;
            handler.accept(error);
        });
    }

    @Override
    protected void parseSection(Pack pack, Path path, Key id, ConfigSection section) {
        List<Effect> values = section.get("effects") == null
                ? List.of(this.effect(section.getNonNullIdentifier("effect").asString(), section))
                : section.getList("effects", value -> {
                    ConfigSection data = value.getAsSection();
                    return this.effect(data.getNonNullIdentifier("id").asString(), data);
                });
        int damage = section.getInt("magic_damage", 0);
        boolean clear = section.getBoolean("clear_harmful", false);
        if (damage < 0 || damage > 100 || values.size() > 128
                || (values.isEmpty() && section.get("placed_food") == null && damage == 0 && !clear)) {
            throw new IllegalArgumentException("Invalid Kitchen food effect count: " + id);
        }
        List<Effect> placed = section.getList("placed_effects", value -> {
            ConfigSection data = value.getAsSection();
            return this.effect(data.getNonNullIdentifier("id").asString(), data);
        });
        if (placed.size() > 128) {
            throw new IllegalArgumentException("Invalid Kitchen placed food effect count: " + id);
        }
        List<Key> extra = section.getStringList("extra_loot").stream().map(Key::of).toList();
        if (extra.size() > 128 || extra.stream().anyMatch(key -> Item.byId(key) == null)) {
            throw new IllegalArgumentException("Invalid Kitchen extra loot: " + id);
        }
        this.pending.put(id.asString(), new Profile(List.copyOf(values), values.stream().map(Effect::id).toList(),
                List.copyOf(placed), placed.stream().map(Effect::id).toList(), extra, damage, clear,
                section.getBoolean("quality", false)));
    }

    private static final Map<String, PotionEffectType> VANILLA_EFFECT_CACHE = new ConcurrentHashMap<>();

    private static PotionEffectType resolveVanillaEffect(String id) {
        if (!id.startsWith("minecraft:")) {
            return null;
        }
        PotionEffectType cached = VANILLA_EFFECT_CACHE.get(id);
        if (cached != null) {
            return cached;
        }
        NamespacedKey key = NamespacedKey.fromString(id);
        PotionEffectType resolved = key == null ? null : Registry.EFFECT.get(key);
        if (resolved != null) {
            VANILLA_EFFECT_CACHE.putIfAbsent(id, resolved);
        }
        return resolved;
    }

    private Effect effect(String id, ConfigSection data) {
        int duration = data.getInt("duration", 0);
        int amplifier = data.getInt("amplifier", 0);
        double probability = data.getDouble("probability", 1);
        PotionEffectType vanilla = resolveVanillaEffect(id);
        if ((vanilla == null && !this.effects.supportedIds().contains(id)) || duration < 1 || amplifier < 0 || amplifier > 255
                || !Double.isFinite(probability) || probability < 0 || probability > 1) {
            throw new IllegalArgumentException("Invalid Kitchen food effect profile: " + id);
        }
        return new Effect(id, vanilla, duration, amplifier, probability);
    }

    @Override
    public void postProcess() {
        if (!this.failed) {
            this.profiles = Map.copyOf(this.pending);
        } else {
            this.plugin.getLogger().warning("Kitchen food effects reload failed; retaining previous snapshot");
        }
    }

    public void consume(LivingEntity actor, ItemStack food) {
        Item item = ItemStackUtils.wrap(food);
        Profile profile = this.profiles.get(item.id().asString());
        if (profile == null) {
            return;
        }
        if (profile.clearHarmful) {
            clearHarmful(actor);
        }
        if (!DataComponentCompat.hasFood(food)) {
            return;
        }
        giveExtras(actor, profile.extraLoot);
        this.apply(actor, item, profile.effects, profile.quality);
    }

    private static void clearHarmful(LivingEntity actor) {
        if (!Bukkit.isOwnedByCurrentRegion(actor) || !actor.isValid()) {
            return;
        }
        for (PotionEffect effect : actor.getActivePotionEffects()) {
            if (effect.getType().getEffectCategory() == PotionEffectType.Category.HARMFUL) {
                actor.removePotionEffect(effect.getType());
            }
        }
        EffectService.instance().removeByCategory(actor, EffectCategory.HARMFUL);
    }

    public void before(LivingEntity actor, ItemStack food) {
        if (!Bukkit.isOwnedByCurrentRegion(actor) || !actor.isValid() || !DataComponentCompat.hasFood(food)) {
            return;
        }
        Profile profile = this.profiles.get(ItemStackUtils.wrap(food).id().asString());
        if (profile != null && profile.magicDamage > 0) {
            actor.damage(profile.magicDamage, MAGIC);
        }
    }

    private static void giveExtras(LivingEntity actor, List<Key> extra) {
        if (extra.isEmpty() || !Bukkit.isOwnedByCurrentRegion(actor) || !actor.isValid()) {
            return;
        }
        for (Key key : extra) {
            Item item = Item.byId(key);
            if (item == null || item.isEmpty()) {
                continue;
            }
            ItemStack stack = ItemStackUtils.getBukkitStack(item.copyWithCount(1));
            if (actor instanceof Player player) {
                PlayerInventory inventory = player.getInventory();
                int reserved = player.hasActiveItem() && player.getActiveItemHand() == EquipmentSlot.HAND
                        ? inventory.getHeldItemSlot() : -1;
                for (int slot = 0; slot < 36 && stack.getAmount() > 0; slot++) {
                    if (slot == reserved) {
                        continue;
                    }
                    ItemStack existing = inventory.getItem(slot);
                    if (existing != null && existing.isSimilar(stack)) {
                        int moved = Math.min(stack.getAmount(),
                                Math.max(0, Math.min(existing.getMaxStackSize(), inventory.getMaxStackSize()) - existing.getAmount()));
                        if (moved > 0) {
                            existing.setAmount(existing.getAmount() + moved);
                            inventory.setItem(slot, existing);
                            stack.setAmount(stack.getAmount() - moved);
                        }
                    }
                }
                for (int slot = 0; slot < 36 && stack.getAmount() > 0; slot++) {
                    if (slot == reserved) {
                        continue;
                    }
                    ItemStack existing = inventory.getItem(slot);
                    if (existing == null || existing.isEmpty()) {
                        inventory.setItem(slot, stack);
                        stack = stack.clone();
                        stack.setAmount(0);
                    }
                }
            }
            if (stack.getAmount() > 0) {
                actor.getWorld().dropItemNaturally(actor.getLocation(), stack);
            }
        }
    }

    public void placed(LivingEntity actor, ItemStack food) {
        Item item = ItemStackUtils.wrap(food);
        Profile profile = this.profiles.get(item.id().asString());
        if (profile == null) {
            return;
        }
        this.apply(actor, item, profile.placed, true);
        FoodPreservation.declaredEffects(actor, food, profile.placedDeclared);
    }

    private void apply(LivingEntity actor, Item item, List<Effect> values, boolean graded) {
        int quality = graded ? SourceDishQuality.read(item) : 4;
        double ratio = quality < 4 ? DishQuality.values()[quality].ratio() : 1;
        for (Effect effect : values) {
            if (effect.probability < 1 && ThreadLocalRandom.current().nextDouble() >= effect.probability) {
                continue;
            }
            int duration = (int) Math.min(Integer.MAX_VALUE, Math.round(effect.duration * ratio));
            if (duration > 0) {
                if (effect.vanilla != null) {
                    actor.addPotionEffect(new PotionEffect(effect.vanilla, duration, effect.amplifier));
                } else {
                    this.effects.apply(actor, effect.id, duration, effect.amplifier);
                }
            }
        }
    }

    public void preserve(LivingEntity actor, ItemStack food) {
        Profile profile = this.profiles.get(ItemStackUtils.wrap(food).id().asString());
        if (profile != null) {
            FoodPreservation.declaredEffects(actor, food, profile.declared);
        }
    }
}
