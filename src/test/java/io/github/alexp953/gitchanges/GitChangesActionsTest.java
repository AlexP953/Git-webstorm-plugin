package io.github.alexp953.gitchanges;

import com.intellij.diff.DiffContentFactory;
import com.intellij.diff.contents.DocumentContent;
import com.intellij.diff.util.LineCol;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.actionSystem.ActionUiKind;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.KeyboardShortcut;
import com.intellij.openapi.actionSystem.ex.ActionUtil;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.testFramework.fixtures.IdeaTestFixtureFactory;
import com.intellij.testFramework.fixtures.TempDirTestFixture;
import com.intellij.ui.components.JBList;

import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.KeyStroke;
import javax.swing.MenuSelectionManager;
import java.awt.Point;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

public class GitChangesActionsTest extends BasePlatformTestCase {
    @Override
    protected TempDirTestFixture createTempDirTestFixture() {
        return IdeaTestFixtureFactory.getFixtureFactory().createTempDirTestFixture();
    }

    public void testKeyboardMenuOpensItsOriginalRowAfterARefresh() throws Exception {
        var root = Files.createTempDirectory(getTempDir(), "git");
        var original = Files.writeString(root.resolve("original.txt"), "clicked");
        Files.writeString(root.resolve("replacement.txt"), "other");
        var list = new JBList<GitChangesSnapshot.Row>(untrackedRow(root, "original.txt"), untrackedRow(root, "replacement.txt")) {
            @Override
            public Point getLocationOnScreen() {
                return new Point(20, 20);
            }
        };
        list.setSize(300, 100);
        list.setFixedCellHeight(25);
        list.setSelectedIndex(0);
        new GitChangesActions(getProject(), list).install();

        var event = new KeyEvent(list, KeyEvent.KEY_PRESSED, System.currentTimeMillis(),
                InputEvent.SHIFT_DOWN_MASK, KeyEvent.VK_F10, KeyEvent.CHAR_UNDEFINED);
        var shortcut = new KeyboardShortcut(KeyStroke.getKeyStrokeForEvent(event), null);
        var action = ActionUtil.getActions(list).stream()
                .filter(candidate -> Arrays.asList(candidate.getShortcutSet().getShortcuts()).contains(shortcut))
                .findFirst().orElseThrow();
        action.actionPerformed(AnActionEvent.createEvent(action, DataContext.EMPTY_CONTEXT, null,
                ActionPlaces.UNKNOWN, ActionUiKind.NONE, event));

        var selected = MenuSelectionManager.defaultManager().getSelectedPath();
        assertTrue(selected.length > 0);
        var menu = (JPopupMenu) selected[0];
        try {
            var open = (JMenuItem) menu.getComponent(0);
            assertEquals("Abrir archivo", open.getText());
            PlatformTestUtil.waitWithEventsDispatching("Waiting for menu availability", open::isEnabled, 5000);

            list.setListData(new GitChangesSnapshot.Row[]{untrackedRow(root, "replacement.txt")});
            list.setSelectedIndex(0);
            assertTrue(menu.isVisible());
            open.doClick();
            var manager = FileEditorManager.getInstance(getProject());
            PlatformTestUtil.waitWithEventsDispatching("Waiting for the original editor",
                    () -> manager.getOpenFiles().length != 0, 5000);
            assertEquals(original.toRealPath(), manager.getOpenFiles()[0].toNioPath());
        } finally {
            menu.setVisible(false);
        }
    }

    public void testExternalSymlinkDiffKeepsBytesWithoutNavigation() throws Exception {
        if (File.separatorChar == '\\') {
            return;
        }
        var root = Files.createTempDirectory(getTempDir(), "git");
        var outside = Files.writeString(getTempDir().resolve("outside.txt"), "outside contents");
        var link = Files.createSymbolicLink(root.resolve("link.png"), outside);
        LocalFileSystem.getInstance().refreshAndFindFileByNioFile(outside);
        LocalFileSystem.getInstance().refreshAndFindFileByNioFile(link);
        var row = untrackedRow(root, "link.png");

        var content = diffContent(row, "saved link target");
        assertEquals("saved link target", content.getDocument().getText());
        assertFalse(content.getDocument().isWritable());
        assertNull(content.getHighlightFile());
        assertNull(content.getNavigatable(new LineCol(0, 0)));
    }

    public void testRegularFileDiffStillNavigatesToItsRepository() throws Exception {
        var root = Files.createTempDirectory(getTempDir(), "git");
        var file = Files.writeString(root.resolve("tracked.txt"), "saved file");
        var row = untrackedRow(root, "tracked.txt");

        var content = diffContent(row, "snapshot");
        assertEquals("snapshot", content.getDocument().getText());
        assertFalse(content.getDocument().isWritable());
        assertNotNull(content.getHighlightFile());
        assertEquals(file.toRealPath(), content.getHighlightFile().toNioPath());
        assertNotNull(content.getNavigatable(new LineCol(0, 0)));
    }

    private DocumentContent diffContent(GitChangesSnapshot.Row row, String text) throws Exception {
        var actions = new GitChangesActions(getProject(), new JBList<>());
        var method = GitChangesActions.class.getDeclaredMethod("diffContent",
                DiffContentFactory.class, GitChangesSnapshot.Row.class, GitComparison.Side.class, byte[].class);
        method.setAccessible(true);
        var side = GitComparison.unstaged(row.entry()).after();
        var result = ApplicationManager.getApplication().executeOnPooledThread(() ->
                method.invoke(actions, DiffContentFactory.getInstance(), row, side, text.getBytes(StandardCharsets.UTF_8)));
        return (DocumentContent) PlatformTestUtil.waitForFuture(result);
    }

    private Path getTempDir() {
        return Path.of(myFixture.getTempDirFixture().getTempDirPath());
    }

    private static GitChangesSnapshot.Row untrackedRow(Path root, String file) {
        var entry = GitStatus.parse(("? " + file + "\0").getBytes(StandardCharsets.UTF_8)).getFirst();
        return new GitChangesSnapshot.Row(root.toString(), entry, entry.label());
    }
}
