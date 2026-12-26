package net.kaleidoscope.cookery.api;

import net.kaleidoscope.lib.compat.NmsCompat;
import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.momirealms.craftengine.core.pack.Pack;
import net.momirealms.craftengine.core.plugin.config.ConfigSection;
import net.momirealms.craftengine.core.plugin.config.SectionConfigParser;
import net.momirealms.craftengine.core.plugin.config.lifecycle.LoadingStage;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Steerable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Runtime registry for entities that can pull a millstone. Register vanilla
 * entity types directly, or add a provider for custom entities from plugins
 * such as MythicMobs.
 */
@SuppressWarnings("unused")
public final class MillstoneAnimals {

    /**
     * Millstone pull profile for an entity.
     *
     * @param secondsPerRevolution seconds required for one full revolution
     * @param allowed whether the entity can pull a millstone
     * @param forceLeash whether the plugin should force a leash for normally unsupported entities
     * @param interactionDisabled whether right-click interaction is disabled while pulling
     * @param orbitRadius distance from the millstone center while walking
     */
    public record Profile(double secondsPerRevolution, boolean allowed, boolean forceLeash,
                          boolean interactionDisabled, double orbitRadius) {
        public Profile(double secondsPerRevolution, boolean allowed, boolean forceLeash) {
            this(secondsPerRevolution, allowed, forceLeash, true, DEFAULT_ORBIT_RADIUS);
        }
    }

    /**
     * Extension hook for plugins that need dynamic entity profile resolution.
     */
    public interface Provider {
        Profile resolve(Entity entity);
    }

    public static final LoadingStage MILLSTONE_ANIMALS = new LoadingStage("millstone animals");

    /**
     * Default seconds per revolution for player-pulled millstones.
     */
    public static final double PLAYER_SECONDS = 7.5;
    /** @deprecated damage now releases the puller instead of boosting its speed. */
    @Deprecated(forRemoval = false)
    public static final double BOOST_SECONDS = 6.0;
    public static final double DEFAULT_ORBIT_RADIUS = 2.5;

    // Kitchen 1.6.0: absent from the timed table is not the same as a blacklist entry.
    private static final Profile SOURCE_FALLBACK = new Profile(500 / 20.0, true, false, true, 2.0);

    private static final MillstoneAnimals INSTANCE = new MillstoneAnimals();

    private final Map<EntityType, Profile> vanilla = new ConcurrentHashMap<>();
    private final List<Provider> providers = new CopyOnWriteArrayList<>();

    private MillstoneAnimals() {
        loadDefaults();
    }

    public static MillstoneAnimals instance() {
        return INSTANCE;
    }

    public void register(EntityType type, Profile profile) {
        vanilla.put(type, profile);
    }

    /**
     * Registers a simple pull profile with default interaction and orbit settings.
     *
     * @param type entity type
     * @param secondsPerRevolution seconds required for one full revolution
     * @param allowed whether this entity can pull
     * @param forceLeash whether the plugin should force a leash
     */
    public void register(EntityType type, double secondsPerRevolution, boolean allowed, boolean forceLeash) {
        register(type, new Profile(secondsPerRevolution, allowed, forceLeash));
    }

    /**
     * Registers a complete pull profile.
     *
     * @param type entity type
     * @param secondsPerRevolution seconds required for one full revolution
     * @param allowed whether this entity can pull
     * @param forceLeash whether the plugin should force a leash
     * @param interactionDisabled whether right-click interaction is disabled while pulling
     * @param orbitRadius distance from the millstone center while walking
     */
    public void register(EntityType type, double secondsPerRevolution, boolean allowed,
                         boolean forceLeash, boolean interactionDisabled, double orbitRadius) {
        register(type, new Profile(secondsPerRevolution, allowed, forceLeash, interactionDisabled, orbitRadius));
    }

    /**
     * Adds a dynamic profile provider.
     *
     * @param provider provider to query before the built-in type table
     */
    public void addProvider(Provider provider) {
        providers.add(provider);
    }
    /**
     * Resolves the pull profile for an entity.
     *
     * @param entity entity to test
     * @return the resolved profile, or {@code null} if the entity cannot pull
     */
    public Profile resolve(Entity entity) {
        for (Provider provider : providers) {
            Profile profile = provider.resolve(entity);
            if (profile != null) {
                return profile;
            }
        }
        return vanilla.get(entity.getType());
    }

    /**
     * Returns the registered profile for a Bukkit entity type. Custom providers
     * are not queried because no entity instance is available.
     *
     * @param type entity type
     * @return the registered profile, or {@code null}
     */
    public Profile profileForType(EntityType type) {
        return vanilla.get(type);
    }

    /** Original entity-inside admission, distinct from CE's explicit lead and spawn-egg actions. */
    public Profile sourceContactProfile(LivingEntity entity) {
        if (!autoAttachEnabled() || entity instanceof Player || !entity.isValid() || entity.isDead() || entity.getHeight() < 1.0
                || entity.isInsideVehicle()) return null;
        // Sitting on a saddled animal is not necessarily steering it (e.g. a strider without a fungus stick).
        if (!entity.getPassengers().isEmpty()
                && (entity instanceof Steerable steerable && steerable.hasSaddle()
                    || entity instanceof AbstractHorse horse && horse.getInventory().getSaddle() != null)
                && NmsCompat.hasControllingPassenger(entity)) return null;
        Profile profile = resolve(entity);
        return profile == null ? SOURCE_FALLBACK : profile.allowed() ? profile : null;
    }

