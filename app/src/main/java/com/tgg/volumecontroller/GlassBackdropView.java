package com.tgg.volumecontroller;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.View;

/**
 * Full-bleed themed ambient aurora canvas sitting behind MainActivity's ScrollView.
 * Caches and reuses the crisp and blurred aurora bitmaps so theme switches and frost drags
 * stay silky smooth with minimal CPU and zero repeated bitmap allocations.
 */
public class GlassBackdropView extends View {
  private GlassTheme theme = GlassTheme.byId(GlassTheme.ID_CRYSTAL);
  private int frostPercent = GlassPreferences.DEFAULT_FROST_PERCENT;
  private Bitmap crispBitmap;
  private Canvas crispCanvas;
  private Bitmap blurredBitmap;
  private Canvas blurredCanvas;
  private int cachedCrispW;
  private int cachedCrispH;
  private String cachedCrispThemeId;
  private int cachedBlurW;
  private int cachedBlurH;
  private String cachedBlurThemeId;
  private int cachedBlurRadius = -1;
  private final Rect dstRect = new Rect();
  private int blurVersion;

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
    int clampedFrost = Math.max(0, Math.min(100, newFrostPercent));
    boolean themeChanged = !newTheme.id.equals(this.theme.id) || cachedCrispThemeId == null;
    int nextRadius = GlassBackdrop.blurRadiusForFrost(clampedFrost);
    boolean blurChanged = themeChanged || cachedBlurRadius != nextRadius;

    this.theme = newTheme;
    this.frostPercent = clampedFrost;

    if (themeChanged) {
      cachedCrispThemeId = null;
      if (getWidth() > 0 && getHeight() > 0) {
        ensureCrispBitmap(getWidth(), getHeight());
      }
      invalidate();
    }
    if (blurChanged) {
      cachedBlurThemeId = null;
      cachedBlurRadius = -1;
      if (getWidth() > 0 && getHeight() > 0) {
        ensureBlurredBitmap(getWidth(), getHeight());
      }
    }
  }

  /** Lightweight frost-only update: never redraws the crisp aurora or invalidates this view. */
  void applyFrost(int newFrostPercent) {
    int clampedFrost = Math.max(0, Math.min(100, newFrostPercent));
    int nextRadius = GlassBackdrop.blurRadiusForFrost(clampedFrost);
    this.frostPercent = clampedFrost;
    if (cachedBlurRadius != nextRadius) {
      cachedBlurRadius = -1;
      if (getWidth() > 0 && getHeight() > 0) {
        ensureBlurredBitmap(getWidth(), getHeight());
      }
    }
  }

  int getBlurVersion() {
    return blurVersion;
  }

  Bitmap getBlurredBitmap() {
    if (getWidth() > 0 && getHeight() > 0) {
      ensureBlurredBitmap(getWidth(), getHeight());
    }
    return blurredBitmap;
  }

  private void ensureCrispBitmap(int w, int h) {
    if (w <= 0 || h <= 0) {
      return;
    }
    if (crispBitmap != null
        && !crispBitmap.isRecycled()
        && cachedCrispW == w
        && cachedCrispH == h
        && theme.id.equals(cachedCrispThemeId)) {
      return;
    }
    cachedCrispW = w;
    cachedCrispH = h;
    cachedCrispThemeId = theme.id;

    int bw = Math.max(160, Math.min(280, w / 4));
    int bh = Math.max(160, Math.round(bw * (h / (float) Math.max(1, w))));
    if (crispBitmap == null || crispBitmap.isRecycled()
        || crispBitmap.getWidth() != bw || crispBitmap.getHeight() != bh) {
      crispBitmap = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
      crispCanvas = new Canvas(crispBitmap);
    }
    GlassBackdrop.drawAurora(crispCanvas, bw, bh, theme);
  }

  private void ensureBlurredBitmap(int w, int h) {
    if (w <= 0 || h <= 0) {
      return;
    }
    int radius = GlassBackdrop.blurRadiusForFrost(frostPercent);
    if (blurredBitmap != null
        && !blurredBitmap.isRecycled()
        && cachedBlurW == w
        && cachedBlurH == h
        && theme.id.equals(cachedBlurThemeId)
        && cachedBlurRadius == radius) {
      return;
    }
    cachedBlurW = w;
    cachedBlurH = h;
    cachedBlurThemeId = theme.id;
    cachedBlurRadius = radius;

    int scaledW = Math.max(48, Math.min(72, w / 10));
    int scaledH = Math.max(48, Math.round(scaledW * (h / (float) Math.max(1, w))));
    if (blurredBitmap == null || blurredBitmap.isRecycled()
        || blurredBitmap.getWidth() != scaledW || blurredBitmap.getHeight() != scaledH) {
      blurredBitmap = Bitmap.createBitmap(scaledW, scaledH, Bitmap.Config.ARGB_8888);
      blurredCanvas = new Canvas(blurredBitmap);
    }
    GlassBackdrop.renderBlurredAurora(blurredBitmap, blurredCanvas, theme, frostPercent);
    blurVersion++;
  }

  @Override
  protected void onSizeChanged(int w, int h, int oldw, int oldh) {
    super.onSizeChanged(w, h, oldw, oldh);
    dstRect.set(0, 0, w, h);
    ensureCrispBitmap(w, h);
    ensureBlurredBitmap(w, h);
  }

  @Override
  protected void onDraw(Canvas canvas) {
    int w = getWidth();
    int h = getHeight();
    if (w <= 0 || h <= 0) {
      return;
    }
    ensureCrispBitmap(w, h);
    if (crispBitmap != null && !crispBitmap.isRecycled()) {
      dstRect.set(0, 0, w, h);
      canvas.drawBitmap(crispBitmap, null, dstRect, null);
    } else {
      GlassBackdrop.drawAurora(canvas, w, h, theme);
    }
  }
}
