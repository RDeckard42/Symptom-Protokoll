package de.symptomprotokoll;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;

import java.text.DateFormat;
import java.util.Date;
import java.util.UUID;

final class DriveBackup {
    private static final String PREFERENCES = "drive_backup";
    private static final String DRIVE_AUTHORITY = "com.google.android.apps.docs.storage";
    private static final int JOB_ID = 5731;
    private static final int POLL_ID = 5732;
    private static final int ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION
            | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;

    record Target(String uri, String binding, String version, String hash) {}

    static SharedPreferences settings(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }

    static Intent createDocument(String title) {
        return new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("text/csv")
                .putExtra(Intent.EXTRA_TITLE, title + "-Drive-Sicherung.csv");
    }

    static Intent openDocument() {
        return new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
    }

    static boolean enabled(Context context) {
        return settings(context).contains("uri");
    }

    static String status(Context context) {
        SharedPreferences state = settings(context);
        if (!enabled(context)) return "Keine Drive-Datei verknüpft.";
        String error = state.getString("error", null);
        long last = state.getLong("last", 0);
        String previous = last == 0 ? "" : "\nZuletzt synchronisiert am "
                + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(new Date(last));
        if (error != null) return error + previous;
        return state.getBoolean("pending", false) ? "Synchronisierung vorgemerkt." + previous
                : "Google Drive verbunden." + previous;
    }

    static synchronized String connect(Context context, Intent result) {
        Uri uri = result.getData();
        if (uri == null || !DRIVE_AUTHORITY.equals(uri.getAuthority())) {
            return "Bitte wähle in der Dateiauswahl eine Datei in Google Drive.";
        }
        try {
            context.getContentResolver().takePersistableUriPermission(uri, ACCESS);
        } catch (SecurityException error) {
            return "Google Drive hat keinen dauerhaften Lese- und Schreibzugriff erteilt.";
        }
        SharedPreferences state = settings(context);
        String oldUri = state.getString("uri", null);
        if (!uri.toString().equals(oldUri)) {
            state.edit().clear().putString("uri", uri.toString())
                    .putString("binding", UUID.randomUUID().toString()).apply();
            if (oldUri != null) release(context, oldUri);
        }
        request(context);
        return null;
    }

    static synchronized void disconnect(Context context) {
        SharedPreferences state = settings(context);
        String oldUri = state.getString("uri", null);
        state.edit().clear().apply();
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        scheduler.cancel(JOB_ID);
        scheduler.cancel(POLL_ID);
        if (oldUri != null) release(context, oldUri);
    }

    private static void release(Context context, String uri) {
        for (int flag : new int[]{Intent.FLAG_GRANT_READ_URI_PERMISSION, Intent.FLAG_GRANT_WRITE_URI_PERMISSION}) {
            try {
                context.getContentResolver().releasePersistableUriPermission(Uri.parse(uri), flag);
            } catch (SecurityException ignored) {
                // Older versions only persisted write access.
            }
        }
    }

    private static JobInfo.Builder job(Context context, int id) {
        return new JobInfo.Builder(id, new ComponentName(context, DriveBackupService.class))
                .setPersisted(true).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY);
    }

    static synchronized void request(Context context) {
        SharedPreferences state = settings(context);
        if (!enabled(context)) return;
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler.getPendingJob(POLL_ID) == null) {
            scheduler.schedule(job(context, POLL_ID).setPeriodic(15 * 60_000L).build());
        }
        state.edit().putBoolean("pending", true).apply();
        JobInfo immediate = job(context, JOB_ID)
                .setBackoffCriteria(30_000, JobInfo.BACKOFF_POLICY_EXPONENTIAL).build();
        if (scheduler.schedule(immediate) != JobScheduler.RESULT_SUCCESS) {
            failed(context, target(context), "Der Abgleich ist vorgemerkt und wird später erneut versucht.");
        }
    }

    static boolean periodic(JobParameters params) {
        return params.getJobId() == POLL_ID;
    }

    static synchronized Target target(Context context) {
        SharedPreferences state = settings(context);
        String uri = state.getString("uri", null);
        return uri == null ? null : new Target(uri, state.getString("binding", ""),
                state.getString("version", ""), state.getString("hash", null));
    }

    static synchronized void saved(Context context, Target target, String version, String hash,
                                   boolean changedLocal) {
        if (!target.equals(target(context))) return;
        SharedPreferences.Editor edit = settings(context).edit().putBoolean("pending", false)
                .remove("error").putLong("last", System.currentTimeMillis())
                .putString("version", version).putString("hash", hash);
        if (changedLocal) edit.putString("pulled", UUID.randomUUID().toString());
        edit.apply();
    }

    static synchronized void failed(Context context, Target target, String error) {
        if (target == null || !target.equals(target(context))) return;
        settings(context).edit().putBoolean("pending", true).putString("error", error).apply();
    }
}
