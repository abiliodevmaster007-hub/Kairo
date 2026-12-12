package dev.kairo.extension.runtime;

import dev.kairo.api.extension.ExtensionLifecycleState;
import dev.kairo.api.extension.ExtensionMetadata;
import dev.kairo.api.extension.ExtensionSnapshot;
import dev.kairo.api.extension.KairoContext;
import dev.kairo.api.extension.KairoExtension;
import dev.kairo.api.extension.KairoService;
import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.core.CapabilityRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

final class ExtensionClassLoaderAndLifecycleTest {

    @TempDir
    Path tempDir;

    @Test
    void isolatesConflictingDependenciesAcrossExtensionsAndEnforcesFullLifecycleAndCleanup() throws Exception {
        Path extRoot = tempDir.resolve("extensions");
        Files.createDirectories(extRoot);

        // Compile two isolated extensions that BOTH bundle com.vendor.SharedLib in lib/shared-dep.jar
        // with different implementations ("v1-from-ext-a" vs "v2-from-ext-b").
        buildCompiledExtensionBundle(
                extRoot.resolve("ext-a"),
                "ext-a",
                "1.0.0",
                "[]",
                "com.exta",
                "ExtA",
                "WidgetA",
                "v1-from-ext-a"
        );
        buildCompiledExtensionBundle(
                extRoot.resolve("ext-b"),
                "ext-b",
                "1.0.0",
                "[{\"id\":\"ext-a\",\"version\":\"^1.0.0\"}]",
                "com.extb",
                "ExtB",
                "WidgetB",
                "v2-from-ext-b"
        );

        ComponentRegistry compReg = new ComponentRegistry();
        CapabilityRegistry capReg = new CapabilityRegistry();
        ExtensionManager manager = new ExtensionManager(compReg, capReg);

        List<String> transitions = new ArrayList<>();
        manager.addChangeListener((id, state) -> transitions.add(id + ":" + state.name()));

        List<ExtensionMetadata> discovered = manager.discover(extRoot);
        assertThat(discovered).extracting(ExtensionMetadata::id).containsExactly("ext-a", "ext-b");
        assertThat(manager.stateOf("ext-a")).isEqualTo(ExtensionLifecycleState.DISCOVERED);
        assertThat(manager.stateOf("ext-b")).isEqualTo(ExtensionLifecycleState.DISCOVERED);

        List<String> order = manager.validateAll();
        assertThat(order).containsExactly("ext-a", "ext-b");
        assertThat(manager.stateOf("ext-a")).isEqualTo(ExtensionLifecycleState.VALIDATED);

        manager.loadAll();
        assertThat(manager.stateOf("ext-a")).isEqualTo(ExtensionLifecycleState.LOADED);
        assertThat(manager.stateOf("ext-b")).isEqualTo(ExtensionLifecycleState.LOADED);

        manager.initializeAll();
        assertThat(manager.stateOf("ext-a")).isEqualTo(ExtensionLifecycleState.INITIALIZED);

        manager.activateAll();
        assertThat(manager.stateOf("ext-a")).isEqualTo(ExtensionLifecycleState.ACTIVE);
        assertThat(manager.stateOf("ext-b")).isEqualTo(ExtensionLifecycleState.ACTIVE);

        // Components from both extensions are registered in ComponentRegistry
        assertThat(compReg.contains("WidgetA")).isTrue();
        assertThat(compReg.contains("WidgetB")).isTrue();

        // Child-first lib/*.jar isolation: each extension sees its own com.vendor.SharedLib version
        // while Kairo public API classes remain parent-loaded with identical Class<?> identity.
        KairoService svcA = manager.services().find("svc-ext-a", KairoService.class).orElseThrow();
        KairoService svcB = manager.services().find("svc-ext-b", KairoService.class).orElseThrow();
        assertThat(svcA.toString()).contains("v1-from-ext-a");
        assertThat(svcB.toString()).contains("v2-from-ext-b");

        assertThat(svcA.getClass().getClassLoader()).isInstanceOf(ExtensionClassLoader.class);
        assertThat(svcB.getClass().getClassLoader()).isInstanceOf(ExtensionClassLoader.class);
        assertThat(svcA.getClass().getClassLoader()).isNotSameAs(svcB.getClass().getClassLoader());
        assertThat(KairoService.class.isAssignableFrom(svcA.getClass())).isTrue();
        assertThat(KairoContext.class.getClassLoader()).isNotSameAs(svcA.getClass().getClassLoader());

        // Stopping base extension ext-a stops reverse-dependent ext-b first
        manager.stop("ext-a");
        assertThat(manager.stateOf("ext-b")).isEqualTo(ExtensionLifecycleState.STOPPED);
        assertThat(manager.stateOf("ext-a")).isEqualTo(ExtensionLifecycleState.STOPPED);

        ExtensionClassLoader loaderA = (ExtensionClassLoader) svcA.getClass().getClassLoader();
        ExtensionClassLoader loaderB = (ExtensionClassLoader) svcB.getClass().getClassLoader();

        // Unloading ext-a cleans up reverse-dependent ext-b + ext-a, closes ClassLoaders,
        // unregisters components and services, and triggers onShutdown hooks.
        manager.unload("ext-a");
        assertThat(manager.stateOf("ext-b")).isEqualTo(ExtensionLifecycleState.UNLOADED);
        assertThat(manager.stateOf("ext-a")).isEqualTo(ExtensionLifecycleState.UNLOADED);
        assertThat(loaderA.isClosed()).isTrue();
        assertThat(loaderB.isClosed()).isTrue();
        assertThat(compReg.contains("WidgetA")).isFalse();
        assertThat(compReg.contains("WidgetB")).isFalse();
        assertThat(manager.services().find("svc-ext-a", KairoService.class)).isEmpty();
        assertThat(manager.services().find("svc-ext-b", KairoService.class)).isEmpty();
        assertThat(capReg.isAvailable("cap-ext-a")).isFalse();

        assertThat(transitions).contains(
                "ext-a:DISCOVERED",
                "ext-a:VALIDATED",
                "ext-a:LOADED",
                "ext-a:INITIALIZED",
                "ext-a:ACTIVE",
                "ext-a:STOPPED",
                "ext-a:UNLOADED"
        );
    }

