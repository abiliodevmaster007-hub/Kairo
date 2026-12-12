package dev.kairo.extension.runtime;

import dev.kairo.api.extension.ExtensionException;

import java.util.Objects;

/**
 * Semantic version parser and constraint matcher supporting major.minor.patch,
 * prefix matching ("1.0"), caret ("^1.0.0"), tilde ("~1.0.0"), wildcards ("1.*"),
 * and comparator predicates (">=1.0.0 <2.0.0").
 */
public final class SemVer implements Comparable<SemVer> {
    private final int major;
    private final int minor;
    private final int patch;
    private final String preRelease;

    public SemVer(int major, int minor, int patch, String preRelease) {
        if (major < 0 || minor < 0 || patch < 0) {
            throw new IllegalArgumentException("Version components cannot be negative");
        }
        this.major = major;
        this.minor = minor;
        this.patch = patch;
        this.preRelease = preRelease == null ? "" : preRelease.trim();
    }

    public int major() { return major; }
    public int minor() { return minor; }
    public int patch() { return patch; }
    public String preRelease() { return preRelease; }

    public static SemVer parse(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            throw new ExtensionException("Version string cannot be null or blank");
        }
        String trimmed = raw.trim();
        int buildIdx = trimmed.indexOf('+');
        if (buildIdx >= 0) {
            trimmed = trimmed.substring(0, buildIdx);
        }
        String pre = "";
        int dashIdx = trimmed.indexOf('-');
        if (dashIdx >= 0) {
            pre = trimmed.substring(dashIdx + 1);
            trimmed = trimmed.substring(0, dashIdx);
        }
        String[] parts = trimmed.split("\\.");
        if (parts.length < 1 || parts.length > 3) {
            throw new ExtensionException("Invalid semantic version '" + raw + "'");
        }
        try {
            int major = Integer.parseInt(parts[0]);
            int minor = parts.length >= 2 ? Integer.parseInt(parts[1]) : 0;
            int patch = parts.length >= 3 ? Integer.parseInt(parts[2]) : 0;
            return new SemVer(major, minor, patch, pre);
        } catch (NumberFormatException ex) {
            throw new ExtensionException("Invalid semantic version '" + raw + "'", ex);
        }
    }

    public static boolean matches(String candidateVersion, String rangeExpr) {
        SemVer candidate = parse(candidateVersion);
        if (rangeExpr == null || rangeExpr.trim().isEmpty() || "*".equals(rangeExpr.trim())) {
            return true;
        }
        String[] clauses = rangeExpr.trim().split("\\s*,\\s*|\\s+");
        for (String clause : clauses) {
            String c = clause.trim();
            if (c.isEmpty() || "*".equals(c)) {
                continue;
            }
            if (!matchesSingleClause(candidate, c)) {
                return false;
            }
        }
        return true;
    }

    private static boolean matchesSingleClause(SemVer candidate, String clause) {
        if (clause.startsWith(">=")) {
            return candidate.compareCoreTo(parse(clause.substring(2))) >= 0;
        }
        if (clause.startsWith("<=")) {
            return candidate.compareCoreTo(parse(clause.substring(2))) <= 0;
        }
        if (clause.startsWith(">")) {
            return candidate.compareCoreTo(parse(clause.substring(1))) > 0;
        }
        if (clause.startsWith("<")) {
            return candidate.compareCoreTo(parse(clause.substring(1))) < 0;
        }
        if (clause.startsWith("^")) {
            SemVer base = parse(clause.substring(1));
            if (candidate.compareCoreTo(base) < 0) {
                return false;
            }
            if (base.major > 0) {
                return candidate.major == base.major;
            }
            if (base.minor > 0) {
                return candidate.major == 0 && candidate.minor == base.minor;
            }
            return candidate.major == 0 && candidate.minor == 0 && candidate.patch == base.patch;
        }
        if (clause.startsWith("~")) {
            SemVer base = parse(clause.substring(1));
            return candidate.compareCoreTo(base) >= 0
                    && candidate.major == base.major
                    && candidate.minor == base.minor;
        }
        if (clause.startsWith("=")) {
            clause = clause.substring(1).trim();
        }
        String normalized = stripBuildAndPre(clause);
        String[] parts = normalized.split("\\.");
        if (parts.length == 1) {
            int reqMajor = Integer.parseInt(parts[0]);
            return candidate.major == reqMajor;
        }
        if (parts.length == 2) {
            int reqMajor = Integer.parseInt(parts[0]);
            if ("x".equalsIgnoreCase(parts[1]) || "*".equals(parts[1])) {
                return candidate.major == reqMajor;
            }
            int reqMinor = Integer.parseInt(parts[1]);
            return candidate.major == reqMajor && candidate.minor == reqMinor;
        }
        if (parts.length == 3 && ("x".equalsIgnoreCase(parts[2]) || "*".equals(parts[2]))) {
            int reqMajor = Integer.parseInt(parts[0]);
            int reqMinor = Integer.parseInt(parts[1]);
            return candidate.major == reqMajor && candidate.minor == reqMinor;
        }
        SemVer exact = parse(clause);
        return candidate.compareCoreTo(exact) == 0;
    }

    private static String stripBuildAndPre(String raw) {
        String s = raw.trim();
        int plus = s.indexOf('+');
        if (plus >= 0) s = s.substring(0, plus);
        int dash = s.indexOf('-');
        if (dash >= 0) s = s.substring(0, dash);
        return s;
    }

    public int compareCoreTo(SemVer other) {
        int c = Integer.compare(this.major, other.major);
        if (c != 0) return c;
        c = Integer.compare(this.minor, other.minor);
        if (c != 0) return c;
        return Integer.compare(this.patch, other.patch);
    }

    @Override
    public int compareTo(SemVer other) {
        int core = compareCoreTo(other);
        if (core != 0) return core;
        if (this.preRelease.isEmpty() && !other.preRelease.isEmpty()) return 1;
        if (!this.preRelease.isEmpty() && other.preRelease.isEmpty()) return -1;
        return this.preRelease.compareTo(other.preRelease);
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (!(obj instanceof SemVer other)) return false;
        return major == other.major
                && minor == other.minor
                && patch == other.patch
                && Objects.equals(preRelease, other.preRelease);
    }

    @Override
    public int hashCode() {
        return Objects.hash(major, minor, patch, preRelease);
    }

    @Override
    public String toString() {
        return major + "." + minor + "." + patch + (preRelease.isEmpty() ? "" : "-" + preRelease);
    }
}
