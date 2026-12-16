package ict.minesunshineone.cookery.worldgen.compat;

import ict.minesunshineone.cookery.worldgen.VillageCookbookItem;
import ict.minesunshineone.cookery.worldgen.VillageCookbookSelector;
import ict.minesunshineone.cookery.worldgen.VillageKitchenStates;

import io.papermc.paper.event.server.ServerResourcesReloadedEvent;
import java.io.IOException;
import java.io.InputStream;
import java.lang.instrument.Instrumentation;
import java.nio.file.*;
import java.util.*;
import java.util.logging.Level;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ReloadableServerRegistries;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorList;
import net.minecraft.world.level.storage.loot.LootTable;
import net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.server.ServerLoadEvent;
import org.bukkit.plugin.java.JavaPlugin;

/** Opt-in and cold-only. Prepare the fence at plugin load; publish kitchens only after both ready events. */
public final class VillageKitchenRuntime implements Listener, Runnable, AutoCloseable {
    private static final String ORDINARY = "kaleidoscope_cookery:chest/village_chest";
    private static final String HIDDEN = "kaleidoscope_cookery:chest/village_hide_chest";
    private static final int MAX_RESOURCE = 2_000_000;
    private final JavaPlugin owner;
    private final boolean generate;
    private final Instrumentation agent;
    private final Path root;
    private final Path journal;
    private final VillageKitchenColdFence cold;
    private VillageKitchenActivation active;
    private boolean ceReady;
    private boolean serverReady;
    private boolean stopped;

    public VillageKitchenRuntime(JavaPlugin owner) throws IOException {
        this(owner, true);
    }

    public VillageKitchenRuntime(JavaPlugin owner, boolean generate) throws IOException {
        this.owner = owner;
        this.generate = generate;
        this.root = owner.getDataFolder().toPath().resolve("village-kitchens").toAbsolutePath().normalize();
        if (!Files.isDirectory(this.root, LinkOption.NOFOLLOW_LINKS) || !this.root.toRealPath().equals(this.root)) {
            throw new IOException("Village configuration folder must not be a symlink");
        }
        this.journal = this.root.resolve("has-generated-village-kitchens.v1");
        this.agent = NativeHookInstaller.instrumentation();
        this.cold = new VillageKitchenColdFence(this.agent);
    }

