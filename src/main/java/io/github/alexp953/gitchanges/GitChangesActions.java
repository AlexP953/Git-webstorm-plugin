package io.github.alexp953.gitchanges;

import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CustomShortcutSet;
import com.intellij.openapi.actionSystem.KeyboardShortcut;
import com.intellij.openapi.actionSystem.Shortcut;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.SystemInfo;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.ui.components.JBList;
import org.jetbrains.annotations.NotNull;

import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import java.awt.Point;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.nio.file.Files;
import java.util.Arrays;

final class GitChangesActions {
    private final Project project;
    private final JBList<GitChangesSnapshot.Row> files;

    GitChangesActions(Project project, JBList<GitChangesSnapshot.Row> files) {
        this.project = project;
        this.files = files;
    }

    void install() {
        bind(() -> open(files.getSelectedValue()), KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0));
        bind(() -> {
            int index = files.getSelectedIndex();
            if (index >= 0) {
                files.ensureIndexIsVisible(index);
                var cell = files.getCellBounds(index, index);
                showMenu(files.getModel().getElementAt(index), cell.x, cell.y + cell.height);
            }
        }, KeyStroke.getKeyStroke(KeyEvent.VK_CONTEXT_MENU, 0),
                KeyStroke.getKeyStroke(KeyEvent.VK_F10, InputEvent.SHIFT_DOWN_MASK));

        files.addMouseListener(new MouseAdapter() {
            private GitChangesSnapshot.Row pressedRow;

            @Override
            public void mousePressed(MouseEvent event) {
                pressedRow = rowAt(event.getPoint());
                maybeShowMenu(event, pressedRow);
            }

            @Override
            public void mouseReleased(MouseEvent event) {
                maybeShowMenu(event, pressedRow);
            }

            @Override
            public void mouseClicked(MouseEvent event) {
                if (SwingUtilities.isLeftMouseButton(event) && event.getClickCount() == 1
                        && !event.isPopupTrigger() && !(SystemInfo.isMac && event.isControlDown())) {
                    var row = rowAt(event.getPoint());
                    if (row != null && row.sameFile(pressedRow)) {
                        open(row);
                    }
                }
            }
        });
    }

    private void bind(Runnable operation, KeyStroke... keys) {
        var shortcuts = Arrays.stream(keys).map(key -> new KeyboardShortcut(key, null)).toArray(Shortcut[]::new);
        new DumbAwareAction() {
            @Override
            public void actionPerformed(@NotNull AnActionEvent event) {
                operation.run();
            }
        }.registerCustomShortcutSet(new CustomShortcutSet(shortcuts), files);
    }

    private GitChangesSnapshot.Row rowAt(Point point) {
        int index = files.locationToIndex(point);
        return index >= 0 && files.getCellBounds(index, index).contains(point)
                ? files.getModel().getElementAt(index) : null;
    }

    private void maybeShowMenu(MouseEvent event, GitChangesSnapshot.Row pressedRow) {
        if (event.isPopupTrigger()) {
            var row = rowAt(event.getPoint());
            if (row != null && row.sameFile(pressedRow)) {
                files.setSelectedIndex(files.locationToIndex(event.getPoint()));
                showMenu(row, event.getX(), event.getY());
                event.consume();
            }
        }
    }

    private void showMenu(GitChangesSnapshot.Row row, int x, int y) {
        var menu = new JPopupMenu();
        var open = new JMenuItem("Abrir archivo");
        open.setEnabled(row.worktreePath() != null);
        open.addActionListener(event -> open(row));
        menu.add(open);
        menu.show(files, x, y);
    }

    private void open(GitChangesSnapshot.Row row) {
        if (row == null) {
            return;
        }
        var path = row.worktreePath();
        if (path == null) {
            warn("La copia de trabajo no está disponible.");
            return;
        }
        var application = ApplicationManager.getApplication();
        application.executeOnPooledThread(() -> {
            var file = Files.isRegularFile(path) ? LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path) : null;
            application.invokeLater(() -> {
                if (file == null || !file.isValid() || file.isDirectory() || !file.toNioPath().equals(path)) {
                    warn("La copia de trabajo no está disponible.");
                } else {
                    FileEditorManager.getInstance(project).openFile(file, true);
                }
            }, ModalityState.nonModal(), project.getDisposed());
        });
    }

    private void warn(String message) {
        Messages.showWarningDialog(project, message, "Cambios de Git");
    }
}
