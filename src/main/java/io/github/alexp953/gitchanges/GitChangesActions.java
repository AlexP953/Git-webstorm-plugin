package io.github.alexp953.gitchanges;

import com.intellij.diff.DiffContentFactory;
import com.intellij.diff.DiffManager;
import com.intellij.diff.contents.DiffContent;
import com.intellij.diff.requests.SimpleDiffRequest;
import com.intellij.diff.util.DiffUserDataKeys;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CustomShortcutSet;
import com.intellij.openapi.actionSystem.KeyboardShortcut;
import com.intellij.openapi.actionSystem.Shortcut;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileTypes.FileTypeRegistry;
import com.intellij.openapi.fileTypes.PlainTextFileType;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.SystemInfo;
import com.intellij.openapi.vcs.VcsException;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.components.JBList;
import com.intellij.vcsUtil.VcsUtil;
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
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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
        addComparison(menu, row, "Comparar cambios preparados", GitComparison.staged(row.entry()));
        addComparison(menu, row, "Comparar cambios sin preparar", GitComparison.unstaged(row.entry()));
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
            var file = findWorkingFile(row);
            application.invokeLater(() -> {
                if (file == null || !file.isValid() || file.isDirectory() || !file.toNioPath().equals(path)) {
                    warn("La copia de trabajo no está disponible.");
                } else if (FileEditorManager.getInstance(project).openFile(file, true).length == 0) {
                    warn("WebStorm no puede abrir este archivo en el editor.");
                }
            }, ModalityState.nonModal(), project.getDisposed());
        });
    }

    private static VirtualFile findWorkingFile(GitChangesSnapshot.Row row) {
        try {
            var path = row.entry().path().resolveWorkingPath(Path.of(row.root()));
            return Files.isRegularFile(path) ? LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path) : null;
        } catch (IOException unavailable) {
            return null;
        }
    }

    private void addComparison(JPopupMenu menu, GitChangesSnapshot.Row row, String title, GitComparison comparison) {
        if (comparison != null) {
            var item = new JMenuItem(title);
            item.addActionListener(event -> compare(row, title, comparison));
            menu.add(item);
        }
    }

    private void compare(GitChangesSnapshot.Row row, String title, GitComparison comparison) {
        new Task.Backgroundable(project, "Cargando comparación de Git", true) {
            private SimpleDiffRequest request;
            private String warning;

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                GitComparison.Contents contents;
                try {
                    contents = project.getService(GitChangesService.class).readComparison(row, comparison);
                } catch (VcsException unavailable) {
                    warning = "No se pudo leer una revisión local de Git para la comparación.";
                    return;
                } catch (IOException unavailable) {
                    warning = "No se pudo leer la copia de trabajo para la comparación.";
                    return;
                }
                indicator.checkCanceled();
                try {
                    var factory = DiffContentFactory.getInstance();
                    request = new SimpleDiffRequest(title + " — " + row.label(),
                            diffContent(factory, row, comparison.before(), contents.before()),
                            diffContent(factory, row, comparison.after(), contents.after()),
                            sideTitle(comparison.before()), sideTitle(comparison.after()));
                    request.putUserData(DiffUserDataKeys.FORCE_READ_ONLY, true);
                } catch (IOException | IllegalArgumentException unsupported) {
                    warning = "WebStorm no puede mostrar uno de los archivos de la comparación.";
                }
            }

            @Override
            public void onSuccess() {
                if (project.isDisposed()) {
                    return;
                }
                if (request == null) {
                    warn(warning);
                } else {
                    DiffManager.getInstance().showDiff(project, request);
                }
            }
        }.queue();
    }

    private DiffContent diffContent(DiffContentFactory factory, GitChangesSnapshot.Row row,
                                    GitComparison.Side side, byte[] content) throws IOException {
        if (side == null) {
            return factory.createEmpty();
        }
        var path = row.resolve(side.name());
        if (path == null) {
            return factory.createFromBytes(project, content, PlainTextFileType.INSTANCE, side.name().label());
        }
        if (!SystemInfo.isWindows && path.toString().indexOf('\\') >= 0) {
            // The local VFS treats a literal backslash as a separator.
            var type = FileTypeRegistry.getInstance().getFileTypeByFileName(path.getFileName().toString());
            return factory.createFromBytes(project, content, type, side.name().label());
        }
        return factory.createFromBytes(project, content, VcsUtil.getFilePath(path.toFile(), false));
    }

    private static String sideTitle(GitComparison.Side side) {
        return side == null ? "Sin archivo" : side.source().label + " · " + side.name().label();
    }

    private void warn(String message) {
        Messages.showWarningDialog(project, message, "Cambios de Git");
    }
}
