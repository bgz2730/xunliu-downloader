package com.xunliu.downloader;

import android.test.InstrumentationTestCase;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class TaskStoreTest extends InstrumentationTestCase {

    private File storeFile;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        File testDir = getInstrumentation().getTargetContext().getCacheDir();
        storeFile = new File(testDir, "tasks-test-" + UUID.randomUUID() + ".json");
    }

    @Override
    protected void tearDown() throws Exception {
        deleteStoreArtifacts();
        super.tearDown();
    }

    public void testRoundTripPreservesShaAndChunkProgress() throws Exception {
        Task task = new Task();
        task.id = "task-1";
        task.name = "release.apk";
        task.path = "/tmp/release.apk";
        task.sha256 = "sha256-value-for-round-trip";
        task.chunkDone = new long[]{128, 256};
        task.status = Task.PAUSED;
        task.unknownSize = true;
        task.ctype = "application/octet-stream";

        List<Task> tasks = new ArrayList<>();
        tasks.add(task);
        TaskStore store = new TaskStore(storeFile);
        store.write(tasks);

        List<Task> restored = store.read();
        assertEquals(1, restored.size());
        assertEquals(task.id, restored.get(0).id);
        assertEquals(task.sha256, restored.get(0).sha256);
        assertEquals(2, restored.get(0).chunkDone.length);
        assertEquals(128L, restored.get(0).chunkDone[0]);
        assertEquals(256L, restored.get(0).chunkDone[1]);
        assertTrue(restored.get(0).unknownSize);
        assertEquals(task.ctype, restored.get(0).ctype);
    }

    public void testRunningAndQueuedTasksRestoreAsPaused() throws Exception {
        Task running = new Task();
        running.id = "running";
        running.path = "/tmp/running.apk";
        running.status = Task.RUNNING;

        Task queued = new Task();
        queued.id = "queued";
        queued.path = "/tmp/queued.apk";
        queued.status = Task.QUEUED;

        List<Task> tasks = new ArrayList<>();
        tasks.add(running);
        tasks.add(queued);
        TaskStore store = new TaskStore(storeFile);
        store.write(tasks);

        List<Task> restored = store.read();
        assertEquals(Task.PAUSED, restored.get(0).status);
        assertEquals(Task.PAUSED, restored.get(1).status);
    }

    public void testMissingStoreReturnsEmptyList() throws Exception {
        assertTrue(new TaskStore(storeFile).read().isEmpty());
    }

    private void deleteStoreArtifacts() {
        new File(storeFile.getPath() + ".bak").delete();
        new File(storeFile.getPath() + ".new").delete();
        storeFile.delete();
    }
}
