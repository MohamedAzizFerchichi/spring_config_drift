package com.springconfigdrift.core;

import java.io.PrintStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Compares flattened configuration maps between profiles and prints
 * human-readable drift information.
 */
public final class DriftReporter {

    private final PrintStream out;

    public DriftReporter(PrintStream out) {
        if (out == null) {
            throw new IllegalArgumentException("out must not be null");
        }
        this.out = out;
    }

    /**
     * Reports configuration drift between profiles.
     *
     * @param profilesInOrder     profiles to compare, in display order
     * @param flattenedByProfile  map of profile name to flattened key/value pairs
     */
    public void report(List<String> profilesInOrder, Map<String, Map<String, String>> flattenedByProfile) {
        if (profilesInOrder == null || profilesInOrder.isEmpty()) {
            return;
        }
        if (flattenedByProfile == null || flattenedByProfile.isEmpty()) {
            return;
        }

        Set<String> allKeys = collectAllKeys(flattenedByProfile);

        for (String key : allKeys) {
            List<String> missingProfiles = findMissingProfiles(key, profilesInOrder, flattenedByProfile);
            if (!missingProfiles.isEmpty()) {
                printMissing(key, missingProfiles);
                continue;
            }

            if (hasDifferentValues(key, profilesInOrder, flattenedByProfile)) {
                printDifference(key, profilesInOrder, flattenedByProfile);
            }
        }

        reportRisks(profilesInOrder, flattenedByProfile);
    }

    private Set<String> collectAllKeys(Map<String, Map<String, String>> flattenedByProfile) {
        Set<String> allKeys = new TreeSet<>();
        for (Map<String, String> config : flattenedByProfile.values()) {
            allKeys.addAll(config.keySet());
        }
        return allKeys;
    }

    private List<String> findMissingProfiles(String key,
                                             List<String> profilesInOrder,
                                             Map<String, Map<String, String>> flattenedByProfile) {
        List<String> missing = new ArrayList<>();
        for (String profile : profilesInOrder) {
            Map<String, String> config = flattenedByProfile.get(profile);
            if (config == null || !config.containsKey(key)) {
                missing.add(profile);
            }
        }
        return missing;
    }

    private boolean hasDifferentValues(String key,
                                       List<String> profilesInOrder,
                                       Map<String, Map<String, String>> flattenedByProfile) {
        String firstValue = null;
        for (String profile : profilesInOrder) {
            Map<String, String> config = flattenedByProfile.get(profile);
            if (config == null) {
                continue;
            }
            String value = config.get(key);
            if (firstValue == null) {
                firstValue = value;
            } else if (value != null && !value.equals(firstValue)) {
                return true;
            }
        }
        return false;
    }

    private void printMissing(String key, List<String> missingProfiles) {
        out.println("[MISSING] " + key);
        out.println("  missing in: " + String.join(", ", distinctInOrder(missingProfiles)));
        out.println();
    }

    private void printDifference(String key,
                                 List<String> profilesInOrder,
                                 Map<String, Map<String, String>> flattenedByProfile) {
        out.println("[WARN] " + key);
        for (String profile : profilesInOrder) {
            Map<String, String> config = flattenedByProfile.get(profile);
            String value = config != null ? config.get(key) : null;
            out.printf("  %-6s: %s%n", profile, value == null ? "<null>" : value);
        }
        out.println();
    }

    private void reportRisks(List<String> profilesInOrder,
                             Map<String, Map<String, String>> flattenedByProfile) {
        for (String profile : profilesInOrder) {
            if (!isProductionProfile(profile)) {
                continue;
            }
            Map<String, String> config = flattenedByProfile.get(profile);
            if (config == null) {
                continue;
            }
            for (Map.Entry<String, String> entry : config.entrySet()) {
                String key = entry.getKey();
                String value = entry.getValue();
                if (isDebugLoggingRisk(key, value)) {
                    out.println("[RISK] " + key + " = " + value + " in " + profile);
                }
            }
        }
    }

    private boolean isProductionProfile(String profile) {
        return "prod".equalsIgnoreCase(profile) || "production".equalsIgnoreCase(profile);
    }

    private boolean isDebugLoggingRisk(String key, String value) {
        if (key == null || value == null) {
            return false;
        }
        if (!key.startsWith("logging.level")) {
            return false;
        }
        String normalized = value.trim().toUpperCase();
        return "DEBUG".equals(normalized) || "TRACE".equals(normalized);
    }

    private List<String> distinctInOrder(List<String> values) {
        Set<String> seen = new LinkedHashSet<>();
        List<String> result = new ArrayList<>();
        for (String v : values) {
            if (seen.add(v)) {
                result.add(v);
            }
        }
        return result;
    }
}

