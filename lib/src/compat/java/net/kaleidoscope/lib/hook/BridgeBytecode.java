package net.kaleidoscope.lib.hook;

import java.io.IOException;
import java.io.InputStream;
import net.momirealms.craftengine.libraries.bytebuddy.dynamic.ClassFileLocator;

/**
 * Resolves class bytecode directly from a plugin ClassLoader without delegating to the parent,
 * so single-class server-loader bridges can be injected cleanly into the server ClassLoader.
 */
public final class BridgeBytecode {
    private BridgeBytecode() { }

    public static ClassFileLocator locator(ClassLoader loader) {
        return new ClassFileLocator() {
            @Override
            public Resolution locate(String name) throws IOException {
                String path = name.replace('.', '/') + ".class";
                try (InputStream stream = loader.getResourceAsStream(path)) {
                    return stream == null
                            ? new Resolution.Illegal(name)
                            : new Resolution.Explicit(stream.readAllBytes());
                }
            }

            @Override
            public void close() { }
        };
    }
}
