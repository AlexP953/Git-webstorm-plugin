package io.github.alexp953.gitchanges;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;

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
        return GitStatus.parse(git(root, "--no-optional-locks", "status",
                "--porcelain=v2", "-z", "--untracked-files=all"));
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
        var command = new java.util.ArrayList<>(List.of("git"));
        command.addAll(List.of(args));
        var builder = new ProcessBuilder(command).directory(root.toFile())
                .redirectError(ProcessBuilder.Redirect.INHERIT);
        builder.environment().put("GIT_CONFIG_NOSYSTEM", "1");
        builder.environment().put("GIT_CONFIG_GLOBAL", root.resolve(".git/test-global-config").toString());
        var process = builder.start();
        var output = process.getInputStream().readAllBytes();
        assertEquals(command.toString(), exitCode, process.waitFor());
        return output;
    }
}
