package dev.kairo.extension.runtime;

import dev.kairo.api.extension.ExtensionException;
import dev.kairo.api.extension.ExtensionLifecycleState;
import dev.kairo.api.extension.ExtensionMetadata;
import dev.kairo.api.extension.ExtensionPermission;
import dev.kairo.api.extension.ExtensionSnapshot;
import dev.kairo.api.extension.ExtensionTrustPolicy;
import dev.kairo.api.extension.IntegrationRegistry;
import dev.kairo.api.extension.KairoExtension;
import dev.kairo.api.extension.KairoPlugin;
import dev.kairo.api.extension.RendererDelegateRegistry;
import dev.kairo.api.extension.ServiceRegistry;
import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.core.CapabilityRegistry;
import dev.kairo.core.KairoVersion;
import dev.kairo.runtime.KairoRuntime;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.net.URL;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Central orchestrator for Kairo dynamic extensions: discovery, metadata/SemVer validation,
 * topological dependency resolution, isolated ClassLoader lifecycle, component/service/integration registration,
 * controlled unloading, and hot-reload coordination.
 */
public final class ExtensionManager {
    @FunctionalInterface
    public interface ExtensionChangeListener {
        void onExtensionLifecycleChanged(String extensionId, ExtensionLifecycleState newState);
    }

    private static final class ManagedExtension {
        ExtensionMetadata metadata;
        Path bundleDir;
        Path standaloneJar;
        boolean classpathBacked;
        ExtensionLifecycleState state;
        ExtensionClassLoader classLoader;
        KairoExtension instance;
        ScopedKairoContext context;
        String lastError = "";

        ManagedExtension(ExtensionMetadata metadata, Path bundleDir, Path standaloneJar, boolean classpathBacked) {
            this.metadata = metadata;
            this.bundleDir = bundleDir;
            this.standaloneJar = standaloneJar;
            this.classpathBacked = classpathBacked;
            this.state = ExtensionLifecycleState.DISCOVERED;
        }

        ExtensionSnapshot toSnapshot() {
            String src = bundleDir != null
                    ? bundleDir.toString()
                    : (standaloneJar != null ? standaloneJar.toString() : "classpath");
            List<String> comps = context != null ? context.registeredComponents() : Collections.emptyList();
            List<String> svcs = context != null ? context.registeredServices() : Collections.emptyList();
            List<String> ints = context != null ? context.registeredIntegrations() : Collections.emptyList();
            return new ExtensionSnapshot(metadata, state, src, comps, svcs, ints, lastError);
        }
    }

    private final ComponentRegistry componentRegistry;
    private final CapabilityRegistry capabilityRegistry;
    private final RendererDelegateRegistry delegateRegistry;
    private final DefaultServiceRegistry serviceRegistry = new DefaultServiceRegistry();
    private final DefaultIntegrationRegistry integrationRegistry = new DefaultIntegrationRegistry();
    private final String hostKairoVersion;
    private final ClassLoader hostClassLoader;
    private final ExtensionTrustPolicy trustPolicy;
    private final Consumer<String> logger;

    private final Map<String, ManagedExtension> extensions = new LinkedHashMap<>();
    private final List<String> resolvedOrder = new ArrayList<>();
    private final CopyOnWriteArrayList<ExtensionChangeListener> changeListeners = new CopyOnWriteArrayList<>();

    public ExtensionManager() {
        this(new ComponentRegistry(), new CapabilityRegistry(), new RendererDelegateRegistry(), KairoVersion.VERSION);
    }

    public ExtensionManager(ComponentRegistry componentRegistry, CapabilityRegistry capabilityRegistry) {
        this(componentRegistry, capabilityRegistry, ExtensionTrustPolicy.PERMISSIVE);
    }

    public ExtensionManager(
            ComponentRegistry componentRegistry,
            CapabilityRegistry capabilityRegistry,
            ExtensionTrustPolicy trustPolicy) {
        this(componentRegistry, capabilityRegistry, new RendererDelegateRegistry(), KairoVersion.VERSION,
                ExtensionManager.class.getClassLoader(), trustPolicy, null);
    }

    public ExtensionManager(
            ComponentRegistry componentRegistry,
            CapabilityRegistry capabilityRegistry,
            RendererDelegateRegistry delegateRegistry,
            String hostKairoVersion) {
        this(componentRegistry, capabilityRegistry, delegateRegistry, hostKairoVersion,
                ExtensionManager.class.getClassLoader(), ExtensionTrustPolicy.PERMISSIVE, null);
    }

