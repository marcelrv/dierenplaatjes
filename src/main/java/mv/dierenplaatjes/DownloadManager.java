package mv.dierenplaatjes;

import android.util.Log;

import androidx.annotation.NonNull;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.GZIPInputStream;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.BufferedSink;
import okio.Okio;

public class DownloadManager {
    private static final String TAG = "Downloader";
    private static final long PROGRESS_STEP = 1024 * 1024; // report progress every MB

    private final OkHttpClient client = new OkHttpClient();

    /** Notifies the caller about download progress, completion or failure. Called on a background thread. */
    public interface DownloadCallback {
        void onSuccess(File downloadedFile);

        void onFailure(IOException e);

        /**
         * @param downloadedBytes bytes received so far
         * @param totalBytes      total size, or -1 when the server does not report it
         */
        void onProgress(long downloadedBytes, long totalBytes);
    }

    /**
     * Downloads to a temporary ".part" file and only renames it to {@code targetFile} once the
     * download is complete, so an interrupted download is never mistaken for a finished one.
     */
    public void downloadFile(String fileUrl, File targetFile, DownloadCallback callback) {
        Request request = new Request.Builder().url(fileUrl).build();
        File partFile = new File(targetFile.getPath() + SoundStore.PARTIAL_SUFFIX);

        client.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException e) {
                Log.e(TAG, "Download failed: " + e.getMessage());
                callback.onFailure(e);
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) {
                try (ResponseBody body = response.body()) {
                    if (!response.isSuccessful() || body == null) {
                        callback.onFailure(new IOException("Unexpected response " + response.code()));
                        return;
                    }
                    streamToFile(body.byteStream(), body.contentLength(), partFile, callback);
                    if (targetFile.exists() && !targetFile.delete()) {
                        throw new IOException("Could not replace " + targetFile);
                    }
                    if (!partFile.renameTo(targetFile)) {
                        throw new IOException("Could not rename " + partFile + " to " + targetFile);
                    }
                    Log.d(TAG, "File downloaded successfully: " + targetFile.getAbsolutePath());
                    callback.onSuccess(targetFile);
                } catch (IOException e) {
                    Log.e(TAG, "Error streaming file: " + e.getMessage());
                    //noinspection ResultOfMethodCallIgnored
                    partFile.delete();
                    callback.onFailure(e);
                }
            }
        });
    }

    private void streamToFile(InputStream inputStream, long totalBytes, File file, DownloadCallback callback) throws IOException {
        long downloaded = 0;
        long nextReport = 0;
        try (BufferedSink sink = Okio.buffer(Okio.sink(file))) {
            byte[] buffer = new byte[8192];
            int bytesRead;
            while ((bytesRead = inputStream.read(buffer)) != -1) {
                sink.write(buffer, 0, bytesRead);
                downloaded += bytesRead;
                if (downloaded >= nextReport) {
                    nextReport = downloaded + PROGRESS_STEP;
                    callback.onProgress(downloaded, totalBytes);
                }
            }
            sink.flush();
        }
        callback.onProgress(downloaded, totalBytes);
    }

    /**
     * Unpacks the sound archive into {@code destDir}.
     *
     * @return true when everything was unpacked
     */
    boolean unpackTgzFile(File tgzFile, File destDir) {
        try (FileInputStream fis = new FileInputStream(tgzFile);
             GZIPInputStream gzipInputStream = new GZIPInputStream(fis);
             TarArchiveInputStream tarInputStream = new TarArchiveInputStream(gzipInputStream)) {

            TarArchiveEntry entry;
            while ((entry = tarInputStream.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue; // all files are written flat into destDir
                }
                String name = entry.getName();
                String fileName = name.substring(name.lastIndexOf('/') + 1);
                if (fileName.isEmpty()) {
                    continue;
                }
                if (Character.isDigit(fileName.charAt(0))) {
                    fileName = DierenPlayer.SOUND_PREFIX + fileName.substring(2);
                }
                Log.d(TAG, "Extracting: " + fileName);

                File outputFile = new File(destDir, fileName);
                try (FileOutputStream fos = new FileOutputStream(outputFile)) {
                    byte[] buffer = new byte[8192];
                    int len;
                    while ((len = tarInputStream.read(buffer)) != -1) {
                        fos.write(buffer, 0, len);
                    }
                }
            }
            Log.d(TAG, "Unpacking complete!");
            return true;
        } catch (IOException | RuntimeException e) {
            Log.e(TAG, "Error unpacking .tgz file: " + e.getMessage(), e);
            return false;
        }
    }
}
