package com.xunliu.downloader;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public class TaskStoreTest {

    private File storeFile;

    @Before
    public void setUp() throws Exception {
        File testDir = InstrumentationRegistry.getInstrumentation()
                .getTargetContext().getCacheDir();
        storeFile = new File(testDir, "tasks-test-" + UUID.randomUUID() + ".json");
    }

    @After
    public void tearDown() throws Exception {
        deleteStoreArtifacts();
    }

    @Test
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

    @Test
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

    @Test
    public void testMissingStoreReturnsEmptyList() throws Exception {
        assertTrue(new TaskStore(storeFile).read().isEmpty());
    }

    private void deleteStoreArtifacts() {
        new File(storeFile.getPath() + ".bak").delete();
        new File(storeFile.getPath() + ".new").delete();
        storeFile.delete();
    }
}
