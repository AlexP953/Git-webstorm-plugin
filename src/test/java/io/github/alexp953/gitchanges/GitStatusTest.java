package io.github.alexp953.gitchanges;

import com.intellij.openapi.vcs.VcsException;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;

public class GitStatusTest {
    @Rule
    public TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void countsStagedUnstagedAndUntrackedPaths() throws Exception {
        var root = repository();
        Files.writeString(root.resolve("tracked.txt"), "changed");
        Files.createFile(root.resolve("staged.txt"));
        git(root, "add", "staged.txt");
        Files.createFile(root.resolve("new.txt"));
        Files.createFile(root.resolve("ignored.txt"));

        assertEquals(List.of("new.txt", "staged.txt", "tracked.txt"), paths(root));
    }

    @Test
    public void cleanRepositoryHasNoRows() throws Exception {
        assertEquals(List.of(), paths(repository()));
    }

    @Test
    public void rejectsARequiredConversionWithoutRunningItsFilter() throws Exception {
        var root = repository();
        git(root, "config", "filter.Test.Driver.clean", "echo filter-ran > filter-marker");
        git(root, "config", "filter.Test.Driver.process", "echo filter-ran > filter-marker");
        Files.writeString(root.resolve(".gitattributes"), "tracked.txt filter=Test.Driver\n");
        var tracked = root.resolve("tracked.txt");
        Files.writeString(tracked, "edit");
        Files.setLastModifiedTime(tracked, FileTime.fromMillis(100_000));

        assertThrows(VcsException.class, () -> status(root));
        assertFalse(Files.exists(root.resolve("filter-marker")));
    }

    @Test
    public void readsStatusWhenConfiguredFiltersAreUnused() throws Exception {
        var root = repository();
        git(root, "config", "filter.Test.Driver.clean", "echo filter-ran > filter-marker");
        Files.writeString(root.resolve("tracked.txt"), "changed size");

        assertEquals(List.of("tracked.txt | Trabajo: modificado"), formattedRows(root));
        assertFalse(Files.exists(root.resolve("filter-marker")));
    }

    @Test
    public void reportsMissingPromisorObjectsWithoutFetchingThem() throws Exception {
        var remote = repository();
        var clone = repository();
        var tree = new String(git(clone, "rev-parse", "HEAD^{tree}"), StandardCharsets.UTF_8).strip();
        var objects = clone.resolve(".git/objects");
        Files.delete(objects.resolve(tree.substring(0, 2)).resolve(tree.substring(2)));
        git(clone, "config", "remote.origin.url", remote.toUri().toString());
        git(clone, "config", "remote.origin.promisor", "true");

        assertThrows(VcsException.class, () -> status(clone));
        try (var packs = Files.list(objects.resolve("pack"))) {
            assertEquals(0, packs.count());
        }
        // The same local remote can supply the missing object when fetched by ordinary Git.
        git(clone, "cat-file", "-e", tree);
    }

    @Test
    public void rejectsANestedDirectoryWithoutItsOwnGitRoot() throws Exception {
        var nested = Files.createDirectory(repository().resolve("nested"));

        assertThrows(VcsException.class, () -> status(nested));
    }

    @Test
    public void readsChangesInALinkedWorktree() throws Exception {
        var root = repository();
        var linked = temporary.getRoot().toPath().resolve("linked");
        git(root, "worktree", "add", "-b", "linked", linked.toString());
        Files.writeString(linked.resolve("tracked.txt"), "changed size");
        git(linked, "add", "tracked.txt");

        assertEquals(List.of("tracked.txt | Índice: modificado"), formattedRows(linked));
    }

    @Test
    public void ignoresStashHeaderAndKeepsPendingChanges() throws Exception {
        var root = repository();
        Files.writeString(root.resolve("tracked.txt"), "stashed");
        git(root, "stash", "push");
        git(root, "config", "status.showStash", "true");
        Files.writeString(root.resolve("tracked.txt"), "pending");

        assertEquals(List.of("tracked.txt | Trabajo: modificado"), formattedRows(root));
    }

