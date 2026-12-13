package net.kaleidoscope.lib;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import net.kaleidoscope.lib.block.DisplayTickSampling;
import net.kaleidoscope.lib.block.GridMultiBlockStructure;
import net.kaleidoscope.lib.combat.DamageArmorHooks;
import net.kaleidoscope.lib.compat.DatapackVersioner;
import net.kaleidoscope.lib.consumption.ConsumptionService;
import net.kaleidoscope.lib.doll.DollPackFilter;
import net.kaleidoscope.lib.effect.EffectCategory;
import net.kaleidoscope.lib.effect.EffectClock;
import net.kaleidoscope.lib.effect.EffectDefinition;
import net.kaleidoscope.lib.effect.EffectHud;
import net.kaleidoscope.lib.effect.EffectService;
import net.kaleidoscope.lib.effect.HotFoodRules;
import net.kaleidoscope.lib.effect.SourceFoodEffectProfiles;
import net.kyori.adventure.text.TranslatableComponent;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.kaleidoscope.lib.hud.BlockHudSnapshot;
import net.kaleidoscope.lib.hud.EffectSyncWire;
import net.kaleidoscope.lib.item.Items;
import net.kaleidoscope.lib.item.KnifeRepairRules;
import net.kaleidoscope.lib.item.PlacementTooltips;
import net.kaleidoscope.lib.plugin.ContentInstaller;
import net.kaleidoscope.lib.plugin.KaleidoscopeLibVersion;
import net.kaleidoscope.lib.recipe.CraftEngineBrowserBridge;
import net.kaleidoscope.lib.recipe.CraftEngineRecipeEntries;
import net.kaleidoscope.lib.recipe.RecipeEntry;
import net.kaleidoscope.lib.recipe.RecipeHub;
import org.bukkit.event.inventory.ClickType;
import net.kaleidoscope.lib.recipe.SourceRules;
import net.kaleidoscope.lib.recipe.StationRecipe;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import net.kaleidoscope.lib.ui.LazyPagedGui;
import net.kaleidoscope.lib.util.AtomicFiles;
import net.kaleidoscope.lib.util.ItemReturnLedger;
import net.kaleidoscope.lib.world.TreasureTargetRegistry;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.world.BlockPos;

/**
 * Offline contract verification suite for kaleidoscope-lib.
 */
public final class KaleidoscopeLibContracts {
    private KaleidoscopeLibContracts() { }

    public static void main(String[] args) throws Exception {
        verifyDatapackVersioner();
        verifyEffectClock();
        verifyEffectService();
        verifyConsumptionService();
        verifyDamageArmorHooks();
        verifyTreasureTargetRegistry();
        verifyNativeHookRegistry();
        verifyContentInstallerAndAtomicFiles();
        verifyItemReturnLedger();
        verifyRecipeHubContracts();
        verifyPaginationAndPlacementTooltips();
        verifyPureRules();
        verifyEnhancedHudWire();
        verifyPhase1ASharedUtilities();
        System.out.println("KaleidoscopeLibContracts: ALL PASSED");
    }

