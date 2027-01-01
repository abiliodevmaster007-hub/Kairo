package dev.kairo.arch;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.stream.Stream;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * Stage 1 (Etapa A) Architecture Gate.
 * Enforces Kairo's invariant rule: neutral modules NEVER import Android, JavaFX, Swing, Skia, GLFW, LWJGL, or Reflections.
 * Only kairo-renderer-android and kairo-platform-android may touch android.* packages.
 */
final class KairoArchitectureTest {
    private static final String[] FORBIDDEN_PLATFORM_PACKAGES = {
            "android..",
            "androidx..",
            "javafx..",
            "javax.swing..",
            "java.awt..",
            "org.jetbrains.skija..",
            "org.lwjgl..",
            "org.reflections.."
    };

    private static final String[] NEUTRAL_PACKAGES = {
            "dev.kairo.annotations..",
            "dev.kairo.core..",
            "dev.kairo.ir..",
            "dev.kairo.xml..",
            "dev.kairo.css..",
            "dev.kairo.style..",
            "dev.kairo.state..",
            "dev.kairo.events..",
            "dev.kairo.lifecycle..",
            "dev.kairo.layout..",
            "dev.kairo.components..",
            "dev.kairo.navigation..",
            "dev.kairo.async..",
            "dev.kairo.resources..",
            "dev.kairo.renderer.api..",
            "dev.kairo.api..",
            "dev.kairo.runtime..",
            "dev.kairo.extension..",
            "dev.kairo.extensions..",
            "dev.kairo.inspector..",
            "dev.kairo.testkit.."
    };

    private static final JavaClasses ALL_CLASSES = new ClassFileImporter().importPackages("dev.kairo");

    @Test
    void neutralModulesMustNeverDependOnPlatformToolkits() {
        noClasses()
                .that().resideInAnyPackage(NEUTRAL_PACKAGES)
                .should().dependOnClassesThat().resideInAnyPackage(FORBIDDEN_PLATFORM_PACKAGES)
                .because("Core, components, layout, style, runtime and testkit must stay 100% platform-independent")
                .check(ALL_CLASSES);
    }

    @Test
    void annotationsMustHaveZeroInternalDependencies() {
        noClasses()
                .that().resideInAPackage("dev.kairo.annotations..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "dev.kairo.core..", "dev.kairo.ir..", "dev.kairo.runtime..", "dev.kairo.components.."
                )
                .because("kairo-annotations is the leaf dependency of the entire monorepo")
                .check(ALL_CLASSES);
    }

    @Test
    void coreMustNotDependOnHigherLayers() {
        noClasses()
                .that().resideInAPackage("dev.kairo.core..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "dev.kairo.ir..",
                        "dev.kairo.xml..",
                        "dev.kairo.css..",
                        "dev.kairo.style..",
                        "dev.kairo.state..",
                        "dev.kairo.runtime..",
                        "dev.kairo.layout..",
                        "dev.kairo.components..",
                        "dev.kairo.renderer.."
                )
                .because("kairo-core only defines contracts, identity, diagnostics and capabilities")
                .check(ALL_CLASSES);
    }

    @Test
    void componentsMustNotDependOnAndroidRendererOrPlatform() {
        noClasses()
                .that().resideInAPackage("dev.kairo.components..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "dev.kairo.renderer.android..",
                        "dev.kairo.platform.android.."
                )
                .because("Every Kairo component must be 100% reusable and decoupled from Android rendering")
                .check(ALL_CLASSES);
    }

    @Test
    void componentsAndNeutralModulesMustNotDependOnWindowsRendererOrPlatform() {
        noClasses()
                .that().resideInAnyPackage(NEUTRAL_PACKAGES)
                .should().dependOnClassesThat().resideInAnyPackage(
                        "dev.kairo.renderer.windows..",
                        "dev.kairo.platform.windows.."
                )
                .because("Neutral modules and components must stay decoupled from Win32/Direct2D host packages")
                .check(ALL_CLASSES);
    }

    @Test
    void componentsAndNeutralModulesMustNotDependOnIosRendererOrPlatform() {
        noClasses()
                .that().resideInAnyPackage(NEUTRAL_PACKAGES)
                .should().dependOnClassesThat().resideInAnyPackage(
                        "dev.kairo.renderer.ios..",
                        "dev.kairo.platform.ios.."
                )
                .because("Neutral modules and components must stay decoupled from iOS Metal/Skia/UIKit host packages")
                .check(ALL_CLASSES);
    }

