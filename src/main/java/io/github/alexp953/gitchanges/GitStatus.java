package io.github.alexp953.gitchanges;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;

final class GitStatus {
    static final String[] OPTIONS = {"--porcelain=v2", "-z", "--untracked-files=all"};

    record Entry(String path, String originalPath, char index, char worktree, boolean conflicted) {
        String label() {
            String name = originalPath == null ? path : originalPath + " → " + path;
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
                        ? new Entry(displayPath(key), null, '.', '?', false)
                        : new Entry(previous.path(), previous.originalPath(), previous.index(), '?', previous.conflicted()));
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
            String original = null;
            if (fields == 10) {
                if (++i >= end || records[i].isEmpty()) {
                    throw new IllegalArgumentException("Missing original Git path");
                }
                original = displayPath(records[i]);
            }
            var path = parts[fields - 1];
            entries.put(path, new Entry(displayPath(path), original, parts[1].charAt(0), parts[1].charAt(1), fields == 11));
        }
        return List.copyOf(entries.values());
    }

    private static String displayPath(String raw) {
        try {
            var path = StandardCharsets.UTF_8.newDecoder()
                    .decode(ByteBuffer.wrap(raw.getBytes(StandardCharsets.ISO_8859_1)));
            return escapePath(path);
        } catch (CharacterCodingException malformedPath) {
            return "\\x" + HexFormat.ofDelimiter("\\x").formatHex(raw.getBytes(StandardCharsets.ISO_8859_1));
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
