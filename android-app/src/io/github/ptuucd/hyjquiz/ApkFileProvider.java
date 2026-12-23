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

/**
 * Minimal, dependency-free, strictly scoped ContentProvider for handing a freshly downloaded
 * update APK from internal cache to Android's system PackageInstaller on API 24+.
 */
public final class ApkFileProvider extends ContentProvider {

    public static final String AUTHORITY = "io.github.ptuucd.hyjquiz.apkprovider";
    private static final String UPDATE_DIR_NAME = "apk_updates";
    private static final String UPDATE_FILE_NAME = "HYJ-Quiz-update.apk";
    private static final String APK_MIME = "application/vnd.android.package-archive";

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

    private File resolveStrictApkFile(Uri uri) throws FileNotFoundException {
        Context ctx = getContext();
        if (ctx == null || uri == null) {
            throw new FileNotFoundException("Invalid provider context or URI");
        }
        String lastSegment = uri.getLastPathSegment();
        if (!UPDATE_FILE_NAME.equals(lastSegment)) {
            throw new FileNotFoundException("Disallowed file path");
        }
        File file = getUpdateApkFile(ctx);
        try {
            File dir = new File(ctx.getCacheDir(), UPDATE_DIR_NAME);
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
            throw new FileNotFoundException("Update APK not found");
        }
        return file;
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        return APK_MIME;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        try {
            File file = resolveStrictApkFile(uri);
            String[] cols = (projection != null && projection.length > 0)
                    ? projection
                    : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
            MatrixCursor cursor = new MatrixCursor(cols, 1);
            Object[] row = new Object[cols.length];
            for (int i = 0; i < cols.length; i++) {
                if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) {
                    row[i] = UPDATE_FILE_NAME;
                } else if (OpenableColumns.SIZE.equals(cols[i])) {
                    row[i] = file.length();
                } else {
                    row[i] = null;
                }
            }
            cursor.addRow(row);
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
        File file = resolveStrictApkFile(uri);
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