    @Override
    public synchronized void run() {
        Bukkit.getPluginManager().registerEvents(this, this.owner);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public synchronized void serverReady(ServerLoadEvent e) {
        if (this.stopped) {
            return;
        }
        this.serverReady = true;
        if (this.active != null) {
            this.invalidate("Bukkit reload is not safe after enabling village kitchens");
            return;
        }
        this.enqueue();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public synchronized void ceReady(CraftEngineReloadEvent e) {
        if (this.stopped) {
            return;
        }
        if (this.active != null) {
            this.invalidate("CraftEngine changed after village kitchens were enabled; a cold start is required");
            return;
        }
        this.ceReady = true;
        this.enqueue();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public synchronized void nativeReload(ServerResourcesReloadedEvent event) {
        if (this.active != null && !this.stopped) {
            this.invalidate("Native datapacks changed after village kitchens were enabled; a cold start is required");
        }
    }

    private void enqueue() {
        if (this.serverReady && this.ceReady) {
            SafeScheduler.runGlobal(this.owner, this::startReady);
        }
    }

    private synchronized void startReady() {
        if (this.stopped || this.active != null || !this.serverReady || !this.ceReady) {
            return;
        }
        try {
            byte[] manifest = this.required("contract.json");
            byte[] profile = this.required("source-profile.json");
            MinecraftServer server = currentServer();
            RegistryAccess registry = server.registryAccess();
            ResourceManager resources = server.getResourceManager();
            ReloadableServerRegistries.Holder loot = server.reloadableRegistries();

            Map<String, StructureTemplatePool> houses = new LinkedHashMap<>();
            for (String style : VillageKitchenPools.STYLES) {
                ResourceKey<StructureTemplatePool> key = ResourceKey.create(Registries.TEMPLATE_POOL, Identifier.parse(VillageKitchenPools.houseId(style)));
                houses.put(style, registry.lookupOrThrow(Registries.TEMPLATE_POOL).getOrThrow(key).value());
            }
            ResourceKey<StructureProcessorList> processorKey = ResourceKey.create(Registries.PROCESSOR_LIST, Identifier.parse(VillageKitchenPools.PROCESSORS));
            Holder<StructureProcessorList> processors = registry.lookupOrThrow(Registries.PROCESSOR_LIST).getOrThrow(processorKey);
            LootTable ordinaryTable = loot.getLootTable(ResourceKey.create(Registries.LOOT_TABLE, Identifier.parse(ORDINARY)));
            LootTable hiddenTable = loot.getLootTable(ResourceKey.create(Registries.LOOT_TABLE, Identifier.parse(HIDDEN)));

            this.active = VillageKitchenActivation.enable(
                    this.agent,
                    manifest,
                    profile,
                    archivePath -> readStack(resources, archivePath),
                    houses,
                    processors,
                    ordinaryTable,
                    hiddenTable,
                    this.generate,
                    () -> {
                        this.remember();
                        this.cold.ready(true);
                    });
            this.owner.getLogger().info(this.generate
                    ? "Village kitchens ACTIVE (5 native house pools, 46 original cookbook records; cold-only)"
                    : "Village kitchens preservation only (existing starts and loot; no new house pools; cold-only)");
        } catch (Exception | LinkageError failure) {
            this.cold.ready(false);
            this.stopped = true;
            this.owner.getLogger().log(Level.SEVERE, "Village kitchen activation rejected; no new kitchens published", failure);
            if (Files.exists(this.journal, LinkOption.NOFOLLOW_LINKS)) {
                Bukkit.shutdown();
            }
        }
    }

    private static MinecraftServer currentServer() {
        return ((CraftServer) Bukkit.getServer()).getServer();
    }

    private static List<byte[]> readStack(ResourceManager resources, String archivePath) throws IOException {
        String[] parts = archivePath.split("/", 3);
        List<byte[]> result = new ArrayList<>();
        for (Resource resource : resources.getResourceStack(Identifier.parse(parts[1] + ":" + parts[2]))) {
            try (InputStream in = resource.open()) {
                result.add(bounded(in));
            }
        }
        return result;
    }

    private byte[] required(String basename) throws IOException {
        Path path = this.root.resolve(basename);
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Missing village cold input: " + basename);
        }
        try (InputStream in = Files.newInputStream(path)) {
            return bounded(in);
        }
    }

    private void remember() {
        try {
            if (Files.exists(this.journal, LinkOption.NOFOLLOW_LINKS)) {
                if (Files.isSymbolicLink(this.journal) || !Files.readString(this.journal).equals("CE16-v1\n")) {
                    throw new IOException("Unexpected village ownership journal");
                }
            } else {
                Files.writeString(this.journal, "CE16-v1\n", StandardOpenOption.CREATE_NEW, StandardOpenOption.SYNC);
            }
        } catch (IOException failure) {
            throw new java.io.UncheckedIOException(failure);
        }
    }

    private void invalidate(String reason) {
        this.cold.ready(false);
        this.stopped = true;
        try {
            if (this.active != null) {
                this.active.stopStarting();
            }
        } finally {
            this.owner.getLogger().severe(reason);
            Bukkit.shutdown();
        }
    }

    @Override
    public synchronized void close() {
        HandlerList.unregisterAll(this);
        if (this.stopped) {
            return;
        }
        this.stopped = true;
        if (this.active == null) {
            return;
        }
        this.active.stopStarting();
        MinecraftServer server = currentServer();
        if (!server.isShutdown() && server.isRunning()) {
            this.invalidate("Village kitchens do not support hot disable");
        }
    }

    private static byte[] bounded(InputStream in) throws IOException {
        byte[] data = in.readNBytes(MAX_RESOURCE + 1);
        if (data.length > MAX_RESOURCE) {
            throw new IOException("Oversized village resource");
        }
        return data;
    }
}
