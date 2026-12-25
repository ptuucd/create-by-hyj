package io.github.ptuucd.hyjquiz;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Minimal, dependency-free, strictly scoped ContentProvider for handing a freshly downloaded
 * update APK or shareable study artifact from internal cache to Android apps on API 24+.
 */
public final class ApkFileProvider extends ContentProvider {

    public static final String AUTHORITY = "io.github.ptuucd.hyjquiz.apkprovider";
    private static final String UPDATE_DIR_NAME = "apk_updates";
    private static final String UPDATE_FILE_NAME = "HYJ-Quiz-update.apk";
    private static final String APK_MIME = "application/vnd.android.package-archive";

    private static final String SHARE_DIR_NAME = "share_cards";
    private static final String SHARE_CARD_FILE_NAME = "HYJ-Study-Card.png";
    private static final String SCRATCHPAD_FILE_NAME = "HYJ-Scratchpad-Note.png";
    private static final String FORTUNE_SLIP_FILE_NAME = "HYJ-Fortune-Slip.png";
    private static final String PNG_MIME = "image/png";

    private static final String BACKUP_DIR_NAME = "backups";
    private static final String BACKUP_FILE_NAME = "HYJ-Quiz-Backup.hyjbackup";
    private static final String BACKUP_MIME = "application/octet-stream";

    public static File getUpdateApkFile(Context context) {
        File dir = new File(context.getCacheDir(), UPDATE_DIR_NAME);
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return new File(dir, UPDATE_FILE_NAME);
    }

    public static Uri getUpdateApkUri(Context context) {
        return new Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath(UPDATE_FILE_NAME)
                .build();
    }

    public static File getShareCardFile(Context context) {
        File dir = new File(context.getCacheDir(), SHARE_DIR_NAME);
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return new File(dir, SHARE_CARD_FILE_NAME);
    }

    public static Uri getShareCardUri(Context context) {
        return new Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath(SHARE_CARD_FILE_NAME)
                .build();
    }

    public static File getScratchpadShareFile(Context context) {
        File dir = new File(context.getCacheDir(), SHARE_DIR_NAME);
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return new File(dir, SCRATCHPAD_FILE_NAME);
    }

    public static Uri getScratchpadShareUri(Context context) {
        return new Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath(SCRATCHPAD_FILE_NAME)
                .build();
    }

    public static File getFortuneSlipFile(Context context) {
        File dir = new File(context.getCacheDir(), SHARE_DIR_NAME);
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return new File(dir, FORTUNE_SLIP_FILE_NAME);
    }

    public static Uri getFortuneSlipUri(Context context) {
        return new Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath(FORTUNE_SLIP_FILE_NAME)
                .build();
    }

    public static File getBackupShareFile(Context context) {
        File dir = new File(context.getCacheDir(), BACKUP_DIR_NAME);
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return new File(dir, BACKUP_FILE_NAME);
    }

    public static Uri getBackupShareUri(Context context) {
        return new Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath(BACKUP_FILE_NAME)
                .build();
    }

    /**
     * Creates a sibling temp file so callers can write & atomically swap cache files without
     * corrupting an open ParcelFileDescriptor held by an external sharing app.
     */
    public static File createAtomicTempFile(File targetFile) {
        File parent = targetFile.getParentFile();
        if (parent != null && !parent.exists()) {
            //noinspection ResultOfMethodCallIgnored
            parent.mkdirs();
        }
        return new File(parent, targetFile.getName() + "." + System.nanoTime() + ".tmp");
    }

    public static boolean commitAtomicTempFile(File tmpFile, File targetFile) {
        if (tmpFile == null || targetFile == null || !tmpFile.exists() || tmpFile.length() <= 0L) {
            if (tmpFile != null && tmpFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                tmpFile.delete();
            }
            return false;
        }
        if (tmpFile.renameTo(targetFile)) {
            return true;
        }
        if (targetFile.exists()) {
            //noinspection ResultOfMethodCallIgnored
            targetFile.delete();
        }
        boolean ok = tmpFile.renameTo(targetFile);
        if (!ok && tmpFile.exists()) {
            //noinspection ResultOfMethodCallIgnored
            tmpFile.delete();
        }
        return ok;
    }

    public static boolean writeAtomically(File targetFile, byte[] data) throws Exception {
        if (targetFile == null || data == null || data.length == 0) return false;
        File tmp = createAtomicTempFile(targetFile);
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(data);
            fos.flush();
        } catch (Throwable t) {
            if (tmp.exists()) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
            if (t instanceof Exception) throw (Exception) t;
            throw new RuntimeException(t);
        }
        return commitAtomicTempFile(tmp, targetFile);
    }

    public static void cleanupCachedApk(Context context) {
        try {
            File dir = new File(context.getCacheDir(), UPDATE_DIR_NAME);
            if (!dir.exists() || !dir.isDirectory()) return;
            File[] files = dir.listFiles();
            if (files == null) return;
            for (File f : files) {
                if (f != null && f.isFile()) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static String extractSinglePathSegment(Uri uri) {
        if (uri == null) return null;
        List<String> segs = uri.getPathSegments();
        if (segs == null || segs.size() != 1) return null;
        return segs.get(0);
    }

    private File resolveStrictFile(Uri uri) throws FileNotFoundException {
        Context ctx = getContext();
        if (ctx == null || uri == null) {
            throw new FileNotFoundException("Invalid provider context or URI");
        }
        String singleSeg = extractSinglePathSegment(uri);
        final File dir;
        final File file;
        if (UPDATE_FILE_NAME.equals(singleSeg)) {
            dir = new File(ctx.getCacheDir(), UPDATE_DIR_NAME);
            file = new File(dir, UPDATE_FILE_NAME);
        } else if (SHARE_CARD_FILE_NAME.equals(singleSeg)) {
            dir = new File(ctx.getCacheDir(), SHARE_DIR_NAME);
            file = new File(dir, SHARE_CARD_FILE_NAME);
        } else if (SCRATCHPAD_FILE_NAME.equals(singleSeg)) {
            dir = new File(ctx.getCacheDir(), SHARE_DIR_NAME);
            file = new File(dir, SCRATCHPAD_FILE_NAME);
        } else if (FORTUNE_SLIP_FILE_NAME.equals(singleSeg)) {
            dir = new File(ctx.getCacheDir(), SHARE_DIR_NAME);
            file = new File(dir, FORTUNE_SLIP_FILE_NAME);
        } else if (BACKUP_FILE_NAME.equals(singleSeg)) {
            dir = new File(ctx.getCacheDir(), BACKUP_DIR_NAME);
            file = new File(dir, BACKUP_FILE_NAME);
        } else {
            throw new FileNotFoundException("Disallowed file path");
        }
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
            throw new FileNotFoundException("Requested file not found");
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
        if (SHARE_CARD_FILE_NAME.equals(seg)
                || SCRATCHPAD_FILE_NAME.equals(seg)
                || FORTUNE_SLIP_FILE_NAME.equals(seg)) {
            return PNG_MIME;
        }
        if (BACKUP_FILE_NAME.equals(seg)) {
            return BACKUP_MIME;
        }
        if (UPDATE_FILE_NAME.equals(seg)) {
            return APK_MIME;
        }
        return null;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        try {
            File file = resolveStrictFile(uri);
            String displayName = file.getName();
            String mimeType = getType(uri);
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
                    validVals.add(mimeType);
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
            throw new SecurityException("Read-only provider");
        }
        File file = resolveStrictFile(uri);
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
