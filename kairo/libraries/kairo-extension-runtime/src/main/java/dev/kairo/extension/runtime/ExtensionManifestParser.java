package dev.kairo.extension.runtime;

import dev.kairo.api.extension.ExtensionDependency;
import dev.kairo.api.extension.ExtensionException;
import dev.kairo.api.extension.ExtensionMetadata;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Parses and validates extension.json manifests into {@link ExtensionMetadata}.
 */
public final class ExtensionManifestParser {
    private ExtensionManifestParser() {}

    public static ExtensionMetadata parseFile(Path manifestPath) {
        if (manifestPath == null || !Files.isRegularFile(manifestPath)) {
            throw new ExtensionException("Missing extension manifest file: " + manifestPath);
        }
        try (InputStream in = Files.newInputStream(manifestPath)) {
            return parseStream(in);
        } catch (IOException ex) {
            throw new ExtensionException("Failed to read extension manifest '" + manifestPath + "': " + ex.getMessage(), ex);
        }
    }

    public static ExtensionMetadata parseStream(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
        return parseJson(new String(out.toByteArray(), StandardCharsets.UTF_8));
    }

    public static ExtensionMetadata parseJson(String json) {
        Map<String, Object> root = SimpleJsonParser.parseObject(json);
        String id = requireString(root, "id");
        String name = requireString(root, "name");
        String version = requireString(root, "version");
        String kairoVersion = requireString(root, "kairoVersion");
        ExtensionMetadata.DiscoveryMode discoveryMode = parseDiscoveryMode(optionalString(root, "discoveryMode"));
        String entryPoint = optionalString(root, "entryPoint");
        if (discoveryMode != ExtensionMetadata.DiscoveryMode.SERVICE_LOADER && entryPoint.isEmpty()) {
            // Allow hybrid manifests to omit entryPoint only if ServiceLoader is explicit; default MANIFEST requires entryPoint
            if (root.containsKey("entryPoint")) {
                throw new ExtensionException(id, "extension.json 'entryPoint' cannot be blank");
            }
            if (discoveryMode == ExtensionMetadata.DiscoveryMode.MANIFEST) {
                throw new ExtensionException(id, "extension.json missing required field 'entryPoint'");
            }
        }
        String description = optionalString(root, "description");
        String author = optionalString(root, "author");
        List<ExtensionDependency> dependencies = parseDependencies(id, root.get("dependencies"));

        // Validate semver syntax eagerly
        SemVer.parse(version);

        try {
            return new ExtensionMetadata(
                    id,
                    name,
                    version,
                    kairoVersion,
                    entryPoint,
                    description,
                    author,
                    dependencies,
                    discoveryMode
            );
        } catch (IllegalArgumentException ex) {
            throw new ExtensionException(id, ex.getMessage(), ex);
        }
    }

    private static String requireString(Map<String, Object> map, String key) {
        Object val = map.get(key);
        if (!(val instanceof String) || ((String) val).trim().isEmpty()) {
            throw new ExtensionException("extension.json missing or invalid string field '" + key + "'");
        }
        return ((String) val).trim();
    }

    private static String optionalString(Map<String, Object> map, String key) {
        Object val = map.get(key);
        if (val == null) {
            return "";
        }
        if (!(val instanceof String)) {
            throw new ExtensionException("extension.json field '" + key + "' must be a string");
        }
        return ((String) val).trim();
    }

    private static ExtensionMetadata.DiscoveryMode parseDiscoveryMode(String raw) {
        if (raw == null || raw.isEmpty()) {
            return ExtensionMetadata.DiscoveryMode.HYBRID;
        }
        String norm = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        try {
            return ExtensionMetadata.DiscoveryMode.valueOf(norm);
        } catch (IllegalArgumentException ex) {
            throw new ExtensionException("Unsupported extension.json discoveryMode '" + raw + "'");
        }
    }

    @SuppressWarnings("unchecked")
    private static List<ExtensionDependency> parseDependencies(String extId, Object rawDeps) {
        if (rawDeps == null) {
            return Collections.emptyList();
        }
        List<ExtensionDependency> deps = new ArrayList<>();
        if (rawDeps instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String depId = String.valueOf(entry.getKey()).trim();
                String range = entry.getValue() == null ? "*" : String.valueOf(entry.getValue()).trim();
                deps.add(new ExtensionDependency(depId, range, false));
            }
            return Collections.unmodifiableList(deps);
        }
        if (rawDeps instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof String depStr) {
                    deps.add(new ExtensionDependency(depStr.trim(), "*", false));
                } else if (item instanceof Map<?, ?> depMap) {
                    Map<String, Object> typed = (Map<String, Object>) depMap;
                    String depId = requireString(typed, "id");
                    String versionRange = optionalString(typed, "version");
                    if (versionRange.isEmpty()) {
                        versionRange = optionalString(typed, "versionRange");
                    }
                    boolean optional = typed.get("optional") instanceof Boolean b && b;
                    deps.add(new ExtensionDependency(depId, versionRange.isEmpty() ? "*" : versionRange, optional));
                } else {
                    throw new ExtensionException(extId, "Invalid dependency entry in extension.json: " + item);
                }
            }
            return Collections.unmodifiableList(deps);
        }
        throw new ExtensionException(extId, "extension.json 'dependencies' must be a JSON object or array");
    }
}
