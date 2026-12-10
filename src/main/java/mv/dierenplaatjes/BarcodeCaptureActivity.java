package mv.dierenplaatjes;

import android.Manifest;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.util.Log;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.RadioGroup;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.ContextCompat;

import com.google.zxing.DecodeHintType;
import com.google.zxing.ResultPoint;
import com.journeyapps.barcodescanner.BarcodeCallback;
import com.journeyapps.barcodescanner.BarcodeResult;
import com.journeyapps.barcodescanner.DecoratedBarcodeView;
import com.journeyapps.barcodescanner.DefaultDecoderFactory;
import com.journeyapps.barcodescanner.Size;
import com.mikepenz.aboutlibraries.LibsBuilder;

import java.io.File;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.regex.Pattern;

/**
 * The app's main screen: a full-screen camera that plays the sounds for every card it sees.
 */
public class BarcodeCaptureActivity extends AppCompatActivity implements DierenPlayer.PlaybackListener {
    private static final String TAG = "BarcodeCapture";
    private static final String PREFS = "settings";
    private static final String PREF_PLAY_MODE = "play_mode";
    static final String EXTRA_DEBUG_SCAN = "debug_scan";
    private static final String GITHUB_URL = "https://github.com/marcelrv/dierenplaatjes";

    /** Card barcodes decode to a plain card number. */
    private static final Pattern CARD_NUMBER = Pattern.compile("\\d{1,4}");
    /** A barcode seen again within this time is treated as the same card still being in view. */
    private static final long STILL_IN_VIEW_MS = 1500;
    private static final long OVERLAY_LINGER_MS = 1500;
    private static final long NOT_A_CARD_SHOW_MS = 2000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable hideOverlay = this::hideOverlay;

    private DecoratedBarcodeView barcodeView;
    private DierenPlayer dierenPlayer;
    private View overlay;
    private TextView overlayIcon;
    private ImageView overlayCard;
    private TextView scanHint;
    private CardParade cardParade;
    private TextView overlayText;
    private @Nullable ObjectAnimator pulse;
    private @Nullable AlertDialog permissionDialog;

    private final Random random = new Random();
    private PlayType playType = PlayType.ALL;
    private @Nullable String lastText;
    private long lastSeenAt;

