package dev.kairo.extension.runtime;

import dev.kairo.api.extension.ComponentRegistrar;
import dev.kairo.api.extension.ExtensionException;
import dev.kairo.api.extension.ExtensionMetadata;
import dev.kairo.api.extension.ExtensionPermission;
import dev.kairo.api.extension.ExtensionTrustPolicy;
import dev.kairo.api.extension.IntegrationRegistry;
import dev.kairo.api.extension.KairoComponent;
import dev.kairo.api.extension.KairoContext;
import dev.kairo.api.extension.KairoIntegration;
import dev.kairo.api.extension.KairoService;
import dev.kairo.api.extension.RendererDelegate;
import dev.kairo.api.extension.RendererDelegateRegistry;
import dev.kairo.api.extension.ServiceRegistry;
import dev.kairo.components.api.ComponentDescriptor;
import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.core.CapabilityRegistry;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Per-extension {@link KairoContext} implementation that records every registered component,
 * renderer delegate, service, integration, capability, and shutdown hook for deterministic cleanup on unload.
 */
final class ScopedKairoContext implements KairoContext {
    private record DelegateRegistration(String tag, String backendName) {}

    private final String kairoVersion;
    private final ExtensionMetadata metadata;
    private final ComponentRegistry componentRegistry;
    private final RendererDelegateRegistry delegateRegistry;
    private final DefaultServiceRegistry serviceRegistry;
    private final DefaultIntegrationRegistry integrationRegistry;
    private final CapabilityRegistry capabilityRegistry;
    private final CapabilityRegistry scopedCapabilities;
    private final ExtensionTrustPolicy trustPolicy;
    private final Consumer<String> logger;

    private final List<String> ownedComponentTags = new ArrayList<>();
    private final List<DelegateRegistration> ownedDelegates = new ArrayList<>();
    private final List<String> ownedServiceIds = new ArrayList<>();
    private final List<String> ownedIntegrationIds = new ArrayList<>();
    private final List<String> ownedCapabilityIds = new ArrayList<>();
    private final List<AutoCloseable> shutdownHooks = new ArrayList<>();

    private final ComponentRegistrar scopedComponents;
    private final ServiceRegistry scopedServices;
    private final IntegrationRegistry scopedIntegrations;

    ScopedKairoContext(
            String kairoVersion,
            ExtensionMetadata metadata,
            ComponentRegistry componentRegistry,
            RendererDelegateRegistry delegateRegistry,
            DefaultServiceRegistry serviceRegistry,
            DefaultIntegrationRegistry integrationRegistry,
            CapabilityRegistry capabilityRegistry,
            Consumer<String> logger) {
        this(kairoVersion, metadata, componentRegistry, delegateRegistry, serviceRegistry,
                integrationRegistry, capabilityRegistry, ExtensionTrustPolicy.PERMISSIVE, logger);
    }

    ScopedKairoContext(
            String kairoVersion,
            ExtensionMetadata metadata,
            ComponentRegistry componentRegistry,
            RendererDelegateRegistry delegateRegistry,
            DefaultServiceRegistry serviceRegistry,
            DefaultIntegrationRegistry integrationRegistry,
            CapabilityRegistry capabilityRegistry,
            ExtensionTrustPolicy trustPolicy,
            Consumer<String> logger) {
        this.kairoVersion = kairoVersion;
        this.metadata = metadata;
        this.componentRegistry = componentRegistry;
        this.delegateRegistry = delegateRegistry;
        this.serviceRegistry = serviceRegistry;
        this.integrationRegistry = integrationRegistry;
        this.capabilityRegistry = capabilityRegistry;
        this.scopedCapabilities = capabilityRegistry.scoped(metadata.id());
        this.trustPolicy = trustPolicy != null ? trustPolicy : ExtensionTrustPolicy.PERMISSIVE;
        this.logger = logger != null ? logger : msg -> {};
        this.scopedComponents = new ScopedComponentRegistrar();
        this.scopedServices = new ScopedServiceRegistry();
        this.scopedIntegrations = new ScopedIntegrationRegistry();
    }

    @Override
    public String kairoVersion() {
        return kairoVersion;
    }

    @Override
    public ExtensionMetadata extensionMetadata() {
        return metadata;
    }

    @Override
    public ComponentRegistrar components() {
        return scopedComponents;
    }

    @Override
    public ServiceRegistry services() {
        return scopedServices;
    }

    @Override
    public IntegrationRegistry integrations() {
        return scopedIntegrations;
    }

    @Override
    public CapabilityRegistry capabilities() {
        checkPermission(ExtensionPermission.CAPABILITIES);
        return scopedCapabilities;
    }

    void checkPermission(ExtensionPermission permission) {
        if (!trustPolicy.isPermissionGranted(metadata.id(), permission)
                && !trustPolicy.isPermissionGranted(metadata.id(), ExtensionPermission.ALL)) {
            throw new ExtensionException(
                    metadata.id(),
                    "Permission denied: extension '" + metadata.id() + "' is not granted " + permission
            );
        }
    }

