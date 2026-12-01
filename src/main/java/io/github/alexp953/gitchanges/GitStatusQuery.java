package io.github.alexp953.gitchanges;

import com.intellij.openapi.util.SystemInfo;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vcs.VcsException;
import git4idea.commands.GitCommand;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

final class GitStatusQuery {
    static final int MAX_COMPARISON_BYTES = 20 * 1024 * 1024;
    private static final Path ORIGINAL_GIT_DIRECTORY = Path.of(".git");
    private static final Pattern OBJECT_ID = Pattern.compile("[0-9a-f]{40}|[0-9a-f]{64}");

    @FunctionalInterface
    interface Runner {
        Result run(GitCommand command, Path gitDirectory, Map<String, String> environment, String... args)
                throws VcsException;
    }

    record Result(int exitCode, byte[] output) {
        byte[] requireSuccess() throws VcsException {
            if (exitCode != 0) {
                throw new VcsException("Git read failed");
            }
            return output;
        }
    }

    private GitStatusQuery() {
    }

    static List<GitStatus.Entry> read(Path root, Runner runner) throws VcsException {
        return withSnapshot(root, runner, (repo, snapshot, environment) -> {
            var info = Files.createDirectory(snapshot.resolve("info"));
            copyIfPresent(repo.commonDirectory().resolve("info/attributes"), info.resolve("attributes"));
            copyIfPresent(repo.commonDirectory().resolve("info/exclude"), info.resolve("exclude"));
            copyIfPresent(repo.gitDirectory().resolve("info/sparse-checkout"), info.resolve("sparse-checkout"));
            copyReplacementRefs(repo.commonDirectory(), snapshot, runner);
            // Preserve the index time so Git can detect worktree edits made in the same clock tick.
            copyIfPresent(repo.gitDirectory().resolve("index"), snapshot.resolve("index"));
            // Git refreshes split-index timestamps even during status. Give it private copies.
            try (var indexes = Files.newDirectoryStream(repo.gitDirectory(), "sharedindex.*")) {
                for (var index : indexes) {
                    copyIfPresent(index, snapshot.resolve(index.getFileName()));
                }
            }
            // A submodule's worktree is queried independently if WebStorm has configured it as a root.
            return GitStatus.parse(runner.run(GitCommand.STATUS, snapshot, environment,
                    "--porcelain=v2", "-z", "--untracked-files=all", "--ignore-submodules=dirty").requireSuccess());
        });
    }

    static GitComparison.Contents readComparison(Path root, GitComparison comparison, Runner runner)
            throws VcsException, IOException {
        var before = comparison.before();
        var after = comparison.after();
        if (after != null && after.source() == GitComparison.Source.WORKTREE) {
            var index = before == null ? null : withSnapshot(root, runner,
                    (repo, snapshot, environment) -> readBlob(before, runner, snapshot, environment));
            return new GitComparison.Contents(index, readWorktree(root, after.name()));
        }
        if (after == null && before != null && before.source() == GitComparison.Source.INDEX) {
            var path = before.name().resolve(root);
            if (path != null && (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(path))) {
                throw new IOException("The working file was restored");
            }
        }
        return withSnapshot(root, runner, (repo, snapshot, environment) -> new GitComparison.Contents(
                readBlob(before, runner, snapshot, environment), readBlob(after, runner, snapshot, environment)));
    }

