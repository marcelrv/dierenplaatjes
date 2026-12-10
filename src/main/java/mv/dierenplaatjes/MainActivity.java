package mv.dierenplaatjes;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

/**
 * Start screen. Downloads the sound files on first use, then hands over to the scanner,
 * which is the app's main screen.
 */
public class MainActivity extends AppCompatActivity implements SoundDownloader.Listener {

    public static final String DOWNLOAD_URL = "https://up.shiz.me/f/ah-dierkaartjes.tar.gz";
    private static final long MB = 1024 * 1024;

    private TextView statusText;
    private TextView progressText;
    private ProgressBar progressBar;
    private Button btnRetry;
    private SoundDownloader downloader;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (SoundStore.isReady(this)) {
            openScanner();
            return;
        }

        setContentView(R.layout.activity_main);
        statusText = findViewById(R.id.statusText);
        progressText = findViewById(R.id.progressText);
        progressBar = findViewById(R.id.progressBar);
        btnRetry = findViewById(R.id.btnRetry);

        downloader = SoundDownloader.get(this);
        downloader.start();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (downloader != null) {
            downloader.setListener(this);
        }
    }

    @Override
    protected void onStop() {
        if (downloader != null) {
            downloader.setListener(null);
        }
        super.onStop();
    }

    public void retryDownload(View view) {
        downloader.start();
    }

    private void openScanner() {
        Intent intent = new Intent(this, BarcodeCaptureActivity.class);
        // Debug builds only: lets "adb shell am start ... --es debug_scan 76" simulate a scan.
        String debugScan = getIntent().getStringExtra(BarcodeCaptureActivity.EXTRA_DEBUG_SCAN);
        if (debugScan != null && BarcodeCaptureActivity.isDebuggable(this)) {
            intent.putExtra(BarcodeCaptureActivity.EXTRA_DEBUG_SCAN, debugScan);
        }
        startActivity(intent);
        finish();
    }

    @Override
    public void onStateChanged(SoundDownloader d) {
        statusText.setTextColor(getColor(R.color.text_dark));
        btnRetry.setVisibility(View.GONE);
        progressBar.setVisibility(View.VISIBLE);

        switch (d.getState()) {
            case IDLE:
            case DOWNLOADING:
                statusText.setText(R.string.downloading);
                showProgress(d.getDownloadedBytes(), d.getTotalBytes());
                break;
            case EXTRACTING:
                statusText.setText(R.string.extracting);
                progressBar.setIndeterminate(true);
                progressText.setText("");
                break;
            case DONE:
                openScanner();
                break;
            case FAILED:
                statusText.setText(d.getErrorMessage());
                statusText.setTextColor(getColor(R.color.error_red));
                progressBar.setVisibility(View.GONE);
                progressText.setText("");
                btnRetry.setVisibility(d.getErrorMessage() == R.string.no_storage ? View.GONE : View.VISIBLE);
                break;
        }
    }

    private void showProgress(long downloadedBytes, long totalBytes) {
        if (totalBytes > 0) {
            int percent = (int) (downloadedBytes * 100 / totalBytes);
            progressBar.setIndeterminate(false);
            progressBar.setProgress(percent);
            progressText.setText(getString(R.string.download_progress,
                    percent, downloadedBytes / MB, totalBytes / MB));
        } else {
            progressBar.setIndeterminate(true);
            progressText.setText(downloadedBytes > 0
                    ? getString(R.string.download_progress_unknown, downloadedBytes / MB) : "");
        }
    }
}
