package de.symptomprotokoll;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;
import android.os.ParcelFileDescriptor;
import android.print.PageRange;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintDocumentInfo;
import android.print.PrintManager;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

record PdfPrint(Uri uri, int pageCount) {
    boolean open(Activity activity, String title) {
        PrintManager manager = activity.getSystemService(PrintManager.class);
        if (manager == null) return false;
        PrintAttributes attributes = new PrintAttributes.Builder()
                .setMediaSize(PrintAttributes.MediaSize.ISO_A4).build();
        try {
            return manager.print(title, new Adapter(activity.getContentResolver(), title),
                    attributes) != null;
        } catch (ActivityNotFoundException | IllegalStateException | SecurityException error) {
            return false;
        }
    }

    private final class Adapter extends PrintDocumentAdapter {
        private final ContentResolver resolver;
        private final String title;

        Adapter(ContentResolver resolver, String title) {
            this.resolver = resolver;
            this.title = title;
        }

        @Override public void onLayout(PrintAttributes oldAttributes, PrintAttributes newAttributes,
                                       CancellationSignal cancellation, LayoutResultCallback callback,
                                       Bundle extras) {
            if (cancellation.isCanceled()) {
                callback.onLayoutCancelled();
                return;
            }
            PrintDocumentInfo info = new PrintDocumentInfo.Builder(title + ".pdf")
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .setPageCount(pageCount).build();
            callback.onLayoutFinished(info, !newAttributes.equals(oldAttributes));
        }

        @Override public void onWrite(PageRange[] pages, ParcelFileDescriptor destination,
                                      CancellationSignal cancellation, WriteResultCallback callback) {
            new Thread(() -> {
                try (OutputStream output = new ParcelFileDescriptor.AutoCloseOutputStream(destination)) {
                    cancellation.throwIfCanceled();
                    ParcelFileDescriptor source = resolver.openFileDescriptor(uri, "r", cancellation);
                    if (source == null) throw new IOException("Kein PDF-Eingabestream");
                    try (InputStream input = new ParcelFileDescriptor.AutoCloseInputStream(source)) {
                        byte[] buffer = new byte[16384];
                        int length;
                        while ((length = input.read(buffer)) != -1) {
                            cancellation.throwIfCanceled();
                            output.write(buffer, 0, length);
                        }
                    }
                } catch (OperationCanceledException error) {
                    callback.onWriteCancelled();
                    return;
                } catch (IOException | SecurityException error) {
                    if (cancellation.isCanceled()) callback.onWriteCancelled();
                    else callback.onWriteFailed("Die gespeicherte PDF-Datei konnte nicht gelesen werden.");
                    return;
                }
                if (cancellation.isCanceled()) callback.onWriteCancelled();
                // Report the pages actually supplied so the spooler can apply the selected range.
                else callback.onWriteFinished(new PageRange[]{PageRange.ALL_PAGES});
            }, "pdf-print").start();
        }
    }
}
