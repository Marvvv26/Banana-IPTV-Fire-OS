package uk.banana.iptv;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Hands the downloaded update (and only that one file) to Android's package
 * installer. Not exported: the installer gets temporary read access per request.
 */
public class UpdateProvider extends ContentProvider {
    static final String AUTHORITY_SUFFIX = ".update";
    static final String NAME = "BananaIPTV-update.apk";

    static File file(android.content.Context c) { return new File(new File(c.getCacheDir(), "update"), NAME); }

    static Uri uri(android.content.Context c) {
        return Uri.parse("content://" + c.getPackageName() + AUTHORITY_SUFFIX + "/" + NAME);
    }

    @Override public boolean onCreate() { return true; }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!NAME.equals(uri.getLastPathSegment()) || !"r".equals(mode)) throw new FileNotFoundException();
        File f = file(getContext());
        if (!f.isFile()) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public String getType(Uri uri) { return "application/vnd.android.package-archive"; }

    @Override public Cursor query(Uri uri, String[] proj, String sel, String[] args, String order) {
        File f = file(getContext());
        MatrixCursor c = new MatrixCursor(new String[] { OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE });
        c.addRow(new Object[] { NAME, f.length() });
        return c;
    }

    @Override public Uri insert(Uri uri, ContentValues v) { return null; }
    @Override public int delete(Uri uri, String s, String[] a) { return 0; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
}
