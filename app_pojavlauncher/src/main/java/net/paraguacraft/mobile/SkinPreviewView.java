package net.paraguacraft.mobile;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.View;

/** Dibuja un jugador 2.5D crisp (nearest-neighbor) a partir de un PNG 64×64, 64×32 o HD (classic/slim). */
public class SkinPreviewView extends View {
    private Bitmap mSkin;
    private boolean mBack;
    private boolean mSlim;
    private Boolean mSlimOverride;
    // Nearest-neighbor paint for crisp Minecraft pixel art (no blur).
    private final Paint mPaint = new Paint();
    private final Rect mSrc = new Rect();
    private final Rect mDst = new Rect();

    public SkinPreviewView(Context context) {
        super(context);
        mPaint.setFilterBitmap(false);
    }

    public SkinPreviewView(Context context, AttributeSet attrs) {
        super(context, attrs);
        mPaint.setFilterBitmap(false);
    }

    public void setSkin(Bitmap skin) {
        mSkin = skin;
        if (skin != null && skin.getWidth() >= 64 && skin.getHeight() >= skin.getWidth()) {
            int px = Math.min(skin.getWidth() - 1, Math.round(54f * (skin.getWidth() / 64f)));
            int py = Math.min(skin.getHeight() - 1, Math.round(20f * (skin.getHeight() / 64f)));
            mSlim = (skin.getPixel(px, py) >>> 24) == 0;
        } else {
            mSlim = false;
        }
        invalidate();
    }

    public void setSlimOverride(Boolean slim) {
        mSlimOverride = slim;
        invalidate();
    }

    public boolean isSlim() {
        return mSlimOverride != null ? mSlimOverride : mSlim;
    }

    public void setShowBack(boolean back) {
        mBack = back;
        invalidate();
    }

    public boolean isShowingBack() { return mBack; }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        if (w <= 0) w = (int) (140 * getResources().getDisplayMetrics().density);
        setMeasuredDimension(w, (int) (w * 2.15f));
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        if (mSkin == null || mSkin.isRecycled()) return;
        int sw = mSkin.getWidth();
        int sh = mSkin.getHeight();
        boolean legacy32 = sh <= sw / 2;
        float unit = Math.min(getWidth() / 16f, getHeight() / 34f);
        float x = (getWidth() - 8 * unit) / 2f;
        float y = unit;
        int armW = (!legacy32 && isSlim()) ? 3 : 4;
        if (!mBack) {
            blit(c, 8, 8, 8, 8, x, y, 8 * unit, 8 * unit, sw, sh, legacy32);
            blit(c, 40, 8, 8, 8, x, y, 8 * unit, 8 * unit, sw, sh, legacy32);
            y += 8 * unit;
            blit(c, 44, 20, armW, 12, x - armW * unit, y, armW * unit, 12 * unit, sw, sh, legacy32);
            blit(c, 20, 20, 8, 12, x, y, 8 * unit, 12 * unit, sw, sh, legacy32);
            if (!legacy32) blit(c, 36, 52, armW, 12, x + 8 * unit, y, armW * unit, 12 * unit, sw, sh, false);
            else blit(c, 44, 20, armW, 12, x + 8 * unit, y, armW * unit, 12 * unit, sw, sh, true);
            y += 12 * unit;
            blit(c, 4, 20, 4, 12, x, y, 4 * unit, 12 * unit, sw, sh, legacy32);
            if (!legacy32) blit(c, 20, 52, 4, 12, x + 4 * unit, y, 4 * unit, 12 * unit, sw, sh, false);
            else blit(c, 4, 20, 4, 12, x + 4 * unit, y, 4 * unit, 12 * unit, sw, sh, true);
        } else {
            blit(c, 24, 8, 8, 8, x, y, 8 * unit, 8 * unit, sw, sh, legacy32);
            blit(c, 56, 8, 8, 8, x, y, 8 * unit, 8 * unit, sw, sh, legacy32);
            y += 8 * unit;
            blit(c, 52, 20, armW, 12, x - armW * unit, y, armW * unit, 12 * unit, sw, sh, legacy32);
            blit(c, 32, 20, 8, 12, x, y, 8 * unit, 12 * unit, sw, sh, legacy32);
            if (!legacy32) blit(c, 44, 52, armW, 12, x + 8 * unit, y, armW * unit, 12 * unit, sw, sh, false);
            else blit(c, 52, 20, armW, 12, x + 8 * unit, y, armW * unit, 12 * unit, sw, sh, true);
            y += 12 * unit;
            blit(c, 12, 20, 4, 12, x, y, 4 * unit, 12 * unit, sw, sh, legacy32);
            if (!legacy32) blit(c, 28, 52, 4, 12, x + 4 * unit, y, 4 * unit, 12 * unit, sw, sh, false);
            else blit(c, 12, 20, 4, 12, x + 4 * unit, y, 4 * unit, 12 * unit, sw, sh, true);
        }
    }

    private void blit(Canvas c, int sx, int sy, int sw, int sh, float dx, float dy, float dw, float dh,
                      int texW, int texH, boolean legacy32) {
        float scaleX = texW / 64f;
        float scaleY = legacy32 ? (texH / 32f) : (texH / 64f);
        mSrc.set(Math.round(sx * scaleX), Math.round(sy * scaleY),
                Math.round((sx + sw) * scaleX), Math.round((sy + sh) * scaleY));
        mDst.set(Math.round(dx), Math.round(dy), Math.round(dx + dw), Math.round(dy + dh));
        c.drawBitmap(mSkin, mSrc, mDst, mPaint);
    }
}