    @Test
    void rendererApiMustNeverExposeAndroidOrWindowsTypes() {
        noClasses()
                .that().resideInAPackage("dev.kairo.renderer.api..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "android..",
                        "androidx..",
                        "dev.kairo.renderer.windows..",
                        "dev.kairo.platform.windows..",
                        "dev.kairo.renderer.ios..",
                        "dev.kairo.platform.ios.."
                )
                .because("RenderHandle and Renderer contracts must protect v2 portability")
                .check(ALL_CLASSES);
    }

    @Test
    void publicApiMustRemainDecoupledFromRuntimes() {
        noClasses()
                .that().resideInAPackage("dev.kairo.api..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "dev.kairo.runtime..",
                        "dev.kairo.extension.runtime..",
                        "dev.kairo.extensions..",
                        "android..",
                        "androidx..",
                        "dev.kairo.renderer.windows..",
                        "dev.kairo.platform.windows..",
                        "dev.kairo.renderer.ios..",
                        "dev.kairo.platform.ios.."
                )
                .because("kairo-api defines stable public extension contracts decoupled from core/extension runtimes and platform hosts")
                .check(ALL_CLASSES);
    }

    @Test
    void runtimeModulesMustAvoidAndroidIncompatibleJdkApis() {
        noClasses()
                .that().resideInAnyPackage(NEUTRAL_PACKAGES)
                .should().dependOnClassesThat().resideInAnyPackage("javax.xml.stream..")
                .because("Android ART does not include javax.xml.stream (StAX); use SAXParserFactory")
                .check(ALL_CLASSES);

        noClasses()
                .that().resideInAnyPackage(NEUTRAL_PACKAGES)
                .should().callMethod(Matcher.class, "appendReplacement", StringBuilder.class, String.class)
                .orShould().callMethod(Matcher.class, "appendTail", StringBuilder.class)
                .because("Matcher StringBuilder overloads are missing on Android API < 34; use StringBuffer")
                .check(ALL_CLASSES);

        noClasses()
                .that().resideInAnyPackage(NEUTRAL_PACKAGES)
                .should().callMethod(ByteArrayOutputStream.class, "toString", Charset.class)
                .orShould().callMethod(InputStream.class, "readAllBytes")
                .orShould().callMethod(InputStream.class, "readNBytes", int.class)
                .orShould().callMethod(InputStream.class, "readNBytes", byte[].class, int.class, int.class)
                .orShould().callMethod(InputStream.class, "transferTo", OutputStream.class)
                .because("Java 9/10 I/O overloads fail with NoSuchMethodError on Android; use buffered copies and new String(bytes, charset)")
                .check(ALL_CLASSES);

        noClasses()
                .that().resideInAnyPackage(NEUTRAL_PACKAGES)
                .should().callMethod(Stream.class, "toList")
                .orShould().callMethod(String.class, "repeat", int.class)
                .orShould().callMethod(String.class, "strip")
                .orShould().callMethod(String.class, "stripLeading")
                .orShould().callMethod(String.class, "stripTrailing")
                .orShould().callMethod(String.class, "lines")
                .orShould().callMethod(String.class, "indent", int.class)
                .orShould().callMethod(String.class, "formatted", Object[].class)
                .orShould().callMethod(Objects.class, "requireNonNullElse", Object.class, Object.class)
                .orShould().callMethod(Files.class, "readString", Path.class)
                .orShould().callMethod(Files.class, "readString", Path.class, Charset.class)
                .orShould().callMethod(Files.class, "writeString", Path.class, CharSequence.class, OpenOption[].class)
                .orShould().callMethod(Class.class, "isRecord")
                .orShould().callMethod(Class.class, "getRecordComponents")
                .orShould().callMethod(Method.class, "getParameterCount")
                .orShould().callMethod(Constructor.class, "getParameterCount")
                .orShould().callMethod(Optional.class, "isEmpty")
                .because("Java 11-16 runtime library additions and Class.isRecord()/getParameterCount() are unsafe across Android ART API < 34")
                .check(ALL_CLASSES);
    }
}
