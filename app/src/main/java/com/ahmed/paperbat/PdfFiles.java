package com.ahmed.paperbat;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.pdf.PdfDocument;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class PdfFiles {
    private static final int MAX_EDGE = 4096;
    private static final double MAX_PIXELS = 4_000_000;
    private final ContentResolver resolver;
    private final File cache;

    PdfFiles(Context context) {
        resolver = context.getContentResolver();
        cache = context.getCacheDir();
    }

    String nameOf(Uri uri) {
        try (Cursor cursor = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME},
                null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                String name = cursor.getString(0);
                if (name != null && !name.isEmpty()) {
                    return name;
                }
            }
        } catch (RuntimeException ignored) {
            // A readable document may come from a provider without display metadata.
        }
        return "ملف.pdf";
    }

    private String baseName(Uri uri) {
        String name = nameOf(uri).replace('/', '_').replace('\\', '_');
        if (name.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
            name = name.substring(0, name.length() - 4);
        }
        return name.isEmpty() ? "Paperbat" : name;
    }

    PdfRenderer open(Uri uri) throws IOException {
        ParcelFileDescriptor descriptor;
        try {
            descriptor = resolver.openFileDescriptor(uri, "r");
        } catch (FileNotFoundException e) {
            // Some providers expose a subrange through an input stream.
            return openCopy(uri);
        }
        if (descriptor == null) {
            throw new IOException("الملف مش متاح");
        }
        try {
            Os.lseek(descriptor.getFileDescriptor(), 0, OsConstants.SEEK_SET);
        } catch (ErrnoException e) {
            descriptor.close();
            if (e.errno == OsConstants.ESPIPE) {
                return openCopy(uri);
            }
            throw new IOException("مش قادر أقرأ الملف", e);
        }
        return rendererFor(descriptor);
    }

    private PdfRenderer openCopy(Uri uri) throws IOException {
        File copy = File.createTempFile("reading-", ".pdf", cache);
        try {
            try (InputStream input = resolver.openInputStream(uri)) {
                if (input == null) {
                    throw new IOException("الملف مش متاح");
                }
                Files.copy(input, copy.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            return rendererFor(ParcelFileDescriptor.open(copy, ParcelFileDescriptor.MODE_READ_ONLY));
        } finally {
            // The renderer holds its own descriptor even after the path is unlinked.
            copy.delete();
        }
    }

    private PdfRenderer rendererFor(ParcelFileDescriptor descriptor) throws IOException {
        try {
            return new PdfRenderer(descriptor);
        } catch (SecurityException e) {
            descriptor.close();
            throw new IOException("ملف PDF محمي بكلمة مرور", e);
        } catch (IOException | RuntimeException e) {
            descriptor.close();
            throw e;
        }
    }

    static Bitmap render(PdfRenderer renderer, int index, float scale) {
        try (PdfRenderer.Page page = renderer.openPage(index)) {
            return render(page, scale);
        }
    }

    private static Bitmap render(PdfRenderer.Page page, float scale) {
        int width = page.getWidth();
        int height = page.getHeight();
        double edgeScale = (double) MAX_EDGE / Math.max(width, height);
        double areaScale = Math.sqrt(MAX_PIXELS / ((double) width * height));
        double boundedScale = Math.min(scale, Math.min(edgeScale, areaScale));
        Bitmap bitmap = Bitmap.createBitmap(Math.max(1, (int) (width * boundedScale)),
                Math.max(1, (int) (height * boundedScale)), Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.WHITE);
        try {
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            return bitmap;
        } catch (RuntimeException e) {
            bitmap.recycle();
            throw e;
        }
    }

    static void drawMarks(Canvas canvas, RectF bounds, List<Path> marks) {
        if (marks == null || marks.isEmpty()) {
            return;
        }
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(0x99FFE082);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(Math.min(bounds.width(), bounds.height()) * 0.016f);

        Matrix transform = new Matrix();
        transform.setScale(bounds.width(), bounds.height());
        transform.postTranslate(bounds.left, bounds.top);
        Path path = new Path();
        canvas.save();
        canvas.clipRect(bounds);
        for (Path mark : marks) {
            mark.transform(transform, path);
            canvas.drawPath(path, paint);
        }
        canvas.restore();
    }

    Uri merge(List<Uri> sources) throws IOException {
        return exportPdf("paperbat-merged.pdf", sources, 0, -1, 1.5f, null, -1);
    }

    Uri compress(Uri source) throws IOException {
        long originalSize = -1;
        try (Cursor cursor = resolver.query(source, new String[]{OpenableColumns.SIZE},
                null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) {
                originalSize = cursor.getLong(0);
            }
        } catch (RuntimeException ignored) {
            // Providers can omit file size.
        }
        return exportPdf(baseName(source) + "-compressed.pdf", Collections.singletonList(source),
                0, -1, 0.9f, null, originalSize);
    }

    Uri split(Uri source, int first, int last) throws IOException {
        return exportPdf(baseName(source) + "-pages" + first + "-" + last + ".pdf",
                Collections.singletonList(source), first - 1, last - 1, 1.5f, null, -1);
    }

    Uri mark(Uri source, Map<Integer, List<Path>> marks) throws IOException {
        return exportPdf(baseName(source) + "-marked.pdf", Collections.singletonList(source), 0, -1, 1.5f,
                (canvas, bounds, index, last) -> drawMarks(canvas, bounds, marks.get(index)), -1);
    }

    Uri sign(Uri source, Bitmap signature) throws IOException {
        return exportPdf(baseName(source) + "-signed.pdf", Collections.singletonList(source), 0, -1, 1.5f,
                (canvas, bounds, index, last) -> {
                    if (index == last) {
                        float ratio = (float) signature.getWidth() / signature.getHeight();
                        float width = Math.min(bounds.width() * 0.46f, bounds.height() * 0.36f * ratio);
                        float margin = Math.min(bounds.width(), bounds.height()) * 0.05f;
                        float right = bounds.right - margin;
                        float bottom = bounds.bottom - margin;
                        RectF placement = new RectF(right - width, bottom - width / ratio, right, bottom);
                        canvas.drawBitmap(signature, null, placement, new Paint(Paint.FILTER_BITMAP_FLAG));
                    }
                }, -1);
    }

    private interface Overlay {
        void draw(Canvas canvas, RectF bounds, int index, int last);
    }

    private Uri exportPdf(String name, List<Uri> sources, int first, int last, float scale,
            Overlay overlay, long sizeLimit) throws IOException {
        File staged = File.createTempFile("export-", ".pdf", cache);
        try {
            writePdf(staged, sources, first, last, scale, overlay);
            if (sizeLimit > 0 && staged.length() >= sizeLimit) {
                throw new IOException("الملف الأصلي أصغر من نسخة الضغط أو في نفس حجمها");
            }
            return save(name, "application/pdf", stream -> Files.copy(staged.toPath(), stream));
        } finally {
            staged.delete();
        }
    }

    private void writePdf(File target, List<Uri> sources, int first, int last, float scale,
            Overlay overlay) throws IOException {
        PdfDocument document = new PdfDocument();
        int pageNumber = 1;
        try {
            for (Uri source : sources) {
                try (PdfRenderer renderer = open(source)) {
                    int count = renderer.getPageCount();
                    int end = last == -1 ? count - 1 : last;
                    if (first < 0 || end < first || end >= count) {
                        throw new IOException("اختار صفحات من 1 إلى " + count + " بالترتيب");
                    }
                    for (int index = first; index <= end; index++) {
                        try (PdfRenderer.Page page = renderer.openPage(index)) {
                            Bitmap bitmap = render(page, scale);
                            int width = page.getWidth();
                            int height = page.getHeight();
                            PdfDocument.Page output = document.startPage(
                                    new PdfDocument.PageInfo.Builder(width, height, pageNumber++).create());
                            try {
                                Canvas canvas = output.getCanvas();
                                RectF bounds = new RectF(0, 0, width, height);
                                canvas.drawBitmap(bitmap, null, bounds, new Paint(Paint.FILTER_BITMAP_FLAG));
                                if (overlay != null) {
                                    overlay.draw(canvas, bounds, index, end);
                                }
                            } finally {
                                document.finishPage(output);
                            }
                            // The PDF canvas can still hold the bitmap until the document is written.
                        }
                    }
                }
            }
            try (OutputStream stream = new FileOutputStream(target)) {
                document.writeTo(stream);
            }
        } finally {
            document.close();
        }
    }

    int toImages(Uri source) throws IOException {
        String base = baseName(source);
        List<Uri> images = new ArrayList<>();
        try (PdfRenderer renderer = open(source)) {
            int count = renderer.getPageCount();
            if (count == 0) {
                throw new IOException("الملف مفيهوش صفحات");
            }
            for (int index = 0; index < count; index++) {
                Bitmap bitmap = render(renderer, index, 2f);
                try {
                    images.add(save(base + "-page" + (index + 1) + ".png", "image/png", stream -> {
                        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                            throw new IOException("مش قادر أحوّل الصفحة لصورة");
                        }
                    }));
                } finally {
                    bitmap.recycle();
                }
            }
            return images.size();
        } catch (IOException | RuntimeException e) {
            for (Uri image : images) {
                delete(image);
            }
            throw e;
        }
    }

    private interface Output {
        void write(OutputStream stream) throws IOException;
    }

    private Uri save(String name, String mimeType, Output output) throws IOException {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Downloads.DISPLAY_NAME, name);
        values.put(MediaStore.Downloads.MIME_TYPE, mimeType);
        values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Paperbat");
        values.put(MediaStore.Downloads.IS_PENDING, 1);
        Uri collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        Uri uri = resolver.insert(collection, values);
        if (uri == null) {
            throw new IOException("مش قادر أكتب في التنزيلات");
        }
        boolean saved = false;
        try {
            try (OutputStream stream = resolver.openOutputStream(uri, "w")) {
                if (stream == null) {
                    throw new IOException("مش قادر أكتب الملف");
                }
                output.write(stream);
            }
            ContentValues ready = new ContentValues();
            ready.put(MediaStore.Downloads.IS_PENDING, 0);
            if (resolver.update(uri, ready, null, null) != 1) {
                throw new IOException("مش قادر أحفظ الملف في التنزيلات");
            }
            saved = true;
            return uri;
        } finally {
            if (!saved) {
                delete(uri);
            }
        }
    }

    private void delete(Uri uri) {
        try {
            resolver.delete(uri, null, null);
        } catch (RuntimeException ignored) {
            // Preserve the original export error if cleanup also fails.
        }
    }
}