    public ExtensionManager(
            ComponentRegistry componentRegistry,
            CapabilityRegistry capabilityRegistry,
            RendererDelegateRegistry delegateRegistry,
            String hostKairoVersion,
            ClassLoader hostClassLoader,
            Consumer<String> logger) {
        this(componentRegistry, capabilityRegistry, delegateRegistry, hostKairoVersion,
                hostClassLoader, ExtensionTrustPolicy.PERMISSIVE, logger);
    }

    public ExtensionManager(
            ComponentRegistry componentRegistry,
            CapabilityRegistry capabilityRegistry,
            RendererDelegateRegistry delegateRegistry,
            String hostKairoVersion,
            ClassLoader hostClassLoader,
            ExtensionTrustPolicy trustPolicy,
            Consumer<String> logger) {
        this.componentRegistry = Objects.requireNonNull(componentRegistry, "componentRegistry cannot be null");
        this.capabilityRegistry = Objects.requireNonNull(capabilityRegistry, "capabilityRegistry cannot be null");
        this.delegateRegistry = Objects.requireNonNull(delegateRegistry, "delegateRegistry cannot be null");
        this.hostKairoVersion = (hostKairoVersion == null || hostKairoVersion.trim().isEmpty())
                ? KairoVersion.VERSION
                : hostKairoVersion.trim();
        this.hostClassLoader = hostClassLoader != null ? hostClassLoader : ExtensionManager.class.getClassLoader();
        this.trustPolicy = trustPolicy != null ? trustPolicy : ExtensionTrustPolicy.PERMISSIVE;
        this.logger = logger != null ? logger : msg -> {};
    }

    public ExtensionTrustPolicy trustPolicy() {
        return trustPolicy;
    }

    public ComponentRegistry componentRegistry() {
        return componentRegistry;
    }

    public CapabilityRegistry capabilityRegistry() {
        return capabilityRegistry;
    }

    public RendererDelegateRegistry rendererDelegates() {
        return delegateRegistry;
    }

    public ServiceRegistry services() {
        return serviceRegistry;
    }

    public IntegrationRegistry integrations() {
        return integrationRegistry;
    }

    public String hostKairoVersion() {
        return hostKairoVersion;
    }

    public void addChangeListener(ExtensionChangeListener listener) {
        if (listener != null) {
            changeListeners.add(listener);
        }
    }

    public void removeChangeListener(ExtensionChangeListener listener) {
        changeListeners.remove(listener);
    }

    /**
     * Connects this ExtensionManager to a KairoRuntime so renderer delegates and lifecycle reloads
     * invalidate runtime caches and trigger recomputation automatically.
     */
    public AutoCloseable attachRuntime(KairoRuntime runtime) {
        Objects.requireNonNull(runtime, "runtime cannot be null");
        runtime.setRendererDelegateRegistry(delegateRegistry);
        ExtensionChangeListener listener = (extId, newState) -> {
            if (newState == ExtensionLifecycleState.ACTIVE || newState == ExtensionLifecycleState.UNLOADED) {
                runtime.notifyExtensionsChanged();
            }
        };
        addChangeListener(listener);
        return () -> removeChangeListener(listener);
    }

    public synchronized List<ExtensionMetadata> discover(Path extensionsRootDir) {
        if (extensionsRootDir == null || !Files.isDirectory(extensionsRootDir)) {
            return Collections.emptyList();
        }
        List<Path> candidates = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(extensionsRootDir)) {
            for (Path entry : stream) {
                candidates.add(entry);
            }
        } catch (IOException ex) {
            throw new ExtensionException("Failed to scan extensions directory '" + extensionsRootDir + "'", ex);
        }
        candidates.sort(Comparator.comparing(p -> p.getFileName().toString()));

