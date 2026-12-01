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

    record Side(GitStatus.Name name, Source source, String objectId) {}

    record Contents(byte[] before, byte[] after) {}

    static GitComparison staged(GitStatus.Entry entry) {
        char status = entry.index();
        if (entry.conflicted() || status == '.') {
            return null;
        }
        var before = status == 'A' ? null : new Side(previousName(entry, status), Source.HEAD, entry.headObject());
        var after = status == 'D' ? null : new Side(entry.path(), Source.INDEX, entry.indexObject());
        return new GitComparison(before, after);
    }

    static GitComparison unstaged(GitStatus.Entry entry) {
        char status = entry.worktree();
        if (entry.conflicted() || status == '.') {
            return null;
        }
        var before = status == '?' || status == 'A' ? null
                : new Side(previousName(entry, status), Source.INDEX, entry.indexObject());
        var after = status == 'D' ? null : new Side(entry.path(), Source.WORKTREE, null);
        return new GitComparison(before, after);
    }

    private static GitStatus.Name previousName(GitStatus.Entry entry, char status) {
        return status == 'R' || status == 'C' ? entry.originalPath() : entry.path();
    }
}
