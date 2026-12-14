package net.kaleidoscope.lib.compat;

import java.io.IOException;
import java.io.InputStream;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.instrument.UnmodifiableClassException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import net.momirealms.craftengine.libraries.bytebuddy.ByteBuddy;
import net.momirealms.craftengine.libraries.bytebuddy.matcher.ElementMatchers;

/**
 * Offline contract tests for {@link NativeHookInstaller} instrumentation selection,
 * RedefinitionStrategy error capture, customizer preservation, and explicit retransform fallback.
 */
public final class NativeHookInstallerContracts {
    private NativeHookInstallerContracts() { }

    public static final class DummyTarget {
        public static int value() {
            return 42;
        }
    }

    public static void main(String[] args) throws Exception {
        verifyInstrumentationSelectionPriority();
        verifyRedefinitionErrorCapturedExpectedTypes();
        verifyRedefinitionErrorCapturedTypeMatcher();
        verifyRedefinitionErrorPreservedWithCustomizer();
        verifyExplicitRetransformFallbackWhenMissingFromLoadedClasses();
        verifyExplicitRetransformFallbackCapturesError();
        verifyIgnoredTypeDiagnostics();
        System.out.println("NativeHookInstallerContracts: ALL PASSED");
    }

    private static void verifyInstrumentationSelectionPriority() {
        Instrumentation ceSupported = stubInstrumentation(true);
        Instrumentation ceUnsupported = stubInstrumentation(false);
        Instrumentation existingSupported = stubInstrumentation(true);
        Instrumentation existingUnsupported = stubInstrumentation(false);
        Instrumentation installedSupported = stubInstrumentation(true);
        Instrumentation installedUnsupported = stubInstrumentation(false);

        AtomicBoolean existingCalled = new AtomicBoolean();
        AtomicBoolean installCalled = new AtomicBoolean();
        Instrumentation pickedCe = NativeHookInstaller.selectInstrumentation(
                () -> ceSupported,
                () -> {
                    existingCalled.set(true);
                    return existingSupported;
                },
                () -> {
                    installCalled.set(true);
                    return installedSupported;
                });
        assertSame(ceSupported, pickedCe, "CraftEngine instrumentation preferred first when retransform is supported");
        assertTrue(!existingCalled.get() && !installCalled.get(), "No fallback suppliers called when CraftEngine is supported");

        installCalled.set(false);
        Instrumentation skippedUnsupportedCe = NativeHookInstaller.selectInstrumentation(
                () -> ceUnsupported,
                () -> existingSupported,
                () -> {
                    installCalled.set(true);
                    return installedSupported;
                });
        assertSame(existingSupported, skippedUnsupportedCe, "Skip CraftEngine instrumentation lacking retransform support");
        assertTrue(!installCalled.get(), "Do not install agent when existing ByteBuddyAgent supports retransform");

        Instrumentation skippedUnsupportedExisting = NativeHookInstaller.selectInstrumentation(
                () -> null,
                () -> existingUnsupported,
                () -> installedSupported);
        assertSame(installedSupported, skippedUnsupportedExisting, "Skip existing agent lacking retransform support and install");

        Instrumentation recoveredAfterIllegalState = NativeHookInstaller.selectInstrumentation(
                () -> null,
                () -> {
                    throw new IllegalStateException("No agent");
                },
                () -> installedSupported);
        assertSame(installedSupported, recoveredAfterIllegalState, "Fallback to install when existing agent throws IllegalStateException");

        boolean rejectedUnsupportedInstall = false;
        try {
            NativeHookInstaller.selectInstrumentation(
                    () -> ceUnsupported,
                    () -> existingUnsupported,
                    () -> installedUnsupported);
        } catch (IllegalStateException expected) {
            rejectedUnsupportedInstall = expected.getMessage() != null
                    && expected.getMessage().contains("does not support class retransformation");
        }
        assertTrue(rejectedUnsupportedInstall, "Reject installed instrumentation lacking retransform support");
    }

