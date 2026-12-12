package ict.minesunshineone.cookery.worldgen.compat;

import ict.minesunshineone.cookery.worldgen.VillageCookbookItem;
import ict.minesunshineone.cookery.worldgen.VillageCookbookSelector;
import ict.minesunshineone.cookery.worldgen.VillageKitchenStates;

import java.lang.invoke.MethodHandle;
import java.util.Set;
import java.util.function.BiFunction;

/** Server-loader surface; the transient processor and liquid exclusions last for one native placement. */
public final class VillageKitchenNativePhase {
    public static volatile MethodHandle nativePlace;
    public static volatile MethodHandle nativePlaceLiquid;
    public static volatile BiFunction<Object,Object,Object[]> append;
    private static final ThreadLocal<Object[]> SCOPE = new ThreadLocal<>();

    private VillageKitchenNativePhase() {}

    public static boolean place(Object template,Object level,Object pos,Object ref,Object settings,Object random,
                                int flags,Object element) throws Throwable {
        var previous = SCOPE.get();
        var handler = append;
        var binding = handler == null ? null : handler.apply(element,settings);
        if (binding != null) SCOPE.set(new Object[]{template,binding[1]});
        else if (previous != null) SCOPE.remove();
        try {
            return (boolean) nativePlace.invokeExact(template,level,pos,ref,settings,random,flags);
        } finally {
            if (previous != null) SCOPE.set(previous);
            else SCOPE.remove();
            if (binding != null) ((Runnable)binding[0]).run();
        }
    }

    /** Skip the engine's actual fluid callback only for this placement's validated dry cells. */
    public static boolean placeLiquid(Object block,Object level,Object pos,Object state,Object fluid,Object template) throws Throwable {
        var scope = SCOPE.get();
        if (scope != null && scope[0] == template) {
            // Paper 26.3's native template unwraps TransformerLevelAccessor before any writes.
            // The transient finalizer reports that actual delegate, not the incoming wrapper.
            var dry = (Object[])scope[1];
            if (dry[0] == level && ((Set<?>)dry[1]).contains(pos)) return false;
        }
        return (boolean) nativePlaceLiquid.invokeExact(block,level,pos,state,fluid);
    }
}
