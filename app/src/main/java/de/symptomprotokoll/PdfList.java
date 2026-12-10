package de.symptomprotokoll;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

import java.io.IOException;
import java.io.OutputStream;
import java.util.List;

final class PdfList {
    private static final int WIDTH = 595;
    private static final int HEIGHT = 842;
    private static final int MARGIN = 42;
    private static final int TOP = 88;
    private static final int BOTTOM = 784;

    static int write(OutputStream output, String title, String summary, List<String> rows)
            throws IOException {
        PdfDocument document = new PdfDocument();
        try {
            PdfList report = new PdfList(document, title);
            report.startPage();
            try {
                report.add(summary, report.secondary);
                for (String row : rows) report.add(row, report.body);
            } finally {
                report.finishPage();
            }
            document.writeTo(output);
            return report.pageNumber;
        } finally {
            document.close();
        }
    }

    private final PdfDocument document;
    private final String title;
    private final TextPaint heading = paint(24, 0xff00534b, Typeface.DEFAULT_BOLD);
    private final TextPaint body = paint(11, Color.BLACK, Typeface.DEFAULT);
    private final TextPaint secondary = paint(10, 0xff435550, Typeface.DEFAULT);
    private PdfDocument.Page page;
    private int pageNumber;
    private int y;

    private PdfList(PdfDocument document, String title) {
        this.document = document;
        this.title = title;
    }

    private void startPage() {
        page = document.startPage(new PdfDocument.PageInfo.Builder(WIDTH, HEIGHT, ++pageNumber).create());
        Canvas canvas = page.getCanvas();
        canvas.drawColor(Color.WHITE);
        canvas.drawText(title, MARGIN, 61, heading);
        canvas.drawLine(MARGIN, 72, WIDTH - MARGIN, 72, secondary);
        y = TOP;
    }

    private void finishPage() {
        Canvas canvas = page.getCanvas();
        canvas.drawLine(MARGIN, 800, WIDTH - MARGIN, 800, secondary);
        String footer = "Seite " + pageNumber;
        canvas.drawText(footer, WIDTH - MARGIN - secondary.measureText(footer), 815, secondary);
        document.finishPage(page);
    }

    private void nextPage() {
        finishPage();
        startPage();
    }

    private void add(String text, TextPaint style) {
        StaticLayout layout = StaticLayout.Builder.obtain(text, 0, text.length(),
                style, WIDTH - 2 * MARGIN)
                .setIncludePad(true)
                .build();
        if (layout.getHeight() <= BOTTOM - TOP && y + layout.getHeight() > BOTTOM) {
            nextPage();
        }
        int first = 0;
        while (first < layout.getLineCount()) {
            int offset = layout.getLineTop(first);
            int end = first;
            while (end < layout.getLineCount() && y + layout.getLineTop(end + 1) - offset <= BOTTOM) {
                end++;
            }
            if (end == first) {
                nextPage();
                continue;
            }
            int height = layout.getLineTop(end) - offset;
            Canvas canvas = page.getCanvas();
            canvas.save();
            canvas.clipRect(MARGIN, y, WIDTH - MARGIN, y + height);
            canvas.translate(MARGIN, y - offset);
            layout.draw(canvas);
            canvas.restore();
            y += height;
            first = end;
            if (first < layout.getLineCount()) nextPage();
        }
        y += 12;
    }

    private static TextPaint paint(float size, int color, Typeface typeface) {
        TextPaint paint = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);
        paint.setTextSize(size);
        paint.setColor(color);
        paint.setTypeface(typeface);
        return paint;
    }
}