    private static void verifyRedefinitionErrorCapturedExpectedTypes() {
        UnmodifiableClassException boom = new UnmodifiableClassException("simulated-expected-types-boom");
        FakeInstrumentation fake = new FakeInstrumentation(new Class<?>[]{DummyTarget.class}, boom);
        try {
            NativeHookInstaller.retransform(
                    fake.proxy(),
                    "Test expected types",
                    Set.of(DummyTarget.class.getName()),
                    false,
                    null,
                    (builder, type, loader, module, domain) -> builder);
            throw new AssertionError("Expected IllegalStateException when retransformClasses fails");
        } catch (IllegalStateException expected) {
            assertSame(boom, expected.getCause(), "RedefinitionStrategy.Listener.onError must capture retransform failure");
            assertContains(expected.getMessage(), "transformed=[]", "message reports transformed set");
            assertContains(expected.getMessage(), "expected=[" + DummyTarget.class.getName() + "]", "message reports expected set");
            assertContains(expected.getMessage(), "ignored=[]", "message reports ignored set");
            assertContains(expected.getMessage(), "inst=", "message reports instrumentation class");
            assertContains(expected.getMessage(), "retransformSupported=true", "message reports retransform capability");
            assertTrue(fake.transformers.isEmpty(), "failed hook must reset and remove transformer");
        }
    }

    private static void verifyRedefinitionErrorCapturedTypeMatcher() {
        UnmodifiableClassException boom = new UnmodifiableClassException("simulated-matcher-boom");
        FakeInstrumentation fake = new FakeInstrumentation(new Class<?>[]{DummyTarget.class}, boom);
        try {
            NativeHookInstaller.retransform(
                    fake.proxy(),
                    "Test matcher",
                    ElementMatchers.named(DummyTarget.class.getName()),
                    1,
                    false,
                    null,
                    (builder, type, loader, module, domain) -> builder);
            throw new AssertionError("Expected IllegalStateException when matcher retransformClasses fails");
        } catch (IllegalStateException expected) {
            assertSame(boom, expected.getCause(), "Matcher overload must capture RedefinitionStrategy.Listener.onError failure");
            assertContains(expected.getMessage(), "transformed=0", "message reports transformed count");
            assertContains(expected.getMessage(), "expected=1", "message reports expected count");
            assertContains(expected.getMessage(), "retransformSupported=true", "message reports retransform capability");
            assertTrue(fake.transformers.isEmpty(), "failed matcher hook must reset and remove transformer");
        }
    }

    private static void verifyRedefinitionErrorPreservedWithCustomizer() {
        UnmodifiableClassException boom = new UnmodifiableClassException("simulated-customizer-boom");
        FakeInstrumentation fake = new FakeInstrumentation(new Class<?>[]{DummyTarget.class}, boom);
        try {
            NativeHookInstaller.retransform(
                    fake.proxy(),
                    "Test customizer",
                    Set.of(DummyTarget.class.getName()),
                    false,
                    agentBuilder -> agentBuilder.with(new ByteBuddy().ignore(ElementMatchers.none())),
                    (builder, type, loader, module, domain) -> builder);
            throw new AssertionError("Expected IllegalStateException with customizer");
        } catch (IllegalStateException expected) {
            assertSame(boom, expected.getCause(), "Customizer must not clobber RedefinitionStrategy.Listener error capture");
        }
    }

    private static void verifyExplicitRetransformFallbackWhenMissingFromLoadedClasses() {
        FakeInstrumentation fake = new FakeInstrumentation(new Class<?>[0], null);
        NativeHookInstaller.InstalledHook hook = NativeHookInstaller.retransform(
                fake.proxy(),
                "Test explicit fallback",
                Set.of(DummyTarget.class.getName()),
                false,
                null,
                (builder, type, loader, module, domain) -> builder);
        assertEquals(1, fake.retransformCalls.get(), "Explicit retransform fallback must invoke retransformClasses once");
        assertTrue(fake.retransformedClasses.contains(DummyTarget.class), "Explicit retry must target DummyTarget");
        assertEquals(1, fake.transformers.size(), "Installed hook keeps transformer registered");
        hook.close();
        assertTrue(fake.transformers.isEmpty(), "Closing installed hook removes transformer");
    }

    private static void verifyExplicitRetransformFallbackCapturesError() {
        UnmodifiableClassException retryBoom = new UnmodifiableClassException("simulated-retry-boom");
        FakeInstrumentation fake = new FakeInstrumentation(new Class<?>[0], retryBoom);
        try {
            NativeHookInstaller.retransform(
                    fake.proxy(),
                    "Test explicit fallback error",
                    Set.of(DummyTarget.class.getName()),
                    false,
                    null,
                    (builder, type, loader, module, domain) -> builder);
            throw new AssertionError("Expected IllegalStateException when explicit retransform fallback fails");
        } catch (IllegalStateException expected) {
            assertSame(retryBoom, expected.getCause(), "Explicit retransform fallback must capture thrown exception");
            assertEquals(1, fake.retransformCalls.get(), "Explicit retry invoked retransformClasses");
            assertTrue(fake.transformers.isEmpty(), "Failed retry must reset transformer");
        }
    }

