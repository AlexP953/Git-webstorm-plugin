package io.github.alexp953.gitchanges;

import com.intellij.execution.ExecutionException;
import com.intellij.execution.configurations.GeneralCommandLine;
import git4idea.commands.GitCommand;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class GitStatusProcess {
    private static final Map<String, String> READ_ONLY_ENVIRONMENT = Map.of(
            "GIT_NO_LAZY_FETCH", "1",
            "GIT_ALLOW_PROTOCOL", "",
            "GIT_TERMINAL_PROMPT", "0",
            "GIT_TRACE2", "0",
            "GIT_TRACE2_EVENT", "0",
            "GIT_TRACE2_PERF", "0"
    );

    private GitStatusProcess() {
    }

    static List<String> options(Path gitDirectory) {
        return List.of("--no-optional-locks", "--git-dir=" + gitDirectory, "--work-tree=.");
    }

    static Process start(GeneralCommandLine command, GitCommand subcommand, Map<String, String> repositoryEnvironment)
            throws ExecutionException {
        // Git4Idea has already applied its environment and executable adjustments at this point.
        var builder = command.toProcessBuilder();
        var environment = builder.environment();
        // Honor the selected global config only while collecting settings for sanitization.
        environment.keySet().removeIf(name -> name.toUpperCase(Locale.ROOT).startsWith("GIT_")
                && !(subcommand == GitCommand.CONFIG && name.equalsIgnoreCase("GIT_CONFIG_GLOBAL")));
        environment.putAll(READ_ONLY_ENVIRONMENT);
        environment.putAll(repositoryEnvironment);
        try {
            return builder.start();
        } catch (IOException failure) {
            throw new ExecutionException("Cannot start Git read", failure);
        }
    }
}
