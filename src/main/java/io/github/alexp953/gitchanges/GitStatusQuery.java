package io.github.alexp953.gitchanges;

import com.intellij.openapi.vcs.VcsException;
import git4idea.commands.GitCommand;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

final class GitStatusQuery {
    static final List<String> GLOBAL_OPTIONS = List.of("--no-optional-locks", "--git-dir=.git", "--work-tree=.");
    static final Map<String, String> ENVIRONMENT = Map.of(
            "GIT_NO_LAZY_FETCH", "1",
            "GIT_ALLOW_PROTOCOL", "",
            "GIT_TERMINAL_PROMPT", "0"
    );

    @FunctionalInterface
    interface Runner {
        byte[] run(GitCommand command, List<String> config, String... args) throws VcsException;
    }

    private GitStatusQuery() {
    }

    static List<GitStatus.Entry> read(Runner runner) throws VcsException {
        byte[] keys = runner.run(GitCommand.CONFIG, List.of(), "--null", "--name-only", "--list");
        // Blank the commands and require a successful conversion so a needed filter fails closed.
        var overrides = filterOverrides(keys);
        // A submodule's worktree can only be inspected safely with its own configuration.
        return GitStatus.parse(runner.run(GitCommand.STATUS, overrides,
                "--porcelain=v2", "-z", "--untracked-files=all", "--ignore-submodules=dirty"));
    }

    private static List<String> filterOverrides(byte[] keys) throws VcsException {
        String config;
        try {
            config = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(keys)).toString();
        } catch (CharacterCodingException invalidKey) {
            throw new VcsException("Cannot safely override Git filter configuration", invalidKey);
        }
        var drivers = new LinkedHashSet<String>();
        for (var key : config.split("\\u0000")) {
            if (key.startsWith("filter.") && (key.endsWith(".clean") || key.endsWith(".process"))) {
                if (key.contains("=")) {
                    throw new VcsException("Cannot safely override Git filter configuration");
                }
                drivers.add(key.substring(0, key.lastIndexOf('.')));
            }
        }
        // An empty value also disables the hook on Git versions that read it as a path.
        var overrides = new ArrayList<>(List.of("core.fsmonitor="));
        for (var driver : drivers) {
            overrides.add(driver + ".clean=");
            overrides.add(driver + ".process=");
            overrides.add(driver + ".required=true");
        }
        return overrides;
    }
}
