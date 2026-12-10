package de.symptomprotokoll;

import android.content.Context;
import java.io.IOException;

final class SyncStore {
    record Snapshot(String csv, boolean empty) {}

    static Snapshot local(Context context) throws IOException {
        return LogCsvKt.localDriveSnapshot(context);
    }

    static Snapshot parse(String csv) throws IOException {
        return LogCsvKt.parseDriveSnapshot(csv);
    }

    static boolean replace(Context context, String expected, String csv) throws IOException {
        return LogCsvKt.replaceDriveSnapshot(context, expected, csv);
    }


}