    @Test
    void hotReloaderLoadsReloadsAndUnloadsExtensionBundlesOnDiskChanges() throws Exception {
        Path extRoot = tempDir.resolve("hot-extensions");
        Files.createDirectories(extRoot);

        ComponentRegistry compReg = new ComponentRegistry();
        ExtensionManager manager = new ExtensionManager(compReg, new CapabilityRegistry());

        try (ExtensionHotReloader reloader = new ExtensionHotReloader(extRoot, manager)) {
            reloader.primeBaseline();
            assertThat(reloader.pollNow()).isEmpty();

            // 1. Drop new extension bundle -> LOADED
            Path hotBundle = extRoot.resolve("hot-widget");
            buildCompiledExtensionBundle(
                    hotBundle,
                    "hot-widget",
                    "1.0.0",
                    "[]",
                    "com.hotwidget",
                    "HotWidget",
                    "HotTag",
                    "hot-v1"
            );
            List<ExtensionHotReloader.ReloadEvent> firstPoll = reloader.pollNow();
            assertThat(firstPoll).hasSize(1);
            assertThat(firstPoll.get(0).kind()).isEqualTo(ExtensionHotReloader.ChangeKind.LOADED);
            assertThat(compReg.contains("HotTag")).isTrue();
            assertThat(manager.services().find("svc-hot-widget", KairoService.class).orElseThrow().toString())
                    .contains("hot-v1");

            // 2. Rebuild extension bundle with updated version/lib -> RELOADED
            buildCompiledExtensionBundle(
                    hotBundle,
                    "hot-widget",
                    "1.1.0",
                    "[]",
                    "com.hotwidget",
                    "HotWidget",
                    "HotTagV2",
                    "hot-v2-reloaded"
            );
            Files.setLastModifiedTime(
                    hotBundle.resolve("extension.json"),
                    FileTime.fromMillis(System.currentTimeMillis() + 5000L)
            );
            List<ExtensionHotReloader.ReloadEvent> secondPoll = reloader.pollNow();
            assertThat(secondPoll).hasSize(1);
            assertThat(secondPoll.get(0).kind()).isEqualTo(ExtensionHotReloader.ChangeKind.RELOADED);
            ExtensionSnapshot reloadedSnap = manager.getExtension("hot-widget");
            assertThat(reloadedSnap.metadata().version()).isEqualTo("1.1.0");
            assertThat(compReg.contains("HotTag")).isFalse();
            assertThat(compReg.contains("HotTagV2")).isTrue();
            assertThat(manager.services().find("svc-hot-widget", KairoService.class).orElseThrow().toString())
                    .contains("hot-v2-reloaded");

            // 3. Delete bundle directory -> UNLOADED
            deleteRecursively(hotBundle);
            List<ExtensionHotReloader.ReloadEvent> thirdPoll = reloader.pollNow();
            assertThat(thirdPoll).hasSize(1);
            assertThat(thirdPoll.get(0).kind()).isEqualTo(ExtensionHotReloader.ChangeKind.UNLOADED);
            assertThat(manager.stateOf("hot-widget")).isEqualTo(ExtensionLifecycleState.UNLOADED);
            assertThat(compReg.contains("HotTagV2")).isFalse();
        }
    }

