package io.github.alexp953.gitchanges;

record GitComparison(Side before, Side after) {
    enum Source {
        HEAD("HEAD"),
        INDEX("Índice"),
        WORKTREE("Copia de trabajo");

        final String label;

        Source(String label) {
            this.label = label;
        }
    }

    record Side(GitStatus.Name name, Source source, GitStatus.Version version) {
        String objectId() {
            return version.objectId();
        }

        String mode() {
            return version.mode();
        }
    }

    record Contents(byte[] before, byte[] after) {}

    static GitComparison staged(GitStatus.Entry entry) {
        char status = entry.index();
        if (entry.conflicted() || status == '.') {
            return null;
        }
        var before = status == 'A' ? null : new Side(previousName(entry, status), Source.HEAD, entry.headVersion());
        var after = status == 'D' ? null : new Side(entry.path(), Source.INDEX, entry.indexVersion());
        return new GitComparison(before, after);
    }

    static GitComparison unstaged(GitStatus.Entry entry) {
        char status = entry.worktree();
        if (entry.conflicted() || status == '.') {
            return null;
        }
        var before = status == '?' || status == 'A' ? null
                : new Side(previousName(entry, status), Source.INDEX, entry.indexVersion());
        var after = status == 'D' ? null
                : new Side(entry.path(), Source.WORKTREE, new GitStatus.Version(entry.worktreeMode(), null));
        return new GitComparison(before, after);
    }

    String sideTitle(Side side) {
        if (side == null) {
            return "Sin archivo";
        }
        var source = side.source().label;
        if (before == null || after == null || before.mode() == null || after.mode() == null
                || before.mode().equals(after.mode())) {
            return source + " · " + side.name().label();
        }
        var mode = switch (side.mode()) {
            case "100644" -> "100644 (sin ejecución)";
            case "100755" -> "100755 (ejecutable)";
            default -> side.mode();
        };
        return source + " · modo " + mode + " · " + side.name().label();
    }

    private static GitStatus.Name previousName(GitStatus.Entry entry, char status) {
        return status == 'R' || status == 'C' ? entry.originalPath() : entry.path();
    }
}
