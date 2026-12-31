package tw.vic.elitemic;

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

/** Hands the comparison clips to the app the person picks in the share sheet, read only, and nothing else. */
public final class ClipProvider extends ContentProvider {
    static final String[] NAMES = {"1-Jabra-now.wav", "2-Jabra-before.wav", "3-phone.wav"};
    static File folder(Context context) { return new File(context.getCacheDir(), "soundcheck"); }
    static Uri uri(String name) { return Uri.parse("content://tw.vic.elitemic.clips/" + name); }
    private File file(Uri uri) throws FileNotFoundException {
        for (String name : NAMES) if (uri.getPathSegments().size() == 1 && name.equals(uri.getLastPathSegment())) {
            File file = new File(folder(getContext()), name);
            if (file.isFile()) return file;
        }
        throw new FileNotFoundException();
    }
    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) { return "audio/wav"; }
    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new SecurityException("read only");
        return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public Cursor query(Uri uri, String[] columns, String where, String[] args, String order) {
        MatrixCursor cursor = new MatrixCursor(new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        try { File file = file(uri); cursor.addRow(new Object[] {file.getName(), file.length()}); }
        catch (FileNotFoundException missing) { /* No row. */ }
        return cursor;
    }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String where, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String where, String[] args) { throw new UnsupportedOperationException(); }
}