        List<ExtensionMetadata> discovered = new ArrayList<>();
        for (Path entry : candidates) {
            if (Files.isDirectory(entry) && Files.isRegularFile(entry.resolve("extension.json"))) {
                discovered.add(discoverExtension(entry));
            } else if (Files.isRegularFile(entry)
                    && entry.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar")) {
                ExtensionMetadata jarMeta = tryReadJarManifest(entry);
                if (jarMeta != null) {
                    registerDiscovered(new ManagedExtension(jarMeta, null, entry.toAbsolutePath().normalize(), false));
                    discovered.add(jarMeta);
                }
            }
        }
        return Collections.unmodifiableList(discovered);
    }

    public synchronized ExtensionMetadata discoverExtension(Path extensionDir) {
        if (extensionDir == null || !Files.isDirectory(extensionDir)) {
            throw new ExtensionException("Extension directory does not exist: " + extensionDir);
        }
        Path normalized = extensionDir.toAbsolutePath().normalize();
        Path manifest = normalized.resolve("extension.json");
        ExtensionMetadata meta = ExtensionManifestParser.parseFile(manifest);
        registerDiscovered(new ManagedExtension(meta, normalized, null, false));
        return meta;
    }

    public synchronized List<ExtensionMetadata> discoverClasspath() {
        return discoverClasspath(hostClassLoader);
    }

    public synchronized List<ExtensionMetadata> discoverClasspath(ClassLoader loader) {
        ClassLoader effective = loader != null ? loader : hostClassLoader;
        ServiceLoader<KairoExtension> serviceLoader = ServiceLoader.load(KairoExtension.class, effective);
        List<ExtensionMetadata> discovered = new ArrayList<>();
        for (KairoExtension ext : serviceLoader) {
            ExtensionMetadata meta = resolveClasspathMetadata(ext);
            ManagedExtension existing = extensions.get(meta.id());
            if (existing != null && existing.state != ExtensionLifecycleState.UNLOADED) {
                continue;
            }
            ManagedExtension managed = new ManagedExtension(meta, null, null, true);
            managed.instance = ext;
            registerDiscovered(managed);
            discovered.add(meta);
        }
        return Collections.unmodifiableList(discovered);
    }

    /**
     * Registers a pre-linked static extension for AOT runtimes (such as iOS / GraalVM Native Image)
     * without dynamic JAR loading or runtime reflection.
     */
    public synchronized ExtensionMetadata registerStatic(ExtensionMetadata metadata, KairoExtension instance) {
        Objects.requireNonNull(metadata, "metadata cannot be null");
        Objects.requireNonNull(instance, "instance cannot be null");
        ManagedExtension existing = extensions.get(metadata.id());
        if (existing != null && existing.state != ExtensionLifecycleState.UNLOADED) {
            throw new ExtensionException(metadata.id(),
                    "Duplicate extension id '" + metadata.id() + "' is already registered in state " + existing.state);
        }
        ManagedExtension managed = new ManagedExtension(metadata, null, null, true);
        managed.instance = instance;
        registerDiscovered(managed);
        return metadata;
    }

    /**
     * Discovers all extensions registered in a compile-time {@link StaticExtensionRegistry}.
     * Safe under strict W^X / no-JIT policies on iOS 16+.
     */
    public synchronized List<ExtensionMetadata> discoverStatic(StaticExtensionRegistry registry) {
        if (registry == null) {
            return Collections.emptyList();
        }
        List<ExtensionMetadata> discovered = new ArrayList<>();
        for (StaticExtensionRegistry.StaticEntry entry : registry.entries()) {
            String id = entry.metadata().id();
            ManagedExtension existing = extensions.get(id);
            if (existing != null && existing.state != ExtensionLifecycleState.UNLOADED) {
                continue;
            }
            KairoExtension instance = entry.factory().get();
            if (instance == null) {
                throw new ExtensionException(id, "Static extension factory returned null for '" + id + "'");
            }
            discovered.add(registerStatic(entry.metadata(), instance));
        }
        return Collections.unmodifiableList(discovered);
    }

    private void registerDiscovered(ManagedExtension entry) {
        String id = entry.metadata.id();
        ManagedExtension existing = extensions.get(id);
        if (existing != null && existing.state != ExtensionLifecycleState.UNLOADED) {
            throw new ExtensionException(id, "Duplicate extension id '" + id + "' is already registered in state " + existing.state);
        }
        extensions.put(id, entry);
        notifyListeners(id, ExtensionLifecycleState.DISCOVERED);
    }

    public synchronized List<String> validateAll() {
        Map<String, ExtensionMetadata> activeOrPending = new LinkedHashMap<>();
        for (Map.Entry<String, ManagedExtension> entry : extensions.entrySet()) {
            ManagedExtension ext = entry.getValue();
            if (ext.state != ExtensionLifecycleState.UNLOADED) {
                activeOrPending.put(entry.getKey(), ext.metadata);
            }
        }
        List<String> sortedIds = ExtensionDependencyResolver.validateAndSort(activeOrPending, hostKairoVersion);
        resolvedOrder.clear();
        resolvedOrder.addAll(sortedIds);

        for (String id : sortedIds) {
            ManagedExtension ext = extensions.get(id);
            if (ext.state == ExtensionLifecycleState.DISCOVERED) {
                ext.state = ExtensionLifecycleState.VALIDATED;
                notifyListeners(id, ExtensionLifecycleState.VALIDATED);
            }
        }
        return Collections.unmodifiableList(new ArrayList<>(resolvedOrder));
    }

    public synchronized void loadAll() {
        ensureOrderComputed();
        for (String id : resolvedOrder) {
            ManagedExtension ext = extensions.get(id);
            if (ext != null && ext.state == ExtensionLifecycleState.VALIDATED) {
                loadSingle(ext);
            }
        }
    }

    public synchronized void initializeAll() {
        ensureOrderComputed();
        for (String id : resolvedOrder) {
            ManagedExtension ext = extensions.get(id);
            if (ext != null && ext.state == ExtensionLifecycleState.LOADED) {
                initializeSingle(ext);
            }
        }
    }

    public synchronized void activateAll() {
        ensureOrderComputed();
        for (String id : resolvedOrder) {
            ManagedExtension ext = extensions.get(id);
            if (ext != null && ext.state == ExtensionLifecycleState.INITIALIZED) {
                activateSingle(ext);
            }
        }
    }

    public synchronized List<ExtensionSnapshot> startAll(Path extensionsRootDir) {
        if (extensionsRootDir != null) {
            discover(extensionsRootDir);
        }
        validateAll();
        loadAll();
        initializeAll();
        activateAll();
        return listExtensions();
    }

    public synchronized ExtensionSnapshot loadAndActivate(Path extensionDir) {
        ExtensionMetadata meta = discoverExtension(extensionDir);
        validateAll();
        ManagedExtension ext = extensions.get(meta.id());
        if (ext.state == ExtensionLifecycleState.VALIDATED) {
            loadSingle(ext);
        }
        if (ext.state == ExtensionLifecycleState.LOADED) {
            initializeSingle(ext);
        }
        if (ext.state == ExtensionLifecycleState.INITIALIZED) {
            activateSingle(ext);
        }
        return ext.toSnapshot();
    }

    public synchronized void stop(String extensionId) {
        ManagedExtension target = requireExtension(extensionId);
        if (target.state == ExtensionLifecycleState.STOPPED || target.state == ExtensionLifecycleState.UNLOADED) {
            return;
        }
        List<String> dependents = findReverseDependents(extensionId);
        for (String depId : dependents) {
            ManagedExtension dep = extensions.get(depId);
            if (dep != null && dep.state == ExtensionLifecycleState.ACTIVE) {
                stopSingle(dep);
            }
        }
        if (target.state == ExtensionLifecycleState.ACTIVE
                || target.state == ExtensionLifecycleState.INITIALIZED
                || target.state == ExtensionLifecycleState.LOADED) {
            stopSingle(target);
        }
    }

    public synchronized void unload(String extensionId) {
        ManagedExtension target = requireExtension(extensionId);
        if (target.state == ExtensionLifecycleState.UNLOADED) {
            return;
        }
        List<String> dependents = findReverseDependents(extensionId);
        for (String depId : dependents) {
            ManagedExtension dep = extensions.get(depId);
            if (dep != null && dep.state != ExtensionLifecycleState.UNLOADED) {
                unloadSingle(dep);
            }
        }
        unloadSingle(target);
    }

    public synchronized ExtensionSnapshot reload(String extensionId) {
        ManagedExtension target = requireExtension(extensionId);
        if (target.classpathBacked || target.bundleDir == null) {
            throw new ExtensionException(extensionId, "Hot-reload is only supported for directory-packaged extensions");
        }
        List<String> dependents = findReverseDependents(extensionId);
        List<Path> dependentBundleDirs = new ArrayList<>();
        for (String depId : dependents) {
            ManagedExtension dep = extensions.get(depId);
            if (dep != null && dep.bundleDir != null && dep.state != ExtensionLifecycleState.UNLOADED) {
                dependentBundleDirs.add(dep.bundleDir);
            }
        }
        Path targetBundleDir = target.bundleDir;

        unload(extensionId);
        discoverExtension(targetBundleDir);
        for (Path depDir : dependentBundleDirs) {
            discoverExtension(depDir);
        }
        validateAll();
        loadAll();
        initializeAll();
        activateAll();
        return getExtension(extensionId);
    }

    public synchronized void shutdownAll() {
        List<String> order = resolvedOrder.isEmpty()
                ? new ArrayList<>(extensions.keySet())
                : new ArrayList<>(resolvedOrder);
        Collections.reverse(order);
        for (String id : order) {
            ManagedExtension ext = extensions.get(id);
            if (ext != null && ext.state != ExtensionLifecycleState.UNLOADED) {
                unloadSingle(ext);
            }
        }
    }

    public synchronized ExtensionLifecycleState stateOf(String extensionId) {
        ManagedExtension ext = extensions.get(extensionId);
        return ext != null ? ext.state : null;
    }

    public synchronized ExtensionSnapshot getExtension(String extensionId) {
        ManagedExtension ext = extensions.get(extensionId);
        return ext != null ? ext.toSnapshot() : null;
    }

    public synchronized List<ExtensionSnapshot> listExtensions() {
        List<ExtensionSnapshot> snapshots = new ArrayList<>(extensions.size());
        for (ManagedExtension ext : extensions.values()) {
            snapshots.add(ext.toSnapshot());
        }
        return Collections.unmodifiableList(snapshots);
    }

    synchronized String findExtensionIdByBundleDir(Path bundleDir) {
        if (bundleDir == null) {
            return null;
        }
        Path norm = bundleDir.toAbsolutePath().normalize();
        for (ManagedExtension ext : extensions.values()) {
            if (ext.state != ExtensionLifecycleState.UNLOADED && norm.equals(ext.bundleDir)) {
                return ext.metadata.id();
            }
        }
        return null;
    }

    private void ensureOrderComputed() {
        if (resolvedOrder.size() != countNonUnloaded()) {
            validateAll();
        }
    }

    private int countNonUnloaded() {
        int count = 0;
        for (ManagedExtension ext : extensions.values()) {
            if (ext.state != ExtensionLifecycleState.UNLOADED) {
                count++;
            }
        }
        return count;
    }

    private void loadSingle(ManagedExtension ext) {
        String id = ext.metadata.id();
        try {
            if (!ext.classpathBacked) {
                URL[] urls = collectJarUrls(ext);
                ExtensionClassLoader loader = new ExtensionClassLoader(id, urls, hostClassLoader);
                ext.classLoader = loader;
                ext.instance = instantiateExtension(ext.metadata, loader);
            } else if (ext.instance == null) {
                ext.instance = instantiateExtension(ext.metadata, hostClassLoader);
            }
            ext.state = ExtensionLifecycleState.LOADED;
            notifyListeners(id, ExtensionLifecycleState.LOADED);
        } catch (RuntimeException ex) {
            ext.lastError = ex.getMessage() != null ? ex.getMessage() : ex.toString();
            closeClassLoaderQuietly(ext);
            if (ex instanceof ExtensionException extEx) {
                throw extEx;
            }
            throw new ExtensionException(id, "Failed to load extension: " + ext.lastError, ex);
        }
    }

    private void initializeSingle(ManagedExtension ext) {
        String id = ext.metadata.id();
        try {
            ScopedKairoContext context = new ScopedKairoContext(
                    hostKairoVersion,
                    ext.metadata,
                    componentRegistry,
                    delegateRegistry,
                    serviceRegistry,
                    integrationRegistry,
                    capabilityRegistry,
                    trustPolicy,
                    logger
            );
            ext.context = context;
            ext.instance.initialize(context);
            ext.state = ExtensionLifecycleState.INITIALIZED;
            notifyListeners(id, ExtensionLifecycleState.INITIALIZED);
        } catch (RuntimeException ex) {
            ext.lastError = ex.getMessage() != null ? ex.getMessage() : ex.toString();
            throw new ExtensionException(id, "Failed to initialize extension: " + ext.lastError, ex);
        }
    }

    private void activateSingle(ManagedExtension ext) {
        String id = ext.metadata.id();
        try {
            ext.instance.register();
            if (ext.context != null) {
                ext.context.startOwnedServicesAndIntegrations();
            }
            if (ext.instance instanceof KairoPlugin plugin) {
                plugin.onActivate();
            }
            ext.state = ExtensionLifecycleState.ACTIVE;
            notifyListeners(id, ExtensionLifecycleState.ACTIVE);
        } catch (RuntimeException ex) {
            ext.lastError = ex.getMessage() != null ? ex.getMessage() : ex.toString();
            if (ext.context != null) {
                ext.context.cleanupAll();
            }
            throw new ExtensionException(id, "Failed to activate extension: " + ext.lastError, ex);
        }
    }

    private void stopSingle(ManagedExtension ext) {
        String id = ext.metadata.id();
        if (ext.state == ExtensionLifecycleState.STOPPED || ext.state == ExtensionLifecycleState.UNLOADED) {
            return;
        }
        try {
            if (ext.instance instanceof KairoPlugin plugin) {
                plugin.onStop();
            }
            if (ext.context != null) {
                ext.context.stopOwnedServicesAndIntegrations();
            }
        } catch (RuntimeException ex) {
            ext.lastError = ex.getMessage() != null ? ex.getMessage() : ex.toString();
        }
        ext.state = ExtensionLifecycleState.STOPPED;
        notifyListeners(id, ExtensionLifecycleState.STOPPED);
    }

    private void unloadSingle(ManagedExtension ext) {
        String id = ext.metadata.id();
        if (ext.state == ExtensionLifecycleState.UNLOADED) {
            return;
        }
        if (ext.state != ExtensionLifecycleState.STOPPED) {
            stopSingle(ext);
        }
        try {
            if (ext.instance != null) {
                ext.instance.shutdown();
            }
        } catch (RuntimeException ex) {
            ext.lastError = ex.getMessage() != null ? ex.getMessage() : ex.toString();
        } finally {
            if (ext.context != null) {
                ext.context.cleanupAll();
                ext.context = null;
            }
            ext.instance = null;
            closeClassLoaderQuietly(ext);
            ext.state = ExtensionLifecycleState.UNLOADED;
            notifyListeners(id, ExtensionLifecycleState.UNLOADED);
        }
    }

    private void closeClassLoaderQuietly(ManagedExtension ext) {
        if (ext.classLoader != null) {
            try {
                ext.classLoader.close();
            } catch (IOException ignored) {
                // Best-effort ClassLoader handle cleanup
            } finally {
                ext.classLoader = null;
            }
        }
    }

    private URL[] collectJarUrls(ManagedExtension ext) {
        List<URL> urls = new ArrayList<>();
        try {
            if (ext.standaloneJar != null && Files.isRegularFile(ext.standaloneJar)) {
                urls.add(ext.standaloneJar.toUri().toURL());
                return urls.toArray(new URL[0]);
            }
            Path dir = ext.bundleDir;
            List<Path> rootJars = new ArrayList<>();
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "*.jar")) {
                for (Path p : stream) {
                    if (Files.isRegularFile(p)) {
                        rootJars.add(p);
                    }
                }
            }
            rootJars.sort(Comparator.comparing(p -> p.getFileName().toString()));
            for (Path jar : rootJars) {
                urls.add(jar.toUri().toURL());
            }

            Path classesDir = dir.resolve("classes");
            if (Files.isDirectory(classesDir)) {
                urls.add(classesDir.toUri().toURL());
            }

            Path libDir = dir.resolve("lib");
            if (Files.isDirectory(libDir)) {
                List<Path> libJars = new ArrayList<>();
                try (DirectoryStream<Path> stream = Files.newDirectoryStream(libDir, "*.jar")) {
                    for (Path p : stream) {
                        if (Files.isRegularFile(p)) {
                            libJars.add(p);
                        }
                    }
                }
                libJars.sort(Comparator.comparing(p -> p.getFileName().toString()));
                for (Path jar : libJars) {
                    urls.add(jar.toUri().toURL());
                }
            }
        } catch (IOException ex) {
            throw new ExtensionException(ext.metadata.id(), "Failed to scan JAR files: " + ex.getMessage(), ex);
        }
        if (urls.isEmpty() && ext.metadata.discoveryMode() == ExtensionMetadata.DiscoveryMode.MANIFEST) {
            throw new ExtensionException(ext.metadata.id(), "No extension JARs found in " + ext.bundleDir);
        }
        return urls.toArray(new URL[0]);
    }

    private KairoExtension instantiateExtension(ExtensionMetadata metadata, ClassLoader loader) {
        String id = metadata.id();
        String entryPoint = metadata.entryPoint();
        if (metadata.discoveryMode() != ExtensionMetadata.DiscoveryMode.SERVICE_LOADER
                && entryPoint != null && !entryPoint.trim().isEmpty()) {
            try {
                Class<?> rawClass = Class.forName(entryPoint.trim(), true, loader);
                if (!KairoExtension.class.isAssignableFrom(rawClass)) {
                    throw new ExtensionException(id, "Entry point '" + entryPoint + "' does not implement KairoExtension");
                }
                Constructor<?> ctor = rawClass.getDeclaredConstructor();
                if (!ctor.isAccessible()) {
                    ctor.setAccessible(true);
                }
                return (KairoExtension) ctor.newInstance();
            } catch (ExtensionException ex) {
                throw ex;
            } catch (Exception ex) {
                throw new ExtensionException(id, "Failed to load entryPoint '" + entryPoint + "': " + ex.getMessage(), ex);
            }
        }

        ServiceLoader<KairoExtension> sl = ServiceLoader.load(KairoExtension.class, loader);
        Iterator<KairoExtension> it = sl.iterator();
        if (it.hasNext()) {
            return it.next();
        }
        throw new ExtensionException(id, "No KairoExtension entryPoint or ServiceLoader provider found");
    }

    private ExtensionMetadata resolveClasspathMetadata(KairoExtension ext) {
        String fqcn = ext.getClass().getName();
        String resourceName = "META-INF/kairo/extensions/" + fqcn + ".json";
        try (InputStream in = ext.getClass().getClassLoader().getResourceAsStream(resourceName)) {
            if (in != null) {
                return ExtensionManifestParser.parseStream(in);
            }
        } catch (IOException ignored) {
            // Fall back to convention metadata
        }
        String id = ext instanceof KairoPlugin plugin && plugin.pluginId() != null && !plugin.pluginId().trim().isEmpty()
                ? plugin.pluginId().trim()
                : ext.getClass().getSimpleName().toLowerCase(Locale.ROOT);
        return new ExtensionMetadata(
                id,
                ext.getClass().getSimpleName(),
                "1.0.0",
                "*",
                fqcn,
                "Classpath ServiceLoader extension",
                "",
                Collections.emptyList(),
                ExtensionMetadata.DiscoveryMode.SERVICE_LOADER
        );
    }

    private ExtensionMetadata tryReadJarManifest(Path jarPath) {
        try (JarFile jarFile = new JarFile(jarPath.toFile())) {
            JarEntry entry = jarFile.getJarEntry("extension.json");
            if (entry == null) {
                entry = jarFile.getJarEntry("META-INF/kairo/extension.json");
            }
            if (entry == null) {
                return null;
            }
            try (InputStream in = jarFile.getInputStream(entry)) {
                return ExtensionManifestParser.parseStream(in);
            }
        } catch (IOException ex) {
            throw new ExtensionException("Failed to inspect JAR '" + jarPath + "': " + ex.getMessage(), ex);
        }
    }

    private List<String> findReverseDependents(String extensionId) {
        Set<String> visited = new LinkedHashSet<>();
        collectDependents(extensionId, visited);
        List<String> ordered = new ArrayList<>(visited);
        Collections.reverse(ordered);
        return ordered;
    }

    private void collectDependents(String targetId, Set<String> out) {
        for (ManagedExtension ext : extensions.values()) {
            if (ext.state == ExtensionLifecycleState.UNLOADED) {
                continue;
            }
            for (var dep : ext.metadata.dependencies()) {
                if (targetId.equals(dep.id()) && out.add(ext.metadata.id())) {
                    collectDependents(ext.metadata.id(), out);
                }
            }
        }
    }

    private ManagedExtension requireExtension(String extensionId) {
        if (extensionId == null || extensionId.trim().isEmpty()) {
            throw new ExtensionException("Extension ID cannot be null or blank");
        }
        ManagedExtension ext = extensions.get(extensionId.trim());
        if (ext == null) {
            throw new ExtensionException(extensionId, "Unknown extension '" + extensionId + "'");
        }
        return ext;
    }

    private void notifyListeners(String id, ExtensionLifecycleState state) {
        for (ExtensionChangeListener listener : changeListeners) {
            try {
                listener.onExtensionLifecycleChanged(id, state);
            } catch (RuntimeException ignored) {
                // Keep lifecycle transitions resilient
            }
        }
    }
}
