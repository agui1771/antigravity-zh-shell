package com.dsh.agzh;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java helper for reading and updating Android's colon-separated
 * {@code enabled_accessibility_services} setting without corrupting other services.
 */
public final class A11ySettingsHelper {
    private A11ySettingsHelper() {}

    public static boolean containsService(String enabledList, String pkg, String serviceClassName) {
        if (enabledList == null || pkg == null || serviceClassName == null) return false;
        String[] targets = targetForms(pkg, serviceClassName);
        for (String entry : splitEntries(enabledList)) {
            if (matchesAny(entry, targets)) return true;
        }
        return false;
    }

    public static String addService(String enabledList, String pkg, String serviceClassName) {
        if (pkg == null || pkg.isEmpty() || serviceClassName == null || serviceClassName.isEmpty()) {
            return joinEntries(splitEntries(enabledList));
        }
        String canonical = pkg + "/" + serviceClassName;
        String[] targets = targetForms(pkg, serviceClassName);
        List<String> entries = splitEntries(enabledList);
        boolean found = false;
        for (String entry : entries) {
            if (matchesAny(entry, targets)) {
                found = true;
                break;
            }
        }
        if (!found) {
            entries.add(canonical);
        }
        return joinEntries(entries);
    }

    public static String removeService(String enabledList, String pkg, String serviceClassName) {
        List<String> kept = new ArrayList<>();
        String[] targets = (pkg != null && serviceClassName != null)
                ? targetForms(pkg, serviceClassName)
                : new String[0];
        for (String entry : splitEntries(enabledList)) {
            if (!matchesAny(entry, targets)) {
                kept.add(entry);
            }
        }
        return joinEntries(kept);
    }

    private static String[] targetForms(String pkg, String serviceClassName) {
        String full = pkg + "/" + serviceClassName;
        if (serviceClassName.startsWith(pkg + ".")) {
            String shortName = pkg + "/" + serviceClassName.substring(pkg.length());
            return new String[]{full, shortName};
        }
        if (serviceClassName.startsWith(".")) {
            String expanded = pkg + "/" + pkg + serviceClassName;
            return new String[]{full, expanded};
        }
        return new String[]{full};
    }

    private static boolean matchesAny(String entry, String[] targets) {
        for (String t : targets) {
            if (t.equals(entry)) return true;
        }
        return false;
    }

    private static List<String> splitEntries(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null) return out;
        String trimmed = raw.trim();
        if (trimmed.isEmpty() || "null".equals(trimmed)) return out;
        for (String part : trimmed.split(":")) {
            String item = part.trim();
            if (!item.isEmpty() && !"null".equals(item)) {
                out.add(item);
            }
        }
        return out;
    }

    private static String joinEntries(List<String> entries) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < entries.size(); i++) {
            if (i > 0) sb.append(':');
            sb.append(entries.get(i));
        }
        return sb.toString();
    }
}