    private final ActivityResultLauncher<String> cameraPermission =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (!granted) {
                    showPermissionDialog();
                }
                // When granted, onResume (which runs after this result) starts the camera.
            });

    private final ActivityResultLauncher<Intent> pickCard =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                Intent data = result.getData();
                if (result.getResultCode() == RESULT_OK && data != null) {
                    playCard(data.getIntExtra(CardPickerActivity.EXTRA_CARD, 1));
                }
            });

    private final BarcodeCallback callback = new BarcodeCallback() {
        @Override
        public void barcodeResult(BarcodeResult result) {
            onBarcode(result.getText());
        }

        @Override
        public void possibleResultPoints(List<ResultPoint> resultPoints) {
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.capture_appcompat);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);

        overlay = findViewById(R.id.scanOverlay);
        overlayIcon = findViewById(R.id.overlayIcon);
        overlayCard = findViewById(R.id.overlayCard);
        overlayCard.setClipToOutline(true);
        overlayText = findViewById(R.id.overlayText);
        keepOverlayInFreeSpace();

        dierenPlayer = new DierenPlayer(getApplicationContext());
        dierenPlayer.setPlaybackListener(this);

        barcodeView = findViewById(R.id.zxing_barcode_scanner);
        barcodeView.initializeFromIntent(getIntent());
        setUpCardScanning();
        barcodeView.setStatusText(getString(R.string.scan_hint));
        scanHint = barcodeView.getStatusView();
        cardParade = findViewById(R.id.cardParade);
        int pad = Math.round(24 * getResources().getDisplayMetrics().density);
        // Room below the hint for the play-without-cards buttons.
        scanHint.setPadding(pad, 0, pad, pad + Math.round(76 * getResources().getDisplayMetrics().density));
        scanHint.setGravity(android.view.Gravity.CENTER);
        scanHint.setTextSize(16);
        barcodeView.decodeContinuous(callback);

        setUpModeChoice();
        findViewById(R.id.playRandom).setOnClickListener(v -> playRandomCard());
        findViewById(R.id.playPick).setOnClickListener(v ->
                pickCard.launch(new Intent(this, CardPickerActivity.class)));
        CardImages.ensureAsync(this); // card pictures are made in the background, once

        if (!hasCameraPermission()) {
            cameraPermission.launch(Manifest.permission.CAMERA);
        }

        String debugScan = getIntent().getStringExtra(EXTRA_DEBUG_SCAN);
        if (debugScan != null && isDebuggable(this)) {
            handler.postDelayed(() -> onBarcode(debugScan), 500);
        }
    }

    /**
     * The barcode is a long, low strip along one edge of the card, so the scan frame has
     * that shape too: holding the card sideways puts the stripes straight into it.
     */
    private void setUpCardScanning() {
        Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
        // Checks more lines of each picture and also tries it turned a quarter, so a card
        // that is held at an angle or the other way round is still read.
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        barcodeView.setDecoderFactory(new DefaultDecoderFactory(null, hints, null, 0));

        int screenWidth = getResources().getDisplayMetrics().widthPixels;
        int frameWidth = Math.round(screenWidth * 0.86f);
        int frameHeight = Math.round(frameWidth * 0.34f);
        barcodeView.getBarcodeView().setFramingRectSize(new Size(frameWidth, frameHeight));
    }

    static boolean isDebuggable(android.content.Context context) {
        return (context.getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0;
    }

    private void setUpModeChoice() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        try {
            playType = PlayType.valueOf(prefs.getString(PREF_PLAY_MODE, PlayType.ALL.name()));
        } catch (IllegalArgumentException e) {
            playType = PlayType.ALL;
        }
        RadioGroup modeGroup = findViewById(R.id.modeGroup);
        modeGroup.check(playType == PlayType.ANIMAL_ONLY ? R.id.mode_animal
                : playType == PlayType.QUESTION_ONLY ? R.id.mode_question
                : R.id.mode_all);
        modeGroup.setOnCheckedChangeListener((group, checkedId) -> {
            if (checkedId == R.id.mode_animal) {
                playType = PlayType.ANIMAL_ONLY;
            } else if (checkedId == R.id.mode_question) {
                playType = PlayType.QUESTION_ONLY;
            } else {
                playType = PlayType.ALL;
            }
            prefs.edit().putString(PREF_PLAY_MODE, playType.name()).apply();
        });
    }

    private void onBarcode(@Nullable String text) {
        if (text == null) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        boolean sameAsLast = text.equals(lastText);
        boolean stillInView = sameAsLast && now - lastSeenAt < STILL_IN_VIEW_MS;
        lastText = text;
        lastSeenAt = now;
        if (sameAsLast && (stillInView || dierenPlayer.isPlaying())) {
            // The same card is still in front of the camera: don't restart it.
            return;
        }

        if (!CARD_NUMBER.matcher(text).matches()) {
            Log.d(TAG, "Ignoring barcode that is not a card: " + text);
            showNotACard();
            return;
        }
        playCard(Integer.parseInt(text));
    }

    private void playCard(int cardId) {
        cardParade.cancelSpin(); // a real scan wins over a random pick still spinning
        vibrate();
        showPlaying(cardId);
        dierenPlayer.play(cardId, playType);
    }

    /** Spins the card row and plays whichever card it stops on. */
    private void playRandomCard() {
        if (cardParade.isSpinning()) {
            return;
        }
        // Clear away a card that is still showing, so the spin is visible.
        dierenPlayer.stopPlaying();
        stopPulse();
        handler.removeCallbacks(hideOverlay);
        overlay.animate().cancel();
        overlay.setVisibility(View.GONE);
        scanHint.animate().cancel();
        scanHint.animate().alpha(0f).setDuration(150).start();
        cardParade.animate().cancel();
        cardParade.setAlpha(1f);
        cardParade.spin(() -> playCard(1 + random.nextInt(CardImages.CARD_COUNT)));
    }

    @Override
    public void onPlaybackFinished() {
        stopPulse();
        handler.removeCallbacks(hideOverlay);
        handler.postDelayed(hideOverlay, OVERLAY_LINGER_MS);
    }

    /** Keeps the card overlay between the top bar and the play buttons. */
    private void keepOverlayInFreeSpace() {
        View area = findViewById(R.id.overlayArea);
        View topBar = findViewById(R.id.topBar);
        View buttons = findViewById(R.id.playButtons);
        View.OnLayoutChangeListener update = (v, l, t, r, b, ol, ot, or, ob) -> {
            android.widget.FrameLayout.LayoutParams lp =
                    (android.widget.FrameLayout.LayoutParams) area.getLayoutParams();
            if (lp.topMargin != topBar.getHeight() || lp.bottomMargin != buttons.getHeight()) {
                lp.topMargin = topBar.getHeight();
                lp.bottomMargin = buttons.getHeight();
                area.setLayoutParams(lp);
            }
        };
        topBar.addOnLayoutChangeListener(update);
        buttons.addOnLayoutChangeListener(update);
    }

    /** Makes the card picture as big as fits in the free space, keeping the card's shape. */
    private void sizeCardToScreen() {
        View area = findViewById(R.id.overlayArea);
        float density = getResources().getDisplayMetrics().density;
        overlayIcon.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int availableWidth = area.getWidth() - overlay.getPaddingStart() - overlay.getPaddingEnd()
                - Math.round(24 * density);
        int availableHeight = area.getHeight() - overlay.getPaddingTop() - overlay.getPaddingBottom()
                - overlayIcon.getMeasuredHeight() - Math.round(16 * density);
        if (availableWidth <= 0 || availableHeight <= 0) {
            return; // not laid out yet: keep the size from the layout
        }
        float heightPerWidth = 58.8f / 39.0f;
        int height = Math.min(availableHeight, Math.round(availableWidth * heightPerWidth));
        int width = Math.round(height / heightPerWidth);
        android.view.ViewGroup.LayoutParams lp = overlayCard.getLayoutParams();
        if (lp.width != width || lp.height != height) {
            lp.width = width;
            lp.height = height;
            overlayCard.setLayoutParams(lp);
        }
    }

    private void showPlaying(int cardId) {
        overlayIcon.setText("🔊");
        File picture = CardImages.imageFor(this, cardId);
        if (picture != null) {
            // The card picture already shows the number and name.
            overlayIcon.setTextSize(30);
            sizeCardToScreen();
            overlayCard.setVisibility(View.VISIBLE);
            flipInCard(BitmapFactory.decodeFile(picture.getPath()));
            overlayText.setVisibility(View.GONE);
        } else {
            overlayCard.setVisibility(View.GONE);
            overlayText.setVisibility(View.VISIBLE);
            overlayIcon.setTextSize(56);
        }
        overlayText.setText(getString(R.string.card_number, cardId));
        overlayText.setTextColor(getColor(R.color.text_dark));
        overlayText.setTextSize(34);
        showOverlay();
        startPulse();
    }

    /**
     * Shows the back of the card first (like the side the child just scanned), then turns it
     * over to reveal the front.
     */
    private void flipInCard(android.graphics.Bitmap front) {
        overlayCard.animate().cancel();
        overlayCard.setCameraDistance(8000 * getResources().getDisplayMetrics().density);
        overlayCard.setImageResource(R.drawable.card_back);
        overlayCard.setRotationY(0f);
        overlayCard.animate()
                .setStartDelay(250)
                .rotationY(90f)
                .setDuration(180)
                .setInterpolator(new android.view.animation.AccelerateInterpolator())
                .withEndAction(() -> {
                    overlayCard.setImageBitmap(front);
                    overlayCard.setRotationY(-90f);
                    overlayCard.animate()
                            .setStartDelay(0)
                            .rotationY(0f)
                            .setDuration(260)
                            .setInterpolator(new android.view.animation.OvershootInterpolator(1.2f))
                            .withEndAction(null)
                            .start();
                })
                .start();
    }

    private void showNotACard() {
        dierenPlayer.stopPlaying();
        stopPulse();
        overlayIcon.setText("🤔");
        overlayIcon.setTextSize(56);
        overlayCard.animate().cancel();
        overlayCard.setRotationY(0f);
        overlayCard.setVisibility(View.GONE);
        overlayText.setVisibility(View.VISIBLE);
        overlayText.setText(R.string.not_a_card);
        overlayText.setTextColor(getColor(R.color.error_red));
        overlayText.setTextSize(24);
        showOverlay();
        handler.postDelayed(hideOverlay, NOT_A_CARD_SHOW_MS);
    }

    private void showOverlay() {
        handler.removeCallbacks(hideOverlay);
        overlay.animate().cancel();
        overlay.setAlpha(1f);
        overlay.setVisibility(View.VISIBLE);
        overlay.setScaleX(0.85f);
        overlay.setScaleY(0.85f);
        overlay.animate().scaleX(1f).scaleY(1f).setDuration(150).start();
        // The scan hint is not needed while a card is shown; it returns when the card goes away.
        scanHint.animate().cancel();
        scanHint.animate().alpha(0f).setDuration(150).start();
        cardParade.animate().cancel();
        cardParade.animate().alpha(0f).setDuration(150)
                .withEndAction(() -> cardParade.setRunning(false)).start();
    }

    private void hideOverlay() {
        overlay.animate().alpha(0f).setDuration(300)
                .withEndAction(() -> overlay.setVisibility(View.GONE)).start();
        scanHint.animate().cancel();
        scanHint.animate().alpha(1f).setDuration(300).start();
        cardParade.animate().cancel();
        cardParade.setRunning(true);
        cardParade.animate().alpha(1f).setDuration(300).withEndAction(null).start();
    }

    private void startPulse() {
        stopPulse();
        pulse = ObjectAnimator.ofPropertyValuesHolder(overlayIcon,
                PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.2f),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.2f));
        pulse.setDuration(450);
        pulse.setRepeatCount(ValueAnimator.INFINITE);
        pulse.setRepeatMode(ValueAnimator.REVERSE);
        pulse.start();
    }

    private void stopPulse() {
        if (pulse != null) {
            pulse.cancel();
            pulse = null;
        }
        overlayIcon.setScaleX(1f);
        overlayIcon.setScaleY(1f);
    }

    private void vibrate() {
        Vibrator vibrator = ContextCompat.getSystemService(this, Vibrator.class);
        if (vibrator == null || !vibrator.hasVibrator()) {
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE));
        } else {
            vibrator.vibrate(60);
        }
    }

    private boolean hasCameraPermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    private void showPermissionDialog() {
        if (permissionDialog != null && permissionDialog.isShowing()) {
            return;
        }
        permissionDialog = new AlertDialog.Builder(this)
                .setMessage(R.string.camera_permission_needed)
                .setCancelable(false)
                .setPositiveButton(R.string.open_settings, (d, w) -> startActivity(
                        new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", getPackageName(), null))))
                .setNegativeButton(R.string.close, (d, w) -> finish())
                .show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (hasCameraPermission()) {
            if (permissionDialog != null) {
                permissionDialog.dismiss();
                permissionDialog = null;
            }
            barcodeView.resume();
        }
        if (overlay.getVisibility() != View.VISIBLE) {
            cardParade.setRunning(true);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        barcodeView.pause();
        dierenPlayer.stopPlaying();
        stopPulse();
        handler.removeCallbacks(hideOverlay);
        overlay.setVisibility(View.GONE);
        scanHint.animate().cancel();
        scanHint.setAlpha(1f);
        cardParade.animate().cancel();
        cardParade.setAlpha(1f);
        cardParade.cancelSpin();
        cardParade.setRunning(false);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        dierenPlayer.setPlaybackListener(null);
        dierenPlayer.stopPlaying();
        super.onDestroy();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.scanner_menu, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.menu_about) {
            showAboutDialog();
            return true;
        } else if (id == R.id.menu_libraries) {
            new LibsBuilder().start(this);
            return true;
        } else if (id == R.id.menu_redownload) {
            confirmRedownload();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void confirmRedownload() {
        new AlertDialog.Builder(this)
                .setMessage(R.string.redownload_confirm)
                .setPositiveButton(R.string.yes, (d, w) -> {
                    dierenPlayer.stopPlaying();
                    SoundStore.reset(this);
                    SoundDownloader.get(this).resetState();
                    startActivity(new Intent(this, MainActivity.class));
                    finish();
                })
                .setNegativeButton(R.string.no, null)
                .show();
    }

    private void showAboutDialog() {
        View aboutView = LayoutInflater.from(this).inflate(R.layout.about_dialog, null);
        TextView versionTextView = aboutView.findViewById(R.id.about_version);
        try {
            String versionName = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            versionTextView.setText(getString(R.string.version, versionName));
        } catch (PackageManager.NameNotFoundException e) {
            versionTextView.setVisibility(View.GONE);
        }
        aboutView.findViewById(R.id.about_github).setOnClickListener(v ->
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(GITHUB_URL))));

        new AlertDialog.Builder(this)
                .setView(aboutView)
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        return barcodeView.onKeyDown(keyCode, event) || super.onKeyDown(keyCode, event);
    }
}
