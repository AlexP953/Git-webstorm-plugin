package io.github.alexp953.gitchanges;

import com.intellij.icons.AllIcons;
import com.intellij.execution.ExecutionException;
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
import com.intellij.openapi.vcs.VcsDirectoryMapping;
import com.intellij.openapi.vcs.VcsException;
import com.intellij.openapi.vfs.LocalFileSystem;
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
import git4idea.config.GitExecutableManager;
import git4idea.config.GitVersion;
import git4idea.repo.GitRepository;
import git4idea.status.GitStagingAreaHolder;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.stream.Stream;

@Service(Service.Level.PROJECT)
public final class GitChangesService implements Disposable {
    private static final GitVersion MIN_GIT = new GitVersion(2, 32, 0, 0);
    private final Project project;
    private final RefreshRequests requests = new RefreshRequests();
    private final Alarm refreshAlarm = new Alarm(Alarm.ThreadToUse.SWING_THREAD, this);
    private GitChangesSnapshot snapshot = new GitChangesSnapshot(List.of(), "Consultando cambios de Git…");
    private volatile List<String> roots = List.of();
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
        var projectConnection = project.getMessageBus().connect(this);
        projectConnection.subscribe(ProjectLevelVcsManager.VCS_CONFIGURATION_CHANGED, this::requestRefresh);
        projectConnection.subscribe(GitRepository.GIT_REPO_CHANGE, repository -> requestRefresh());
        projectConnection.subscribe(GitStagingAreaHolder.TOPIC, repository -> requestRefresh());
        var connection = ApplicationManager.getApplication().getMessageBus().connect(this);
        connection.subscribe(BadgeSettings.CHANGED, () -> {
            if (!snapshot.rows().isEmpty()) {
                updateIcon();
            }
        });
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
        for (var rootPath : roots) {
            for (var event : events) {
                if (!event.getFileSystem().isReadOnly() &&
                        (FileUtil.isAncestor(rootPath, event.getPath(), false) ||
                                FileUtil.isAncestor(event.getPath(), rootPath, true))) {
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

        var vcsManager = ProjectLevelVcsManager.getInstance(project);
        var git = GitVcs.getInstance(project);
        var detected = vcsManager.getRootsUnderVcsWithoutFiltering(git).stream().map(VirtualFile::getPath);
        var configured = vcsManager.getDirectoryMappings(git).stream()
                .filter(mapping -> !mapping.isDefaultMapping())
                .map(VcsDirectoryMapping::getDirectory);
        roots = Stream.concat(detected, configured).map(FileUtil::toSystemIndependentName).distinct().sorted().toList();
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

    private GitChangesSnapshot load(List<String> requestedRoots) {
        ProgressManager.checkCanceled();
        if (!TrustedProjects.isProjectTrusted(project)) {
            return new GitChangesSnapshot(List.of(), "El total de cambios no está disponible.");
        }

        return GitChangesSnapshot.read(requestedRoots.stream()
                .map(path -> new GitChangesSnapshot.Repository(path, () -> {
                    ProgressManager.checkCanceled();
                    var root = findRoot(path);
                    return GitStatusQuery.read(root.toNioPath(), runner(root));
                }))
                .toList());
    }

    GitComparison.Contents readComparison(GitChangesSnapshot.Row row, GitComparison comparison)
            throws VcsException, IOException {
        ProgressManager.checkCanceled();
        if (!TrustedProjects.isProjectTrusted(project)) {
            throw new VcsException("Git project is not trusted");
        }
        var root = findRoot(row.root());
        return GitStatusQuery.readComparison(root.toNioPath(), comparison, runner(root));
    }

    private static VirtualFile findRoot(String path) throws VcsException {
        var root = LocalFileSystem.getInstance().findFileByPath(path);
        if (root == null || !root.isValid() || !root.isDirectory()) {
            throw new VcsException("Configured Git root is unavailable");
        }
        return root;
    }

    private GitStatusQuery.Runner runner(VirtualFile root) {
        return (command, gitDirectory, environment, args) ->
                new ReadHandler(project, root, command, gitDirectory, environment, args).read();
    }

    private static final class ReadHandler extends GitBinaryHandler {
        private final GitCommand command;
        private final Map<String, String> environment;

        private ReadHandler(Project project, VirtualFile root, GitCommand command, Path gitDirectory,
                            Map<String, String> environment, String... args) {
            super(project, root, command);
            this.command = command;
            this.environment = environment;
            for (var option : GitStatusProcess.options(gitDirectory).reversed()) {
                myCommandLine.getParametersList().prepend(option);
            }
            addParameters(args);
            setSilent(true);
            setStdoutSuppressed(true);
            setStderrSuppressed(true);
        }

        @Override
        protected Process startProcess() throws ExecutionException {
            return GitStatusProcess.start(myCommandLine, command, environment);
        }

        private GitStatusQuery.Result read() throws VcsException {
            var executable = getExecutable();
            if (!executable.isLocal()) {
                throw new VcsException("Git status requires a native Git executable");
            }
            var manager = GitExecutableManager.getInstance();
            var version = manager.getVersion(executable);
            if (version.isNull()) {
                version = manager.tryGetVersion(project(), executable);
            }
            if (version == null || !version.isLaterOrEqual(MIN_GIT)) {
                throw new VcsException("Git status requires Git 2.32 or later");
            }
            try {
                var output = super.run();
                if (myProcess == null || myProcess.isAlive()) {
                    throw new VcsException("Git read did not finish");
                }
                return new GitStatusQuery.Result(myProcess.exitValue(), output);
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
            updateIcon();
        }
        if (renderPanel != null) {
            renderPanel.accept(result);
        }
    }

    private void updateIcon() {
        int count = snapshot.rows().size();
        window.setIcon(count == 0 ? AllIcons.Vcs.Branch
                : new CountBadge(count, BadgeSettings.getInstance().appearance()));
    }
}
