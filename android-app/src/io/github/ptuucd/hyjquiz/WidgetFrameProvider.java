package io.github.ptuucd.hyjquiz;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Dedicated, strictly read-only ContentProvider serving ONLY the cartoon EE Pet home screen
 * widget animation PNG frames from internal filesDir/widget_frames/.
 *
 * <p>Kept strictly separate from {@link ApkFileProvider} (which stays exported=false for APKs,
 * backups, and share cards). Exporting only validated widget mascot frame PNGs allows every
 * Android OEM launcher (OriginOS, HyperOS, OneUI, Pixel Launcher, etc.) to load crisp full-res
 * ARGB_8888 frames via {@code RemoteViews.setImageViewUri()} with &lt; 1 KB Binder IPC and zero
 * post-reboot URI permission loss.
 */
public final class WidgetFrameProvider extends ContentProvider {

    public static final String AUTHORITY = "io.github.ptuucd.hyjquiz.widgetframes";
    private static final String FRAMES_DIR_NAME = "widget_frames";
    private static final String PNG_MIME = "image/png";
    private static final long STALE_TMP_AGE_MS = 120_000L;

    public static File getFramesDir(Context ctx) {
        if (ctx == null) return null;
        return new File(ctx.getFilesDir(), FRAMES_DIR_NAME);
    }

    public static String buildFileName(int appWidgetId, long generation, int frameIdx) {
        int safeId = Math.max(0, appWidgetId);
        long safeGen = Math.max(1L, generation);
        int safeIdx = Math.max(0, Math.min(31, frameIdx));
        return "w" + safeId + "_g" + safeGen + "_i" + safeIdx + ".png";
    }

    public static Uri buildFrameUri(int appWidgetId, long generation, int frameIdx) {
        return new Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath(buildFileName(appWidgetId, generation, frameIdx))
                .build();
    }

    /**
     * Strictly validates allowlisted widget frame filenames of the exact shape:
     * {@code w<1..10 digits>_g<1..19 digits>_i<1..2 digits>.png}
     */
    public static boolean isValidFrameFileName(String name) {
        if (name == null) return false;
        int len = name.length();
        if (len < 11 || len > 42 || !name.endsWith(".png") || name.charAt(0) != 'w') {
            return false;
        }
        int gPos = name.indexOf("_g", 1);
        if (gPos < 2 || gPos > 11) return false;
        int iPos = name.indexOf("_i", gPos + 2);
        if (iPos < gPos + 3 || iPos > gPos + 21) return false;
        int dotPos = len - 4;
        int idxLen = dotPos - (iPos + 2);
        if (idxLen < 1 || idxLen > 2) return false;

        return allAsciiDigits(name, 1, gPos)
                && allAsciiDigits(name, gPos + 2, iPos)
                && allAsciiDigits(name, iPos + 2, dotPos);
    }

    private static boolean allAsciiDigits(String s, int start, int end) {
        if (start >= end) return false;
        for (int i = start; i < end; i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') return false;
        }
        return true;
    }

