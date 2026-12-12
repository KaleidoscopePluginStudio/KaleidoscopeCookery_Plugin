package net.kaleidoscope.lib.compat;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import net.momirealms.craftengine.core.item.ItemBuildContext;
import net.momirealms.craftengine.core.item.recipe.CustomShapelessRecipe;
import net.momirealms.craftengine.core.item.recipe.Ingredient;
import net.momirealms.craftengine.core.util.VersionHelper;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.ClassFileVersion;
import net.momirealms.craftengine.libraries.bytebuddy.description.modifier.Visibility;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.DynamicType;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.scaffold.subclass.ConstructorStrategy;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.FieldAccessor;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.FixedValue;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.MethodCall;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.MethodDelegation;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bind.annotation.Argument;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bind.annotation.FieldValue;
import net.momirealms.craftengine.libraries.bytebuddy.implementation.bind.annotation.RuntimeType;
import net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers;
import net.momirealms.craftengine.proxy.minecraft.core.NonNullListProxy;
import net.momirealms.craftengine.proxy.minecraft.world.ContainerProxy;
import net.momirealms.craftengine.proxy.minecraft.world.inventory.CraftingContainerProxy;
import net.momirealms.craftengine.proxy.minecraft.world.item.ItemStackTemplateProxy;
import net.momirealms.craftengine.proxy.minecraft.world.item.crafting.CraftingBookCategoryProxy;
import net.momirealms.craftengine.proxy.minecraft.world.item.crafting.CraftingBookInfoProxy;
import net.momirealms.craftengine.proxy.minecraft.world.item.crafting.CraftingInputProxy;
import net.momirealms.craftengine.proxy.minecraft.world.item.crafting.RecipeCommonInfoProxy;
import net.momirealms.craftengine.proxy.minecraft.world.item.crafting.RecipeInputProxy;
import net.momirealms.craftengine.proxy.minecraft.world.item.crafting.ShapelessRecipeProxy;
import net.momirealms.craftengine.proxy.minecraft.world.level.LevelProxy;

/**
 * Dynamically generates a multi-version (1.21.1-26.3) native ShapelessRecipe subclass whose
 * matches/assemble/getRemainingItems delegate directly to a CraftEngine CustomShapelessRecipe
 * and reports isSpecial() == true.
 */
public final class SpecialShapelessFactory {
    private static volatile Constructor<?> generatedConstructor;

    private SpecialShapelessFactory() { }

    public static Object create(CustomShapelessRecipe recipe) {
        List<Ingredient> ingredients = recipe.ingredientsInUse();
        List<Object> visual = ingredients.stream().map(RecipeCompat::toVisualIngredient).toList();
        Object result = recipe.buildVisualOrActualResult(ItemBuildContext.empty()).minecraftItem();
        Object[] arguments;
        if (VersionHelper.isOrAbove26_1) {
            Object common = instantiate(findConstructor(RecipeCommonInfoProxy.CLASS, new Object[] {recipe.showNotification()}),
                    new Object[] {recipe.showNotification()});
            Object category = CraftingBookCategoryProxy.VALUES[recipe.category().ordinal()];
            Object book = instantiate(findConstructor(CraftingBookInfoProxy.CLASS, new Object[] {category, recipe.group()}),
                    new Object[] {category, recipe.group()});
            Object template = ItemStackTemplateProxy.INSTANCE.fromNonEmptyStack(result);
            arguments = new Object[] {common, book, template, visual};
        } else {
            Object category = CraftingBookCategoryProxy.VALUES[recipe.category().ordinal()];
            Object ingredientList = shapelessIngredients(visual);
            arguments = new Object[] {recipe.group(), category, result, ingredientList};
        }
        Constructor<?> ctor = ensureGenerated(arguments);
        Adapter adapter = (Adapter) instantiate(ctor, arguments);
        adapter.setCustomRecipe(recipe);
        return adapter;
    }

