package mv.dierenplaatjes;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Card pictures, made on the device itself: the published card overview PDF is downloaded and
 * each card is rendered from it into its own image. No card artwork is shipped with the app;
 * the app only knows where on the PDF page every card sits.
 * <p>
 * Everything here is optional: when the PDF cannot be downloaded or has changed, the app simply
 * shows the card number instead of the picture.
 */
final class CardImages {
    private static final String TAG = "CardImages";

    static final String PDF_URL = "https://static.ah.nl/binaries/ah/content/assets/ah-nl/core/campagnes/2024/dierenkaarten/dierenkaartjes-2024.pdf";
    /** The card positions below are only valid for this exact file. */
    private static final String PDF_SHA256 = "5fc19d1d09e126f420e716962257e2ab6ccc8d0dcb4c42359ff785e5e48eb6f2";

    static final int CARD_COUNT = 96;
    private static final String DIR = "cards";
    /** Named after the picture width, so a change of width makes the pictures again. */
    private static final String READY_MARKER = "cards-800.ready";
    /** Big enough for a card filling a phone screen; the photos in the PDF are about 590 px wide. */
    private static final int IMAGE_WIDTH_PX = 800;

    // Layout of the single PDF page, in PDF points measured from the top left of its MediaBox.
    // PdfRenderer draws the CropBox, which starts this far in from the MediaBox's top left.
    private static final float CROP_LEFT = 20.07f;
    private static final float CROP_TOP = 20.95f;
    // The 96 cards are in 8 groups of 12; each group is 4 columns by 3 rows, numbered row by row.
    private static final float CARD_WIDTH = 39.0f;
    private static final float CARD_HEIGHT = 58.8f;
    /** Trimmed off every edge so no poster background shows next to the card's white border. */
    private static final float INSET = 0.5f;
    private static final float[] GROUP_LEFT = {84.0f, 323.3f, 558.8f, 84.0f, 323.3f, 558.8f, 84.0f, 323.3f};
    private static final float[] GROUP_TOP = {98.5f, 98.5f, 98.5f, 353.3f, 353.3f, 353.3f, 608.1f, 608.1f};
    private static final float[] COLUMN_OFFSET = {0f, 47.1f, 94.2f, 141.3f};
    private static final float[] ROW_OFFSET = {0f, 68.2f, 133.7f};

    private static final ExecutorService executor = Executors.newSingleThreadExecutor();
    private static boolean running;

    private CardImages() {
    }

    /** The picture for a card, or null when it is not (yet) available. */
    static @Nullable File imageFor(Context context, int cardNumber) {
        File dir = dir(context);
        if (dir == null || cardNumber < 1 || cardNumber > CARD_COUNT) {
            return null;
        }
        File file = new File(dir, String.format(java.util.Locale.ROOT, "card%02d.jpg", cardNumber));
        return file.exists() ? file : null;
    }

    /** Makes the card pictures in the background, once. Safe to call on every start. */
    static synchronized void ensureAsync(Context context) {
        File dir = dir(context);
        if (running || dir == null || new File(dir, READY_MARKER).exists()) {
            return;
        }
        running = true;
        Context appContext = context.getApplicationContext();
        executor.execute(() -> {
            try {
                extract(appContext);
            } catch (Exception e) {
                Log.w(TAG, "Card pictures not available: " + e.getMessage(), e);
            } finally {
                synchronized (CardImages.class) {
                    running = false;
                }
            }
        });
    }

    private static @Nullable File dir(Context context) {
        File base = SoundStore.dir(context);
        if (base == null) {
            return null;
        }
        File dir = new File(base, DIR);
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        return dir;
    }

    private static void extract(Context context) throws IOException {
        File dir = dir(context);
        if (dir == null) {
            return;
        }
        File pdf = new File(context.getCacheDir(), "cards.pdf");
        try {
            download(pdf);
            String sha = sha256(pdf);
            if (!PDF_SHA256.equals(sha)) {
                throw new IOException("Card PDF has changed (sha256 " + sha + "), card positions no longer match");
            }
            long start = System.currentTimeMillis();
            renderCards(pdf, dir);
            //noinspection ResultOfMethodCallIgnored
            new File(dir, READY_MARKER).createNewFile();
            Log.i(TAG, "Made " + CARD_COUNT + " card pictures in " + (System.currentTimeMillis() - start) + " ms");
        } finally {
            //noinspection ResultOfMethodCallIgnored
            pdf.delete(); // only the card pictures are kept
        }
    }

    private static void download(File target) throws IOException {
        OkHttpClient client = new OkHttpClient();
        Request request = new Request.Builder().url(PDF_URL).build();
        try (Response response = client.newCall(request).execute()) {
            ResponseBody body = response.body();
            if (!response.isSuccessful() || body == null) {
                throw new IOException("Card PDF download failed: HTTP " + response.code());
            }
            try (InputStream in = body.byteStream(); OutputStream out = new FileOutputStream(target)) {
                byte[] buffer = new byte[8192];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    out.write(buffer, 0, n);
                }
            }
        }
    }

    private static void renderCards(File pdf, File dir) throws IOException {
        float scale = IMAGE_WIDTH_PX / (CARD_WIDTH - 2 * INSET);
        int heightPx = Math.round((CARD_HEIGHT - 2 * INSET) * scale);
        try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer renderer = new PdfRenderer(fd)) {
            PdfRenderer.Page page = renderer.openPage(0);
            try {
                Bitmap bitmap = Bitmap.createBitmap(IMAGE_WIDTH_PX, heightPx, Bitmap.Config.ARGB_8888);
                for (int card = 1; card <= CARD_COUNT; card++) {
                    int index = card - 1;
                    int group = index / 12;
                    int inGroup = index % 12;
                    float left = GROUP_LEFT[group] + COLUMN_OFFSET[inGroup % 4] - CROP_LEFT + INSET;
                    float top = GROUP_TOP[group] + ROW_OFFSET[inGroup / 4] - CROP_TOP + INSET;

                    // PdfRenderer maps page points to pixels at 72 dpi; shift the card to the origin and enlarge it.
                    Matrix matrix = new Matrix();
                    matrix.postTranslate(-left, -top);
                    matrix.postScale(scale, scale);
                    bitmap.eraseColor(Color.WHITE);
                    page.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);

                    File out = new File(dir, String.format(java.util.Locale.ROOT, "card%02d.jpg", card));
                    File tmp = new File(dir, out.getName() + ".tmp");
                    try (OutputStream os = new FileOutputStream(tmp)) {
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 90, os);
                    }
                    if (!tmp.renameTo(out)) {
                        throw new IOException("Could not write " + out);
                    }
                }
                bitmap.recycle();
            } finally {
                page.close();
            }
        }
    }

    private static String sha256(File file) throws IOException {
        try (InputStream in = new java.io.FileInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) != -1) {
                digest.update(buffer, 0, n);
            }
            StringBuilder hex = new StringBuilder();
            for (byte b : digest.digest()) {
                hex.append(String.format(java.util.Locale.ROOT, "%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }
}
