package com.tgg.volumecontroller;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.util.AttributeSet;
import android.view.View;

/**
 * Full-bleed themed ambient aurora canvas sitting behind MainActivity's ScrollView.
 * Also maintains a matching StackBlur'd bitmap sampled by GlassCardView instances so
 * every card refracts the real blurred colors sitting behind it as the user scrolls.
 */
public class GlassBackdropView extends View {
  private GlassTheme theme = GlassTheme.byId(GlassTheme.ID_CRYSTAL);
  private int frostPercent = GlassPreferences.DEFAULT_FROST_PERCENT;
  private Bitmap crispBitmap;
  private Bitmap blurredBitmap;
  private int cachedW;
  private int cachedH;
  private String cachedThemeId;
  private int cachedFrost = -1;

  public GlassBackdropView(Context context) {
    super(context);
  }

  public GlassBackdropView(Context context, AttributeSet attrs) {
    super(context, attrs);
  }

  public GlassBackdropView(Context context, AttributeSet attrs, int defStyleAttr) {
    super(context, attrs, defStyleAttr);
  }

  void applyTheme(GlassTheme newTheme, int newFrostPercent) {
    if (newTheme == null) {
      return;
    }
    boolean changed = cachedThemeId == null
        || !cachedThemeId.equals(newTheme.id)
        || cachedFrost != newFrostPercent;
    this.theme = newTheme;
    this.frostPercent = Math.max(0, Math.min(100, newFrostPercent));
    if (changed) {
      invalidateCaches();
      if (getWidth() > 0 && getHeight() > 0) {
        ensureBitmaps(getWidth(), getHeight());
      }
      invalidate();
    }
  }

  Bitmap getBlurredBitmap() {
    if (getWidth() > 0 && getHeight() > 0) {
      ensureBitmaps(getWidth(), getHeight());
    }
    return blurredBitmap;
  }

  private void invalidateCaches() {
    crispBitmap = null;
    blurredBitmap = null;
    cachedThemeId = null;
    cachedFrost = -1;
  }

  private void ensureBitmaps(int w, int h) {
    if (w <= 0 || h <= 0) {
      return;
    }
    if (crispBitmap != null
        && blurredBitmap != null
        && cachedW == w
        && cachedH == h
        && theme.id.equals(cachedThemeId)
        && cachedFrost == frostPercent) {
      return;
    }
    cachedW = w;
    cachedH = h;
    cachedThemeId = theme.id;
    cachedFrost = frostPercent;

    // Render crisp aurora into a moderate buffer (upscaled smoothly with bilinear filtering)
    int bw = Math.max(240, Math.min(540, w / 2));
    int bh = Math.max(240, Math.round(bw * (h / (float) Math.max(1, w))));
    crispBitmap = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(crispBitmap);
    GlassBackdrop.drawAurora(c, bw, bh, theme);

    blurredBitmap = GlassBackdrop.createBlurredAurora(w, h, theme, frostPercent);
  }

  @Override
  protected void onSizeChanged(int w, int h, int oldw, int oldh) {
    super.onSizeChanged(w, h, oldw, oldh);
    ensureBitmaps(w, h);
  }

  @Override
  protected void onDraw(Canvas canvas) {
    int w = getWidth();
    int h = getHeight();
    if (w <= 0 || h <= 0) {
      return;
    }
    ensureBitmaps(w, h);
    if (crispBitmap != null && !crispBitmap.isRecycled()) {
      canvas.drawBitmap(crispBitmap, null,
          new android.graphics.Rect(0, 0, w, h), null);
    } else {
      GlassBackdrop.drawAurora(canvas, w, h, theme);
    }
  }
}
