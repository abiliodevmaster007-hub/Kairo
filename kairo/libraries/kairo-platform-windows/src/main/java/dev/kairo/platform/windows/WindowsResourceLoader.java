package dev.kairo.platform.windows;

import dev.kairo.resources.ResourceManager;
import dev.kairo.resources.ResourcePathValidator;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Resolves declarative XML, KCSS, i18n, and binary assets for Kairo Windows applications
 * from a local application directory (including {@code kairo/} subdirectories) and/or classpath.
 */
public final class WindowsResourceLoader implements ResourceManager.Loader {
    private final Path baseDir;
    private final ClassLoader classLoader;
    private final String classpathPrefix;

    public WindowsResourceLoader(Path baseDir) {
        this(baseDir, WindowsResourceLoader.class.getClassLoader(), "kairo");
    }

    public WindowsResourceLoader(Path baseDir, ClassLoader classLoader, String classpathPrefix) {
        this.baseDir = baseDir != null ? baseDir.toAbsolutePath().normalize() : null;
        this.classLoader = classLoader != null ? classLoader : WindowsResourceLoader.class.getClassLoader();
        this.classpathPrefix = (classpathPrefix == null || classpathPrefix.isBlank())
                ? ""
                : ResourcePathValidator.validateAndNormalize(classpathPrefix) + "/";
    }

    @Override
    public Optional<ResourceManager.LocalResource> load(String normalizedPath) {
        String safeRelative = ResourcePathValidator.validateAndNormalize(normalizedPath);
        String mime = ResourcePathValidator.inferMimeType(safeRelative);

        if (baseDir != null) {
            Path direct = baseDir.resolve(safeRelative).normalize();
            if (direct.startsWith(baseDir) && Files.isRegularFile(direct)) {
                byte[] bytes = readFileBytes(direct);
                if (bytes != null) {
                    return Optional.of(new ResourceManager.LocalResource(safeRelative, bytes, mime));
                }
            }
            Path nested = baseDir.resolve("kairo").resolve(safeRelative).normalize();
            if (nested.startsWith(baseDir) && Files.isRegularFile(nested)) {
                byte[] bytes = readFileBytes(nested);
                if (bytes != null) {
                    return Optional.of(new ResourceManager.LocalResource(safeRelative, bytes, mime));
                }
            }
        }

        if (classLoader != null) {
            Optional<byte[]> cpDirect = readClasspath(safeRelative);
            if (cpDirect.isPresent()) {
                return Optional.of(new ResourceManager.LocalResource(safeRelative, cpDirect.get(), mime));
            }
            if (!classpathPrefix.isEmpty()) {
                Optional<byte[]> cpPrefixed = readClasspath(classpathPrefix + safeRelative);
                if (cpPrefixed.isPresent()) {
                    return Optional.of(new ResourceManager.LocalResource(safeRelative, cpPrefixed.get(), mime));
                }
            }
        }
        return Optional.empty();
    }

    private Optional<byte[]> readClasspath(String resourcePath) {
        try (InputStream stream = classLoader.getResourceAsStream(resourcePath)) {
            if (stream == null) {
                return Optional.empty();
            }
            return Optional.of(readStreamFully(stream));
        } catch (IOException ignored) {
            return Optional.empty();
        }
    }

    private static byte[] readFileBytes(Path path) {
        try (InputStream stream = Files.newInputStream(path)) {
            return readStreamFully(stream);
        } catch (IOException ignored) {
            return null;
        }
    }

    private static byte[] readStreamFully(InputStream stream) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int read;
        while ((read = stream.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }
}
