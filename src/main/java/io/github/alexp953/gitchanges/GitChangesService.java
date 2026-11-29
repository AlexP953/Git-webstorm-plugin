package io.github.alexp953.gitchanges;

import com.intellij.icons.AllIcons;
import com.intellij.ide.FrameStateListener;
import com.intellij.ide.trustedProjects.TrustedProjects;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vcs.ProjectLevelVcsManager;
import com.intellij.openapi.vcs.VcsException;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.openapi.vfs.newvfs.BulkFileListener;
import com.intellij.openapi.vfs.newvfs.events.VFileEvent;
import com.intellij.openapi.wm.IdeFrame;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.util.Alarm;
import git4idea.GitVcs;
import git4idea.commands.GitBinaryHandler;
import git4idea.commands.GitCommand;

import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

@Service(Service.Level.PROJECT)
public final class GitChangesService implements Disposable {
    private final Project project;
    private final RefreshRequests requests = new RefreshRequests();
    private final Alarm refreshAlarm = new Alarm(Alarm.ThreadToUse.SWING_THREAD, this);
    private GitChangesSnapshot snapshot = new GitChangesSnapshot(List.of(), "Consultando cambios de Git…");
    private volatile List<VirtualFile> roots = List.of();
    private ToolWindow window;
    private Consumer<GitChangesSnapshot> renderPanel;

    public GitChangesService(Project project) {
        this.project = project;
    }

    void bind(ToolWindow toolWindow) {
        window = toolWindow;
        window.setStripeTitleProvider(() -> {
            int count = snapshot.rows().size();
            return count == 0 ? "Cambios de Git" : "Cambios de Git (" + count + ")";
        });
        project.getMessageBus().connect(this).subscribe(ProjectLevelVcsManager.VCS_CONFIGURATION_CHANGED,
                this::requestRefresh);
        var connection = ApplicationManager.getApplication().getMessageBus().connect(this);
        connection.subscribe(FrameStateListener.TOPIC, new FrameStateListener() {
            @Override
            public void onFrameActivated(IdeFrame frame) {
                if (frame.getProject() == project) {
                    requestRefresh();
                }
            }
        });
        connection.subscribe(VirtualFileManager.VFS_CHANGES, new BulkFileListener() {
            @Override
            public void before(List<? extends VFileEvent> events) {
                refreshForFiles(events);
            }

            @Override
            public void after(List<? extends VFileEvent> events) {
                refreshForFiles(events);
            }
        });
        requestRefresh();
    }

    void show(Consumer<GitChangesSnapshot> render) {
        renderPanel = render;
        render.accept(snapshot);
    }

    private void refreshForFiles(List<? extends VFileEvent> events) {
        for (var root : roots) {
            var rootPath = root.getPath();
            for (var event : events) {
                if (!event.getFileSystem().isReadOnly() && FileUtil.isAncestor(rootPath, event.getPath(), false)) {
                    requestRefresh();
                    return;
                }
            }
        }
    }

    private void requestRefresh() {
        var application = ApplicationManager.getApplication();
        if (!application.isDispatchThread()) {
            application.invokeLater(this::requestRefresh, ModalityState.any(), project.getDisposed());
            return;
        }
        if (!refreshAlarm.isDisposed()) {
            requests.request();
            scheduleRefresh();
        }
    }

    private void scheduleRefresh() {
        if (refreshAlarm.isEmpty()) {
            refreshAlarm.addRequest(this::startRefresh, 150, ModalityState.any());
        }
    }

    private void startRefresh() {
        long generation = requests.start();
        if (generation == 0) {
            return;
        }
        var indicator = new EmptyProgressIndicator();
        var canceled = new AtomicBoolean();
        Disposable cancelRead = () -> {
            canceled.set(true);
            indicator.cancel();
        };
        if (!Disposer.tryRegister(this, cancelRead)) {
            return;
        }

        roots = ProjectLevelVcsManager.getInstance(project)
                .getRootsUnderVcsWithoutFiltering(GitVcs.getInstance(project)).stream()
                .distinct()
                .sorted(Comparator.comparing(VirtualFile::getPath))
                .toList();
        var requestedRoots = roots;
        var application = ApplicationManager.getApplication();
        application.executeOnPooledThread(() -> {
            GitChangesSnapshot result = null;
            try {
                // Starting the progress indicator resets an earlier cancellation.
                result = ProgressManager.getInstance().runProcess(
                        () -> canceled.get() ? null : load(requestedRoots), indicator);
            } finally {
                var completed = result;
                application.invokeLater(() -> {
                    Disposer.dispose(cancelRead);
                    if (refreshAlarm.isDisposed()) {
                        return;
                    }
                    if (!requests.finish(generation)) {
                        scheduleRefresh();
                    } else if (completed != null) {
                        publish(completed);
                    }
                }, ModalityState.any(), project.getDisposed());
            }
        });
    }

    @Override
    public void dispose() {
        // The Disposer owns the listeners, alarm, and any active read.
    }

    private GitChangesSnapshot load(List<VirtualFile> requestedRoots) {
        ProgressManager.checkCanceled();
        if (!TrustedProjects.isProjectTrusted(project)) {
            return new GitChangesSnapshot(List.of(), "El total de cambios no está disponible.");
        }

        return GitChangesSnapshot.read(requestedRoots.stream()
                .map(root -> new GitChangesSnapshot.Repository(root.getPath(), () -> {
                    ProgressManager.checkCanceled();
                    return GitStatus.parse(new StatusHandler(project, root).run());
                }))
                .toList());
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

    private void publish(GitChangesSnapshot result) {
        if (snapshot.equals(result)) {
            return;
        }
        int previousCount = snapshot.rows().size();
        snapshot = result;
        int count = result.rows().size();
        if (count != previousCount) {
            window.setIcon(count == 0 ? AllIcons.Vcs.Branch : new CountBadge(count));
        }
        if (renderPanel != null) {
            renderPanel.accept(result);
        }
    }
}
