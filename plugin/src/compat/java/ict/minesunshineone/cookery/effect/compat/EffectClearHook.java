package ict.minesunshineone.cookery.effect.compat;

import java.util.function.Predicate;
import net.kaleidoscope.lib.compat.NativeHookInstaller;
import net.kaleidoscope.lib.effect.EffectService;
import net.kaleidoscope.lib.hook.NativeHookRegistry;
import net.minecraft.world.entity.LivingEntity;
import net.momirealms.craftengine.libraries.bytebuddy.asm.Advice;
import net.momirealms.craftengine.proxy.minecraft.world.entity.EntityProxy;
import org.bukkit.event.entity.EntityPotionEffectEvent.Cause;

import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.named;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.returns;
import static net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers.takesArguments;

/** Run after vanilla resolves permissions, selectors and entity ownership. A custom-only target
 * has no vanilla potion event, but still needs a successful command result. */
public final class EffectClearHook {
    private EffectClearHook() { }

    public static AutoCloseable install() {
        Predicate<Object> clear = actor -> EntityProxy.INSTANCE.getBukkitEntity(actor) instanceof org.bukkit.entity.LivingEntity living
                && EffectService.instance().clearByCommand(living);
        return NativeHookInstaller.installSlotted(LivingEntity.class.getClassLoader(), "kitchen:effect_clear", clear,
                named(LivingEntity.class.getName()), 1, slot -> (builder, type, loader, module, domain) ->
                        builder.visit(NativeHookInstaller.adviceForSlot(EffectClearHook.class, slot)
                                .on(named("removeAllEffects").and(takesArguments(Cause.class)).and(returns(boolean.class)))));
    }

    @Advice.OnMethodExit
    @SuppressWarnings({"rawtypes", "unchecked"})
    public static void exit(@Advice.This Object actor, @Advice.Argument(0) Cause cause,
                            @NativeHookInstaller.HookSlot int slot, @Advice.Return(readOnly = false) boolean removed) {
        if (cause == Cause.COMMAND && NativeHookRegistry.getSlot(slot) instanceof Predicate clear) {
            removed |= clear.test(actor);
        }
    }
}