    private static Constructor<?> ensureGenerated(Object[] arguments) {
        Constructor<?> cached = generatedConstructor;
        if (cached != null) {
            return cached;
        }
        synchronized (SpecialShapelessFactory.class) {
            if (generatedConstructor != null) {
                return generatedConstructor;
            }
            Class<?> base = ShapelessRecipeProxy.CLASS;
            Constructor<?> parent = findConstructor(base, arguments);
            Class<?> inputClass = VersionHelper.isOrAbove1_21 ? CraftingInputProxy.CLASS : CraftingContainerProxy.CLASS;
            Method matchesMethod = findMethod(base, "matches", inputClass, LevelProxy.CLASS);
            Method remainingMethod = findMethod(base, "getRemainingItems", inputClass);
            if (remainingMethod == null) {
                Class<?> genericInput = VersionHelper.isOrAbove1_21 ? RecipeInputProxy.CLASS : ContainerProxy.CLASS;
                remainingMethod = findMethod(base, "getRemainingItems", genericInput);
            }
            Method assembleMethod = findAssembleMethod(base, inputClass);
            Method isSpecialMethod = findMethod(base, "isSpecial");

            DynamicType.Builder<?> builder = new ByteBuddy(ClassFileVersion.JAVA_V21)
                    .subclass(base, ConstructorStrategy.Default.NO_CONSTRUCTORS)
                    .name(SpecialShapelessFactory.class.getPackageName() + ".GeneratedSpecialShapelessRecipe")
                    .implement(Adapter.class)
                    .defineField("customRecipe", CustomShapelessRecipe.class, Visibility.PRIVATE)
                    .method(ElementMatchers.named("setCustomRecipe")).intercept(FieldAccessor.ofField("customRecipe"))
                    .defineConstructor(Visibility.PUBLIC).withParameters(parent.getParameterTypes())
                    .intercept(MethodCall.invoke(parent).withAllArguments());
            if (matchesMethod != null) {
                builder = builder.method(ElementMatchers.is(matchesMethod))
                        .intercept(MethodDelegation.to(MatchDelegate.class));
            }
            if (assembleMethod != null) {
                builder = builder.method(ElementMatchers.is(assembleMethod))
                        .intercept(MethodDelegation.to(AssembleDelegate.class));
            }
            if (remainingMethod != null) {
                builder = builder.method(ElementMatchers.is(remainingMethod))
                        .intercept(MethodDelegation.to(RemainingDelegate.class));
            }
            if (isSpecialMethod != null) {
                builder = builder.method(ElementMatchers.is(isSpecialMethod))
                        .intercept(FixedValue.value(true));
            }
            if (VersionHelper.isOrAbove1_21_2) {
                Object notPlaceable = resolveNotPlaceable();
                if (notPlaceable != null) {
                    Method createPlacementInfo = findMethod(base, "createPlacementInfo");
                    Method placementInfo = createPlacementInfo != null ? createPlacementInfo : findMethod(base, "placementInfo");
                    if (placementInfo != null) {
                        builder = builder.method(ElementMatchers.is(placementInfo))
                                .intercept(FixedValue.value(notPlaceable));
                    }
                }
                Method displayMethod = findMethod(base, "display");
                if (displayMethod != null) {
                    builder = builder.method(ElementMatchers.is(displayMethod))
                            .intercept(FixedValue.value(List.of()));
                }
            }
            Class<?> generated = builder.make()
                    .load(SpecialShapelessFactory.class.getClassLoader(),
                            ClassLoadingStrategy.UsingLookup.of(MethodHandles.lookup()))
                    .getLoaded();
            generatedConstructor = findConstructor(generated, arguments);
            return generatedConstructor;
        }
    }

    private static Object resolveNotPlaceable() {
        try {
            Class<?> placementInfoClass = Class.forName("net.minecraft.world.item.crafting.PlacementInfo");
            return placementInfoClass.getField("NOT_PLACEABLE").get(null);
        } catch (ReflectiveOperationException absent) {
            return null;
        }
    }