    @Override
    public synchronized void onShutdown(AutoCloseable cleanupHook) {
        if (cleanupHook != null) {
            shutdownHooks.add(cleanupHook);
        }
    }

    @Override
    public void logInfo(String message) {
        logger.accept("[INFO] [" + metadata.id() + "] " + message);
    }

    @Override
    public void logWarn(String message) {
        logger.accept("[WARN] [" + metadata.id() + "] " + message);
    }

    @Override
    public void logError(String message, Throwable error) {
        String detail = error != null ? " (" + error.getClass().getSimpleName() + ": " + error.getMessage() + ")" : "";
        logger.accept("[ERROR] [" + metadata.id() + "] " + message + detail);
    }

    synchronized List<String> registeredComponents() {
        return Collections.unmodifiableList(new ArrayList<>(ownedComponentTags));
    }

    synchronized List<String> registeredServices() {
        return Collections.unmodifiableList(new ArrayList<>(ownedServiceIds));
    }

    synchronized List<String> registeredIntegrations() {
        return Collections.unmodifiableList(new ArrayList<>(ownedIntegrationIds));
    }

    synchronized void stopOwnedServicesAndIntegrations() {
        for (int i = ownedIntegrationIds.size() - 1; i >= 0; i--) {
            String id = ownedIntegrationIds.get(i);
            Optional<KairoIntegration> opt = integrationRegistry.find(id);
            if (opt.isPresent()) {
                try {
                    opt.get().disconnect();
                } catch (RuntimeException ex) {
                    logError("Error disconnecting integration '" + id + "'", ex);
                }
            }
        }
        for (int i = ownedServiceIds.size() - 1; i >= 0; i--) {
            String id = ownedServiceIds.get(i);
            Optional<KairoService> opt = serviceRegistry.find(id, KairoService.class);
            if (opt.isPresent()) {
                try {
                    opt.get().stop();
                } catch (RuntimeException ex) {
                    logError("Error stopping service '" + id + "'", ex);
                }
            }
        }
    }

    synchronized void startOwnedServicesAndIntegrations() {
        for (String id : ownedServiceIds) {
            Optional<KairoService> opt = serviceRegistry.find(id, KairoService.class);
            if (opt.isPresent()) {
                opt.get().start();
            }
        }
        for (String id : ownedIntegrationIds) {
            Optional<KairoIntegration> opt = integrationRegistry.find(id);
            if (opt.isPresent() && opt.get().isSupported()) {
                opt.get().connect();
            }
        }
    }

    synchronized void cleanupAll() {
        for (int i = shutdownHooks.size() - 1; i >= 0; i--) {
            try {
                shutdownHooks.get(i).close();
            } catch (Exception ex) {
                logError("Cleanup hook failed", ex);
            }
        }
        shutdownHooks.clear();

        for (int i = ownedDelegates.size() - 1; i >= 0; i--) {
            DelegateRegistration reg = ownedDelegates.get(i);
            delegateRegistry.unregister(reg.tag(), reg.backendName());
        }
        ownedDelegates.clear();

        for (int i = ownedComponentTags.size() - 1; i >= 0; i--) {
            componentRegistry.unregister(ownedComponentTags.get(i));
        }
        ownedComponentTags.clear();

        for (int i = ownedServiceIds.size() - 1; i >= 0; i--) {
            serviceRegistry.unregister(ownedServiceIds.get(i));
        }
        ownedServiceIds.clear();

        for (int i = ownedIntegrationIds.size() - 1; i >= 0; i--) {
            integrationRegistry.unregister(ownedIntegrationIds.get(i));
        }
        ownedIntegrationIds.clear();

        for (int i = ownedCapabilityIds.size() - 1; i >= 0; i--) {
            capabilityRegistry.unregister(ownedCapabilityIds.get(i));
        }
        ownedCapabilityIds.clear();
        capabilityRegistry.unregisterAllByOwner(metadata.id());
    }

    synchronized void trackCapabilityId(String id) {
        if (id != null && !ownedCapabilityIds.contains(id)) {
            ownedCapabilityIds.add(id);
        }
    }

    private KairoComponent instantiateComponent(String tag, Class<? extends KairoComponent> componentClass) {
        if (componentClass == null) {
            throw new ExtensionException(metadata.id(), "Component class for <" + tag + "> cannot be null");
        }
        try {
            Constructor<? extends KairoComponent> ctor = componentClass.getDeclaredConstructor();
            if (!ctor.isAccessible()) {
                ctor.setAccessible(true);
            }
            return ctor.newInstance();
        } catch (Exception ex) {
            throw new ExtensionException(
                    metadata.id(),
                    "Failed to instantiate KairoComponent '" + componentClass.getName() + "' for <" + tag + ">",
                    ex
            );
        }
    }

