package io.github.alexp953.gitchanges;

import com.intellij.openapi.vcs.VcsException;

import java.util.ArrayList;
import java.util.List;

record GitChangesSnapshot(List<String> rows, String message) {
    GitChangesSnapshot {
        rows = List.copyOf(rows);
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

        var rows = new ArrayList<String>();
        try {
            for (var repository : repositories) {
                String prefix = repositories.size() == 1 ? "" : "[" + GitStatus.escapePath(repository.path()) + "] ";
                for (var entry : repository.status().read()) {
                    rows.add(prefix + entry.label());
                }
            }
            return new GitChangesSnapshot(rows, "No hay cambios locales.");
        } catch (VcsException | IllegalArgumentException failure) {
            return new GitChangesSnapshot(List.of(), "El total de cambios no está disponible.");
        }
    }
}
