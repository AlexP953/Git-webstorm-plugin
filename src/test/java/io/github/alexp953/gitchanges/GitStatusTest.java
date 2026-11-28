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

    private List<String> paths(Path root) throws Exception {
        return GitStatus.parse(git(root, "--no-optional-locks", "status",
                "--porcelain=v2", "-z", "--untracked-files=all")).stream().sorted().toList();
    }

    private Path repository() throws Exception {
        var root = temporary.newFolder().toPath();
        git(root, "init", "-b", "main");
        Files.writeString(root.resolve("tracked.txt"), "base");
        Files.writeString(root.resolve(".gitignore"), "ignored.txt\n");
        git(root, "add", ".");
        git(root, "-c", "user.name=Test", "-c", "user.email=test@example.invalid", "commit", "-m", "base");
        return root;
    }

    private byte[] git(Path root, String... args) throws Exception {
        var command = new java.util.ArrayList<>(List.of("git"));
        command.addAll(List.of(args));
        var process = new ProcessBuilder(command).directory(root.toFile())
                .redirectError(ProcessBuilder.Redirect.INHERIT).start();
        var output = process.getInputStream().readAllBytes();
        assertEquals(command.toString(), 0, process.waitFor());
        return output;
    }
}