    private void buildCompiledExtensionBundle(
            Path bundleDir,
            String id,
            String version,
            String depsJson,
            String pkg,
            String prefix,
            String componentTag,
            String depMarker) throws Exception {
        Files.createDirectories(bundleDir.resolve("lib"));

        Path srcRoot = Files.createTempDirectory("ext-compile-");
        Path depSrcDir = srcRoot.resolve("dep-src");
        Path depClassesDir = srcRoot.resolve("dep-classes");
        Path mainSrcDir = srcRoot.resolve("main-src");
        Path mainClassesDir = srcRoot.resolve("main-classes");
        Files.createDirectories(depSrcDir.resolve("com/vendor"));
        Files.createDirectories(depClassesDir);
        Files.createDirectories(mainSrcDir.resolve(pkg.replace('.', '/')));
        Files.createDirectories(mainClassesDir);

        Path depJava = depSrcDir.resolve("com/vendor/SharedLib.java");
        Files.write(depJava, ("""
                package com.vendor;
                public final class SharedLib {
                    public String banner() { return "%s"; }
                }
                """).formatted(depMarker).getBytes(StandardCharsets.UTF_8));
        compileJava(List.of(depJava), depClassesDir, System.getProperty("java.class.path"));

        Path depJar = bundleDir.resolve("lib/shared-dep.jar");
        packageJar(depClassesDir, depJar, Map.of());

        Path svcJava = mainSrcDir.resolve(pkg.replace('.', '/') + "/" + prefix + "Service.java");
        Files.write(svcJava, ("""
                package %s;
                import com.vendor.SharedLib;
                import dev.kairo.api.extension.KairoService;

                public final class %sService implements KairoService {
                    private final String value = new SharedLib().banner();
                    @Override public String serviceId() { return "svc-%s"; }
                    @Override public String toString() { return value; }
                }
                """).formatted(pkg, prefix, id).getBytes(StandardCharsets.UTF_8));

        Path compJava = mainSrcDir.resolve(pkg.replace('.', '/') + "/" + prefix + "Component.java");
        Files.write(compJava, ("""
                package %s;
                import dev.kairo.api.extension.KairoComponent;
                import dev.kairo.components.api.ComponentDescriptor;
                import dev.kairo.ir.NodeIR;
                import java.util.Collections;
                import java.util.Map;

                public final class %sComponent implements KairoComponent {
                    @Override
                    public ComponentDescriptor describe(String tag) {
                        return ComponentDescriptor.builder(tag)
                                .role(ComponentDescriptor.SemanticRole.CONTAINER)
                                .axis(ComponentDescriptor.LayoutAxisHint.VERTICAL)
                                .children(ComponentDescriptor.ChildrenPolicy.NONE)
                                .build();
                    }

                    @Override
                    public NodeIR expand(NodeIR invocation, Map<String, NodeIR> namedSlots) {
                        return new NodeIR(
                                "Text",
                                invocation.logicalId(),
                                invocation.stableKeyExpr(),
                                invocation.styleClasses(),
                                Collections.singletonMap("value", "%s"),
                                Collections.emptyMap(),
                                Collections.emptyMap(),
                                invocation.slotName(),
                                Collections.emptyList(),
                                invocation.sourceLocation()
                        );
                    }
                }
                """).formatted(pkg, prefix, depMarker).getBytes(StandardCharsets.UTF_8));

        Path extJava = mainSrcDir.resolve(pkg.replace('.', '/') + "/" + prefix + "Extension.java");
        Files.write(extJava, ("""
                package %s;
                import dev.kairo.api.extension.KairoContext;
                import dev.kairo.api.extension.KairoPlugin;
                import dev.kairo.core.CapabilityRegistry;

                public final class %sExtension implements KairoPlugin {
                    private KairoContext ctx;

                    @Override public String pluginId() { return "%s"; }

                    @Override
                    public void initialize(KairoContext context) {
                        this.ctx = context;
                        context.capabilities().register(new CapabilityRegistry.Capability() {
                            @Override public String id() { return "cap-%s"; }
                            @Override public boolean isAvailable() { return true; }
                        });
                        context.onShutdown(() -> context.capabilities().unregister("cap-%s"));
                    }

                    @Override
                    public void register() {
                        ctx.services().register(new %sService());
                        ctx.components().register("%s", %sComponent.class);
                    }

                    @Override
                    public void shutdown() {
                        ctx = null;
                    }
                }
                """).formatted(pkg, prefix, id, id, id, prefix, componentTag, prefix)
                .getBytes(StandardCharsets.UTF_8));

        String cp = depJar.toAbsolutePath() + System.getProperty("path.separator")
                + System.getProperty("java.class.path");
        compileJava(List.of(svcJava, compJava, extJava), mainClassesDir, cp);

        Path mainJar = bundleDir.resolve(id + ".jar");
        packageJar(
                mainClassesDir,
                mainJar,
                Map.of(
                        "META-INF/services/" + KairoExtension.class.getName(),
                        (pkg + "." + prefix + "Extension\n").getBytes(StandardCharsets.UTF_8)
                )
        );

        String manifest = ("""
                {
                  "id": "%s",
                  "name": "%s Extension",
                  "version": "%s",
                  "kairoVersion": "*",
                  "discoveryMode": "HYBRID",
                  "entryPoint": "%s.%sExtension",
                  "dependencies": %s
                }
                """).formatted(id, prefix, version, pkg, prefix, depsJson);
        Files.write(bundleDir.resolve("extension.json"), manifest.getBytes(StandardCharsets.UTF_8));
        deleteRecursively(srcRoot);
    }

