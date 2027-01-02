package net.kaleidoscope.cookery.item;

import net.kaleidoscope.lib.recipe.ItemPolicy;

import net.kaleidoscope.cookery.api.KaleidoscopeAdvancements;

import net.kaleidoscope.cookery.plugin.KaleidoscopeCookeryPlugin;
import net.kaleidoscope.lib.scheduler.SafeScheduler;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.kaleidoscope.cookery.util.InventoryUtils;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.item.BukkitItemManager;
import net.momirealms.craftengine.bukkit.item.DataComponentTypes;
import net.momirealms.craftengine.bukkit.util.ItemStackUtils;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.entity.player.Player;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.component.DataComponentKeys;
import net.momirealms.craftengine.core.util.ItemUtils;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

// 饭袋进食态的生命周期
// 原版收纳袋没有进食动画 所以右键时把手里的物品临时换成可食用的进食态 由原版驱动动画与中断 吃完再换回收纳态
public final class LunchBagEating {
    private LunchBagEating() {}

    private static final int MAX_FOOD_LEVEL = 20;
    private static final float BURP_VOLUME = 0.5f;
    private static final float BURP_PITCH = 1.0f;
    private static final float DROP_VOLUME = 1.0f;
    private static final float DROP_PITCH = 1.0f;
    // 换成进食态后客户端要隔一两 tick 才会重新发起使用 超过这个宽限还没抬手就说明只是点了一下 换回收纳态
    private static final int START_GRACE_TICKS = 20;
    // CE 的 DataComponentTypes 没暴露 FOOD/CONSUMABLE 走 byId 查一次缓存
    private static final Object FOOD_COMPONENT = DataComponentTypes.byId(DataComponentKeys.FOOD);
    private static final Object CONSUMABLE_COMPONENT = DataComponentTypes.byId(DataComponentKeys.CONSUMABLE);
    private static final String APPLY_EFFECTS_TYPE = "minecraft:apply_effects";
    private static final int DEFAULT_EFFECT_TICKS = 20;
    private static final Key POTION_ID = Key.of("minecraft:potion");

    // 换成进食态 玩家按住右键时客户端会自行重新发起使用 原版据 consumable 组件播放进食动画
    public static void begin(Player player, InteractionHand hand, Item bag) {
        if (bag.count() != 1) {
            return;
        }
        Item eating = LunchBagContents.toEatingForm(bag);
        if (ItemUtils.isEmpty(eating)) {
            return;
        }
        player.setItemInHand(hand, eating);

        org.bukkit.entity.Player bukkitPlayer = (org.bukkit.entity.Player) player.platformPlayer();
        SafeScheduler.runEntityDelayed(KaleidoscopeCookeryPlugin.instance(), bukkitPlayer,
                () -> cancelIfNotEating(bukkitPlayer), START_GRACE_TICKS);
    }

    // 吃完一口 扣掉第一格的一个并结算营养 直接把收纳态写回手上
    // 不走 restore 扫背包 免得和原版正在进行的物品栏改动抢同一个物品
    public static void finish(org.bukkit.entity.Player bukkitPlayer, EquipmentSlot hand, Item eating) {
        if (eating.count() != 1 || !ItemPolicy.consumable(ItemKeys.TRANSMUTATION_LUNCH_BAG.asString())) {
            restore(bukkitPlayer);
            return;
        }
        Item food = LunchBagContents.removeOneForEating(eating);
        if (!ItemUtils.isEmpty(food)) {
            if (POTION_ID.equals(food.vanillaId())) {
                applyPotion(bukkitPlayer, food);
            } else {
                applyNutrition(bukkitPlayer, food);
            }
            KaleidoscopeAdvancements.recordEvent(bukkitPlayer, "use_transmutation_lunch_bag");
        }
        Item bag = LunchBagContents.toBagForm(eating);
        if (ItemUtils.isEmpty(bag)) {
            return;
        }
        bukkitPlayer.getInventory().setItem(hand, ItemStackUtils.getBukkitStack(bag));
        bukkitPlayer.updateInventory();
    }

