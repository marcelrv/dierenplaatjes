package mv.dierenplaatjes;

import android.content.Context;
import android.util.AttributeSet;

import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatImageView;

/** An image view that always has the shape of a card, picture or not, so grid rows line up. */
public class CardRatioImageView extends AppCompatImageView {
    private static final float HEIGHT_PER_WIDTH = 58.8f / 39.0f;

    public CardRatioImageView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        setMeasuredDimension(width, Math.round(width * HEIGHT_PER_WIDTH));
    }
}