    private static void compileJava(List<Path> sources, Path outDir, String classpath) {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertThat(compiler).as("JDK JavaCompiler must be available for extension packaging tests").isNotNull();
        List<String> args = new ArrayList<>();
        args.add("-d");
        args.add(outDir.toAbsolutePath().toString());
        args.add("-classpath");
        args.add(classpath);
        for (Path src : sources) {
            args.add(src.toAbsolutePath().toString());
        }
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int rc = compiler.run(null, null, new PrintStream(err), args.toArray(new String[0]));
        assertThat(rc).as("Compilation failed: %s", err.toString(StandardCharsets.UTF_8)).isZero();
    }

    private static void packageJar(Path classesDir, Path jarOut, Map<String, byte[]> extraEntries) throws IOException {
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(jarOut))) {
            Files.walk(classesDir).filter(Files::isRegularFile).forEach(file -> {
                String entryName = classesDir.relativize(file).toString().replace('\\', '/');
                try {
                    jos.putNextEntry(new JarEntry(entryName));
                    jos.write(Files.readAllBytes(file));
                    jos.closeEntry();
                } catch (IOException ex) {
                    throw new RuntimeException(ex);
                }
            });
            for (Map.Entry<String, byte[]> entry : extraEntries.entrySet()) {
                jos.putNextEntry(new JarEntry(entry.getKey()));
                jos.write(entry.getValue());
                jos.closeEntry();
            }
        }
    }

    private static void deleteRecursively(Path root) throws IOException {
        if (!Files.exists(root)) {
            return;
        }
        if (Files.isDirectory(root)) {
            try (var stream = Files.newDirectoryStream(root)) {
                for (Path child : stream) {
                    deleteRecursively(child);
                }
            }
        }
        Files.deleteIfExists(root);
    }
}