    // 把玩家身上所有进食态换回收纳态 松手 切槽 重进服都走这里
    public static void restore(org.bukkit.entity.Player bukkitPlayer) {
        if (!Bukkit.isOwnedByCurrentRegion(bukkitPlayer)) {
            return;
        }
        PlayerInventory inventory = bukkitPlayer.getInventory();
        ItemStack[] contents = inventory.getContents();
        boolean changed = false;
        int extraEmptyBags = 0;

        for (int slot = 0; slot < contents.length; slot++) {
            ItemStack stack = contents[slot];
            if (stack == null || stack.getType().isAir()) {
                continue;
            }
            Item wrapped = BukkitItemManager.instance().wrap(stack);
            if (!LunchBagContents.isEatingForm(wrapped)) {
                continue;
            }
            int extras = Math.max(0, wrapped.count() - 1);
            Item bag = LunchBagContents.toBagForm(wrapped);
            if (ItemUtils.isEmpty(bag)) {
                continue;
            }
            inventory.setItem(slot, ItemStackUtils.getBukkitStack(bag));
            extraEmptyBags += extras;
            changed = true;
        }

        ItemStack cursor = bukkitPlayer.getItemOnCursor();
        if (cursor != null && !cursor.getType().isAir()) {
            Item wrappedCursor = BukkitItemManager.instance().wrap(cursor);
            if (LunchBagContents.isEatingForm(wrappedCursor)) {
                int extras = Math.max(0, wrappedCursor.count() - 1);
                Item bag = LunchBagContents.toBagForm(wrappedCursor);
                if (!ItemUtils.isEmpty(bag)) {
                    bukkitPlayer.setItemOnCursor(ItemStackUtils.getBukkitStack(bag));
                    extraEmptyBags += extras;
                    changed = true;
                }
            }
        }

        if (extraEmptyBags > 0) {
            Player cePlayer = BukkitAdaptor.adapt(bukkitPlayer);
            for (int i = 0; i < extraEmptyBags; i++) {
                Item emptyBag = InventoryUtils.createOrEmpty(ItemKeys.TRANSMUTATION_LUNCH_BAG);
                if (!ItemUtils.isEmpty(emptyBag)) {
                    InventoryUtils.give(cePlayer, emptyBag);
                }
            }
        }

        if (changed) {
            bukkitPlayer.updateInventory();
        }
    }

    private static void applyPotion(org.bukkit.entity.Player bukkitPlayer, Item potion) {
        ItemStack stack = ItemStackUtils.getBukkitStack(potion);
        if (stack.getItemMeta() instanceof PotionMeta meta) {
            PotionType base = meta.getBasePotionType();
            if (base != null) {
                for (PotionEffect effect : base.getPotionEffects()) {
                    bukkitPlayer.addPotionEffect(effect);
                }
            }
            for (PotionEffect effect : meta.getCustomEffects()) {
                bukkitPlayer.addPotionEffect(effect);
            }
        }
        bukkitPlayer.playSound(bukkitPlayer.getLocation(), Sound.ENTITY_GENERIC_DRINK, BURP_VOLUME, BURP_PITCH);
        if (bukkitPlayer.getGameMode() != GameMode.CREATIVE) {
            Item bottle = BukkitItemManager.instance().wrap(new ItemStack(Material.GLASS_BOTTLE));
            if (!ItemUtils.isEmpty(bottle)) {
                InventoryUtils.give(BukkitAdaptor.adapt(bukkitPlayer), bottle);
            }
        }
    }

    // 判据只能是手有没有抬起 宽限期 20t 短于进食 40t 这个兜底必然在进食中途触发一次
    // 再加附加条件一旦判失败就当场 restore 打断进食 残留交给 onStopUsing/onHeldChange/onDrop/onJoin 兜底
    private static void cancelIfNotEating(org.bukkit.entity.Player bukkitPlayer) {
        if (bukkitPlayer.isOnline() && !bukkitPlayer.isHandRaised()) {
            restore(bukkitPlayer);
        }
    }

    // food 组件里的 saturation 是饱和度绝对值 不是倍率 结算方式与原版 FoodData.eat 一致
    private static void applyNutrition(org.bukkit.entity.Player bukkitPlayer, Item food) {
        JsonElement json = food.getComponentAsJson(FOOD_COMPONENT);
        if (!(json instanceof JsonObject properties)) {
            return;
        }
        bukkitPlayer.playSound(bukkitPlayer.getLocation(), Sound.ENTITY_PLAYER_BURP, BURP_VOLUME, BURP_PITCH);
        int nutrition = properties.has("nutrition") ? properties.get("nutrition").getAsInt() : 0;
        float saturation = properties.has("saturation") ? properties.get("saturation").getAsFloat() : 0f;
        int level = Math.min(bukkitPlayer.getFoodLevel() + nutrition, MAX_FOOD_LEVEL);
        bukkitPlayer.setFoodLevel(level);
        bukkitPlayer.setSaturation(Math.min(bukkitPlayer.getSaturation() + saturation, level));
        applyConsumeEffects(bukkitPlayer, food, properties);
    }

