package de.symptomprotokoll;

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import java.io.IOException;
import java.io.OutputStream;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class DriveBackupService extends JobService {
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile JobParameters current;

    @Override public boolean onStartJob(JobParameters params) {
        current = params;
        WRITER.execute(() -> upload(params));
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        String request = params.getExtras().getString("request");
        JobParameters running = current;
        if (running != null && java.util.Objects.equals(request, running.getExtras().getString("request"))) {
            current = null;
        }
        return DriveBackup.target(this, request) != null;
    }

    private void upload(JobParameters params) {
        String request = params.getExtras().getString("request");
        String uri = DriveBackup.target(this, request);
        if (uri == null || current != params) {
            complete(params, false);
            return;
        }
        try {
            StringWriter snapshot = new StringWriter();
            LogCsvKt.writeDriveBackup(this, snapshot);
            byte[] csv = snapshot.toString().getBytes(StandardCharsets.UTF_8);
            if (current != params || DriveBackup.target(this, request) == null) {
                complete(params, false);
                return;
            }
            try (OutputStream output = getContentResolver().openOutputStream(Uri.parse(uri), "wt")) {
                if (output == null) throw new IOException("Kein Ausgabestream");
                output.write(csv);
            }
            if (current == params) DriveBackup.saved(this, request);
            complete(params, false);
        } catch (SecurityException error) {
            if (current == params) {
                DriveBackup.failed(this, request, "Drive-Zugriff fehlt. Bitte das Konto erneut auswählen.");
            }
            complete(params, false);
        } catch (IOException | RuntimeException error) {
            if (current == params) {
                DriveBackup.failed(this, request, "Sicherung ausstehend. Die App versucht es erneut.");
            }
            complete(params, true);
        }
    }

    private void complete(JobParameters params, boolean retry) {
        main.post(() -> {
            if (current == params) {
                current = null;
                jobFinished(params, retry);
            }
        });
    }
}
