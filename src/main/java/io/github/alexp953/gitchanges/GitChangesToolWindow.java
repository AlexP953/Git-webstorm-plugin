package io.github.alexp953.gitchanges;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowFactory;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.content.ContentFactory;
import org.jetbrains.annotations.NotNull;

import javax.swing.DefaultListCellRenderer;
import javax.swing.ListSelectionModel;

public final class GitChangesToolWindow implements ToolWindowFactory {
    @Override
    public void init(@NotNull ToolWindow toolWindow) {
        toolWindow.getProject().getService(GitChangesService.class).bind(toolWindow);
    }

    @Override
    public void createToolWindowContent(@NotNull Project project, @NotNull ToolWindow toolWindow) {
        var files = new JBList<String>();
        files.getAccessibleContext().setAccessibleName("Archivos con cambios locales");
        var renderer = new DefaultListCellRenderer();
        renderer.putClientProperty("html.disable", true);
        files.setCellRenderer(renderer);
        files.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        project.getService(GitChangesService.class).show(snapshot -> {
            files.getEmptyText().setText(snapshot.message());
            files.setListData(snapshot.paths().toArray(String[]::new));
        });
        var content = ContentFactory.getInstance().createContent(new JBScrollPane(files), "", false);
        content.setPreferredFocusableComponent(files);
        toolWindow.getContentManager().addContent(content);
    }
}