    private static void verifyItemReturnLedger() throws Exception {
        Path root = Files.createTempDirectory("item-return-test-");
        try {
            verifyReturnMigrationAndBatch(root);
            verifyReturnRetryAndRecovery(root);
            verifyConcurrentReturns(root);
        } finally {
            try (var paths = Files.walk(root)) {
                for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(path);
                }
            }
        }
    }

    private static void verifyConcurrentReturns(Path root) throws Exception {
        Path file = root.resolve("concurrent");
        UUID owner = UUID.randomUUID(), other = UUID.randomUUID();
        UUID retained = UUID.randomUUID();
        try (ItemReturnLedger ledger = new ItemReturnLedger(file);
             var workers = java.util.concurrent.Executors.newFixedThreadPool(3)) {
            ledger.remember(retained, other, new byte[]{9});
            for (int i = 0; i < 24; i++) {
                UUID ticket = UUID.randomUUID();
                ledger.rememberAsync(ticket, owner, new byte[]{1});
                var batch = ledger.entriesSnapshot(owner);
                var start = new java.util.concurrent.CyclicBarrier(3);
                var flush = workers.submit(() -> { start.await(); ledger.flushSync(); return true; });
                var claim = workers.submit(() -> { start.await(); return ledger.acknowledgeAllAsync(batch); });
                var sync = workers.submit(() -> { start.await(); ledger.remember(retained, other, new byte[]{9}); return true; });
                for (var action : List.of(flush, claim, sync)) {
                    assertTrue(action.get(10, java.util.concurrent.TimeUnit.SECONDS), "overlapping return operations complete");
                }
                // Inspect disk immediately, without another flush that could mask a stale manifest.
                ItemReturnLedger recovered = new ItemReturnLedger(file);
                assertTrue(!recovered.hasPending(owner), "committed return cannot replay after restart");
                assertEquals(retained, recovered.first(other).ticket(), "unrelated return survives concurrent claim");
                assertTrue(!ledger.acknowledgeAllAsync(batch), "stale async claim rejected");
            }
        }
        Path legacy = root.resolve("legacy-async");
        Files.writeString(legacy, "v1\n" + retained + "|" + owner + "|AQ==\n");
        try (ItemReturnLedger ledger = new ItemReturnLedger(legacy)) {
            assertTrue(ledger.acknowledgeAllAsync(ledger.entries(owner)), "v1 requires a durable acknowledgement");
            assertEquals("v2\n", Files.readString(legacy), "no replay of already delivered v1 items");
        }
    }

    private static void verifyReturnMigrationAndBatch(Path root) throws Exception {
        UUID owner = UUID.randomUUID(), other = UUID.randomUUID();
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();
        Path file = root.resolve("returns"), items = root.resolve("returns.items");
        Path first = items.resolve(a + ".bin"), keep = items.resolve(b + ".bin"), last = items.resolve(c + ".bin");
        String legacy = "v1\r\n" + a + "|" + owner + "|AAH/\r\n" + b + "|" + other + "|BA==";
        Files.writeString(file, legacy);
        ItemReturnLedger ledger = new ItemReturnLedger(file);
        byte[] original = {0, 1, -1};
        ledger.remember(a, owner, original);
        assertTrue(Arrays.equals(original, ledger.prepareDelivery(owner).getFirst().item()), "v1 reads raw bytes");
        assertTrue(Files.notExists(items) && legacy.equals(Files.readString(file)), "v1 stays untouched until mutation");

        // Fail the second payload after the first has been staged. No partial migration may be published.
        Files.createDirectories(keep);
        byte[] added = {5, 6};
        expectReturnFailure(() -> ledger.remember(c, owner, added), "blocked v1 migration");
        added[0] = 0;
        assertEquals(legacy, Files.readString(file), "failed migration retains v1");
        assertTrue(Files.notExists(first) && ledger.entries(owner).size() == 2, "only staged bytes are discarded");
        Files.delete(keep);
        ledger.remember(c, owner, new byte[]{5, 6});
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        HexFormat hex = HexFormat.of();
        String retained = b + "|" + other + "|" + hex.formatHex(sha.digest(new byte[]{4})) + "\n";
        String manifest = "v2\n" + a + "|" + owner + "|" + hex.formatHex(sha.digest(original)) + "\n"
                + retained + c + "|" + owner + "|" + hex.formatHex(sha.digest(new byte[]{5, 6})) + "\n";
        assertEquals(manifest, Files.readString(file), "v2 manifest uses ordered ticket|player|sha256 records");
        assertTrue(Arrays.equals(original, Files.readAllBytes(first)) && Arrays.equals(new byte[]{5, 6}, Files.readAllBytes(last)),
                "v2 stores immutable raw payloads beside the manifest");

        ItemReturnLedger loaded = new ItemReturnLedger(file);
        var batch = loaded.entries(owner);
        assertEquals(List.of(a, c), batch.stream().map(ItemReturnLedger.Entry::ticket).toList(), "per-player FIFO");
        batch.getFirst().item()[0] = 99;
        assertTrue(Arrays.equals(original, loaded.first(owner).item()), "entry bytes are defensive copies");
        FileTime past = FileTime.fromMillis(1_000_000L);
        Files.setLastModifiedTime(file, past);
        Files.setLastModifiedTime(keep, past);
        loaded.remember(a, owner, original);
        try {
            loaded.remember(a, owner, new byte[]{9});
            throw new AssertionError("Changed return ticket was accepted");
        } catch (IllegalArgumentException expected) {
            assertTrue(Arrays.equals(original, loaded.first(owner).item()), "ticket conflict retains original bytes");
        }
        assertTrue(loaded.acknowledgeAll(List.of()), "empty batch is a no-op");
        assertTrue(!loaded.acknowledgeAll(List.of(batch.getFirst(), batch.getFirst())), "reject duplicate ticket");
        assertTrue(!loaded.acknowledgeAll(List.of(batch.getFirst(), ledger.entries(owner).getLast())), "reject stale entry");
        assertEquals(past, Files.getLastModifiedTime(file), "no rewrite on clean retry or rejected batch");

        Path saved = Files.move(file, root.resolve("saved"));
        Files.createDirectory(file);
        expectReturnFailure(() -> loaded.acknowledgeAll(batch), "blocked batch commit");
        assertEquals(batch, loaded.entries(owner), "failed commit retains identity and order");
        assertTrue(loaded.hasPending(owner) && Files.exists(first) && Files.exists(last), "failed commit keeps payloads");
        Files.delete(file);
        Files.move(saved, file);
        assertTrue(loaded.acknowledgeAll(batch) && !loaded.acknowledgeAll(batch), "batch commits only once");
        assertTrue(!loaded.hasPending(owner) && loaded.first(owner) == null && loaded.entries(owner).isEmpty(),
                "last acknowledgement removes the owner index");
        assertTrue(Files.notExists(first) && Files.notExists(last), "committed batch removes its payloads");
        assertEquals(past, Files.getLastModifiedTime(keep), "other players' bytes are not rewritten");
        assertEquals("v2\n" + retained, Files.readString(file), "batch preserves unrelated manifest lines");
        assertEquals(b, new ItemReturnLedger(file).first(other).ticket(), "remaining ticket survives restart");
    }

    private static void verifyReturnRetryAndRecovery(Path root) throws IOException {
        Path file = root.resolve("pending"), items = root.resolve("pending.items");
        UUID ticket = UUID.randomUUID(), player = UUID.randomUUID();
        Path payload = items.resolve(ticket + ".bin");
        ItemReturnLedger ledger = new ItemReturnLedger(file);
        byte[] item = {7, 8, 9};
        Files.createDirectory(file); // Payload write succeeds, manifest replacement fails.
        expectReturnFailure(() -> ledger.remember(ticket, player, item), "blocked manifest");
        expectReturnFailure(() -> ledger.prepareDelivery(player), "unsaved ticket cannot be delivered");
        assertTrue(ledger.hasPending(player) && Files.notExists(payload), "failed save keeps only the in-memory ticket");
        Files.delete(file);
        assertEquals(1, ledger.prepareDelivery(player).size(), "delivery retries failed save without duplicating");
        assertTrue(Arrays.equals(item, new ItemReturnLedger(file).first(player).item()), "retry restores payload before commit");

        String manifest = Files.readString(file);
        Path orphan = Files.write(items.resolve(UUID.randomUUID() + ".bin"), item);
        Path unrelated = Files.writeString(items.resolve("notes.bin"), "retain");
        Path directory = Files.createDirectory(items.resolve(UUID.randomUUID() + ".bin"));
        Files.writeString(file, "v2");
        expectReturnFailure(() -> new ItemReturnLedger(file), "truncated header is not an empty v2 ledger");
        assertTrue(Files.exists(orphan) && Files.exists(payload), "truncated header cannot authorize cleanup");
        Files.writeString(file, "v2\n" + ticket + "|" + player + "|BwgJ\n");
        expectReturnFailure(() -> new ItemReturnLedger(file), "v2 rejects inline v1 bytes");
        Files.writeString(file, manifest + manifest.substring(3));
        expectReturnFailure(() -> new ItemReturnLedger(file), "duplicate v2 ticket");
        assertTrue(Files.exists(orphan), "invalid manifest never triggers cleanup");
        Files.writeString(file, manifest);
        Files.write(payload, new byte[]{7, 8, 0});
        expectReturnFailure(() -> new ItemReturnLedger(file), "v2 checksum mismatch");
        Files.write(payload, new byte[2_097_153]);
        expectReturnFailure(() -> new ItemReturnLedger(file), "oversized v2 payload");
        Files.delete(payload);
        expectReturnFailure(() -> new ItemReturnLedger(file), "missing v2 payload");
        assertTrue(Files.exists(orphan) && manifest.equals(Files.readString(file)), "damaged returns retained for recovery");
        Files.write(payload, item);
        ItemReturnLedger recovered = new ItemReturnLedger(file);
        assertTrue(Files.notExists(orphan) && Files.isRegularFile(unrelated) && Files.isDirectory(directory),
                "verified v2 cleans only unreferenced ticket files");
        assertTrue(recovered.acknowledge(recovered.first(player)), "single acknowledgement");
        assertEquals("v2\n", Files.readString(file), "last commit leaves a valid empty v2 manifest");
        assertTrue(Files.notExists(payload), "last committed payload removed");
        Files.write(payload, item); // Simulate a crash after manifest replacement but before deletion.
        assertTrue(!new ItemReturnLedger(file).hasPending(player) && Files.notExists(payload), "clean residue without replay");
    }

    @FunctionalInterface
    private interface ReturnOperation {
        void run() throws IOException;
    }

    private static void expectReturnFailure(ReturnOperation operation, String message) {
        try {
            operation.run();
            throw new AssertionError("Expected IOException: " + message);
        } catch (IOException expected) {
            // The ledger must signal failure to the inventory transaction.
        }
    }

    private static void verifyContentInstallerAndAtomicFiles() throws IOException {
        Path tempRoot = Files.createTempDirectory("kaleidoscope-installer-test-");
        try {
            verifyDollPack(tempRoot.resolve("dolls"));
            verifyRetiredAssets(tempRoot.resolve("retired-assets"));
            verifyRecordMigration(tempRoot.resolve("record-migration"));
            Path target = tempRoot.resolve("nested/sample.txt");
            AtomicFiles.writeAtomic(target, "hello".getBytes(StandardCharsets.UTF_8));
            assertEquals("hello", Files.readString(target), "AtomicFiles.writeAtomic creates file");

            ByteArrayOutputStream zipV1 = new ByteArrayOutputStream();
            try (ZipOutputStream zos = new ZipOutputStream(zipV1)) {
                putEntry(zos, "configuration/a.yml", "version: 1\n");
            }
            Path packRoot = tempRoot.resolve("pack");
            ContentInstaller.install(new ByteArrayInputStream(zipV1.toByteArray()), packRoot, false);
            Path installed = packRoot.resolve("configuration/a.yml");
            assertEquals("version: 1\n", Files.readString(installed), "initial install writes file");

            // Touch mtime to an old timestamp and verify identical reinstall does NOT rewrite file
            FileTime past = FileTime.fromMillis(1_000_000L);
            Files.setLastModifiedTime(installed, past);
            ContentInstaller.install(new ByteArrayInputStream(zipV1.toByteArray()), packRoot, false);
            assertEquals(past, Files.getLastModifiedTime(installed), "identical content skips rewrite");

            // User edits file; upstream still v1 -> no .new file should be created
            Files.writeString(installed, "version: user\n");
            ContentInstaller.install(new ByteArrayInputStream(zipV1.toByteArray()), packRoot, false);
            assertEquals("version: user\n", Files.readString(installed), "user edit retained");
            assertTrue(!Files.exists(packRoot.resolve("configuration/a.yml.new")),
                    "no .new when upstream unchanged");

            // Upstream updates to v2 while user edited -> .new file created once, then not rewritten on repeat
            ByteArrayOutputStream zipV2 = new ByteArrayOutputStream();
            try (ZipOutputStream zos = new ZipOutputStream(zipV2)) {
                putEntry(zos, "configuration/a.yml", "version: 2\n");
            }
            // A historical pack may predate the managed index. Adopt only an exact known file.
            var known = new java.util.Properties();
            try (var input = Files.newInputStream(packRoot.resolve(".kaleidoscope-managed.properties"))) {
                known.load(input);
            }
            Path oldRoot = tempRoot.resolve("legacy-category");
            Path oldFile = oldRoot.resolve("configuration/a.yml");
            AtomicFiles.writeAtomic(oldFile, "version: 1\n".getBytes(StandardCharsets.UTF_8));
            ContentInstaller.install(new ByteArrayInputStream(zipV2.toByteArray()), oldRoot, false,
                    ContentInstaller.EntryFilter.ALL, known);
            assertEquals("version: 2\n", Files.readString(oldFile), "replace unindexed exact stock file");
            assertTrue(!Files.exists(oldFile.resolveSibling("a.yml.new")), "no spurious conflict for stock files");
            var conflicts = ContentInstaller.install(new ByteArrayInputStream(zipV2.toByteArray()), packRoot,
                    false, ContentInstaller.EntryFilter.ALL, known);
            assertTrue(conflicts.contains("configuration/a.yml"), "do not adopt operator edits");
            assertEquals("version: user\n", Files.readString(installed), "known defaults never match customized data");
            Path newFile = packRoot.resolve("configuration/a.yml.new");
            assertTrue(Files.exists(newFile), ".new created when upstream changed");
            assertEquals("version: 2\n", Files.readString(newFile), ".new has upstream content");
            Files.setLastModifiedTime(newFile, past);
            ContentInstaller.install(new ByteArrayInputStream(zipV2.toByteArray()), packRoot, false);
            assertEquals(past, Files.getLastModifiedTime(newFile), "unchanged .new not rewritten");
        } finally {
            try (java.util.stream.Stream<Path> walk = Files.walk(tempRoot)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException ignored) {
                    }
                });
            }
        }
    }

    private static void verifyRetiredAssets(Path root) throws IOException {
        String retired = "resourcepack/assets/sample/models/obsolete.json";
        String edited = "resourcepack/assets/sample/models/edited.json";
        String kept = "resourcepack/assets/sample/models/kept.json";
        var old = new ByteArrayOutputStream();
        try (var out = new ZipOutputStream(old)) {
            putEntry(out, "configuration/items.yml", "items: {}\n");
            for (String name : List.of(retired, edited, kept)) putEntry(out, name, "{}");
        }
        ContentInstaller.install(new ByteArrayInputStream(old.toByteArray()), root);
        Files.writeString(root.resolve(edited), "custom");
        var slim = new ByteArrayOutputStream();
        try (var out = new ZipOutputStream(slim)) { putEntry(out, "configuration/items.yml", "items: {}\n"); }
        for (int i = 0; i < 2; ++i) {
            var conflicts = ContentInstaller.install(new ByteArrayInputStream(slim.toByteArray()), root, false,
                    ContentInstaller.EntryFilter.ALL, new java.util.Properties(), Set.of(retired, edited));
            assertEquals(Set.of(edited), conflicts, "only edited obsolete assets conflict");
            assertTrue(Files.notExists(root.resolve(retired)), "obsolete stock asset retired");
            assertEquals("custom", Files.readString(root.resolve(edited)), "retain user asset");
            assertEquals("{}", Files.readString(root.resolve(kept)), "slim does not retire other assets");
        }
    }

    private static void verifyDollPack(Path root) throws IOException {
        String items = "configuration/item/items.yml";
        String blocks = "configuration/decoration/dolls.yml";
        String categories = "configuration/gui/categories.yml";
        String crafting = "configuration/recipe/crafting.yml";
        String assets = "resourcepack/assets/sample/";
        String model = assets + "models/block/doll_0.json";
        String defaults = "items:\n  sample:doll_0: {}\n  sample:food: {}\n  sample:entity_doll_0: {}\n";
        String kitchenItems = defaults.replace("sample:food", "sample:kitchen_food");
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            putEntry(zip, items, defaults);
            putEntry(zip, "compat/kitchen-items.yml", kitchenItems);
            putEntry(zip, blocks, "blocks:\n  sample:doll_0: {}\nitems:\n  show:sample/doll/doll_0: {}\n");
            putEntry(zip, categories, "categories:\n  sample:catalog:\n    list: ['#sample:dolls', '#other:dolls', sample:food]\n  sample:dolls: {}\n");
            putEntry(zip, crafting, """
                    recipes:
                      sample:conversion:
                        result: {id: sample:entity_doll_0}
                      sample:food: {}
                    loot-sources:
                      sample:gift: {items: [sample:doll_0]}
                      other:gift: {items: [other:doll_0]}
                    """);
            putEntry(zip, model, "{}");
            putEntry(zip, assets + "skin.png", "custom doll texture");
            putEntry(zip, assets + "sounds.json", "{\"block.doll_squeak\": {}, \"cook\": {}}");
        }
        byte[] pack = bytes.toByteArray();
        var off = new DollPackFilter("sample", List.of("skin.png"));
        ContentInstaller.install(new ByteArrayInputStream(pack), root, true); // prior release
        assertTrue(ContentInstaller.install(new ByteArrayInputStream(pack), root, true, off).isEmpty(), "disable managed dolls");
        assertTrue(Files.notExists(root.resolve(blocks)) && Files.notExists(root.resolve(model))
                && Files.notExists(root.resolve(assets + "skin.png")), "doll-only files retired");
        for (String path : List.of(items, "compat/kitchen-items.yml")) {
            String filtered = Files.readString(root.resolve(path));
            assertTrue(!filtered.contains("doll") && filtered.contains("sample:kitchen_food"), "filter both kitchen copies");
        }
        String catalog = Files.readString(root.resolve(categories));
        assertTrue(!catalog.contains("sample:dolls") && catalog.contains("#other:dolls") && catalog.contains("sample:food"),
                "strip category and parent link only for the owning addon");
        String sources = Files.readString(root.resolve(crafting));
        assertTrue(!sources.contains("sample:gift") && !sources.contains("sample:conversion")
                && sources.contains("other:doll_0") && sources.contains("sample:food"), "preserve unrelated sources");
        String sounds = Files.readString(root.resolve(assets + "sounds.json"));
        assertTrue(sounds.contains("cook") && !sounds.contains("doll"), "preserve other sounds");
        ContentInstaller.install(new ByteArrayInputStream(pack), root, true);
        assertEquals(kitchenItems, Files.readString(root.resolve(items)), "restore the selected defaults exactly");
        assertTrue(Files.exists(root.resolve(model)) && Files.exists(root.resolve(blocks)), "restore retired files");
        Files.writeString(root.resolve(items), "# custom\n" + kitchenItems);
        Files.writeString(root.resolve(blocks), "# custom block\n");
        assertEquals(Set.of(items, blocks), ContentInstaller.install(new ByteArrayInputStream(pack), root, true, off),
                "report both mixed and doll-only local edits");
        assertEquals("# custom\n" + kitchenItems, Files.readString(root.resolve(items)), "preserve edited defaults");
        assertEquals("# custom block\n", Files.readString(root.resolve(blocks)), "never retire edited doll file");
        assertTrue(!Files.readString(root.resolve(items + ".new")).contains("doll"), "filtered merge candidate");
    }

    private static void verifyRecordMigration(Path root) throws IOException {
        String rel = "configuration/item/items.yml";
        byte[] v1 = "version: 1\n".getBytes(StandardCharsets.UTF_8);
        byte[] migrated = "version: 1-migrated\n".getBytes(StandardCharsets.UTF_8);
        byte[] v2 = "version: 2\n".getBytes(StandardCharsets.UTF_8);
        byte[] userEdit = "version: user\n".getBytes(StandardCharsets.UTF_8);

        ByteArrayOutputStream zipV1 = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(zipV1)) {
            putEntry(zos, rel, new String(v1, StandardCharsets.UTF_8));
        }
        ByteArrayOutputStream zipV2 = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(zipV2)) {
            putEntry(zos, rel, new String(v2, StandardCharsets.UTF_8));
        }

        // Case 1: Managed file migrated in place -> recordMigration updates index -> v2 upgrades cleanly.
        Path managedRoot = root.resolve("managed");
        ContentInstaller.install(new ByteArrayInputStream(zipV1.toByteArray()), managedRoot, false);
        Path target = managedRoot.resolve(rel);
        AtomicFiles.writeAtomic(target, migrated);
        assertTrue(ContentInstaller.recordMigration(managedRoot, rel, v1, migrated),
                "recordMigration succeeds when beforeBytes matches managed index");
        Set<String> managedConflicts = ContentInstaller.install(
                new ByteArrayInputStream(zipV2.toByteArray()), managedRoot, false, ContentInstaller.EntryFilter.ALL);
        assertTrue(managedConflicts.isEmpty(), "migrated managed file upgrades without conflict");
        assertEquals("version: 2\n", Files.readString(target), "migrated managed file upgraded to v2");
        assertTrue(Files.notExists(managedRoot.resolve(rel + ".new")), "no .new after clean upgrade");

        // Case 2: User-edited file -> recordMigration returns false and preserves protection.
        Path userRoot = root.resolve("user-edited");
        ContentInstaller.install(new ByteArrayInputStream(zipV1.toByteArray()), userRoot, false);
        Path userTarget = userRoot.resolve(rel);
        AtomicFiles.writeAtomic(userTarget, userEdit);
        assertTrue(!ContentInstaller.recordMigration(userRoot, userTarget, userEdit, migrated),
                "recordMigration rejects user-edited file");
        Set<String> userConflicts = ContentInstaller.install(
                new ByteArrayInputStream(zipV2.toByteArray()), userRoot, false, ContentInstaller.EntryFilter.ALL);
        assertTrue(userConflicts.contains(rel), "user-edited file still conflicts on v2");
        assertEquals("version: user\n", Files.readString(userTarget), "user edit preserved");
        assertTrue(Files.exists(userRoot.resolve(rel + ".new")), ".new written for user-edited file");

        // Case 3: Unindexed legacy stock file migrated with stockHashes + Path overload.
        Path legacyRoot = root.resolve("legacy-stock");
        Path legacyTarget = legacyRoot.resolve(rel);
        AtomicFiles.writeAtomic(legacyTarget, migrated);
        var stockHashes = new java.util.Properties();
        try (var stream = Files.newInputStream(userRoot.resolve(".kaleidoscope-managed.properties"))) {
            stockHashes.load(stream);
        }
        assertTrue(ContentInstaller.recordMigration(legacyRoot, legacyTarget, v1, migrated, stockHashes),
                "recordMigration adopts legacy stock file via stockHashes");
        Set<String> legacyConflicts = ContentInstaller.install(
                new ByteArrayInputStream(zipV2.toByteArray()), legacyRoot, false, ContentInstaller.EntryFilter.ALL);
        assertTrue(legacyConflicts.isEmpty(), "adopted legacy file upgrades cleanly to v2");
        assertEquals("version: 2\n", Files.readString(legacyTarget), "legacy file upgraded to v2");

        // Case 4: Path outside root rejected.
        boolean rejectedOutside = false;
        try {
            ContentInstaller.recordMigration(managedRoot, root.resolve("outside.yml"), v1, migrated);
        } catch (IOException expected) {
            rejectedOutside = true;
        }
        assertTrue(rejectedOutside, "recordMigration rejects target outside root");
    }

    private static void verifyRecipeHubContracts() {
        RecipeHub.clearForTest();
        try {
            // 0-input liquid-only recipe must be allowed
            RecipeEntry zeroInput = RecipeEntry.builder("demo:aged_wine", "minecraft:potion", 1)
                    .liquid("minecraft:water_bucket", "葡萄汁", 1000)
                    .carrier("minecraft:glass_bottle")
                    .byproduct("minecraft:sugar", 1, 0.25)
                    .note("陈酿 3 天")
                    .searchTerm("葡萄酒")
                    .build();
            assertEquals(0, zeroInput.inputs().size(), "0-input RecipeEntry allowed");
            assertEquals(1, zeroInput.liquids().size(), "liquid preserved");
            assertEquals(1, zeroInput.carriers().size(), "carrier preserved");
            assertEquals(1, zeroInput.byproducts().size(), "byproduct preserved");

            // Ordered recipe with non-consumed tool
            RecipeEntry ordered = RecipeEntry.builder("demo:mooncake", "minecraft:cookie", 2)
                    .ordered(true)
                    .input("minecraft:wheat", 2)
                    .input(List.of("minecraft:egg", "minecraft:sugar"), 1)
                    .tool("minecraft:stick")
                    .build();
            assertTrue(ordered.ordered(), "ordered flag preserved");
            assertTrue(ordered.inputs().get(2).notConsumed(), "tool notConsumed preserved");

            // Cycling result choices + enchantment glint + backwards-compatible itemId() & search
            List<String> boots = List.of(
                    "minecraft:leather_boots",
                    "minecraft:iron_boots",
                    "minecraft:diamond_boots",
                    "minecraft:netherite_boots"
            );
            RecipeEntry cyclingResult = RecipeEntry.builder("demo:boot_upgrade", "minecraft:leather_boots")
                    .resultChoices(boots, 1)
                    .resultGlint(true)
                    .resultName("强化靴子")
                    .resultLore("附魔效果")
                    .input(boots, 1)
                    .build();
            assertEquals("minecraft:leather_boots", cyclingResult.result().itemId(), "result itemId returns first choice");
            assertEquals(boots, cyclingResult.result().choices(), "result choices preserved");
            assertTrue(cyclingResult.result().glint(), "result glint preserved across resultName/resultLore");
            assertEquals(1, cyclingResult.result().count(), "result count preserved");
            assertTrue(RecipeHub.matchesQuery(cyclingResult, "diamond_boots"), "search matches non-first result choice");
            assertTrue(RecipeHub.matchesQuery(cyclingResult, "netherite_boots"), "search matches last result choice");
            assertTrue(RecipeHub.matchesQuery(cyclingResult, "附魔效果"), "search matches result extraLore");

            // Legacy 4-arg ResultSlot constructor remains compatible
            RecipeEntry.ResultSlot legacyResult = new RecipeEntry.ResultSlot(
                    "minecraft:apple", 3, "苹果", List.of("新鲜"));
            assertEquals("minecraft:apple", legacyResult.itemId(), "legacy ctor itemId");
            assertEquals(List.of("minecraft:apple"), legacyResult.choices(), "legacy ctor singleton choices");
            assertTrue(!legacyResult.glint(), "legacy ctor glint defaults false");

            RecipeHub.Station station = RecipeHub.Station.of(
                    "barrel", "橡木桶", "minecraft:barrel", () -> List.of(zeroInput, ordered));
            RecipeHub.registerAddon(RecipeHub.AddonEntry.of(
                    null, "demo_addon", "演示附属", "minecraft:barrel", List.of(station)));
            RecipeHub.registerAddon(RecipeHub.AddonEntry.of(
                    null, "kaleidoscopecookery", "森罗厨房", "minecraft:campfire", List.of(
                            RecipeHub.Station.of("pot", "炒锅", "minecraft:campfire", () -> List.of(cyclingResult)))));
            assertTrue(RecipeHub.hasAddon("demo_addon"), "RecipeHub registers addon");
            assertTrue(RecipeHub.hasStation("demo_addon", "barrel"), "RecipeHub resolves station");
            assertTrue(RecipeHub.hasExternalAddons("kaleidoscopecookery"), "external addon detected");
            assertEquals(1, RecipeHub.externalAddonCount("kaleidoscopecookery"), "external addon count");
            assertEquals(2, RecipeHub.activeAddonsExcluding(null).size(), "global addon list includes kitchen and addons");

            // Exact item lookup matching for RESULT (left click) and USAGE (right click)
            assertTrue(RecipeHub.matchesItem(zeroInput, "minecraft:potion", RecipeHub.LookupMode.RESULT),
                    "RESULT matches primary output");
            assertTrue(RecipeHub.matchesItem(zeroInput, "minecraft:sugar", RecipeHub.LookupMode.RESULT),
                    "RESULT matches byproduct");
            assertTrue(!RecipeHub.matchesItem(zeroInput, "minecraft:glass_bottle", RecipeHub.LookupMode.RESULT),
                    "RESULT does not match carrier");
            assertTrue(RecipeHub.matchesItem(zeroInput, "minecraft:water_bucket", RecipeHub.LookupMode.USAGE),
                    "USAGE matches liquid icon");
            assertTrue(RecipeHub.matchesItem(zeroInput, "minecraft:glass_bottle", RecipeHub.LookupMode.USAGE),
                    "USAGE matches carrier");
            assertTrue(!RecipeHub.matchesItem(zeroInput, "minecraft:potion", RecipeHub.LookupMode.USAGE),
                    "USAGE does not match result");
            assertTrue(RecipeHub.matchesItem(ordered, "minecraft:egg", RecipeHub.LookupMode.USAGE),
                    "USAGE matches multi-choice input");
            assertTrue(RecipeHub.matchesItem(ordered, "minecraft:stick", RecipeHub.LookupMode.USAGE),
                    "USAGE matches non-consumed tool");
            assertTrue(RecipeHub.matchesItem(cyclingResult, "minecraft:diamond_boots", RecipeHub.LookupMode.RESULT),
                    "RESULT matches cycling result choice");
            assertTrue(!RecipeHub.matchesItem(cyclingResult, " ", RecipeHub.LookupMode.RESULT),
                    "blank itemId never matches");

            // CraftEngine /ce browser bridge click & fallback predicates
            assertEquals(RecipeHub.LookupMode.RESULT, CraftEngineBrowserBridge.resolveLookupMode(ClickType.LEFT),
                    "LEFT click maps to RESULT lookup");
            assertEquals(RecipeHub.LookupMode.USAGE, CraftEngineBrowserBridge.resolveLookupMode(ClickType.RIGHT),
                    "RIGHT click maps to USAGE lookup");
            assertTrue(CraftEngineBrowserBridge.resolveLookupMode(ClickType.SHIFT_LEFT) == null,
                    "SHIFT_LEFT ignored for creative item take");
            assertTrue(CraftEngineBrowserBridge.resolveLookupMode(ClickType.SHIFT_RIGHT) == null,
                    "SHIFT_RIGHT ignored for creative stack take");
            assertTrue(CraftEngineBrowserBridge.resolveLookupMode(ClickType.MIDDLE) == null,
                    "MIDDLE click ignored for creative pick");
            assertTrue(CraftEngineBrowserBridge.resolveLookupMode(ClickType.DOUBLE_CLICK) == null,
                    "DOUBLE_CLICK ignored");
            assertTrue(CraftEngineBrowserBridge.shouldTriggerFallback(true, false),
                    "trigger when player stayed on same CE browser inventory");
            assertTrue(CraftEngineBrowserBridge.shouldTriggerFallback(false, true),
                    "trigger when CE opened No Recipe screen");
            assertTrue(!CraftEngineBrowserBridge.shouldTriggerFallback(false, false),
                    "do not trigger when CE opened a valid recipe or subcategory");
            assertTrue(CraftEngineBrowserBridge.isIgnorableItemId("minecraft:air"), "air ignored");
            assertTrue(CraftEngineBrowserBridge.isIgnorableItemId("minecraft:barrier"), "barrier ignored");
            assertTrue(!CraftEngineBrowserBridge.isIgnorableItemId("kaleidoscopecookery:braised_chicken_wings"),
                    "custom dish is not ignored");

            RecipeHub.unregisterAddon("demo_addon");
            RecipeHub.unregisterAddon("kaleidoscopecookery");
            assertTrue(!RecipeHub.hasAddon("demo_addon"), "unregisterAddon removes addon");
        } finally {
            RecipeHub.clearForTest();
        }
    }

    private static void verifyDatapackVersioner() throws IOException {
        assertEquals(12101, DatapackVersioner.parseMcVersion("1.21.1"), "parse 1.21.1");
        assertEquals(12111, DatapackVersioner.parseMcVersion("1.21.11-R0.1-SNAPSHOT"), "parse 1.21.11");
        assertEquals(12111, DatapackVersioner.parseMcVersion("1.21.11_unobfuscated"), "parse 1.21.11_unobfuscated");
        assertEquals(260100, DatapackVersioner.parseMcVersion("26.1"), "parse 26.1");
        assertEquals(260300, DatapackVersioner.parseMcVersion("26.3"), "parse 26.3");

        String mcmeta263 = "{\"pack\":{\"description\":\"test\",\"min_format\":[121,0],\"max_format\":[121,999]}}";
        JsonObject v1211 = JsonParser.parseString(DatapackVersioner.transformPackMcmeta(mcmeta263, 12101))
                .getAsJsonObject().getAsJsonObject("pack");
        assertEquals(48, v1211.get("pack_format").getAsInt(), "1.21.1 pack_format");
        assertTrue(!v1211.has("min_format"), "1.21.1 no min_format");

        JsonObject v1214 = JsonParser.parseString(DatapackVersioner.transformPackMcmeta(mcmeta263, 12104))
                .getAsJsonObject().getAsJsonObject("pack");
        assertEquals(61, v1214.get("pack_format").getAsInt(), "1.21.4 pack_format");

        JsonObject v1219 = JsonParser.parseString(DatapackVersioner.transformPackMcmeta(mcmeta263, 12109))
                .getAsJsonObject().getAsJsonObject("pack");
        assertEquals(88, v1219.get("pack_format").getAsInt(), "1.21.9 pack_format");
        assertEquals(88, v1219.getAsJsonArray("min_format").get(0).getAsInt(), "1.21.9 min_format major");
        assertEquals(0, v1219.getAsJsonArray("min_format").get(1).getAsInt(), "1.21.9 min_format minor");

        JsonObject v12111 = JsonParser.parseString(DatapackVersioner.transformPackMcmeta(mcmeta263, 12111))
                .getAsJsonObject().getAsJsonObject("pack");
        assertEquals(94, v12111.get("pack_format").getAsInt(), "1.21.11 pack_format");
        assertEquals(94, v12111.getAsJsonArray("min_format").get(0).getAsInt(), "1.21.11 min_format");
        assertEquals(0, v12111.getAsJsonArray("min_format").get(1).getAsInt(), "1.21.11 min_format minor");

        JsonObject v261 = JsonParser.parseString(DatapackVersioner.transformPackMcmeta(mcmeta263, 260100))
                .getAsJsonObject().getAsJsonObject("pack");
        assertEquals(101, v261.getAsJsonArray("min_format").get(0).getAsInt(), "26.1 min_format");
        assertEquals(0, v261.getAsJsonArray("min_format").get(1).getAsInt(), "26.1 min_format minor");
        assertTrue(!v261.has("pack_format"), "26.1 no legacy pack_format");

        JsonObject v262 = JsonParser.parseString(DatapackVersioner.transformPackMcmeta(mcmeta263, 260200))
                .getAsJsonObject().getAsJsonObject("pack");
        assertEquals(107, v262.getAsJsonArray("min_format").get(0).getAsInt(), "26.2 min_format");
        assertEquals(0, v262.getAsJsonArray("min_format").get(1).getAsInt(), "26.2 min_format minor");
        assertTrue(!v262.has("pack_format"), "26.2 no legacy pack_format");

        JsonObject v263 = JsonParser.parseString(DatapackVersioner.transformPackMcmeta(mcmeta263, 260300))
                .getAsJsonObject().getAsJsonObject("pack");
        assertEquals(121, v263.getAsJsonArray("min_format").get(0).getAsInt(), "26.3 min_format");

        // Build synthetic 26.3 datapack zip with feature + advancement item_model + 1.21.5+ background
        ByteArrayOutputStream srcBytes = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(srcBytes)) {
            putEntry(zos, "pack.mcmeta", mcmeta263);
            putEntry(zos, "only/12104/data/example/tags/item/compat.json", "{}");
            putEntry(zos, "data/example/worldgen/feature/wild_crop.json", "{\"type\":\"minecraft:no_op\"}");
            putEntry(zos, "data/example/advancement/root.json",
                    "{\"display\":{\"background\":\"minecraft:block/smoker_front\",\"icon\":{\"id\":\"minecraft:apple\",\"components\":{\"minecraft:item_model\":\"example:apple\"}}}}");
        }

        // Transform to 1.21.1
        Map<String, String> out1211 = readZip(DatapackVersioner.transformZip(srcBytes.toByteArray(), 12101));
        assertTrue(out1211.containsKey("data/example/worldgen/configured_feature/wild_crop.json"), "feature path remapped on 1.21.1");
        assertTrue(!out1211.containsKey("data/example/worldgen/feature/wild_crop.json"), "old feature path removed on 1.21.1");
        JsonObject feature1211 = JsonParser.parseString(out1211.get("data/example/worldgen/configured_feature/wild_crop.json")).getAsJsonObject();
        assertTrue(feature1211.has("config"), "config object injected on <26.3");
        JsonObject adv1211 = JsonParser.parseString(out1211.get("data/example/advancement/root.json")).getAsJsonObject();
        assertTrue(!adv1211.getAsJsonObject("display").getAsJsonObject("icon").has("components"), "item_model stripped on 1.21.1");
        assertEquals("minecraft:textures/block/smoker_front.png", adv1211.getAsJsonObject("display").get("background").getAsString(),
                "advancement background rewritten on 1.21.1");

        // Transform to 1.21.4 (item_model preserved, background rewritten, worldgen/feature still remapped)
        Map<String, String> out1214 = readZip(DatapackVersioner.transformZip(srcBytes.toByteArray(), 12104));
        String compatTag = "data/example/tags/item/compat.json";
        assertTrue(out1214.containsKey(compatTag) && !out1211.containsKey(compatTag)
                && !readZip(DatapackVersioner.transformZip(srcBytes.toByteArray(), 12105)).containsKey(compatTag),
                "only/12104 must be installed exclusively on 1.21.4");
        assertTrue(out1214.containsKey("data/example/worldgen/configured_feature/wild_crop.json"), "feature remapped on 1.21.4");
        JsonObject adv1214 = JsonParser.parseString(out1214.get("data/example/advancement/root.json")).getAsJsonObject();
        assertTrue(adv1214.getAsJsonObject("display").getAsJsonObject("icon").getAsJsonObject("components").has("minecraft:item_model"),
                "item_model preserved on 1.21.4");
        assertEquals("minecraft:textures/block/smoker_front.png", adv1214.getAsJsonObject("display").get("background").getAsString(),
                "advancement background rewritten on 1.21.4");

        // Transform to 26.3 (feature path stays worldgen/feature, background stays short)
        Map<String, String> out263 = readZip(DatapackVersioner.transformZip(srcBytes.toByteArray(), 260300));
        assertTrue(out263.containsKey("data/example/worldgen/feature/wild_crop.json"), "feature path kept on 26.3");
        JsonObject adv263 = JsonParser.parseString(out263.get("data/example/advancement/root.json")).getAsJsonObject();
        assertEquals("minecraft:block/smoker_front", adv263.getAsJsonObject("display").get("background").getAsString(),
                "advancement background preserved on 26.3");
    }

    private static void verifyEffectClock() {
        EffectClock clock = new EffectClock();
        clock.add("demo:satiated", 100, 0);
        clock.add("demo:satiated", 40, 2);
        assertEquals(2, clock.active().get("demo:satiated"), "highest amplifier wins");
        assertEquals(40, clock.remaining("demo:satiated"), "remaining reflects active layer");
        Set<String> expired1 = clock.advance(40);
        assertTrue(expired1.isEmpty(), "weaker layer remains after stronger expires");
        assertEquals(0, clock.active().get("demo:satiated"), "fallback to lower amplifier");
        assertEquals(60, clock.remaining("demo:satiated"), "lower layer decayed in parallel");

        String encoded = "v2|" + clock.encode();
        EffectClock restored = EffectClock.decode(encoded, 10);
        assertEquals(50, restored.remaining("demo:satiated"), "v2 decode with elapsed offset");

        clock.add("demo:locked", 100, 0);
        Map<String, Integer> before = Map.of("demo:satiated", 20);
        boolean boosted = clock.boostNew(before, Set.of("demo:locked"));
        assertTrue(boosted, "boostNew modifies eligible effect");
        assertEquals(100, clock.remaining("demo:satiated"), "boosted duration = 20 + (60-20)*2");
        assertEquals(100, clock.remaining("demo:locked"), "excluded effect unchanged");
    }

    private static void verifyEffectService() {
        EffectService service = EffectService.instance();
        service.resetForTest();
        try {
            service.registerDefinitionOffline(null, EffectDefinition.beneficial(Key.of("demo:buff"), 0x00FF00));
            service.registerDefinitionOffline(null, EffectDefinition.harmful(Key.of("demo:debuff"), 0xFF0000));
            assertEquals(Set.of("demo:buff"), service.beneficialIds(), "beneficialIds");
            assertEquals(Set.of("demo:debuff"), service.idsByCategory(EffectCategory.HARMFUL), "harmful ids");

            service.registerInterceptor(null, (entity, id, ticks, amp) -> !"demo:debuff".equals(id.asString()));
            assertTrue(service.allowApply(null, Key.of("demo:buff"), 100, 0), "interceptor allows buff");
            assertTrue(!service.allowApply(null, Key.of("demo:debuff"), 100, 0), "interceptor vetoes debuff");
        } finally {
            service.resetForTest();
        }
    }

    private static void verifyConsumptionService() {
        ConsumptionService service = ConsumptionService.instance();
        service.resetForTest();
        try {
            List<String> order = new ArrayList<>();
            service.registerBefore(null, 20, (actor, food) -> order.add("before-20"));
            service.registerBefore(null, 5, (actor, food) -> order.add("before-5"));
            service.registerGate(null, 10, (actor, food) -> {
                order.add("gate-10");
                return true;
            });
            Object outcome = service.handleEnter(null, null);
            assertTrue(outcome == null, "enter passes when gate allows and no replacement");
            assertEquals(List.of("gate-10", "before-5", "before-20"), order, "priority ordering");

            service.registerGate(null, 1, (actor, food) -> false);
            assertEquals(Boolean.FALSE, service.handleEnter(null, null), "higher-priority veto cancels enter");
        } finally {
            service.resetForTest();
        }
    }

    private static void verifyDamageArmorHooks() {
        DamageArmorHooks hooks = DamageArmorHooks.instance();
        hooks.resetForTest();
        try {
            hooks.register(null, DamageArmorHooks.Stage.ARMOR, 100, (e, s, dmg) -> dmg * 0.5f);
            hooks.register(null, DamageArmorHooks.Stage.ARMOR, 10, (e, s, dmg) -> dmg > 20.0f ? 1.0f : null);
            assertEquals(1.0f, hooks.evaluate(DamageArmorHooks.Stage.ARMOR, null, null, 25.0f), "priority 10 overrides");
            assertEquals(5.0f, hooks.evaluate(DamageArmorHooks.Stage.ARMOR, null, null, 10.0f), "priority 100 fallback");
            assertTrue(hooks.evaluate(DamageArmorHooks.Stage.MAGIC, null, null, 10.0f) == null, "magic stage empty");
            hooks.setActive(null, DamageArmorHooks.Stage.ARMOR, false);
            assertTrue(hooks.evaluate(DamageArmorHooks.Stage.ARMOR, null, null, 25.0f) == null, "inactive armor skipped");
            hooks.setActive(null, DamageArmorHooks.Stage.ARMOR, true);
            assertEquals(1.0f, hooks.evaluate(DamageArmorHooks.Stage.ARMOR, null, null, 25.0f), "reactivated armor overrides");
        } finally {
            hooks.resetForTest();
        }
    }

    private static void verifyTreasureTargetRegistry() {
        TreasureTargetRegistry registry = TreasureTargetRegistry.instance();
        registry.resetForTest();
        try {
            BlockPos p1 = new BlockPos(1, 64, 2);
            BlockPos p2 = new BlockPos(3, 65, 4);
            registry.register(null, (w, key) -> List.of(p1));
            registry.register(null, (w, key) -> List.of(p2));
            assertEquals(List.of(p1, p2), registry.collect(null, 0L), "collect aggregates providers");
        } finally {
            registry.resetForTest();
        }
    }

    private static void verifyNativeHookRegistry() {
        Object cb1 = new Object();
        Object cb2 = new Object();
        NativeHookRegistry.bind("test:hook", cb1);
        assertTrue(NativeHookRegistry.get("test:hook") == cb1, "bind & get");
        NativeHookRegistry.unbind("test:hook", cb2);
        assertTrue(NativeHookRegistry.get("test:hook") == cb1, "unbind wrong pair keeps binding");
        NativeHookRegistry.unbind("test:hook", cb1);
        assertTrue(NativeHookRegistry.get("test:hook") == null, "unbind exact pair removes");

        int slotA = NativeHookRegistry.allocateSlot("contract:slot_a");
        int slotA2 = NativeHookRegistry.allocateSlot("contract:slot_a");
        int slotB = NativeHookRegistry.allocateSlot("contract:slot_b");
        assertTrue(slotA >= 16 && slotA == slotA2 && slotB == slotA + 1, "dynamic slot allocation is idempotent");
        assertTrue(!NativeHookRegistry.isSlotActive(slotA), "fresh slot starts inactive");
        NativeHookRegistry.bindSlot(slotA, cb1);
        assertTrue(NativeHookRegistry.isSlotActive(slotA) && NativeHookRegistry.getSlot(slotA) == cb1, "bindSlot activates bit & stores cb");
        NativeHookRegistry.setSlotActive(slotA, false);
        assertTrue(!NativeHookRegistry.isSlotActive(slotA) && NativeHookRegistry.getSlot(slotA) == cb1, "setSlotActive(false) keeps cb");
        NativeHookRegistry.setSlotActive(slotA, true);
        assertTrue(NativeHookRegistry.isSlotActive(slotA), "setSlotActive(true) restores bit");
        NativeHookRegistry.unbindSlot(slotA, cb2);
        assertTrue(NativeHookRegistry.isSlotActive(slotA) && NativeHookRegistry.getSlot(slotA) == cb1, "unbindSlot wrong pair keeps binding");
        NativeHookRegistry.unbindSlot(slotA, cb1);
        assertTrue(!NativeHookRegistry.isSlotActive(slotA) && NativeHookRegistry.getSlot(slotA) == null, "unbindSlot exact pair clears");
    }

    private static void verifyPaginationAndPlacementTooltips() {
        assertEquals(1, LazyPagedGui.pageCount(0, 7), "empty list has 1 page");
        assertEquals(1, LazyPagedGui.pageCount(7, 7), "7 items fit on 1 page");
        assertEquals(2, LazyPagedGui.pageCount(8, 7), "8 items span 2 pages");
        assertEquals(3, LazyPagedGui.pageCount(15, 7), "15 items span 3 pages");
        assertEquals(1, LazyPagedGui.pageCount(10, 0), "0 slots falls back to 1 page");

        assertEquals("<dark_gray><i><lang:tooltip.kaleidoscopecookery.placeable>",
                PlacementTooltips.MINI_PLACEABLE, "placeable MiniMessage format");
        assertEquals("<dark_gray><i><lang:tooltip.kaleidoscopecookery.placeable_sneak>",
                PlacementTooltips.MINI_PLACEABLE_SNEAK, "sneak placeable MiniMessage format");
        assertEquals(PlacementTooltips.KEY_PLACEABLE,
                ((net.momirealms.craftengine.libraries.adventure.text.TranslatableComponent) PlacementTooltips.placeable()).key(),
                "placeable component key");
        assertEquals(PlacementTooltips.KEY_PLACEABLE_SNEAK,
                ((net.momirealms.craftengine.libraries.adventure.text.TranslatableComponent) PlacementTooltips.sneakPlaceable()).key(),
                "sneak placeable component key");
    }

    private static void verifyPureRules() {
        assertEquals(140, HotFoodRules.duration(20, 80), "HotFoodRules.duration");
        KnifeRepairRules.Repair repair = KnifeRepairRules.repair(100, 60, 2, 0, 0, false);
        assertTrue(repair != null && repair.damage() == 10 && repair.materials() == 2, "KnifeRepairRules");
        assertEquals(65, SourceRules.repairedDamage(100, 100, 25, 10), "SourceRules.repairedDamage");
        StationRecipe recipe = new StationRecipe("demo:r", "grill",
                List.of(Set.of("a", "b"), Set.of("b")), "demo:out", 1, 20, "", "");
        assertTrue(recipe.matches(List.of("b", "a")), "StationRecipe bipartite match");
        assertTrue(!recipe.matches(List.of("a", "a")), "StationRecipe rejects unmatched");
        assertTrue(DisplayTickSampling.chance(0, 0, 0, 16) > 0.0, "DisplayTickSampling chance");
        assertTrue(!SafeScheduler.isFolia(), "SafeScheduler.isFolia false offline");
        boolean rejectedBlank = false;
        try {
            Items.decodeBytes("   ");
        } catch (IllegalArgumentException expected) {
            rejectedBlank = true;
        }
        assertTrue(rejectedBlank, "Items.decodeBytes rejects blank");
        boolean rejectedOversized = false;
        try {
            Items.decodeBytes("AAAA", 3);
        } catch (IllegalArgumentException expected) {
            rejectedOversized = true;
        }
        assertTrue(rejectedOversized, "Items.decodeBytes rejects oversized payload");
        assertEquals("Tundra Strider", EffectHud.humanize("tundra_strider"), "EffectHud.humanize");
        TranslatableComponent effectName = (TranslatableComponent) EffectHud.effectName("kaleidoscopecookery:tundra_strider");
        assertEquals("effect.kaleidoscopecookery.tundra_strider", effectName.key(), "EffectHud.effectName key");
        assertEquals("Tundra Strider", effectName.fallback(), "EffectHud.effectName fallback");
        try (var stream = EffectHud.class.getResourceAsStream("/net/kaleidoscope/lib/effect/transparent_boss_bar.png")) {
            assertTrue(stream != null && stream.readAllBytes().length > 32, "transparent_boss_bar.png bundled");
        } catch (IOException error) {
            throw new AssertionError("Failed reading bundled transparent_boss_bar.png", error);
        }
    }

    private static void verifyEnhancedHudWire() {
        EffectSyncWire.EffectEntry beneficial = new EffectSyncWire.EffectEntry(
                "kaleidoscopecookery:tundra_strider", 1, 1234,
                EffectSyncWire.CATEGORY_BENEFICIAL, 0xA1F8FC,
                EffectSyncWire.translationKey("kaleidoscopecookery:tundra_strider"));
        EffectSyncWire.EffectEntry harmful = new EffectSyncWire.EffectEntry(
                "kaleidoscope_grilling:heavy_metal_poisoning", 0, 600,
                EffectSyncWire.CATEGORY_HARMFUL, 0x4F555D,
                EffectSyncWire.translationKey("kaleidoscope_grilling:heavy_metal_poisoning"));
        byte[] encodedEffects = EffectSyncWire.encode("kaleidoscopecookery", List.of(beneficial, harmful));
        EffectSyncWire.Packet decodedEffects = EffectSyncWire.decode(encodedEffects);
        assertEquals("kaleidoscopecookery", decodedEffects.sourceKey(), "effect_sync sourceKey");
        assertEquals(List.of(beneficial, harmful), decodedEffects.effects(), "effect_sync entries round-trip");
        assertEquals(null, EffectSyncWire.decode(new byte[0]), "effect_sync empty payload decodes null");
        EffectSyncWire.Packet emptySource = EffectSyncWire.decode(EffectSyncWire.encode("kaleidoscopecookery", List.of()));
        assertEquals(0, emptySource.effects().size(), "effect_sync zero-entry clear");

        BlockHudSnapshot snapshot = BlockHudSnapshot.builder(BlockHudSnapshot.tr("block.kaleidoscope_cookery.kitchen_shelf", "厨架"))
                .accentColor(0xFFD4A75A)
                .subtitle("2 层")
                .item(new BlockHudSnapshot.ItemEntry(
                        "minecraft:grass_block", "", 0, -1, false, 129,
                        BlockHudSnapshot.tr("block.minecraft.grass_block"), false))
                .item(BlockHudSnapshot.ItemEntry.sprite("kaleidoscope_tavern:gui/rhombus", 0xFFFF6B35, 1, true))
                .bar("容量", 129f / 256f, 0xFFD4A75A, "129 / 256")
                .line("按住潜行可批量取出", 0xFFCCCCCC)
                .bottomCounter("129 / 256")
                .build();
        byte[] encodedHud = snapshot.encode();
        BlockHudSnapshot decodedHud = BlockHudSnapshot.decode(encodedHud);
        assertEquals(snapshot, decodedHud, "block_hud snapshot round-trip");
        assertEquals(null, BlockHudSnapshot.decode(new byte[0]), "block_hud empty payload decodes null");
    }

    private static void verifyPhase1ASharedUtilities() throws IOException {
        assertTrue(KaleidoscopeLibVersion.API_LEVEL >= 4, "KaleidoscopeLibVersion API_LEVEL >= 4");
        assertEquals(120, SourceFoodEffectProfiles.qualityDuration(100, 1.0, 0, SourceFoodEffectProfiles.QualityDurationPolicy.STRICT), "STRICT quality 0 scales 1.2x");
        assertEquals(0, SourceFoodEffectProfiles.qualityDuration(100, 0.5, 0, SourceFoodEffectProfiles.QualityDurationPolicy.STRICT), "STRICT probabilistic returns 0");
        assertEquals(0, SourceFoodEffectProfiles.qualityDuration(-1, 1.0, 0, SourceFoodEffectProfiles.QualityDurationPolicy.STRICT), "STRICT infinite returns 0");
        assertEquals(-1, SourceFoodEffectProfiles.qualityDuration(-1, 1.0, 0, SourceFoodEffectProfiles.QualityDurationPolicy.SCALE_FINITE), "SCALE_FINITE keeps infinite");
        assertEquals(120, SourceFoodEffectProfiles.qualityDuration(100, 0.5, 0, SourceFoodEffectProfiles.QualityDurationPolicy.SCALE_FINITE), "SCALE_FINITE scales probabilistic");
        assertTrue(Arrays.equals(new int[] {0, 0}, GridMultiBlockStructure.offset2x2("north", "right_bottom")), "2x2 north right_bottom");
        assertTrue(Arrays.equals(new int[] {-1, 0}, GridMultiBlockStructure.offset2x2("north", "left_bottom")), "2x2 north left_bottom");
        assertTrue(Arrays.equals(new int[] {0, -1}, GridMultiBlockStructure.offset2x2("north", "right_top")), "2x2 north right_top");
        assertTrue(Arrays.equals(new int[] {-1, -1}, GridMultiBlockStructure.offset2x2("north", "left_top")), "2x2 north left_top");
        assertEquals("IV", CraftEngineRecipeEntries.roman(4), "roman numeral 4");
        assertEquals("5 秒", CraftEngineRecipeEntries.formatSeconds(100), "formatSeconds whole");
        assertEquals("apple", CraftEngineRecipeEntries.stripNamespace("minecraft:apple"), "stripNamespace");
        assertEquals(64, CraftEngineRecipeEntries.clampCount(99), "clampCount upper");

        // Async coalescing ledger fast path: rememberAsync + immediate acknowledgeAllAsync creates zero files!
        Path tempDir = Files.createTempDirectory("item-return-async-test-");
        try {
            Path file = tempDir.resolve("returns");
            ItemReturnLedger ledger = new ItemReturnLedger(file);
            UUID ticket = UUID.randomUUID();
            UUID player = UUID.randomUUID();
            ledger.rememberAsync(ticket, player, new byte[] {1, 2, 3});
            List<ItemReturnLedger.Entry> pending = ledger.entriesSnapshot(player);
            assertEquals(1, pending.size(), "async remember visible immediately in memory");
            assertTrue(Files.notExists(file), "async remember does not block writing synchronously");
            assertTrue(ledger.acknowledgeAllAsync(pending), "async acknowledge succeeds in memory");
            ledger.flushSync();
            assertTrue(Files.notExists(file), "claimed-before-flush writes zero files to disk");

            // Pending item flushed synchronously on shutdown survives restart
            UUID persistedTicket = UUID.randomUUID();
            ledger.rememberAsync(persistedTicket, player, new byte[] {4, 5, 6});
            ledger.flushSync();
            assertTrue(Files.exists(file), "flushSync persists unclaimed async ticket");
            ItemReturnLedger reloaded = new ItemReturnLedger(file);
            assertEquals(persistedTicket, reloaded.first(player).ticket(), "flushed async ticket survives restart");
        } finally {
            try (var paths = Files.walk(tempDir)) {
                for (Path p : paths.sorted(java.util.Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(p);
                }
            }
        }
    }

    private static void putEntry(ZipOutputStream zos, String name, String content) throws IOException {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(content.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }

    private static Map<String, String> readZip(byte[] zipBytes) throws IOException {
        Map<String, String> entries = new HashMap<>();
        try (ZipInputStream zin = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry entry;
            while ((entry = zin.getNextEntry()) != null) {
                entries.put(entry.getName(), new String(zin.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return entries;
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError("Contract failed: " + message);
        }
    }

    private static void assertEquals(Object expected, Object actual, String message) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError("Contract failed (" + message + "): expected=" + expected + " actual=" + actual);
        }
    }
}
