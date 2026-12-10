package ict.minesunshineone.kaleidoscope.util;

import net.momirealms.craftengine.libraries.bytebuddy.dynamic.ClassFileLocator;

/** Plugin resource isolation does not expose JDK class files through the addon loader. */
public final class BridgeBytecode {
    private BridgeBytecode(){ }
    public static ClassFileLocator locator(ClassLoader plugin){return new ClassFileLocator.Compound(ClassFileLocator.ForClassLoader.of(plugin),ClassFileLocator.ForClassLoader.ofBootLoader(),ClassFileLocator.ForClassLoader.ofPlatformLoader());}
}
