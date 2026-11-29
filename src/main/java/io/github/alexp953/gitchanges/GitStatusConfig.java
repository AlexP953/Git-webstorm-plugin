package io.github.alexp953.gitchanges;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Set;

final class GitStatusConfig {
    private static final Set<String> STATUS_KEYS = Set.of(
            "core.attributesfile", "core.autocrlf", "core.checkstat", "core.eol", "core.excludesfile",
            "core.filemode", "core.ignorecase", "core.ignorestat", "core.precomposeunicode",
            "core.protecthfs", "core.protectntfs", "core.safecrlf", "core.sparsecheckout",
            "core.sparsecheckoutcone", "core.symlinks", "core.trustctime", "core.untrackedcache",
            "core.usereplacerefs",
            "diff.algorithm", "diff.renamelimit", "diff.renames", "extensions.objectformat",
            "extensions.compatobjectformat", "index.sparse", "index.threads", "status.renames",
            "status.renamelimit"
    );

    private GitStatusConfig() {
    }

    static byte[] sanitize(byte[] output) {
        // Git configuration can contain native path bytes that are not UTF-8.
        var settings = new LinkedHashMap<String, String>();
        for (var record : new String(output, StandardCharsets.ISO_8859_1).split("\\u0000")) {
            int delimiter = record.indexOf('\n');
            var key = delimiter < 0 ? record : record.substring(0, delimiter);
            if (STATUS_KEYS.contains(key) || key.startsWith("filter.")) {
                settings.put(key, delimiter < 0 ? null : record.substring(delimiter + 1));
            }
        }

        var snapshot = new StringBuilder("[core]\nrepositoryformatversion = 1\nfsmonitor = \"\"\n");
        var drivers = new LinkedHashSet<String>();
        for (var entry : settings.entrySet()) {
            var key = entry.getKey();
            if (key.startsWith("filter.")) {
                int separator = key.lastIndexOf('.');
                if (separator >= "filter.".length()) {
                    drivers.add(key.substring(0, separator));
                }
            } else {
                int separator = key.indexOf('.');
                append(snapshot, key.substring(0, separator), key.substring(separator + 1), entry.getValue());
            }
        }
        // Keep the requirement, never the program. Git fails if it needs the conversion.
        for (var driver : drivers) {
            // An explicitly empty process takes precedence over the single-file commands.
            var command = settings.getOrDefault(driver + ".process", settings.get(driver + ".clean"));
            var required = driver + ".required";
            var section = "filter " + quoteSubsection(driver.substring("filter.".length()));
            if (command != null && !command.isEmpty()) {
                append(snapshot, section, "required", "true");
            } else if (settings.containsKey(required)) {
                append(snapshot, section, "required", settings.get(required));
            }
        }

        return snapshot.toString().getBytes(StandardCharsets.ISO_8859_1);
    }

    private static void append(StringBuilder config, String section, String key, String value) {
        config.append('[').append(section).append("]\n").append(key);
        if (value != null) {
            config.append(" = ").append(quote(value));
        }
        config.append('\n');
    }

    private static String quote(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\t", "\\t").replace("\b", "\\b") + "\"";
    }

    private static String quoteSubsection(String name) {
        return "\"" + name.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}
