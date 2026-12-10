package de.symptomprotokoll;

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;

public final class DriveBackupService extends JobService {
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ConcurrentHashMap<Integer, JobParameters> running = new ConcurrentHashMap<>();

    @Override public boolean onStartJob(JobParameters params) {
        running.put(params.getJobId(), params);
        WORKER.execute(() -> synchronize(params));
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        running.remove(params.getJobId());
        return DriveBackup.enabled(this) && !DriveBackup.periodic(params);
    }

    private boolean active(JobParameters params, DriveBackup.Target target) {
        return running.get(params.getJobId()) == params && target.equals(DriveBackup.target(this));
    }

    private void synchronize(JobParameters params) {
        DriveBackup.Target target = DriveBackup.target(this);
        if (target == null || !active(params, target)) {
            finish(params, false);
            return;
        }
        boolean retry = false;
        try {
            Uri uri = Uri.parse(target.uri());
            String raw = read(uri);
            DriveDocument remote = DriveDocument.read(raw);
            SyncStore.Snapshot cloud = SyncStore.parse(remote.csv());
            SyncStore.Snapshot local = SyncStore.local(this);
            String localHash = DriveDocument.hash(local.csv());
            String cloudHash = DriveDocument.hash(cloud.csv());
            DriveDocument.Action action = DriveDocument.decide(target.version(), target.hash(),
                    localHash, remote, cloudHash, local.empty(), cloud.empty());
            if (!active(params, target)) return;
            switch (action) {
                case CURRENT -> DriveBackup.saved(this, target, remote.version(), localHash, false);
                case PULL -> {
                    FutureTask<Boolean> apply = new FutureTask<>(() -> {
                        if (!active(params, target) || !SyncStore.replace(this, local.csv(), cloud.csv())) {
                            return false;
                        }
                        DriveBackup.saved(this, target, remote.version(), cloudHash, true);
                        return true;
                    });
                    main.post(apply);
                    retry = !apply.get();
                }
                case PUSH -> {
                    if (!read(uri).equals(raw) || !SyncStore.local(this).csv().equals(local.csv())
                            || !active(params, target)) {
                        retry = true;
                        break;
                    }
                    DriveDocument updated = remote.update(local.csv());
                    try (OutputStream output = getContentResolver().openOutputStream(uri, "wt")) {
                        if (output == null) throw new IOException("Drive-Schreibzugriff fehlt");
                        output.write(updated.encode().getBytes(StandardCharsets.UTF_8));
                    }
                    DriveBackup.saved(this, target, updated.version(), localHash, false);
                    retry = !read(uri).equals(updated.encode());
                }
                case CONFLICT -> DriveBackup.failed(this, target,
                        "Drive und dieses Gerät enthalten unterschiedliche Änderungen. Beide Stände wurden beibehalten.");
            }
        } catch (SecurityException error) {
            DriveBackup.failed(this, target, "Drive-Zugriff fehlt. Bitte die Datei erneut verknüpfen.");
        } catch (Exception error) {
            DriveBackup.failed(this, target, "Drive-Abgleich ausstehend. Die App versucht es erneut.");
            retry = true;
        } finally {
            finish(params, retry);
        }
    }

    private String read(Uri uri) throws IOException {
        InputStream input = getContentResolver().openInputStream(uri);
        if (input == null) throw new IOException("Drive-Lesezugriff fehlt");
        try (InputStreamReader reader = new InputStreamReader(input, StandardCharsets.UTF_8.newDecoder())) {
            StringBuilder text = new StringBuilder();
            char[] buffer = new char[8192];
            int length;
            while ((length = reader.read(buffer)) != -1) text.append(buffer, 0, length);
            return text.toString();
        }
    }

    private void finish(JobParameters params, boolean retry) {
        main.post(() -> {
            if (running.remove(params.getJobId(), params)) {
                jobFinished(params, retry && !DriveBackup.periodic(params));
            }
        });
    }
}
