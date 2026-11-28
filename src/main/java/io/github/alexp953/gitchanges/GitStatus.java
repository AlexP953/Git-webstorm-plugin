package io.github.alexp953.gitchanges;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

final class GitStatus {
    static final String[] OPTIONS = {"--porcelain=v2", "-z", "--untracked-files=all"};

    private GitStatus() {
    }

    static List<String> parse(byte[] output) {
        if (output.length == 0) {
            return List.of();
        }
        var records = new String(output, StandardCharsets.UTF_8).split("\u0000", -1);
        var paths = new ArrayList<String>();
        for (int i = 0; i < records.length - 1; i++) {
            var record = records[i];
            switch (record.charAt(0)) {
                case '?' -> paths.add(record.substring(2));
                case '1' -> paths.add(record.split(" ", 9)[8]);
                case '2' -> {
                    paths.add(record.split(" ", 10)[9]);
                    i++; // The next NUL-delimited field is the original path.
                }
                case 'u' -> paths.add(record.split(" ", 11)[10]);
                default -> throw new IllegalArgumentException("Unexpected Git status record");
            }
        }
        return List.copyOf(paths);
    }
}
