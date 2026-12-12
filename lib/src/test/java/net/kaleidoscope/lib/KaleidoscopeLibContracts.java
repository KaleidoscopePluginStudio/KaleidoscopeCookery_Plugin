package net.kaleidoscope.lib;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import net.kaleidoscope.lib.block.DisplayTickSampling;
import net.kaleidoscope.lib.combat.DamageArmorHooks;
import net.kaleidoscope.lib.compat.DatapackVersioner;
import net.kaleidoscope.lib.consumption.ConsumptionService;
import net.kaleidoscope.lib.effect.EffectCategory;
import net.kaleidoscope.lib.effect.EffectClock;
import net.kaleidoscope.lib.effect.EffectDefinition;
import net.kaleidoscope.lib.effect.EffectHud;
import net.kaleidoscope.lib.effect.EffectService;
import net.kaleidoscope.lib.effect.HotFoodRules;
import net.kyori.adventure.text.TranslatableComponent;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.kaleidoscope.lib.item.Items;
import net.kaleidoscope.lib.item.KnifeRepairRules;
import net.kaleidoscope.lib.recipe.SourceRules;
import net.kaleidoscope.lib.recipe.StationRecipe;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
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
        verifyPureRules();
        System.out.println("KaleidoscopeLibContracts: ALL PASSED");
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
