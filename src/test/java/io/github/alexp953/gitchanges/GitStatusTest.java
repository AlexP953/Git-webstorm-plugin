package io.github.alexp953.gitchanges;

import com.intellij.execution.ExecutionException;
import com.intellij.execution.configurations.GeneralCommandLine;
import com.intellij.openapi.vcs.VcsException;
import git4idea.commands.GitCommand;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assume.assumeFalse;
import static org.junit.Assume.assumeTrue;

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
    public void excludesIgnoredDirectoriesAndHonorsNestedExceptions() throws Exception {
        var root = repository();
        Files.writeString(root.resolve(".gitignore"), "/generated/\n/tracked.txt\n");
        var generated = Files.createDirectories(root.resolve("generated/deep"));
        Files.createFile(generated.resolve("drop.txt"));
        var module = Files.createDirectory(root.resolve("module"));
        Files.writeString(module.resolve(".gitignore"), "*.tmp\n!keep.tmp\n");
        Files.createFile(module.resolve("drop.tmp"));
        Files.createFile(module.resolve("keep.tmp"));
        Files.writeString(root.resolve("tracked.txt"), "changed");

        assertEquals(List.of(".gitignore", "module/.gitignore", "module/keep.tmp", "tracked.txt"), paths(root));
    }

    @Test
    public void honorsTheGlobalIgnoreFileFromTheGitEnvironment() throws Exception {
        var root = repository();
        var globalConfig = temporary.newFile("custom-global-config").toPath();
        var globalIgnore = temporary.newFile("global.gitignore").toPath();
        Files.writeString(globalIgnore, "/generated/\n/ignored-by-global.txt\n");
        var environment = Map.of("GIT_CONFIG_GLOBAL", globalConfig.toString());
        var config = gitProcess(root, environment, List.of("config", "--global", "core.excludesFile", globalIgnore.toString()));
        assertEquals(0, config.waitFor());
        var generated = Files.createDirectories(root.resolve("generated/deep"));
        Files.createFile(generated.resolve("drop.txt"));
        Files.createFile(root.resolve("ignored-by-global.txt"));
        Files.createFile(root.resolve("keep.txt"));

        assertEquals(List.of("keep.txt"), status(root, environment, () -> {}).stream().map(entry -> entry.path().value()).toList());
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
    public void preservesAnExplicitlyDisabledProcessFilter() throws Exception {
        var root = repository();
        git(root, "config", "filter.Test.clean", "echo filter-ran > filter-marker");
        git(root, "config", "filter.Test.process", "");
        Files.writeString(root.resolve(".gitattributes"), "tracked.txt filter=Test\n");
        var tracked = root.resolve("tracked.txt");
        Files.writeString(tracked, "edit");
        Files.setLastModifiedTime(tracked, FileTime.fromMillis(100_000));

        assertEquals(List.of(".gitattributes | Sin seguimiento", "tracked.txt | Trabajo: modificado"),
                formattedRows(root).stream().sorted().toList());
        assertFalse(Files.exists(root.resolve("filter-marker")));
    }

    @Test
    public void ignoresAFilterAddedAfterReadingConfiguration() throws Exception {
        var root = repository();
        Files.writeString(root.resolve(".gitattributes"), "tracked.txt filter=Late\n");
        var tracked = root.resolve("tracked.txt");
        Files.writeString(tracked, "edit");
        Files.setLastModifiedTime(tracked, FileTime.fromMillis(100_000));

        status(root, Map.of(), () -> {
            try {
                git(root, "config", "filter.Late.clean", "echo filter-ran > filter-marker");
            } catch (Exception failure) {
                throw new AssertionError(failure);
            }
        });

        assertFalse(Files.exists(root.resolve("filter-marker")));
        assertThrows(VcsException.class, () -> status(root));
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
    public void finalProcessUsesEachRootsOwnIndex() throws Exception {
        var root = repository();
        var linked = temporary.getRoot().toPath().resolve("linked");
        git(root, "worktree", "add", "-b", "linked", linked.toString());
        Files.createFile(root.resolve("main-only.txt"));
        git(root, "add", "main-only.txt");
        Files.createFile(linked.resolve("linked-only.txt"));
        git(linked, "add", "linked-only.txt");
        var unrelated = repository().resolve(".git");
        var injected = Map.of(
                "GIT_INDEX_FILE", unrelated.resolve("index").toString(),
                "GIT_CONFIG", unrelated.resolve("config").toString(),
                "GIT_COMMON_DIR", unrelated.toString(),
                "GIT_CONFIG_COUNT", "1",
                "GIT_CONFIG_KEY_0", "core.bare",
                "GIT_CONFIG_VALUE_0", "true"
        );

        assertEquals(List.of("main-only.txt | Índice: añadido"),
                status(root, injected, () -> {}).stream().map(GitStatus.Entry::label).toList());
        assertEquals(List.of("linked-only.txt | Índice: añadido"),
                status(linked, injected, () -> {}).stream().map(GitStatus.Entry::label).toList());
    }

    @Test
    public void handlesAnUnbornBranch() throws Exception {
        var root = temporary.newFolder().toPath();
        git(root, "init", "--template=", "-b", "main");
        Files.createFile(root.resolve("staged.txt"));
        git(root, "add", "staged.txt");

        assertEquals(List.of("staged.txt | Índice: añadido"), formattedRows(root));
    }

    @Test
    public void readsASplitIndexWithoutRefreshingItsOriginalTimestamps() throws Exception {
        var root = repository();
        git(root, "update-index", "--split-index");
        var gitDirectory = root.resolve(".git");
        var savedTime = FileTime.fromMillis(100_000);
        List<Path> shared;
        try (var files = Files.list(gitDirectory)) {
            shared = files.filter(path -> path.getFileName().toString().startsWith("sharedindex.")).toList();
        }
        assertFalse(shared.isEmpty());
        for (var path : shared) {
            Files.setLastModifiedTime(path, savedTime);
        }

        assertEquals(List.of(), formattedRows(root));
        for (var path : shared) {
            assertEquals(savedTime, Files.getLastModifiedTime(path));
        }
    }

    @Test
    public void preservesPackedReplacementRefsAndLocalExcludes() throws Exception {
        var root = repository();
        Files.writeString(root.resolve("tracked.txt"), "next commit");
        git(root, "commit", "-am", "second commit");
        git(root, "replace", "HEAD", "HEAD^");
        git(root, "pack-refs", "--all");
        var info = Files.createDirectories(root.resolve(".git/info"));
        Files.writeString(info.resolve("exclude"), "local.txt\n");
        Files.createFile(root.resolve("local.txt"));

        assertEquals(List.of("tracked.txt | Índice: modificado"), formattedRows(root));
    }

    @Test
    public void readsGitMetadataPathsContainingNewlines() throws Exception {
        assumeFalse(java.io.File.separatorChar == '\\');
        var root = Files.move(repository(), temporary.getRoot().toPath().resolve("root\nnew line"));

        assertEquals(List.of(), formattedRows(root));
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

    @Test
    public void comparesHeadAndIndexInEachRootWithoutChangingTheRepository() throws Exception {
        for (String text : List.of("one", "two")) {
            var root = repository();
            var file = root.resolve("tracked.txt");
            Files.writeString(file, text + " index");
            git(root, "add", "tracked.txt");
            Files.writeString(file, text + " worktree");
            var entry = status(root).getFirst();
            var head = git(root, "rev-parse", "HEAD");
            var index = Files.readAllBytes(root.resolve(".git/index"));

            var comparison = GitStatusQuery.readComparison(root, GitComparison.staged(entry), runner(root));
            assertEquals("base", text(comparison.before()));
            assertEquals(text + " index", text(comparison.after()));
            assertEquals(text + " worktree", Files.readString(file));
            assertArrayEquals(head, git(root, "rev-parse", "HEAD"));
            assertArrayEquals(index, Files.readAllBytes(root.resolve(".git/index")));
        }
    }

    @Test
    public void comparesStagedRenameAndDeletionWithTheirHeadContent() throws Exception {
        var root = repository();
        git(root, "mv", "tracked.txt", "renamed.txt");
        git(root, "rm", ".gitignore");
        var entries = status(root);
        var rename = GitComparison.staged(entries.stream().filter(entry -> entry.index() == 'R').findFirst().orElseThrow());
        var deletion = GitComparison.staged(entries.stream().filter(entry -> entry.index() == 'D').findFirst().orElseThrow());

        assertEquals("tracked.txt", rename.before().name().value());
        assertEquals("renamed.txt", rename.after().name().value());
        var renamed = GitStatusQuery.readComparison(root, rename, runner(root));
        assertEquals("base", text(renamed.before()));
        assertEquals("base", text(renamed.after()));
        var deleted = GitStatusQuery.readComparison(root, deletion, runner(root));
        assertEquals("ignored.txt\n", text(deleted.before()));
        assertNull(deleted.after());
    }

    @Test
    public void comparesTheFirstStagedFileAgainstAnEmptySide() throws Exception {
        var root = temporary.newFolder().toPath();
        git(root, "init", "--template=", "-b", "main");
        Files.writeString(root.resolve("new.txt"), "");
        git(root, "add", "new.txt");

        var comparison = GitStatusQuery.readComparison(root, GitComparison.staged(status(root).getFirst()), runner(root));
        assertNull(comparison.before());
        assertEquals("", text(comparison.after()));
    }

    @Test
    public void readsRecordedBlobIdsEvenIfAReplacementAppearsAfterRefresh() throws Exception {
        var root = repository();
        Files.writeString(root.resolve("tracked.txt"), "staged");
        git(root, "add", "tracked.txt");
        var comparison = GitComparison.staged(status(root).getFirst());
        Files.writeString(root.resolve("tracked.txt"), "replacement");
        String object = text(git(root, "hash-object", "-w", "tracked.txt")).strip();
        git(root, "replace", comparison.after().objectId(), object);

        var contents = GitStatusQuery.readComparison(root, comparison, runner(root));
        assertEquals("staged", text(contents.after()));
    }

    @Test
    public void failsComparisonsOfMissingPromisorBlobsWithoutDownloading() throws Exception {
        var remote = repository();
        var root = repository();
        Files.writeString(root.resolve("tracked.txt"), "staged");
        git(root, "add", "tracked.txt");
        var comparison = GitComparison.staged(status(root).getFirst());
        String object = comparison.before().objectId();
        var objects = root.resolve(".git/objects");
        var loose = objects.resolve(object.substring(0, 2)).resolve(object.substring(2));
        Files.delete(loose);
        git(root, "config", "remote.origin.url", remote.toUri().toString());
        git(root, "config", "remote.origin.promisor", "true");

        assertThrows(VcsException.class, () -> GitStatusQuery.readComparison(root, comparison, runner(root)));
        assertFalse(Files.exists(loose));
        try (var packs = Files.list(objects.resolve("pack"))) {
            assertEquals(0, packs.count());
        }
        git(root, "cat-file", "-e", object);
    }

    @Test
    public void comparesIndexAndWorktreeIndependentlyFromStagedChangesInBothRoots() throws Exception {
        for (String rootName : List.of("first", "second")) {
            var root = repository();
            var path = root.resolve("tracked.txt");
            Files.writeString(path, rootName + " index");
            git(root, "add", "tracked.txt");
            Files.writeString(path, rootName + " worktree");
            var entry = status(root).getFirst();

            var staged = GitStatusQuery.readComparison(root, GitComparison.staged(entry), runner(root));
            var unstaged = GitStatusQuery.readComparison(root, GitComparison.unstaged(entry), runner(root));

            assertEquals("base", text(staged.before()));
            assertEquals(rootName + " index", text(staged.after()));
            assertEquals(rootName + " index", text(unstaged.before()));
            assertEquals(rootName + " worktree", text(unstaged.after()));
        }
    }

    @Test
    public void comparesUntrackedAdditionAndUnstagedDeletionAgainstEmptySides() throws Exception {
        var root = repository();
        Files.delete(root.resolve("tracked.txt"));
        var newPath = root.resolve("untracked.txt");
        Files.writeString(newPath, "working copy");
        var entries = status(root);
        var added = GitComparison.unstaged(entries.stream().filter(entry -> entry.worktree() == '?').findFirst().orElseThrow());
        var removed = GitComparison.unstaged(entries.stream().filter(entry -> entry.worktree() == 'D').findFirst().orElseThrow());

        var addition = GitStatusQuery.readComparison(root, added, (command, directory, environment, args) -> {
            throw new AssertionError("An untracked file requires no Git command");
        });
        assertNull(addition.before());
        assertEquals("working copy", text(addition.after()));
        var deletion = GitStatusQuery.readComparison(root, removed, runner(root));
        assertEquals("base", text(deletion.before()));
        assertNull(deletion.after());
        Files.writeString(root.resolve("tracked.txt"), "restored");
        assertThrows(IOException.class, () -> GitStatusQuery.readComparison(root, removed, runner(root)));
        Files.delete(newPath);
        assertThrows(IOException.class, () -> GitStatusQuery.readComparison(root, added, runner(root)));
    }

    @Test
    public void comparesAnUntrackedReplacementSeparatelyFromTheStagedDeletion() throws Exception {
        var root = repository();
        git(root, "rm", "tracked.txt");
        Files.writeString(root.resolve("tracked.txt"), "replacement");
        var entry = status(root).getFirst();

        var staged = GitStatusQuery.readComparison(root, GitComparison.staged(entry), runner(root));
        var unstaged = GitStatusQuery.readComparison(root, GitComparison.unstaged(entry), runner(root));

        assertEquals("base", text(staged.before()));
        assertNull(staged.after());
        assertNull(unstaged.before());
        assertEquals("replacement", text(unstaged.after()));
    }

    @Test
    public void comparesAnUnstagedRenameUsingTheOriginalIndexPath() throws Exception {
        var root = repository();
        Files.move(root.resolve("tracked.txt"), root.resolve("renamed.txt"));
        git(root, "add", "-N", "renamed.txt");
        var rename = GitComparison.unstaged(status(root).getFirst());

        assertEquals("tracked.txt", rename.before().name().value());
        assertEquals("renamed.txt", rename.after().name().value());
        var contents = GitStatusQuery.readComparison(root, rename, runner(root));
        assertEquals("base", text(contents.before()));
        assertEquals("base", text(contents.after()));
    }

    @Test
    public void readsTheWorkingSymlinkTargetTextInsteadOfTheLinkedFile() throws Exception {
        assumeFalse(java.io.File.separatorChar == '\\');
        var root = repository();
        var external = temporary.newFile("outside.txt").toPath();
        Files.writeString(external, "external file content");
        Files.createSymbolicLink(root.resolve("link.txt"), external);
        var comparison = GitComparison.unstaged(status(root).getFirst());

        var contents = GitStatusQuery.readComparison(root, comparison, runner(root));
        assertEquals(external.toString(), text(contents.after()));
    }

    @Test
    public void rejectsAWorkingPathWhoseParentBecameASymlink() throws Exception {
        assumeFalse(java.io.File.separatorChar == '\\');
        var root = repository();
        var directory = Files.createDirectory(root.resolve("dir"));
        Files.writeString(directory.resolve("new.txt"), "original");
        var replacement = Files.createDirectory(root.resolve("replacement"));
        Files.writeString(replacement.resolve("new.txt"), "wrong file");
        var entry = status(root).stream().filter(item -> item.path().value().equals("dir/new.txt"))
                .findFirst().orElseThrow();
        var comparison = GitComparison.unstaged(entry);
        Files.delete(directory.resolve("new.txt"));
        Files.delete(directory);
        Files.createSymbolicLink(directory, replacement);

        assertThrows(IOException.class, () -> GitStatusQuery.readComparison(root, comparison, runner(root)));
    }

    @Test
    public void rejectsAWorkingPathThroughADirectoryJunction() throws Exception {
        assumeTrue(java.io.File.separatorChar == '\\');
        var root = repository();
        assumeTrue("Junction fixture requires NTFS", Files.getFileStore(root).type().equalsIgnoreCase("NTFS"));
        var directory = Files.createDirectory(root.resolve("dir"));
        var file = Files.writeString(directory.resolve("new.txt"), "original");
        var comparison = GitComparison.unstaged(status(root).getFirst());
        var outside = temporary.newFolder("outside").toPath();
        Files.writeString(outside.resolve(file.getFileName()), "outside");
        Files.delete(file);
        Files.delete(directory);
        var junction = new ProcessBuilder("cmd.exe", "/d", "/c", "mklink", "/J", "dir", "..\\outside")
                .directory(root.toFile()).redirectErrorStream(true).start();
        var output = junction.getInputStream().readAllBytes();
        assertEquals(new String(output, StandardCharsets.UTF_8), 0, junction.waitFor());
        try {
            assertFalse(Files.isSymbolicLink(directory));
            assertEquals(outside.toRealPath(), directory.toRealPath());
            var failure = assertThrows(IOException.class,
                    () -> GitStatusQuery.readComparison(root, comparison, runner(root)));
            assertEquals("The working file parent is outside the Git root", failure.getMessage());
        } finally {
            Files.delete(directory);
        }
    }

    @Test
    public void readsAWorkingFileUnderAnAliasedRoot() throws Exception {
        assumeFalse(java.io.File.separatorChar == '\\');
        var root = repository();
        var directory = Files.createDirectory(root.resolve("dir"));
        Files.writeString(directory.resolve("new.txt"), "working file");
        var comparison = GitComparison.unstaged(status(root).getFirst());
        var alias = temporary.getRoot().toPath().resolve("root-alias");
        Files.createSymbolicLink(alias, root);

        assertEquals("working file", text(GitStatusQuery.readComparison(alias, comparison, runner(alias)).after()));
    }

    @Test
    public void showsOppositeModeChangesInTheTwoComparisonsForIdenticalContents() throws Exception {
        var root = repository();
        assumeTrue(Files.getFileStore(root).supportsFileAttributeView("posix"));
        git(root, "config", "core.filemode", "true");
        git(root, "update-index", "--chmod=+x", "tracked.txt");
        var entry = status(root).getFirst();

        var staged = GitComparison.staged(entry);
        var unstaged = GitComparison.unstaged(entry);
        var stagedBytes = GitStatusQuery.readComparison(root, staged, runner(root));
        var unstagedBytes = GitStatusQuery.readComparison(root, unstaged, runner(root));

        assertArrayEquals(stagedBytes.before(), stagedBytes.after());
        assertArrayEquals(unstagedBytes.before(), unstagedBytes.after());
        assertEquals("HEAD · modo 100644 (sin ejecución) · tracked.txt", staged.sideTitle(staged.before()));
        assertEquals("Índice · modo 100755 (ejecutable) · tracked.txt", staged.sideTitle(staged.after()));
        assertEquals("Índice · modo 100755 (ejecutable) · tracked.txt", unstaged.sideTitle(unstaged.before()));
        assertEquals("Copia de trabajo · modo 100644 (sin ejecución) · tracked.txt", unstaged.sideTitle(unstaged.after()));
    }

    @Test
    public void resolvesOnlyTheExistingDestinationAfterTwoRenames() throws Exception {
        var root = repository();
        git(root, "mv", "tracked.txt", "intermediate.txt");
        Files.move(root.resolve("intermediate.txt"), root.resolve("final.txt"));
        git(root, "add", "-N", "final.txt");
        var rows = GitChangesSnapshot.read(List.of(new GitChangesSnapshot.Repository(root.toString(),
                () -> GitStatusQuery.read(root, runner(root))))).rows();
        var intermediate = rows.stream().filter(row -> row.entry().path().value().equals("intermediate.txt"))
                .findFirst().orElseThrow();
        var destination = rows.stream().filter(row -> row.entry().path().value().equals("final.txt"))
                .findFirst().orElseThrow();

        assertEquals("100644", intermediate.entry().worktreeMode());
        assertThrows(NoSuchFileException.class, intermediate::editorPath);
        assertEquals(root.resolve("final.txt").toRealPath(), destination.editorPath());
    }

    @Test
    public void editorUsesTheCurrentFileAfterADeletionIsRestored() throws Exception {
        var root = repository();
        var file = root.resolve("tracked.txt");
        Files.delete(file);
        var entry = status(root).getFirst();
        var row = new GitChangesSnapshot.Row(root.toString(), entry, entry.label());
        assertThrows(NoSuchFileException.class, row::editorPath);

        Files.writeString(file, "restored");
        assertEquals(file.toRealPath(), row.editorPath());
    }

    @Test
    public void editorFollowsInternalLinksAndRejectsRetargetingOutsideTheRealRoot() throws Exception {
        assumeFalse(java.io.File.separatorChar == '\\');
        var root = repository();
        var alias = temporary.getRoot().toPath().resolve("root-alias");
        Files.createSymbolicLink(alias, root);
        var link = Files.createSymbolicLink(root.resolve("link.txt"), Path.of("tracked.txt"));
        var entry = status(root).getFirst();
        var row = new GitChangesSnapshot.Row(alias.toString(), entry, entry.label());
        assertEquals(root.resolve("tracked.txt").toRealPath(), row.editorPath());

        Files.delete(link);
        Files.createSymbolicLink(link, temporary.newFile("outside-target.txt").toPath());
        assertThrows(GitChangesSnapshot.OutsideRootException.class, row::editorPath);
    }

    @Test
    public void editorRejectsCaseDistinctSiblingThroughNtfsJunction() throws Exception {
        assumeTrue(java.io.File.separatorChar == '\\');
        var parent = temporary.newFolder().toPath();
        assumeTrue("Junction fixture requires NTFS", Files.getFileStore(parent).type().equalsIgnoreCase("NTFS"));
        var enable = new ProcessBuilder("fsutil.exe", "file", "setCaseSensitiveInfo", parent.toString(), "enable")
                .redirectErrorStream(true).start();
        var enableOutput = enable.getInputStream().readAllBytes();
        assumeTrue(new String(enableOutput, StandardCharsets.UTF_8), enable.waitFor() == 0);

        var root = Files.createDirectory(parent.resolve("repo"));
        var outside = Files.createDirectory(parent.resolve("REPO"));
        var externalFile = Files.writeString(outside.resolve("new.txt"), "outside");
        var internalFile = Files.writeString(root.resolve("new.txt"), "inside");
        var entry = GitStatus.parse("? new.txt\0".getBytes(StandardCharsets.UTF_8)).getFirst();
        var internalRow = new GitChangesSnapshot.Row(root.toString(), entry, entry.label());
        assertEquals(internalFile.toRealPath().toString(), internalRow.editorPath().toString());

        var junction = new ProcessBuilder("cmd.exe", "/d", "/c", "mklink", "/J", "redirect", "..\\REPO")
                .directory(root.toFile()).redirectErrorStream(true).start();
        var output = junction.getInputStream().readAllBytes();
        assertEquals(new String(output, StandardCharsets.UTF_8), 0, junction.waitFor());
        var redirect = root.resolve("redirect");
        try {
            assertEquals(externalFile.toRealPath().toString(), redirect.resolve("new.txt").toRealPath().toString());
            assertFalse(internalFile.toRealPath().toString().equals(externalFile.toRealPath().toString()));
            var redirectedEntry = GitStatus.parse("? redirect/new.txt\0".getBytes(StandardCharsets.UTF_8)).getFirst();
            var redirectedRow = new GitChangesSnapshot.Row(root.toString(), redirectedEntry, redirectedEntry.label());
            assertThrows(GitChangesSnapshot.OutsideRootException.class, redirectedRow::editorPath);
        } finally {
            Files.delete(redirect);
        }
    }

    private static String text(byte[] bytes) {
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private List<String> formattedRows(Path root) throws Exception {
        return status(root).stream().map(GitStatus.Entry::label).toList();
    }

    private List<String> paths(Path root) throws Exception {
        return status(root).stream().map(entry -> entry.path().value()).sorted().toList();
    }

    private List<GitStatus.Entry> status(Path root) throws Exception {
        return status(root, Map.of(), () -> {});
    }

    private List<GitStatus.Entry> status(Path root, Map<String, String> inherited, Runnable beforeStatus)
            throws VcsException {
        return GitStatusQuery.read(root, runner(root, inherited, beforeStatus));
    }

    private GitStatusQuery.Runner runner(Path root) {
        return runner(root, Map.of(), () -> {});
    }

    private GitStatusQuery.Runner runner(Path root, Map<String, String> inherited, Runnable beforeStatus) {
        return (command, gitDirectory, environment, args) -> {
            var parameters = new ArrayList<>(GitStatusProcess.options(gitDirectory));
            parameters.add(command.name().toLowerCase(Locale.ROOT));
            parameters.addAll(List.of(args));
            var commandLine = new GeneralCommandLine().withExePath("git").withWorkDirectory(root.toFile())
                    .withEnvironment("HOME", temporary.getRoot().toString())
                    .withEnvironment("XDG_CONFIG_HOME", temporary.getRoot().toString())
                    .withEnvironment("GIT_CONFIG_GLOBAL", defaultGlobalConfig())
                    .withEnvironment(inherited)
                    .withParameters(parameters);
            try {
                if (command == GitCommand.STATUS) {
                    beforeStatus.run();
                }
                var process = GitStatusProcess.start(commandLine, command, environment);
                var output = process.getInputStream().readAllBytes();
                return new GitStatusQuery.Result(process.waitFor(), output);
            } catch (IOException | InterruptedException | ExecutionException failure) {
                throw new AssertionError(failure);
            }
        };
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
        builder.environment().put("GIT_CONFIG_GLOBAL", defaultGlobalConfig());
        builder.environment().putAll(environment);
        return builder.start();
    }

    private String defaultGlobalConfig() {
        return temporary.getRoot().toPath().resolve("test-global-config").toString();
    }
}
