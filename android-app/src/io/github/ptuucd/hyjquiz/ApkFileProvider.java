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

    private static final String SHARE_DIR_NAME = "share_cards";
    private static final String SHARE_CARD_FILE_NAME = "HYJ-Study-Card.png";
    private static final String SCRATCHPAD_FILE_NAME = "HYJ-Scratchpad-Note.png";
    private static final String PNG_MIME = "image/png";

    private static final String BACKUP_DIR_NAME = "backups";
    private static final String BACKUP_FILE_NAME = "HYJ-Quiz-Backup.hyjbackup.json";
    private static final String JSON_MIME = "application/json";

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

    private File resolveStrictFile(Uri uri) throws FileNotFoundException {
        Context ctx = getContext();
        if (ctx == null || uri == null) {
            throw new FileNotFoundException("Invalid provider context or URI");
        }
        String lastSegment = uri.getLastPathSegment();
        final File dir;
        final File file;
        if (UPDATE_FILE_NAME.equals(lastSegment)) {
            dir = new File(ctx.getCacheDir(), UPDATE_DIR_NAME);
            file = getUpdateApkFile(ctx);
        } else if (SHARE_CARD_FILE_NAME.equals(lastSegment)) {
            dir = new File(ctx.getCacheDir(), SHARE_DIR_NAME);
            file = getShareCardFile(ctx);
        } else if (SCRATCHPAD_FILE_NAME.equals(lastSegment)) {
            dir = new File(ctx.getCacheDir(), SHARE_DIR_NAME);
            file = getScratchpadShareFile(ctx);
        } else if (BACKUP_FILE_NAME.equals(lastSegment)) {
            dir = new File(ctx.getCacheDir(), BACKUP_DIR_NAME);
            file = getBackupShareFile(ctx);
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
        String seg = uri != null ? uri.getLastPathSegment() : null;
        if (SHARE_CARD_FILE_NAME.equals(seg) || SCRATCHPAD_FILE_NAME.equals(seg)) {
            return PNG_MIME;
        }
        if (BACKUP_FILE_NAME.equals(seg)) {
            return JSON_MIME;
        }
        return APK_MIME;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        try {
            File file = resolveStrictFile(uri);
            String displayName = file.getName();
            String[] cols = (projection != null && projection.length > 0)
                    ? projection
                    : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
            MatrixCursor cursor = new MatrixCursor(cols, 1);
            Object[] row = new Object[cols.length];
            for (int i = 0; i < cols.length; i++) {
                if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) {
                    row[i] = displayName;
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
