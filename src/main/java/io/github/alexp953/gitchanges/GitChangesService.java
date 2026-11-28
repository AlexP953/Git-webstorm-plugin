package io.github.alexp953.gitchanges;

import com.intellij.icons.AllIcons;
import com.intellij.ide.trustedProjects.TrustedProjects;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vcs.ProjectLevelVcsManager;
import com.intellij.openapi.vcs.VcsException;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.wm.ToolWindow;
import git4idea.GitVcs;
import git4idea.commands.GitBinaryHandler;
import git4idea.commands.GitCommand;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

@Service(Service.Level.PROJECT)
public final class GitChangesService {
    record Snapshot(List<String> paths, String message) {
        Snapshot {
            paths = List.copyOf(paths);
        }
    }

    private final Project project;
    private Snapshot snapshot = new Snapshot(List.of(), "Consultando cambios de Git…");
    private ToolWindow window;
    private Consumer<Snapshot> renderPanel;

    public GitChangesService(Project project) {
        this.project = project;
    }

    void bind(ToolWindow toolWindow) {
        window = toolWindow;
        window.setStripeTitleProvider(() -> {
            int count = snapshot.paths().size();
            return count == 0 ? "Cambios de Git" : "Cambios de Git (" + count + ")";
        });
        project.getMessageBus().connect().subscribe(ProjectLevelVcsManager.VCS_CONFIGURATION_CHANGED, this::refresh);
        refresh();
    }

    void show(Consumer<Snapshot> render) {
        renderPanel = render;
        render.accept(snapshot);
    }

    private void refresh() {
        var application = ApplicationManager.getApplication();
        application.executeOnPooledThread(() -> {
            if (project.isDisposed()) {
                return;
            }
            var result = load();
            application.invokeLater(() -> publish(result), ModalityState.any(), project.getDisposed());
        });
    }

    private Snapshot load() {
        var paths = new ArrayList<String>();
        try {
            if (TrustedProjects.isProjectTrusted(project)) {
                for (var root : ProjectLevelVcsManager.getInstance(project).getRootsUnderVcs(GitVcs.getInstance(project))) {
                    paths.addAll(read(root));
                }
            }
            return new Snapshot(paths, "No hay cambios locales.");
        } catch (VcsException | IllegalArgumentException failure) {
            return new Snapshot(List.of(), "El total de cambios no está disponible.");
        }
    }

    private List<String> read(VirtualFile root) throws VcsException {
        return GitStatus.parse(new StatusHandler(project, root).run()).stream().map(GitStatus.Entry::label).toList();
    }

    private static final class StatusHandler extends GitBinaryHandler {
        private StatusHandler(Project project, VirtualFile root) {
            super(project, root, GitCommand.STATUS);
            addConfigParameters("core.fsmonitor=false");
            myCommandLine.getParametersList().prepend("--no-optional-locks");
            addParameters(GitStatus.OPTIONS);
            setStderrSuppressed(true);
        }

        @Override
        public byte[] run() throws VcsException {
            try {
                var output = super.run();
                if (myProcess == null || myProcess.isAlive() || myProcess.exitValue() != 0) {
                    throw new VcsException("Git status failed");
                }
                return output;
            } finally {
                if (myProcess != null && myProcess.isAlive()) {
                    myProcess.destroyForcibly();
                }
            }
        }
    }

    private void publish(Snapshot result) {
        int previousCount = snapshot.paths().size();
        snapshot = result;
        int count = result.paths().size();
        if (count != previousCount) {
            window.setIcon(count == 0 ? AllIcons.Vcs.Branch : new CountBadge(count));
        }
        if (renderPanel != null) {
            renderPanel.accept(result);
        }
    }
}