    // 1.21.2 起进食附带的效果从 food.effects 移到了 consumable.on_consume_effects
    // 1.21.1 无 consumable 组件时回退解析 minecraft:food.effects 数组
    private static void applyConsumeEffects(org.bukkit.entity.Player bukkitPlayer, Item food, JsonObject foodProperties) {
        if (CONSUMABLE_COMPONENT == null) {
            applyLegacyFoodEffects(bukkitPlayer, foodProperties);
            return;
        }
        if (!(food.getComponentAsJson(CONSUMABLE_COMPONENT) instanceof JsonObject consumable)) {
            return;
        }
        JsonElement onConsume = consumable.get("on_consume_effects");
        if (!(onConsume instanceof JsonArray entries)) {
            return;
        }
        for (JsonElement entry : entries) {
            if (!(entry instanceof JsonObject effectEntry)) {
                continue;
            }
            if (!APPLY_EFFECTS_TYPE.equals(asString(effectEntry.get("type")))) {
                continue;
            }
            float probability = effectEntry.has("probability") ? effectEntry.get("probability").getAsFloat() : 1f;
            if (probability < 1f && ThreadLocalRandom.current().nextFloat() >= probability) {
                continue;
            }
            if (effectEntry.get("effects") instanceof JsonArray effects) {
                effects.forEach(e -> applySingleEffect(bukkitPlayer, e));
            }
        }
    }

    private static void applyLegacyFoodEffects(org.bukkit.entity.Player bukkitPlayer, JsonObject foodProperties) {
        if (foodProperties == null || !(foodProperties.get("effects") instanceof JsonArray entries)) {
            return;
        }
        for (JsonElement entry : entries) {
            if (!(entry instanceof JsonObject effectEntry)) {
                continue;
            }
            float probability = effectEntry.has("probability") ? effectEntry.get("probability").getAsFloat() : 1f;
            if (probability < 1f && ThreadLocalRandom.current().nextFloat() >= probability) {
                continue;
            }
            JsonElement effect = effectEntry.get("effect");
            if (effect != null) {
                applySingleEffect(bukkitPlayer, effect);
            }
        }
    }

    private static void applySingleEffect(org.bukkit.entity.Player bukkitPlayer, JsonElement element) {
        if (!(element instanceof JsonObject effect)) {
            return;
        }
        String id = asString(effect.get("id"));
        if (id == null) {
            return;
        }
        NamespacedKey key = NamespacedKey.fromString(id);
        PotionEffectType type = key == null ? null : Registry.EFFECT.get(key);
        if (type == null) {
            return;
        }
        // duration 单位是 tick 缺省取原版默认的 1 秒
        int duration = effect.has("duration") ? effect.get("duration").getAsInt() : DEFAULT_EFFECT_TICKS;
        int amplifier = effect.has("amplifier") ? effect.get("amplifier").getAsInt() : 0;
        boolean ambient = !effect.has("ambient") || effect.get("ambient").getAsBoolean();
        boolean particles = !effect.has("show_particles") || effect.get("show_particles").getAsBoolean();
        boolean icon = !effect.has("show_icon") || effect.get("show_icon").getAsBoolean();
        bukkitPlayer.addPotionEffect(new PotionEffect(type, duration, amplifier, ambient, particles, icon));
    }

    private static String asString(JsonElement element) {
        return element != null && element.isJsonPrimitive() ? element.getAsString() : null;
    }

    // 倒出全部 供潜行左键用
    public static void dropContents(Player player, InteractionHand hand, Item bag) {
        if (bag.count() != 1) {
            return;
        }
        List<Item> contents = LunchBagContents.removeAll(bag);
        if (contents.isEmpty()) {
            return;
        }
        // 内容物已经发给玩家了 袋子必须写回 否则倒一次刷一次
        player.setItemInHand(hand, bag);
        contents.forEach(item -> InventoryUtils.give(player, item));
        org.bukkit.entity.Player bukkitPlayer = (org.bukkit.entity.Player) player.platformPlayer();
        bukkitPlayer.playSound(bukkitPlayer.getLocation(), Sound.ITEM_BUNDLE_DROP_CONTENTS, DROP_VOLUME, DROP_PITCH);
    }
}