    /**
     * Atomically compresses and writes one ARGB_8888 PNG widget frame to internal storage.
     * Returns the content:// URI on success, or null if storage I/O fails.
     */
    public static Uri writeFramePng(Context ctx, int appWidgetId, long generation,
                                    int frameIdx, Bitmap bmp) {
        if (ctx == null || bmp == null || bmp.isRecycled()) return null;
        File dir = getFramesDir(ctx);
        if (dir == null) return null;
        if (!dir.exists() && !dir.mkdirs() && !dir.exists()) {
            return null;
        }
        String fileName = buildFileName(appWidgetId, generation, frameIdx);
        File target = new File(dir, fileName);
        File tmp = new File(dir, fileName + "." + System.nanoTime() + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
                return null;
            }
            fos.flush();
        } catch (Throwable t) {
            if (tmp.exists()) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
            return null;
        }
        if (!tmp.exists() || tmp.length() <= 0L) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return null;
        }
        if (!tmp.renameTo(target)) {
            if (target.exists()) {
                //noinspection ResultOfMethodCallIgnored
                target.delete();
            }
            if (!tmp.renameTo(target)) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
                return null;
            }
        }
        return buildFrameUri(appWidgetId, generation, frameIdx);
    }

    /**
     * Checks whether all frames [0 .. frameCount-1] for the given widget & generation exist on disk.
     */
    public static boolean allFramesPresent(Context ctx, int appWidgetId, long generation, int frameCount) {
        if (ctx == null || generation <= 0L || frameCount <= 0) return false;
        File dir = getFramesDir(ctx);
        if (dir == null || !dir.isDirectory()) return false;
        for (int i = 0; i < frameCount; i++) {
            File f = new File(dir, buildFileName(appWidgetId, generation, i));
            if (!f.exists() || !f.isFile() || f.length() <= 0L) {
                return false;
            }
        }
        return true;
    }

    /**
     * Deletes obsolete frame files for a widget while keeping up to two active generations
     * (e.g., current + immediately previous during async launcher decode handoff).
     */
    public static void pruneWidgetFrames(Context ctx, int appWidgetId, long keepGen1, long keepGen2) {
        if (ctx == null) return;
        try {
            File dir = getFramesDir(ctx);
            if (dir == null || !dir.isDirectory()) return;
            File[] files = dir.listFiles();
            if (files == null) return;
            String widgetPrefix = "w" + Math.max(0, appWidgetId) + "_g";
            String keepPrefix1 = keepGen1 > 0L ? (widgetPrefix + keepGen1 + "_i") : null;
            String keepPrefix2 = keepGen2 > 0L ? (widgetPrefix + keepGen2 + "_i") : null;
            long now = System.currentTimeMillis();
            for (File f : files) {
                if (f == null || !f.isFile()) continue;
                String name = f.getName();
                if (name.endsWith(".tmp")) {
                    if (now - f.lastModified() > STALE_TMP_AGE_MS) {
                        //noinspection ResultOfMethodCallIgnored
                        f.delete();
                    }
                    continue;
                }
                if (!name.startsWith(widgetPrefix)) continue;
                if ((keepPrefix1 != null && name.startsWith(keepPrefix1))
                        || (keepPrefix2 != null && name.startsWith(keepPrefix2))) {
                    continue;
                }
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        } catch (Throwable ignored) {
        }
    }

    public static void deleteAllFramesForWidget(Context ctx, int appWidgetId) {
        pruneWidgetFrames(ctx, appWidgetId, -1L, -1L);
    }

    public static void deleteFramesExceptActiveWidgets(Context ctx, java.util.Set<Integer> activeWidgetIds) {
        if (ctx == null) return;
        try {
            File dir = getFramesDir(ctx);
            if (dir == null || !dir.isDirectory()) return;
            File[] files = dir.listFiles();
            if (files == null) return;
            for (File f : files) {
                if (f == null || !f.isFile()) continue;
                String name = f.getName();
                boolean keep = false;
                if (activeWidgetIds != null && !activeWidgetIds.isEmpty() && name.startsWith("w")) {
                    int us = name.indexOf('_');
                    if (us > 1) {
                        try {
                            int id = Integer.parseInt(name.substring(1, us));
                            if (activeWidgetIds.contains(id)) keep = true;
                        } catch (Throwable ignored) {
                        }
                    }
                }
                if (!keep) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }
        } catch (Throwable ignored) {
        }
    }

    public static void deleteAllFrames(Context ctx) {
        deleteFramesExceptActiveWidgets(ctx, null);
    }

    private static String extractSinglePathSegment(Uri uri) {
        if (uri == null) return null;
        List<String> segs = uri.getPathSegments();
        if (segs == null || segs.size() != 1) return null;
        return segs.get(0);
    }

    private File resolveStrictFrameFile(Uri uri) throws FileNotFoundException {
        Context ctx = getContext();
        if (ctx == null || uri == null) {
            throw new FileNotFoundException("Invalid provider context or URI");
        }
        String seg = extractSinglePathSegment(uri);
        if (!isValidFrameFileName(seg)) {
            throw new FileNotFoundException("Disallowed widget frame path");
        }
        File dir = getFramesDir(ctx);
        if (dir == null || !dir.isDirectory()) {
            throw new FileNotFoundException("Widget frames directory unavailable");
        }
        File file = new File(dir, seg);
        try {
            String canonicalDir = dir.getCanonicalPath();
            String canonicalFile = file.getCanonicalPath();
            if (!canonicalFile.startsWith(canonicalDir + File.separator)) {
                throw new FileNotFoundException("Path traversal rejected");
            }
        } catch (FileNotFoundException fnfe) {
            throw fnfe;
        } catch (Throwable t) {
            throw new FileNotFoundException("Canonical path check failed");
        }
        if (!file.exists() || !file.isFile() || file.length() <= 0L) {
            throw new FileNotFoundException("Requested widget frame not found");
        }
        return file;
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        String seg = extractSinglePathSegment(uri);
        return isValidFrameFileName(seg) ? PNG_MIME : null;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        try {
            File file = resolveStrictFrameFile(uri);
            String displayName = file.getName();
            String[] requested = (projection != null && projection.length > 0)
                    ? projection
                    : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};

            List<String> validCols = new ArrayList<>();
            List<Object> validVals = new ArrayList<>();
            for (String col : requested) {
                if (OpenableColumns.DISPLAY_NAME.equals(col)) {
                    validCols.add(col);
                    validVals.add(displayName);
                } else if (OpenableColumns.SIZE.equals(col)) {
                    validCols.add(col);
                    validVals.add(file.length());
                } else if ("mime_type".equals(col)) {
                    validCols.add(col);
                    validVals.add(PNG_MIME);
                }
            }
            MatrixCursor cursor = new MatrixCursor(validCols.toArray(new String[0]), 1);
            cursor.addRow(validVals.toArray(new Object[0]));
            return cursor;
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (mode == null || !"r".equals(mode)) {
            throw new SecurityException("Read-only widget frame provider");
        }
        File file = resolveStrictFrameFile(uri);
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