    @Test
    public void reportsBothStatesAndKeepsDeletedAndRenamedPaths() throws Exception {
        var root = repository();
        Files.writeString(root.resolve("old name.txt"), "rename me");
        Files.writeString(root.resolve("local commit.txt"), "committed");
        git(root, "add", ".");
        git(root, "commit", "-m", "local only");
        git(root, "mv", "old name.txt", "new name.txt");
        Files.delete(root.resolve("tracked.txt"));
        Files.writeString(root.resolve("dual.txt"), "added");
        git(root, "add", "dual.txt");
        Files.writeString(root.resolve("dual.txt"), "edited after staging");
        Files.createFile(root.resolve("ignored.txt"));
        Files.createFile(root.resolve("new file.txt"));

        assertEquals(List.of(
                "dual.txt | Índice: añadido · Trabajo: modificado",
                "new file.txt | Sin seguimiento",
                "old name.txt → new name.txt | Índice: renombrado",
                "tracked.txt | Trabajo: eliminado"
        ), formattedRows(root).stream().sorted().toList());
    }

    @Test
    public void reportsConflictAsOneRow() throws Exception {
        var root = repository();
        git(root, "branch", "other");
        Files.writeString(root.resolve("tracked.txt"), "main");
        git(root, "commit", "-am", "main edit");
        git(root, "switch", "other");
        Files.writeString(root.resolve("tracked.txt"), "other");
        git(root, "commit", "-am", "other edit");
        git(root, "switch", "main");
        gitExpecting(root, 1, "merge", "other");

        assertEquals(List.of("tracked.txt | En conflicto"), formattedRows(root));
    }

    @Test
    public void countsAStagedDeletionAndUntrackedReplacementOnce() throws Exception {
        var root = repository();
        git(root, "rm", "tracked.txt");
        Files.writeString(root.resolve("tracked.txt"), "replacement");

        assertEquals(List.of("tracked.txt | Índice: eliminado · Trabajo: sin seguimiento"), formattedRows(root));
    }

    private List<String> formattedRows(Path root) throws Exception {
        return status(root).stream().map(GitStatus.Entry::label).toList();
    }

    private List<String> paths(Path root) throws Exception {
        return status(root).stream().map(GitStatus.Entry::path).sorted().toList();
    }

    private List<GitStatus.Entry> status(Path root) throws Exception {
        return GitStatusQuery.read((command, config, args) -> {
            var parameters = new ArrayList<>(GitStatusQuery.GLOBAL_OPTIONS);
            for (var override : config) {
                parameters.add("-c");
                parameters.add(override);
            }
            parameters.add(command.name().toLowerCase(Locale.ROOT));
            parameters.addAll(List.of(args));
            try {
                var process = gitProcess(root, GitStatusQuery.ENVIRONMENT, parameters);
                var output = process.getInputStream().readAllBytes();
                if (process.waitFor() != 0) {
                    throw new VcsException("Git read failed");
                }
                return output;
            } catch (IOException | InterruptedException failure) {
                throw new AssertionError(failure);
            }
        });
    }

    private Path repository() throws Exception {
        var root = temporary.newFolder().toPath();
        git(root, "init", "--template=", "-b", "main");
        Files.writeString(root.resolve("tracked.txt"), "base");
        Files.writeString(root.resolve(".gitignore"), "ignored.txt\n");
        git(root, "add", ".");
        git(root, "config", "user.name", "Test");
        git(root, "config", "user.email", "test@example.invalid");
        git(root, "config", "commit.gpgsign", "false");
        git(root, "config", "status.renames", "true");
        git(root, "commit", "-m", "base");
        return root;
    }

    private byte[] git(Path root, String... args) throws Exception {
        return gitExpecting(root, 0, args);
    }

    private byte[] gitExpecting(Path root, int exitCode, String... args) throws Exception {
        var process = gitProcess(root, Map.of(), List.of(args));
        var output = process.getInputStream().readAllBytes();
        assertEquals(List.of(args).toString(), exitCode, process.waitFor());
        return output;
    }

    private Process gitProcess(Path root, Map<String, String> environment, List<String> args) throws IOException {
        var command = new ArrayList<>(List.of("git"));
        command.addAll(args);
        var builder = new ProcessBuilder(command).directory(root.toFile())
                .redirectError(ProcessBuilder.Redirect.INHERIT);
        builder.environment().keySet().removeIf(name -> name.toUpperCase(Locale.ROOT).startsWith("GIT_"));
        builder.environment().put("GIT_CONFIG_NOSYSTEM", "1");
        builder.environment().put("GIT_CONFIG_GLOBAL", temporary.getRoot().toPath().resolve("test-global-config").toString());
        builder.environment().putAll(environment);
        return builder.start();
    }
}
