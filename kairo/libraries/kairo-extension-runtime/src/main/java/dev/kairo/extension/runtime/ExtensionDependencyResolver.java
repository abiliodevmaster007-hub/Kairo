package dev.kairo.extension.runtime;

import dev.kairo.api.extension.ExtensionDependency;
import dev.kairo.api.extension.ExtensionException;
import dev.kairo.api.extension.ExtensionMetadata;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Validates Kairo compatibility and resolves extension dependency graphs
 * into a deterministic topological load order while detecting cycles and version conflicts.
 */
public final class ExtensionDependencyResolver {
    private enum VisitState {
        UNVISITED,
        VISITING,
        VISITED
    }

    private ExtensionDependencyResolver() {}

    public static List<String> validateAndSort(
            Map<String, ExtensionMetadata> extensionsById,
            String hostKairoVersion) {
        if (extensionsById == null || extensionsById.isEmpty()) {
            return Collections.emptyList();
        }
        for (ExtensionMetadata meta : extensionsById.values()) {
            validateCompatibility(meta, hostKairoVersion);
        }

        Map<String, VisitState> states = new LinkedHashMap<>();
        for (String id : extensionsById.keySet()) {
            states.put(id, VisitState.UNVISITED);
        }

        List<String> loadOrder = new ArrayList<>(extensionsById.size());
        List<String> activePath = new ArrayList<>();
        for (String id : extensionsById.keySet()) {
            if (states.get(id) == VisitState.UNVISITED) {
                dfs(id, extensionsById, states, activePath, loadOrder);
            }
        }
        return Collections.unmodifiableList(loadOrder);
    }

    public static void validateCompatibility(ExtensionMetadata meta, String hostKairoVersion) {
        if (hostKairoVersion != null && !hostKairoVersion.trim().isEmpty()) {
            boolean ok;
            try {
                ok = SemVer.matches(hostKairoVersion, meta.kairoVersion());
            } catch (RuntimeException ex) {
                throw new ExtensionException(
                        meta.id(),
                        "Invalid kairoVersion requirement '" + meta.kairoVersion() + "': " + ex.getMessage(),
                        ex
                );
            }
            if (!ok) {
                throw new ExtensionException(
                        meta.id(),
                        "Incompatible Kairo version: extension requires '" + meta.kairoVersion()
                                + "' but running Kairo '" + hostKairoVersion + "'"
                );
            }
        }
    }

    private static void dfs(
            String currentId,
            Map<String, ExtensionMetadata> extensionsById,
            Map<String, VisitState> states,
            List<String> activePath,
            List<String> loadOrder) {
        states.put(currentId, VisitState.VISITING);
        activePath.add(currentId);

        ExtensionMetadata meta = extensionsById.get(currentId);
        for (ExtensionDependency dep : meta.dependencies()) {
            String depId = dep.id();
            ExtensionMetadata depMeta = extensionsById.get(depId);
            if (depMeta == null) {
                if (dep.optional()) {
                    continue;
                }
                throw new ExtensionException(
                        currentId,
                        "Missing required dependency '" + depId + "' (" + dep.versionRange() + ")"
                );
            }
            boolean versionOk;
            try {
                versionOk = SemVer.matches(depMeta.version(), dep.versionRange());
            } catch (RuntimeException ex) {
                throw new ExtensionException(
                        currentId,
                        "Invalid version range '" + dep.versionRange() + "' for dependency '" + depId + "'",
                        ex
                );
            }
            if (!versionOk) {
                throw new ExtensionException(
                        currentId,
                        "Dependency version mismatch for '" + depId + "': requires '"
                                + dep.versionRange() + "' but found '" + depMeta.version() + "'"
                );
            }
            VisitState depState = states.get(depId);
            if (depState == VisitState.VISITING) {
                int cycleStart = activePath.indexOf(depId);
                List<String> cycle = new ArrayList<>(activePath.subList(Math.max(0, cycleStart), activePath.size()));
                cycle.add(depId);
                throw new ExtensionException(
                        currentId,
                        "Circular extension dependency detected: " + String.join(" -> ", cycle)
                );
            }
            if (depState == VisitState.UNVISITED) {
                dfs(depId, extensionsById, states, activePath, loadOrder);
            }
        }

        activePath.remove(activePath.size() - 1);
        states.put(currentId, VisitState.VISITED);
        loadOrder.add(currentId);
    }
}
