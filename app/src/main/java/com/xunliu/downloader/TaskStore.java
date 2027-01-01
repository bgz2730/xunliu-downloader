package com.xunliu.downloader;

import android.content.Context;
import android.util.AtomicFile;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Owns task JSON encoding and crash-safe persistence. */
final class TaskStore {

    private final AtomicFile file;

    TaskStore(Context context) {
        this(new File(context.getFilesDir(), "tasks.json"));
    }

    TaskStore(File baseFile) {
        file = new AtomicFile(baseFile);
    }

    List<Task> read() throws IOException, org.json.JSONException {
        File base = file.getBaseFile();
        if (!base.exists() && !new File(base.getPath() + ".bak").exists()) {
            return new ArrayList<>();
        }

        FileInputStream in = file.openRead();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        try {
            int count;
            while ((count = in.read(buffer)) != -1) {
                bytes.write(buffer, 0, count);
            }
        } finally {
            in.close();
        }

        JSONArray json = new JSONArray(new String(bytes.toByteArray(), "UTF-8"));
        List<Task> tasks = new ArrayList<>(json.length());
        for (int i = 0; i < json.length(); i++) {
            JSONObject item = json.optJSONObject(i);
            if (item == null) continue;
            Task task = Task.fromJson(item);
            if (task == null || task.path == null || task.path.isEmpty()) continue;
            if (task.status == Task.RUNNING || task.status == Task.QUEUED) {
                task.status = Task.PAUSED;
            }
            tasks.add(task);
        }
        return tasks;
    }

    void write(List<Task> tasks) throws IOException {
        JSONArray json = new JSONArray();
        for (Task task : tasks) {
            try {
                json.put(task.toJson());
            } catch (Exception e) {
                throw new IOException("Unable to serialize task " + task.id, e);
            }
        }

        FileOutputStream out = null;
        try {
            out = file.startWrite();
            out.write(json.toString().getBytes("UTF-8"));
            file.finishWrite(out);
            out = null;
        } catch (IOException e) {
            if (out != null) {
                file.failWrite(out);
                out = null;
            }
            throw e;
        } finally {
            if (out != null) {
                out.close();
            }
        }
    }
}