    /** Global admission gate; profiles remain registered so re-enabling needs no reparse. */
    public boolean pullingEnabled() {
        return KaleidoscopeCookeryPlugin.instance().features().enabled("millstone-animal-pulling");
    }

    public boolean autoAttachEnabled() {
        return pullingEnabled() && KaleidoscopeCookeryPlugin.instance().features().enabled("millstone-auto-attach");
    }

    public boolean canPull(Entity entity) {
        if (!pullingEnabled() || !isAdult(entity)) {
            return false;
        }
        Profile profile = resolve(entity);
        return profile != null && profile.allowed();
    }

    public static boolean isAdult(Entity entity) {
        return !(entity instanceof Ageable ageable) || ageable.isAdult();
    }

    /**
     * Converts seconds per revolution to degrees per tick.
     *
     * @param secondsPerRevolution seconds required for one full revolution
     * @return degrees advanced per server tick
     */
    public static float anglePerTick(double secondsPerRevolution) {
        double safeSeconds = Double.isFinite(secondsPerRevolution) && secondsPerRevolution > 0.0
                ? secondsPerRevolution : PLAYER_SECONDS;
        return (float) (360.0 / (safeSeconds * 20.0));
    }

    public void loadDefaults() {
        vanilla.clear();
        // Kitchen 1.6.0's millstone_bindable_data lists a full revolution in server ticks.
        registerTicks(EntityType.WARDEN, 80);
        registerTicks(EntityType.WITHER, 80);
        registerTicks(EntityType.RAVAGER, 80);
        registerTicks(EntityType.MULE, 120);
        registerTicks(EntityType.DONKEY, 120);
        registerTicks(EntityType.VILLAGER, 180);
        registerTicks(EntityType.HORSE, 300);
        registerTicks(EntityType.ZOMBIE_HORSE, 300);
        registerTicks(EntityType.SKELETON_HORSE, 300);
        registerTicks(EntityType.TRADER_LLAMA, 300);
        registerTicks(EntityType.LLAMA, 300);
        registerTicks(EntityType.CAMEL, 300);
        registerTicks(EntityType.COW, 400);
        registerTicks(EntityType.MOOSHROOM, 400);
        registerTicks(EntityType.SHEEP, 400);
        registerTicks(EntityType.GOAT, 400);
    }

    private void registerTicks(EntityType type, int ticks) {
        register(type, new Profile(ticks / 20.0, true, type == EntityType.VILLAGER));
    }

    public static void registerParser() {
        KaleidoscopeCookeryPlugin.registerParser(new AnimalsParser());
    }

    private static final class AnimalsParser extends SectionConfigParser {
        private int count;

        @Override
        public Key type() {
            return Key.of("kaleidoscopecookery:millstone_animals");
        }

        @Override
        public String[] sectionId() {
            return new String[]{"millstone_animals", "millstone-animals"};
        }

        @Override
        public LoadingStage loadingStage() {
            return MILLSTONE_ANIMALS;
        }

        @Override
        public List<LoadingStage> dependencies() {
            return List.of();
        }

        @Override
        public int count() {
            return count;
        }

        @Override
        public void preProcess() {
            count = 0;
            INSTANCE.loadDefaults();
        }

        @Override
        protected void parseSection(Pack pack, Path path, ConfigSection section) {
            for (String typeName : section.keySet()) {
                ConfigSection sub = section.getSection(typeName);
                if (sub == null) {
                    continue;
                }
                EntityType type;
                try {
                    type = EntityType.valueOf(typeName.trim().toUpperCase());
                } catch (IllegalArgumentException e) {
                    KaleidoscopeCookeryPlugin.instance().getLogger().warning(
                            "[millstone] 未知生物类型 " + typeName + " 已跳过");
                    continue;
                }
                Profile def = INSTANCE.vanilla.getOrDefault(type, new Profile(PLAYER_SECONDS, true, false));
                double seconds = sub.getDouble("seconds", def.secondsPerRevolution());
                if (!Double.isFinite(seconds) || seconds <= 0.0) {
                    KaleidoscopeCookeryPlugin.instance().getLogger().warning(
                            "[millstone] 生物 " + typeName + " 的 seconds 配置无效 (" + seconds + ")，回退至默认值 "
                                    + def.secondsPerRevolution());
                    seconds = def.secondsPerRevolution();
                }
                boolean allowed = sub.getBoolean("allowed", def.allowed());
                boolean forceLeash = sub.getBoolean("force_leash", def.forceLeash());
                boolean interactionDisabled = sub.getBoolean("interaction_disabled", def.interactionDisabled());
                double orbitRadius = sub.getDouble("orbit_radius", def.orbitRadius());
                INSTANCE.register(type, new Profile(seconds, allowed, forceLeash, interactionDisabled, orbitRadius));
                count++;
            }
        }
    }
}
