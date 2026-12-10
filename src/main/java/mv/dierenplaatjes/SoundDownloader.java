package mv.dierenplaatjes;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import java.io.File;
import java.io.IOException;

/**
 * Downloads and unpacks the sound files once per process, independent of any screen, so
 * rotating or leaving the setup screen never starts a second download. A screen attaches a
 * {@link Listener} to follow progress. All listener calls happen on the main thread.
 */
final class SoundDownloader {
    private static final String TAG = "SoundDownloader";

    enum State {IDLE, DOWNLOADING, EXTRACTING, DONE, FAILED}

    interface Listener {
        void onStateChanged(SoundDownloader downloader);
    }

    private static SoundDownloader instance;

    static synchronized SoundDownloader get(Context context) {
        if (instance == null) {
            instance = new SoundDownloader(context.getApplicationContext());
        }
        return instance;
    }

    private final Context appContext;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private @Nullable Listener listener;

    private State state = State.IDLE;
    private long downloadedBytes;
    private long totalBytes = -1;
    private @StringRes int errorMessage;

    private SoundDownloader(Context appContext) {
        this.appContext = appContext;
    }

    State getState() {
        return state;
    }

    long getDownloadedBytes() {
        return downloadedBytes;
    }

    long getTotalBytes() {
        return totalBytes;
    }

    @StringRes
    int getErrorMessage() {
        return errorMessage;
    }

    /** Must be called on the main thread. Pass null to detach. */
    void setListener(@Nullable Listener listener) {
        this.listener = listener;
        if (listener != null) {
            listener.onStateChanged(this);
        }
    }

    /** Starts the download unless one is already running or finished. Must be called on the main thread. */
    void start() {
        if (state == State.DOWNLOADING || state == State.EXTRACTING) {
            return;
        }
        if (SoundStore.isReady(appContext)) {
            update(State.DONE, 0);
            return;
        }
        File dir = SoundStore.dir(appContext);
        if (dir == null) {
            update(State.FAILED, R.string.no_storage);
            return;
        }
        downloadedBytes = 0;
        totalBytes = -1;
        update(State.DOWNLOADING, 0);

        DownloadManager downloader = new DownloadManager();
        File archive = new File(dir, SoundStore.ARCHIVE_NAME);
        downloader.downloadFile(MainActivity.DOWNLOAD_URL, archive, new DownloadManager.DownloadCallback() {
            @Override
            public void onSuccess(File downloadedFile) {
                mainHandler.post(() -> update(State.EXTRACTING, 0));
                if (downloader.unpackTgzFile(downloadedFile, dir)) {
                    SoundStore.markReady(appContext);
                    mainHandler.post(() -> update(State.DONE, 0));
                } else {
                    // Remove the archive so a retry downloads a fresh copy.
                    SoundStore.reset(appContext);
                    mainHandler.post(() -> update(State.FAILED, R.string.extract_failed));
                }
            }

            @Override
            public void onProgress(long downloaded, long total) {
                mainHandler.post(() -> {
                    downloadedBytes = downloaded;
                    totalBytes = total;
                    notifyListener();
                });
            }

            @Override
            public void onFailure(IOException e) {
                Log.e(TAG, "Download failed", e);
                mainHandler.post(() -> update(State.FAILED, R.string.download_failed));
            }
        });
    }

    /** Forgets a finished download, e.g. after the sounds were removed for a fresh download. */
    void resetState() {
        if (state == State.DONE || state == State.FAILED) {
            state = State.IDLE;
        }
    }

    private void update(State newState, @StringRes int error) {
        state = newState;
        errorMessage = error;
        notifyListener();
    }

    private void notifyListener() {
        if (listener != null) {
            listener.onStateChanged(this);
        }
    }
}
