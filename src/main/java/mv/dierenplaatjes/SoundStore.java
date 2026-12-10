package mv.dierenplaatjes;

import android.content.Context;
import android.util.Log;

import androidx.annotation.Nullable;

import java.io.File;
import java.io.IOException;

/**
 * Keeps track of where the downloaded sound files live and whether they are ready to use.
 */
public final class SoundStore {
    private static final String TAG = "SoundStore";

    static final String ARCHIVE_NAME = "downloaded_file.tgz";
    static final String PARTIAL_SUFFIX = ".part";
    /** Written only after the archive was downloaded and unpacked completely. */
    private static final String READY_MARKER = "sounds.ready";
    /** A file from the archive that is always needed; used to recognise installs from before the marker existed. */
    private static final String KNOWN_SOUND = "Z_B.wav";

    private SoundStore() {
    }

    static @Nullable File dir(Context context) {
        return context.getExternalFilesDir(null);
    }

    static boolean isReady(Context context) {
        File dir = dir(context);
        if (dir == null) {
            return false;
        }
        if (new File(dir, READY_MARKER).exists()) {
            return true;
        }
        // Installs from older app versions have the archive and the unpacked files, but no marker.
        if (new File(dir, ARCHIVE_NAME).exists() && new File(dir, KNOWN_SOUND).exists()) {
            markReady(context);
            return true;
        }
        return false;
    }

    static void markReady(Context context) {
        File dir = dir(context);
        if (dir == null) {
            return;
        }
        try {
            //noinspection ResultOfMethodCallIgnored
            new File(dir, READY_MARKER).createNewFile();
        } catch (IOException e) {
            Log.e(TAG, "Could not write ready marker", e);
        }
    }

    /** Removes the downloaded archive and the ready marker so the next start downloads everything again. */
    static void reset(Context context) {
        File dir = dir(context);
        if (dir == null) {
            return;
        }
        //noinspection ResultOfMethodCallIgnored
        new File(dir, READY_MARKER).delete();
        //noinspection ResultOfMethodCallIgnored
        new File(dir, ARCHIVE_NAME).delete();
        //noinspection ResultOfMethodCallIgnored
        new File(dir, ARCHIVE_NAME + PARTIAL_SUFFIX).delete();
    }
}
