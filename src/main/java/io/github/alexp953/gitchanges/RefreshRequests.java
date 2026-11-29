package io.github.alexp953.gitchanges;

// Accessed only on the event dispatch thread.
final class RefreshRequests {
    private long requested;
    private long started;
    private boolean running;

    void request() {
        requested++;
    }

    long start() {
        if (running || started == requested) {
            return 0;
        }
        running = true;
        started = requested;
        return started;
    }

    boolean finish(long generation) {
        running = false;
        return generation == requested;
    }
}
