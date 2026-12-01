package io.github.alexp953.gitchanges;

import com.intellij.openapi.vcs.VcsException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

record GitChangesSnapshot(List<Row> rows, String message) {
    GitChangesSnapshot {
        rows = List.copyOf(rows);
    }

    static final class OutsideRootException extends IOException {}

    record Row(String root, GitStatus.Entry entry, String label) {
        Path editorPath() throws IOException {
            var directory = Path.of(root);
            var realRoot = directory.toRealPath();
            var target = entry.path().resolveWorkingPath(directory).toRealPath();
            if (!GitStatus.containsRealPath(realRoot, target)) {
                throw new OutsideRootException();
            }
            return Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS) ? target : null;
        }

        Path resolve(GitStatus.Name name) {
            return name == null ? null : name.resolve(Path.of(root));
        }

        boolean sameFile(Row other) {
            return other != null && root.equals(other.root) && entry.path().equals(other.entry.path());
        }

        @Override
        public String toString() {
            return label;
        }
    }

    record Repository(String path, StatusReader status) {}

    @FunctionalInterface
    interface StatusReader {
        List<GitStatus.Entry> read() throws VcsException;
    }

    static GitChangesSnapshot read(List<Repository> repositories) {
        if (repositories.isEmpty()) {
            return new GitChangesSnapshot(List.of(), "Git no está configurado en este proyecto.");
        }

        var rows = new ArrayList<Row>();
        try {
            for (var repository : repositories) {
                String prefix = repositories.size() == 1 ? "" : "[" + GitStatus.escapePath(repository.path()) + "] ";
                for (var entry : repository.status().read()) {
                    rows.add(new Row(repository.path(), entry, prefix + entry.label()));
                }
            }
            return new GitChangesSnapshot(rows, "No hay cambios locales.");
        } catch (VcsException | IllegalArgumentException failure) {
            return new GitChangesSnapshot(List.of(), "El total de cambios no está disponible.");
        }
    }
}