    private static void verifyIgnoredTypeDiagnostics() {
        FakeInstrumentation fake = new FakeInstrumentation(new Class<?>[]{DummyTarget.class}, null);
        try {
            NativeHookInstaller.retransform(
                    fake.proxy(),
                    "Test ignored diagnostics",
                    Set.of(DummyTarget.class.getName()),
                    false,
                    agentBuilder -> agentBuilder.ignore(ElementMatchers.named(DummyTarget.class.getName())),
                    (builder, type, loader, module, domain) -> builder);
            throw new AssertionError("Expected IllegalStateException when target type is ignored");
        } catch (IllegalStateException expected) {
            assertContains(expected.getMessage(), "ignored=[" + DummyTarget.class.getName() + "]",
                    "Diagnostics must list ignored expected types");
        }
    }

    private static Instrumentation stubInstrumentation(boolean retransformSupported) {
        return (Instrumentation) Proxy.newProxyInstance(
                Instrumentation.class.getClassLoader(),
                new Class<?>[]{Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isRetransformClassesSupported" -> retransformSupported;
                    case "toString" -> "StubInstrumentation(retransform=" + retransformSupported + ")";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static final class FakeInstrumentation {
        private final Class<?>[] initiallyLoaded;
        private final Throwable retransformFailure;
        final List<ClassFileTransformer> transformers = new CopyOnWriteArrayList<>();
        final List<Class<?>> retransformedClasses = new CopyOnWriteArrayList<>();
        final AtomicInteger retransformCalls = new AtomicInteger();

        private FakeInstrumentation(Class<?>[] initiallyLoaded, Throwable retransformFailure) {
            this.initiallyLoaded = initiallyLoaded;
            this.retransformFailure = retransformFailure;
        }

        Instrumentation proxy() {
            return (Instrumentation) Proxy.newProxyInstance(
                    Instrumentation.class.getClassLoader(),
                    new Class<?>[]{Instrumentation.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "isRetransformClassesSupported" -> true;
                        case "isRedefineClassesSupported" -> false;
                        case "isModifiableClass" -> args[0] instanceof Class<?> cls && !cls.isPrimitive() && !cls.isArray();
                        case "getAllLoadedClasses" -> this.initiallyLoaded.clone();
                        case "addTransformer" -> {
                            this.transformers.add((ClassFileTransformer) args[0]);
                            yield null;
                        }
                        case "removeTransformer" -> this.transformers.remove(args[0]);
                        case "retransformClasses" -> {
                            this.retransformCalls.incrementAndGet();
                            Class<?>[] targets = (Class<?>[]) args[0];
                            if (this.retransformFailure != null) {
                                throw this.retransformFailure;
                            }
                            for (Class<?> target : targets) {
                                this.retransformedClasses.add(target);
                                byte[] bytecode = readClassBytes(target);
                                String internalName = target.getName().replace('.', '/');
                                for (ClassFileTransformer transformer : new ArrayList<>(this.transformers)) {
                                    byte[] transformed = transformer.transform(
                                            target.getClassLoader(),
                                            internalName,
                                            target,
                                            target.getProtectionDomain(),
                                            bytecode);
                                    if (transformed != null) {
                                        bytecode = transformed;
                                    }
                                }
                            }
                            yield null;
                        }
                        case "toString" -> "FakeInstrumentation";
                        case "hashCode" -> System.identityHashCode(proxy);
                        case "equals" -> proxy == args[0];
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }

        private static byte[] readClassBytes(Class<?> target) throws IOException {
            String resource = target.getName().replace('.', '/') + ".class";
            try (InputStream stream = target.getClassLoader().getResourceAsStream(resource)) {
                if (stream == null) {
                    throw new IOException("Missing class resource: " + resource);
                }
                return stream.readAllBytes();
            }
        }
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void assertSame(Object expected, Object actual, String message) {
        if (expected != actual) {
            throw new AssertionError(message + " (expected=" + expected + ", actual=" + actual + ")");
        }
    }

    private static void assertEquals(int expected, int actual, String message) {
        if (expected != actual) {
            throw new AssertionError(message + " (expected=" + expected + ", actual=" + actual + ")");
        }
    }

    private static void assertContains(String haystack, String needle, String message) {
        if (haystack == null || !haystack.contains(needle)) {
            throw new AssertionError(message + " (expected substring '" + needle + "' in '" + haystack + "')");
        }
    }
}