    private static Method findAssembleMethod(Class<?> base, Class<?> inputClass) {
        Method single = findMethod(base, "assemble", inputClass);
        if (single != null) {
            return single;
        }
        Method fallback = null;
        for (Class<?> type = base; type != null; type = type.getSuperclass()) {
            for (Method method : type.getDeclaredMethods()) {
                if ("assemble".equals(method.getName())
                        && !method.isBridge()
                        && !method.isSynthetic()
                        && method.getParameterCount() == 2) {
                    Class<?> first = method.getParameterTypes()[0];
                    if (first.equals(inputClass)) {
                        return method;
                    }
                    if (fallback == null && first.isAssignableFrom(inputClass)) {
                        fallback = method;
                    }
                }
            }
        }
        return fallback;
    }

    @SuppressWarnings("unchecked")
    private static Object shapelessIngredients(List<Object> ingredients) {
        if (VersionHelper.isOrAbove1_21_2) {
            return ingredients;
        }
        List<Object> list = (List<Object>) NonNullListProxy.INSTANCE.withSize(ingredients.size(), RecipeCompat.emptyIngredient());
        for (int index = 0; index < ingredients.size(); index++) {
            list.set(index, ingredients.get(index));
        }
        return list;
    }

    private static Method findMethod(Class<?> base, String name, Class<?>... parameters) {
        for (Class<?> type = base; type != null; type = type.getSuperclass()) {
            try {
                return type.getDeclaredMethod(name, parameters);
            } catch (NoSuchMethodException ignored) {
                // continue walking superclasses
            }
            for (Class<?> iface : type.getInterfaces()) {
                Method found = findMethod(iface, name, parameters);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static Constructor<?> findConstructor(Class<?> type, Object[] arguments) {
        for (Constructor<?> constructor : type.getDeclaredConstructors()) {
            Class<?>[] parameters = constructor.getParameterTypes();
            if (parameters.length == arguments.length && accepts(parameters, arguments)) {
                constructor.setAccessible(true);
                return constructor;
            }
        }
        throw new IllegalArgumentException("No matching constructor for " + type.getName() + " with " + Arrays.toString(arguments));
    }

    private static boolean accepts(Class<?>[] parameters, Object[] arguments) {
        for (int index = 0; index < parameters.length; index++) {
            Class<?> type = parameters[index];
            Object value = arguments[index];
            if (value == null) {
                if (type.isPrimitive()) {
                    return false;
                }
            } else {
                Class<?> wrapped = type.isPrimitive() ? MethodType.methodType(type).wrap().returnType() : type;
                if (!wrapped.isInstance(value)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static Object instantiate(Constructor<?> constructor, Object[] arguments) {
        try {
            return constructor.newInstance(arguments);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot instantiate " + constructor.getDeclaringClass().getName(), error);
        }
    }

    public interface Adapter {
        void setCustomRecipe(CustomShapelessRecipe recipe);
    }

    public static final class MatchDelegate {
        public static boolean matches(@FieldValue("customRecipe") CustomShapelessRecipe recipe,
                                      @Argument(0) Object input,
                                      @Argument(1) Object level) {
            return recipe != null && recipe.matches(RecipeCompat.toCraftEngineInput(input));
        }
    }

    public static final class AssembleDelegate {
        @RuntimeType
        public static Object assemble(@FieldValue("customRecipe") CustomShapelessRecipe recipe,
                                      @Argument(0) Object input) {
            return RecipeCompat.assembleSpecial(recipe, input);
        }
    }

    public static final class RemainingDelegate {
        @RuntimeType
        public static Object remaining(@FieldValue("customRecipe") CustomShapelessRecipe recipe,
                                       @Argument(0) Object input) {
            if (recipe.ingredientCountSupport()) {
                recipe.takeInput(RecipeCompat.toCraftEngineInput(input), 1);
            }
            return RecipeCompat.remainingItems(recipe.id(), input);
        }
    }
}
