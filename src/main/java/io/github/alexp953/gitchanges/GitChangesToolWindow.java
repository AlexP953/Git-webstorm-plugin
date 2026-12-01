package io.github.alexp953.gitchanges;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowFactory;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.content.ContentFactory;
import org.jetbrains.annotations.NotNull;

import javax.swing.DefaultListCellRenderer;
import javax.swing.JPanel;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import java.awt.CardLayout;

public final class GitChangesToolWindow implements ToolWindowFactory {
    @Override
    public void init(@NotNull ToolWindow toolWindow) {
        toolWindow.getProject().getService(GitChangesService.class).bind(toolWindow);
    }

    @Override
    public void createToolWindowContent(@NotNull Project project, @NotNull ToolWindow toolWindow) {
        var files = new JBList<GitChangesSnapshot.Row>();
        files.getAccessibleContext().setAccessibleName("Archivos con cambios locales");
        var renderer = new DefaultListCellRenderer();
        renderer.putClientProperty("html.disable", true);
        files.setCellRenderer(renderer);
        files.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        new GitChangesActions(project, files).install();
        var message = new JBLabel("", SwingConstants.CENTER);
        message.setFocusable(true);
        var layout = new CardLayout();
        var panel = new JPanel(layout);
        panel.add(new JBScrollPane(files), "files");
        panel.add(message, "message");
        project.getService(GitChangesService.class).show(snapshot -> {
            var selected = files.getSelectedValue();
            files.setListData(snapshot.rows().toArray(GitChangesSnapshot.Row[]::new));
            if (selected != null) {
                for (int i = 0; i < snapshot.rows().size(); i++) {
                    var row = snapshot.rows().get(i);
                    if (row.sameFile(selected)) {
                        files.setSelectedIndex(i);
                        break;
                    }
                }
            }
            if (snapshot.rows().isEmpty()) {
                boolean restoreFocus = files.isFocusOwner();
                layout.show(panel, "message");
                message.setText(snapshot.message());
                message.getAccessibleContext().setAccessibleName(snapshot.message());
                if (restoreFocus) {
                    message.requestFocusInWindow();
                }
            } else {
                boolean restoreFocus = message.isFocusOwner();
                layout.show(panel, "files");
                if (restoreFocus) {
                    files.requestFocusInWindow();
                }
            }
        });
        var content = ContentFactory.getInstance().createContent(panel, "", false);
        content.setPreferredFocusedComponent(() -> message.isVisible() ? message : files);
        toolWindow.getContentManager().addContent(content);
    }
}
