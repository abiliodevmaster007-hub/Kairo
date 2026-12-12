package dev.kairo.extension.runtime;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Isolated ClassLoader per extension bundle.
 * Uses parent-first delegation for JDK and shared Kairo public API contracts
 * so extension interfaces share single canonical Class identities,
 * and child-first resolution for the extension JAR and its bundled lib/*.jar dependencies.
 */
public final class ExtensionClassLoader extends URLClassLoader {
    private static final String[] PARENT_FIRST_PREFIXES = {
            "java.",
            "javax.",
            "jdk.",
            "sun.",
            "com.sun.",
            "org.w3c.",
            "org.xml.",
            "dev.kairo.api.",
            "dev.kairo.core.",
            "dev.kairo.annotations.",
            "dev.kairo.components.api.",
            "dev.kairo.ir.",
            "dev.kairo.state.",
            "dev.kairo.events.",
            "dev.kairo.lifecycle.",
            "dev.kairo.layout.",
            "dev.kairo.style.",
            "dev.kairo.renderer.api.",
            "dev.kairo.resources."
    };

    private static final String EXTENSION_SERVICE_PREFIX = "META-INF/services/dev.kairo.api.extension.";

    private final String extensionId;
    private final AtomicBoolean closed = new AtomicBoolean(false);

    public ExtensionClassLoader(String extensionId, URL[] urls, ClassLoader parent) {
        super(urls != null ? urls : new URL[0], parent);
        this.extensionId = extensionId;
    }

    public String extensionId() {
        return extensionId;
    }

    public boolean isClosed() {
        return closed.get();
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        synchronized (getClassLoadingLock(name)) {
            Class<?> alreadyLoaded = findLoadedClass(name);
            if (alreadyLoaded != null) {
                if (resolve) {
                    resolveClass(alreadyLoaded);
                }
                return alreadyLoaded;
            }

            if (isParentFirstPackage(name)) {
                return super.loadClass(name, resolve);
            }

            try {
                Class<?> childClass = findClass(name);
                if (resolve) {
                    resolveClass(childClass);
                }
                return childClass;
            } catch (ClassNotFoundException ignored) {
                return super.loadClass(name, resolve);
            }
        }
    }

    @Override
    public URL getResource(String name) {
        if (name != null && name.startsWith(EXTENSION_SERVICE_PREFIX)) {
            return findResource(name);
        }
        URL local = findResource(name);
        if (local != null) {
            return local;
        }
        ClassLoader parent = getParent();
        return parent != null ? parent.getResource(name) : null;
    }

    @Override
    public Enumeration<URL> getResources(String name) throws IOException {
        if (name != null && name.startsWith(EXTENSION_SERVICE_PREFIX)) {
            return findResources(name);
        }
        List<URL> combined = new ArrayList<>();
        Enumeration<URL> local = findResources(name);
        while (local.hasMoreElements()) {
            combined.add(local.nextElement());
        }
        ClassLoader parent = getParent();
        if (parent != null) {
            Enumeration<URL> parentRes = parent.getResources(name);
            while (parentRes.hasMoreElements()) {
                combined.add(parentRes.nextElement());
            }
        }
        return Collections.enumeration(combined);
    }

    @Override
    public void close() throws IOException {
        if (closed.compareAndSet(false, true)) {
            super.close();
        }
    }

    static boolean isParentFirstPackage(String className) {
        if (className == null) {
            return true;
        }
        for (int i = 0; i < PARENT_FIRST_PREFIXES.length; i++) {
            if (className.startsWith(PARENT_FIRST_PREFIXES[i])) {
                return true;
            }
        }
        return false;
    }
}
