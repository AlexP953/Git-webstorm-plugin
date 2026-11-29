package io.github.alexp953.gitchanges;

import org.junit.Test;

import static org.junit.Assert.*;

public class RefreshRequestsTest {
    @Test
    public void combinesRequestsBeforeStarting() {
        var requests = new RefreshRequests();
        requests.request();
        requests.request();

        long first = requests.start();
        assertNotEquals(0, first);
        assertEquals(0, requests.start());
        assertTrue(requests.finish(first));
        assertEquals(0, requests.start());
    }

    @Test
    public void discardsAResultIfAnotherRequestArrivesDuringTheRead() {
        var requests = new RefreshRequests();
        requests.request();
        long first = requests.start();

        requests.request();
        requests.request();
        assertEquals(0, requests.start());
        assertFalse(requests.finish(first));

        long next = requests.start();
        assertTrue(next > first);
        assertTrue(requests.finish(next));
        assertEquals(0, requests.start());
    }
}