    private static byte[] readWorktree(Path root, GitStatus.Name name) throws IOException {
        var path = name.resolveWorkingPath(root);
        var realRoot = root.toRealPath();
        // Windows junctions can redirect directories without being symbolic links.
        var parent = path.getParent().toRealPath();
        var ancestor = parent;
        while (ancestor.getNameCount() > realRoot.getNameCount()) {
            ancestor = ancestor.getParent();
        }
        // Windows Path equality ignores case even in case-sensitive directories.
        if (!ancestor.equals(realRoot) || (SystemInfo.isWindows && !ancestor.toString().equals(realRoot.toString()))) {
            throw new IOException("The working file parent is outside the Git root");
        }
        var file = parent.resolve(path.getFileName());
        if (Files.isSymbolicLink(file)) {
            var target = Files.readSymbolicLink(file);
            var text = target.toString();
            if (!Path.of(text).equals(target)) {
                throw new IOException("The symbolic link target cannot be decoded");
            }
            return text.getBytes(StandardCharsets.UTF_8);
        }
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Working file is unavailable");
        }
        try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            var content = input.readNBytes(MAX_COMPARISON_BYTES + 1);
            if (content.length > MAX_COMPARISON_BYTES) {
                throw new IOException("Working file exceeds the comparison size limit");
            }
            return content;
        }
    }

    private static byte[] readBlob(GitComparison.Side side, Runner runner, Path snapshot,
                                   Map<String, String> environment) throws VcsException {
        if (side == null) {
            return null;
        }
        var objectId = side.objectId();
        if (objectId == null || !OBJECT_ID.matcher(objectId).matches()) {
            throw new VcsException("Invalid Git blob identifier");
        }
        var size = runner.run(GitCommand.CAT_FILE, snapshot, environment, "-s", objectId + "^{blob}").requireSuccess();
        if (Long.parseLong(new String(size, StandardCharsets.US_ASCII).strip()) > MAX_COMPARISON_BYTES) {
            throw new VcsException("Git blob exceeds the comparison size limit");
        }
        return runner.run(GitCommand.CAT_FILE, snapshot, environment, "blob", objectId).requireSuccess();
    }

    @FunctionalInterface
    private interface SnapshotReader<T> {
        T read(Repository repo, Path snapshot, Map<String, String> environment) throws IOException, VcsException;
    }

    private static <T> T withSnapshot(Path root, Runner runner, SnapshotReader<T> reader) throws VcsException {
        try {
            var repo = readRepository(root, runner);
            var config = runner.run(GitCommand.CONFIG, ORIGINAL_GIT_DIRECTORY, Map.of(), "--null", "--includes", "--list")
                    .requireSuccess();

            var snapshot = Files.createTempDirectory("webstorm-git-status-");
            try {
                Files.write(snapshot.resolve("config"), GitStatusConfig.sanitize(config));
                Files.writeString(snapshot.resolve("HEAD"), repo.head() + "\n");
                // Only status copies replacement refs. Comparisons read the exact recorded object IDs.
                Files.createDirectory(snapshot.resolve("refs"));
                var environment = Map.of(
                        "GIT_CONFIG_NOSYSTEM", "1",
                        "GIT_CONFIG_GLOBAL", Files.createFile(snapshot.resolve("global-config")).toString(),
                        "GIT_OBJECT_DIRECTORY", repo.objects().toString()
                );
                return reader.read(repo, snapshot, environment);
            } finally {
                FileUtil.delete(snapshot.toFile());
            }
        } catch (IOException failure) {
            throw new VcsException("Cannot prepare a read-only Git query", failure);
        }
    }

    private record Repository(Path gitDirectory, Path commonDirectory, Path objects, String head) {}

    private static Repository readRepository(Path root, Runner runner) throws IOException, VcsException {
        var result = runner.run(GitCommand.REV_PARSE, ORIGINAL_GIT_DIRECTORY, Map.of(),
                "--absolute-git-dir", "--git-common-dir", "--git-path", "objects", "--verify", "--quiet", "HEAD");
        if (result.exitCode() != 0 && result.exitCode() != 1) {
            result.requireSuccess();
        }
        boolean unborn = result.exitCode() == 1;
        var lines = decode(result.output()).lines().toList();
        if (lines.isEmpty()) {
            throw new VcsException("Missing Git repository metadata");
        }
        String head = "ref: refs/heads/unborn";
        if (!unborn) {
            head = lines.getLast();
            if (!OBJECT_ID.matcher(head).matches()) {
                throw new VcsException("Invalid Git repository HEAD");
            }
        }
        if (lines.size() == (unborn ? 3 : 4)) {
            return new Repository(root.resolve(lines.get(0)), root.resolve(lines.get(1)), root.resolve(lines.get(2)), head);
        }
        // Git does not escape embedded newlines in path output. Read each path separately when needed.
        return new Repository(
                gitPath(root, runner, "--absolute-git-dir"),
                gitPath(root, runner, "--git-common-dir"),
                gitPath(root, runner, "--git-path", "objects"), head);
    }

    private static Path gitPath(Path root, Runner runner, String... args) throws IOException, VcsException {
        var output = decode(runner.run(GitCommand.REV_PARSE, ORIGINAL_GIT_DIRECTORY, Map.of(), args).requireSuccess());
        if (!output.endsWith("\n") || output.length() == 1) {
            throw new VcsException("Invalid Git repository path");
        }
        int end = output.length() - 1;
        if (java.io.File.separatorChar == '\\' && output.charAt(end - 1) == '\r') {
            end--;
        }
        return root.resolve(output.substring(0, end));
    }

    private static String decode(byte[] output) throws IOException {
        return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(output)).toString();
    }

    private static void copyReplacementRefs(Path commonDirectory, Path snapshot, Runner runner)
            throws IOException, VcsException {
        if (Files.exists(commonDirectory.resolve("refs/replace"))
                || Files.exists(commonDirectory.resolve("packed-refs"))
                || Files.exists(commonDirectory.resolve("reftable"))) {
            var refs = runner.run(GitCommand.FOR_EACH_REF, ORIGINAL_GIT_DIRECTORY, Map.of(),
                    "--format=%(objectname) %(refname)", "refs/replace").requireSuccess();
            if (refs.length > 0) {
                Files.write(snapshot.resolve("packed-refs"), refs);
            }
        }
    }

    private static void copyIfPresent(Path source, Path target) throws IOException {
        try {
            Files.copy(source, target, StandardCopyOption.COPY_ATTRIBUTES);
        } catch (NoSuchFileException absent) {
            // This repository does not have this optional metadata.
        }
    }
}
