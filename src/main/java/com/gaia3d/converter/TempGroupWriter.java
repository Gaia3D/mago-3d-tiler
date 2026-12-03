package com.gaia3d.converter;

import com.gaia3d.basic.temp.GaiaSceneTempGroup;

import java.io.File;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Writes temp scene groups on several threads. Serializing a group of scenes takes longer than building it, so the
 * converter keeps building the next group while earlier ones are written; at most a few groups wait in memory.
 */
public class TempGroupWriter implements AutoCloseable {
    private final ExecutorService executor;
    private final Deque<Future<?>> pending = new ArrayDeque<>();
    private final int limit;

    public TempGroupWriter(int threadCount) {
        if (threadCount > 1) {
            executor = Executors.newFixedThreadPool(threadCount, runnable -> {
                Thread thread = new Thread(runnable, "temp-writer");
                thread.setDaemon(true);
                return thread;
            });
            limit = threadCount;
        } else {
            executor = null;
            limit = 0;
        }
    }

    /**
     * Writes the group to the file, now or on a writer thread; the group must not change afterwards.
     */
    public void write(GaiaSceneTempGroup group, File file) {
        if (executor == null) {
            group.minimize(file);
            return;
        }
        pending.add(executor.submit(() -> group.minimize(file)));
        while (pending.size() > limit) {
            waitFirst();
        }
    }

    private void waitFirst() {
        try {
            pending.poll().get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Interrupted while writing temp files.", e);
        } catch (ExecutionException e) {
            throw new RuntimeException("Failed to write a temp file.", e.getCause());
        }
    }

    /**
     * Waits until every group is written.
     */
    @Override
    public void close() {
        try {
            while (!pending.isEmpty()) {
                waitFirst();
            }
        } finally {
            if (executor != null) {
                executor.shutdownNow();
            }
        }
    }
}
