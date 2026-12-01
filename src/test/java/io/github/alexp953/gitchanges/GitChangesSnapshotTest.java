package io.github.alexp953.gitchanges;

import com.intellij.openapi.vcs.VcsException;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class GitChangesSnapshotTest {
    private static final GitStatus.Entry CHANGE = GitStatus.parse(
            "1 .M N... 100644 100644 100644 a b shared.txt\0".getBytes(StandardCharsets.UTF_8)).getFirst();

    @Test
    public void identifiesTheSameRelativePathInTwoRepositories() {
        var snapshot = GitChangesSnapshot.read(List.of(
                new GitChangesSnapshot.Repository("/project/one", () -> List.of(CHANGE)),
                new GitChangesSnapshot.Repository("/project/two", () -> List.of(CHANGE))
        ));

        assertEquals(List.of(
                "[/project/one] shared.txt | Trabajo: modificado",
                "[/project/two] shared.txt | Trabajo: modificado"
        ), snapshot.rows().stream().map(GitChangesSnapshot.Row::label).toList());
        var first = snapshot.rows().getFirst();
        var second = snapshot.rows().getLast();
        assertEquals(Path.of("/project/one/shared.txt"), first.resolve(first.entry().path()));
        assertEquals(Path.of("/project/two/shared.txt"), second.resolve(second.entry().path()));
    }

    @Test
    public void resolvesTheRealDestinationEvenWhenItsLabelIsEscaped() {
        var entries = GitStatus.parse(("2 R. N... 100644 100644 100644 a b R100 new\tname.txt\0old.txt\0"
                + "1 .D N... 100644 100644 000000 a b deleted.txt\0").getBytes(StandardCharsets.UTF_8));
        var snapshot = GitChangesSnapshot.read(List.of(new GitChangesSnapshot.Repository("/project", () -> entries)));

        assertEquals("old.txt → new\\u0009name.txt | Índice: renombrado", snapshot.rows().getFirst().label());
        var renamed = snapshot.rows().getFirst();
        assertEquals(File.separatorChar == '/' ? Path.of("/project/new\tname.txt") : null,
                renamed.resolve(renamed.entry().path()));
        assertEquals("000000", snapshot.rows().getLast().entry().worktreeMode());
    }

    @Test
    public void retainsTheWorkingModeWhenOnlyTheOtherSideOfAConflictDeletedTheFile() {
        var entries = GitStatus.parse(("u UD N... 100644 100644 000000 100644 a b c conflict.txt\0")
                .getBytes(StandardCharsets.UTF_8));
        var snapshot = GitChangesSnapshot.read(List.of(new GitChangesSnapshot.Repository("/project", () -> entries)));

        assertEquals("100644", snapshot.rows().getFirst().entry().worktreeMode());
    }

    @Test
    public void distinguishesNoGitFromACleanRepository() {
        assertEquals("Git no está configurado en este proyecto.", GitChangesSnapshot.read(List.of()).message());
        assertEquals("No hay cambios locales.", GitChangesSnapshot.read(List.of(
                new GitChangesSnapshot.Repository("/project", List::of)
        )).message());
    }

    @Test
    public void discardsPartialResultsWhenOneRepositoryFails() {
        var snapshot = GitChangesSnapshot.read(List.of(
                new GitChangesSnapshot.Repository("/project/one", () -> List.of(CHANGE)),
                new GitChangesSnapshot.Repository("/project/two", () -> { throw new VcsException("Git failed"); })
        ));

        assertEquals(List.of(), snapshot.rows());
        assertEquals("El total de cambios no está disponible.", snapshot.message());
    }

    @Test
    public void returnsRowsWhenTheNextReadSucceeds() {
        var attempts = new java.util.concurrent.atomic.AtomicInteger();
        var repositories = List.of(new GitChangesSnapshot.Repository("/project", () -> {
            if (attempts.getAndIncrement() == 0) {
                throw new VcsException("Git failed");
            }
            return List.of(CHANGE);
        }));

        assertEquals(List.of(), GitChangesSnapshot.read(repositories).rows());
        assertEquals(List.of("shared.txt | Trabajo: modificado"), GitChangesSnapshot.read(repositories).rows().stream().map(GitChangesSnapshot.Row::label).toList());
    }
}
