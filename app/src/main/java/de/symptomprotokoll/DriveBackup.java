package de.symptomprotokoll;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.PersistableBundle;

import java.text.DateFormat;
import java.util.Date;
import java.util.UUID;

final class DriveBackup {
    private static final String PREFERENCES = "drive_backup";
    private static final String DRIVE_AUTHORITY = "com.google.android.apps.docs.storage";
    private static final int JOB_ID = 5731;
    private static final int WRITE = Intent.FLAG_GRANT_WRITE_URI_PERMISSION;

    static SharedPreferences settings(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }

    static Intent createDocument(String title) {
        return new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/csv")
                .putExtra(Intent.EXTRA_TITLE, title + "-Drive-Sicherung.csv");
    }

    static boolean enabled(Context context) {
        return settings(context).contains("uri");
    }

    static String status(Context context) {
        SharedPreferences state = settings(context);
        if (!enabled(context)) return "Kein Google Drive verbunden.";
        String error = state.getString("error", null);
        long last = state.getLong("last", 0);
        String previous = last == 0 ? "" : "\nLetzte Übergabe an Drive: "
                + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(new Date(last));
        if (error != null) return error + previous;
        return state.getBoolean("pending", false) ? "Sicherung vorgemerkt." + previous
                : "Google Drive verbunden." + previous;
    }

    static synchronized String connect(Context context, Intent result) {
        Uri uri = result.getData();
        if (uri == null || !DRIVE_AUTHORITY.equals(uri.getAuthority())) {
            return "Bitte wähle in der Dateiauswahl ein Google-Drive-Konto.";
        }
        try {
            context.getContentResolver().takePersistableUriPermission(uri, WRITE);
        } catch (SecurityException error) {
            return "Google Drive hat keinen dauerhaften Schreibzugriff erteilt.";
        }
        SharedPreferences state = settings(context);
        String oldUri = state.getString("uri", null);
        state.edit().clear().putString("uri", uri.toString()).apply();
        if (oldUri != null && !oldUri.equals(uri.toString())) release(context, oldUri);
        request(context);
        return null;
    }

    static synchronized void disconnect(Context context) {
        SharedPreferences state = settings(context);
        String oldUri = state.getString("uri", null);
        state.edit().clear().apply();
        context.getSystemService(JobScheduler.class).cancel(JOB_ID);
        if (oldUri != null) release(context, oldUri);
    }

    private static void release(Context context, String uri) {
        try {
            context.getContentResolver().releasePersistableUriPermission(Uri.parse(uri), WRITE);
        } catch (SecurityException ignored) {
            // Access may already have been revoked by Drive.
        }
    }

    static synchronized void request(Context context) {
        SharedPreferences state = settings(context);
        if (!enabled(context)) return;
        String request = UUID.randomUUID().toString();
        state.edit().putString("request", request).putBoolean("pending", true).remove("error").apply();
        PersistableBundle extras = new PersistableBundle();
        extras.putString("request", request);
        JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(context, DriveBackupService.class))
                .setPersisted(true)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setBackoffCriteria(30_000, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .setExtras(extras)
                .build();
        if (context.getSystemService(JobScheduler.class).schedule(job) != JobScheduler.RESULT_SUCCESS) {
            failed(context, request, "Die Sicherung konnte nicht eingeplant werden. Bitte erneut versuchen.");
        }
    }

    static synchronized String target(Context context, String request) {
        SharedPreferences state = settings(context);
        return request != null && request.equals(state.getString("request", null))
                ? state.getString("uri", null) : null;
    }

    static synchronized void saved(Context context, String request) {
        if (target(context, request) == null) return;
        settings(context).edit().putBoolean("pending", false).remove("error")
                .putLong("last", System.currentTimeMillis()).apply();
    }

    static synchronized void failed(Context context, String request, String error) {
        if (target(context, request) == null) return;
        settings(context).edit().putBoolean("pending", true).putString("error", error).apply();
    }
}