    private final class ScopedComponentRegistrar implements ComponentRegistrar {
        @Override
        public void register(String tag, Class<? extends KairoComponent> componentClass) {
            checkPermission(ExtensionPermission.COMPONENTS);
            if (tag == null || tag.trim().isEmpty()) {
                throw new ExtensionException(metadata.id(), "Component tag cannot be null or blank");
            }
            String cleanTag = tag.trim();
            KairoComponent instance = instantiateComponent(cleanTag, componentClass);
            ComponentDescriptor desc = instance.describe(cleanTag);
            if (desc == null) {
                desc = ComponentDescriptor.builder(cleanTag)
                        .role(ComponentDescriptor.SemanticRole.CONTAINER)
                        .axis(ComponentDescriptor.LayoutAxisHint.VERTICAL)
                        .children(ComponentDescriptor.ChildrenPolicy.MULTIPLE)
                        .build();
            }
            register(desc, instance);
        }

        @Override
        public void register(ComponentDescriptor descriptor) {
            checkPermission(ExtensionPermission.COMPONENTS);
            if (descriptor == null) {
                throw new ExtensionException(metadata.id(), "ComponentDescriptor cannot be null");
            }
            synchronized (ScopedKairoContext.this) {
                componentRegistry.register(descriptor);
                if (!ownedComponentTags.contains(descriptor.tag())) {
                    ownedComponentTags.add(descriptor.tag());
                }
            }
        }

        @Override
        public void register(ComponentDescriptor descriptor, ComponentRegistry.CustomComponentExpander expander) {
            checkPermission(ExtensionPermission.COMPONENTS);
            if (descriptor == null || expander == null) {
                throw new ExtensionException(metadata.id(), "ComponentDescriptor and expander cannot be null");
            }
            synchronized (ScopedKairoContext.this) {
                componentRegistry.registerCustom(descriptor, expander);
                if (!ownedComponentTags.contains(descriptor.tag())) {
                    ownedComponentTags.add(descriptor.tag());
                }
            }
        }

        @Override
        public void register(ComponentDescriptor descriptor, KairoComponent component) {
            checkPermission(ExtensionPermission.COMPONENTS);
            if (descriptor == null || component == null) {
                throw new ExtensionException(metadata.id(), "ComponentDescriptor and KairoComponent cannot be null");
            }
            synchronized (ScopedKairoContext.this) {
                if (component.usesIrExpansion()) {
                    componentRegistry.registerCustom(descriptor, component::expand);
                } else {
                    componentRegistry.register(descriptor);
                }
                if (!ownedComponentTags.contains(descriptor.tag())) {
                    ownedComponentTags.add(descriptor.tag());
                }
                RendererDelegate delegate = component.rendererDelegate();
                if (delegate != null) {
                    registerDelegate(descriptor.tag(), delegate);
                }
            }
        }

        @Override
        public void registerDelegate(String tag, String backendName, RendererDelegate delegate) {
            checkPermission(ExtensionPermission.RENDERER_DELEGATES);
            if (tag == null || tag.trim().isEmpty() || delegate == null) {
                throw new ExtensionException(metadata.id(), "Tag and RendererDelegate cannot be null or blank");
            }
            String cleanTag = tag.trim();
            String cleanBackend = (backendName == null || backendName.trim().isEmpty())
                    ? RendererDelegate.ALL_BACKENDS
                    : backendName.trim();
            synchronized (ScopedKairoContext.this) {
                delegateRegistry.register(cleanTag, cleanBackend, delegate);
                ownedDelegates.add(new DelegateRegistration(cleanTag, cleanBackend));
            }
        }

        @Override
        public boolean isRegistered(String tag) {
            return componentRegistry.contains(tag);
        }
    }

    private final class ScopedServiceRegistry implements ServiceRegistry {
        @Override
        public <T extends KairoService> void register(String id, Class<T> serviceType, T instance) {
            checkPermission(ExtensionPermission.SERVICES);
            synchronized (ScopedKairoContext.this) {
                serviceRegistry.register(id, serviceType, instance);
                String cleanId = id.trim();
                if (!ownedServiceIds.contains(cleanId)) {
                    ownedServiceIds.add(cleanId);
                }
            }
        }

        @Override
        public <T> Optional<T> find(String id, Class<T> expectedType) {
            return serviceRegistry.find(id, expectedType);
        }

        @Override
        public <T> Optional<T> find(Class<T> serviceType) {
            return serviceRegistry.find(serviceType);
        }

        @Override
        public Map<String, KairoService> all() {
            return serviceRegistry.all();
        }
    }

    private final class ScopedIntegrationRegistry implements IntegrationRegistry {
        @Override
        public void register(KairoIntegration integration) {
            checkPermission(ExtensionPermission.INTEGRATIONS);
            synchronized (ScopedKairoContext.this) {
                integrationRegistry.register(integration);
                String cleanId = integration.integrationId().trim();
                if (!ownedIntegrationIds.contains(cleanId)) {
                    ownedIntegrationIds.add(cleanId);
                }
            }
        }

        @Override
        public Optional<KairoIntegration> find(String id) {
            return integrationRegistry.find(id);
        }

        @Override
        public <T extends KairoIntegration> Optional<T> find(String id, Class<T> expectedType) {
            return integrationRegistry.find(id, expectedType);
        }

        @Override
        public Map<String, KairoIntegration> all() {
            return integrationRegistry.all();
        }
    }
}
