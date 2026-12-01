package io.github.alexp953.gitchanges;

import com.intellij.openapi.util.SystemInfo;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;

final class GitStatus {
    // Both paths must already be resolved with toRealPath().
    static boolean containsRealPath(Path root, Path target) {
        var ancestor = target;
        while (ancestor.getNameCount() > root.getNameCount()) {
            ancestor = ancestor.getParent();
        }
        // Windows Path equality ignores case even in case-sensitive directories.
        return ancestor.equals(root) && (!SystemInfo.isWindows || ancestor.toString().equals(root.toString()));
    }

    record Name(String value, String label) {
        Path resolve(Path root) {
            if (value == null) {
                return null;
            }
            try {
                var base = root.normalize();
                var relative = Path.of(value);
                var target = base.resolve(relative).normalize();
                return !relative.isAbsolute() && target.startsWith(base) && !target.equals(base) ? target : null;
            } catch (InvalidPathException unavailable) {
                return null;
            }
        }

        Path resolveWorkingPath(Path root) throws IOException {
            var path = resolve(root);
            if (path == null) {
                throw new IOException("Git path cannot be resolved");
            }
            // Git paths cannot traverse symlinked directories within the worktree.
            var parent = root.normalize();
            var relative = parent.relativize(path);
            for (int i = 0; i < relative.getNameCount() - 1; i++) {
                parent = parent.resolve(relative.getName(i));
                if (Files.isSymbolicLink(parent)) {
                    throw new IOException("A Git path parent is a symbolic link");
                }
            }
            return path;
        }
    }

    record Version(String mode, String objectId) {}

    record Entry(Name path, Name originalPath, char index, char worktree, boolean conflicted,
                 Version headVersion, Version indexVersion, String worktreeMode) {
        String label() {
            String name = originalPath == null ? path.label() : originalPath.label() + " → " + path.label();
            if (conflicted) {
                return name + " | En conflicto";
            }
            if (index == '.' && worktree == '?') {
                return name + " | Sin seguimiento";
            }
            var states = new ArrayList<String>(2);
            if (index != '.') {
                states.add("Índice: " + description(index));
            }
            if (worktree != '.') {
                states.add("Trabajo: " + description(worktree));
            }
            return name + " | " + String.join(" · ", states);
        }

        private static String description(char status) {
            return switch (status) {
                case 'A' -> "añadido";
                case 'M' -> "modificado";
                case 'D' -> "eliminado";
                case 'R' -> "renombrado";
                case 'C' -> "copiado";
                case 'T' -> "tipo cambiado";
                case '?' -> "sin seguimiento";
                default -> "estado " + status;
            };
        }
    }

    private GitStatus() {
    }

    static List<Entry> parse(byte[] output) {
        // Keep the original bytes in the keys, including paths that are not valid UTF-8.
        var records = new String(output, StandardCharsets.ISO_8859_1).split("\\u0000", -1);
        int end = records.length - 1;
        if (!records[end].isEmpty()) {
            throw new IllegalArgumentException("Unterminated Git status output");
        }

        var entries = new LinkedHashMap<String, Entry>();
        for (int i = 0; i < end; i++) {
            var record = records[i];
            if (record.startsWith("# ")) {
                continue;
            }
            if (record.length() < 3 || record.charAt(1) != ' ') {
                throw new IllegalArgumentException("Malformed Git status record");
            }
            if (record.charAt(0) == '?') {
                var path = record.substring(2);
                // Porcelain v2 lists untracked entries after tracked entries.
                entries.compute(path, (key, previous) -> previous == null
                        ? new Entry(decodePath(key), null, '.', '?', false, null, null, null)
                        : new Entry(previous.path(), previous.originalPath(), previous.index(), '?', previous.conflicted(),
                                previous.headVersion(), previous.indexVersion(), null));
                continue;
            }
            int fields = switch (record.charAt(0)) {
                case '1' -> 9;
                case '2' -> 10;
                case 'u' -> 11;
                default -> throw new IllegalArgumentException("Unexpected Git status record");
            };
            var parts = record.split(" ", fields);
            if (parts.length != fields || parts[1].length() != 2 || parts[fields - 1].isEmpty()) {
                throw new IllegalArgumentException("Malformed Git status fields");
            }
            Name original = null;
            if (fields == 10) {
                if (++i >= end || records[i].isEmpty()) {
                    throw new IllegalArgumentException("Missing original Git path");
                }
                original = decodePath(records[i]);
            }
            var path = parts[fields - 1];
            boolean conflicted = fields == 11;
            entries.put(path, new Entry(decodePath(path), original, parts[1].charAt(0), parts[1].charAt(1), conflicted,
                    conflicted ? null : new Version(parts[3], parts[6]),
                    conflicted ? null : new Version(parts[4], parts[7]), parts[conflicted ? 6 : 5]));
        }
        return List.copyOf(entries.values());
    }

    private static Name decodePath(String raw) {
        try {
            var path = StandardCharsets.UTF_8.newDecoder()
                    .decode(ByteBuffer.wrap(raw.getBytes(StandardCharsets.ISO_8859_1)));
            String value = path.toString();
            return new Name(value, escapePath(value));
        } catch (CharacterCodingException malformedPath) {
            return new Name(null, "\\x" + HexFormat.ofDelimiter("\\x").formatHex(raw.getBytes(StandardCharsets.ISO_8859_1)));
        }
    }

    static String escapePath(CharSequence path) {
        var label = new StringBuilder(path.length());
        for (int i = 0; i < path.length(); i++) {
            char character = path.charAt(i);
            if (Character.isISOControl(character) || Character.getType(character) == Character.FORMAT) {
                label.append("\\u").append(HexFormat.of().toHexDigits(character));
            } else {
                if (character == '\\') {
                    label.append('\\');
                }
                label.append(character);
            }
        }
        return label.toString();
    }
}
