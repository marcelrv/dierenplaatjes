package mv.dierenplaatjes;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Lets the player pick any card to play without scanning it. Returns {@link #EXTRA_CARD}. */
public class CardPickerActivity extends AppCompatActivity {
    static final String EXTRA_CARD = "card";

    private final Bitmap[] thumbnails = new Bitmap[CardImages.CARD_COUNT + 1];
    private final ExecutorService loader = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private CardAdapter adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_card_picker);
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        }

        GridView grid = findViewById(R.id.cardGrid);
        adapter = new CardAdapter();
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((parent, view, position, id) -> {
            setResult(RESULT_OK, new Intent().putExtra(EXTRA_CARD, position + 1));
            finish();
        });
        loadThumbnails();
    }

    /** Loads the small pictures in the background, showing each batch as it comes in. */
    private void loadThumbnails() {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = 2; // 480 px wide pictures become 240 px, sharp in a 4-column grid
        loader.execute(() -> {
            for (int number = 1; number <= CardImages.CARD_COUNT; number++) {
                File file = CardImages.imageFor(this, number);
                Bitmap bitmap = file == null ? null : BitmapFactory.decodeFile(file.getPath(), options);
                int n = number;
                handler.post(() -> {
                    thumbnails[n] = bitmap;
                    if (n % 8 == 0 || n == CardImages.CARD_COUNT) {
                        adapter.notifyDataSetChanged();
                    }
                });
            }
        });
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    protected void onDestroy() {
        loader.shutdownNow();
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private class CardAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return CardImages.CARD_COUNT;
        }

        @Override
        public Object getItem(int position) {
            return position + 1;
        }

        @Override
        public long getItemId(int position) {
            return position + 1;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View view = convertView != null ? convertView
                    : LayoutInflater.from(parent.getContext()).inflate(R.layout.item_card, parent, false);
            int number = position + 1;
            ImageView image = view.findViewById(R.id.cardImage);
            TextView label = view.findViewById(R.id.cardNumber);
            Bitmap bitmap = thumbnails[number];
            // Without a picture (not made yet, or not available) the card's number stands in.
            image.setImageBitmap(bitmap);
            image.setVisibility(bitmap != null ? View.VISIBLE : View.INVISIBLE);
            label.setText(String.valueOf(number));
            label.setVisibility(bitmap != null ? View.GONE : View.VISIBLE);
            view.setContentDescription(getString(R.string.card_number, number));
            return view;
        }
    }
}
