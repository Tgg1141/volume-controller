package com.tgg.volumecontroller;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import android.widget.LinearLayout;

/**
 * Real frosted liquid-glass card container.
 * Uses a BitmapShader + direct drawRoundRect (zero clipPath, zero per-card getLocationInWindow
 * tree walks during scroll) for silky 60-120fps scrolling with authentic frosted glass optics.
 */
public class GlassCardView extends LinearLayout {
  private static final float CORNER_RADIUS_DP = 24f;

  private GlassTheme theme = GlassTheme.byId(GlassTheme.ID_CRYSTAL);
  private int frostPercent = GlassPreferences.DEFAULT_FROST_PERCENT;
  private GlassBackdropView backdropView;
  private View scrollView;
  private int scrollContentOffsetX;
  private int scrollContentOffsetY;

  private final float density;
  private final float cornerRadius;
  private final RectF fullRect = new RectF();
  private final RectF cardRect = new RectF();
  private final RectF innerRect = new RectF();
  private final RectF glossRect = new RectF();
  private final Matrix bitmapMatrix = new Matrix();

  private BitmapShader blurredShader;
  private Bitmap lastBlurredBitmap;
  private int lastBlurVersion = -1;

  private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
  private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint noisePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint glossPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint causticPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint innerRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

  private boolean shadersDirty = true;

  public GlassCardView(Context context) {
    this(context, null);
  }

  public GlassCardView(Context context, AttributeSet attrs) {
    this(context, attrs, 0);
  }

  public GlassCardView(Context context, AttributeSet attrs, int defStyleAttr) {
    super(context, attrs, defStyleAttr);
    setWillNotDraw(false);
    density = getResources().getDisplayMetrics().density;
    cornerRadius = CORNER_RADIUS_DP * density;
    rimPaint.setStyle(Paint.Style.STROKE);
    rimPaint.setStrokeWidth(Math.max(1f, 1.25f * density));
    innerRimPaint.setStyle(Paint.Style.STROKE);
    innerRimPaint.setStrokeWidth(Math.max(1f, 0.85f * density));
    noisePaint.setShader(GlassBackdrop.getNoiseShader());
  }

  void setBackdropSource(GlassBackdropView view, View scroll) {
    this.backdropView = view;
    this.scrollView = scroll;
    invalidate();
  }

  void updateScrollOffset(int offsetX, int offsetY) {
    this.scrollContentOffsetX = offsetX;
    this.scrollContentOffsetY = offsetY;
  }

  void applyTheme(GlassTheme newTheme, int newFrostPercent) {
    if (newTheme == null) {
      return;
    }
    int clamped = Math.max(0, Math.min(100, newFrostPercent));
    if (this.theme == newTheme && this.frostPercent == clamped) {
      return;
    }
    this.theme = newTheme;
    this.frostPercent = clamped;
    shadersDirty = true;
    invalidate();
  }

  void updateFrost(int newFrostPercent) {
    int clamped = Math.max(0, Math.min(100, newFrostPercent));
    if (this.frostPercent == clamped) {
      return;
    }
    this.frostPercent = clamped;
    shadersDirty = true;
    invalidate();
  }

  @Override
  protected void onSizeChanged(int w, int h, int oldw, int oldh) {
    super.onSizeChanged(w, h, oldw, oldh);
    fullRect.set(0f, 0f, w, h);
    float halfStroke = rimPaint.getStrokeWidth() * 0.5f;
    cardRect.set(halfStroke, halfStroke, w - halfStroke, h - halfStroke);
    float inset = 1.4f * density;
    innerRect.set(inset, inset, Math.max(inset, w - inset), Math.max(inset, h - inset));
    glossRect.set(0f, 0f, w, Math.min(h * 0.52f, 110f * density));
    shadersDirty = true;
  }

  private void rebuildShaders(int w, int h) {
    if (w <= 0 || h <= 0) {
      return;
    }
    float frost = frostPercent / 100f;

    int topAlpha = theme.isLight
        ? Math.round(92 + frost * 96)
        : Math.round(62 + frost * 92);
    int bottomAlpha = theme.isLight
        ? Math.round(68 + frost * 88)
        : Math.round(88 + frost * 96);
    fillPaint.setShader(new LinearGradient(
        0f, 0f, 0f, h,
        GlassTheme.withAlpha(theme.cardTintRgb, topAlpha),
        GlassTheme.withAlpha(theme.cardTintRgb, bottomAlpha),
        Shader.TileMode.CLAMP));

    noisePaint.setAlpha(Math.round(52 + frost * 140));

    glossPaint.setShader(new LinearGradient(
        0f, 0f, 0f, Math.max(1f, glossRect.height()),
        GlassTheme.withAlpha(theme.glossColor, Math.round((theme.isLight ? 120 : 62) + frost * 26)),
        GlassTheme.withAlpha(theme.glossColor, 0),
        Shader.TileMode.CLAMP));

    float causticTop = Math.max(0f, h - Math.min(h * 0.28f, 44f * density));
    causticPaint.setShader(new LinearGradient(
        0f, causticTop, 0f, h,
        GlassTheme.withAlpha(theme.accent, 0),
        GlassTheme.withAlpha(theme.accent, theme.isLight ? 24 : 30),
        Shader.TileMode.CLAMP));

    rimPaint.setShader(new LinearGradient(
        0f, 0f, w, h,
        new int[] {
            theme.specularTop,
            GlassTheme.withAlpha(theme.rimColor, theme.isLight ? 120 : 72),
            GlassTheme.withAlpha(theme.rimColor, theme.isLight ? 70 : 38),
            theme.specularBottom
        },
        new float[] {0f, 0.34f, 0.68f, 1f},
        Shader.TileMode.CLAMP));

    innerRimPaint.setShader(new LinearGradient(
        0f, 0f, 0f, h,
        GlassTheme.withAlpha(0xFFFFFF, theme.isLight ? 125 : 44),
        GlassTheme.withAlpha(0xFFFFFF, 0),
        Shader.TileMode.CLAMP));

    shadersDirty = false;
  }

  @Override
  protected void onDraw(Canvas canvas) {
    int w = getWidth();
    int h = getHeight();
    if (w <= 0 || h <= 0) {
      super.onDraw(canvas);
      return;
    }
    if (shadersDirty) {
      rebuildShaders(w, h);
    }

    // Step 1: Real blurred aurora backdrop slice using BitmapShader + drawRoundRect (zero clipPath)
    if (backdropView != null && backdropView.getWidth() > 0 && backdropView.getHeight() > 0) {
      Bitmap blurred = backdropView.getBlurredBitmap();
      int ver = backdropView.getBlurVersion();
      if (blurred != null && !blurred.isRecycled()) {
        if (blurredShader == null || lastBlurredBitmap != blurred || lastBlurVersion != ver) {
          lastBlurredBitmap = blurred;
          lastBlurVersion = ver;
          blurredShader = new BitmapShader(
              blurred, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
          bitmapPaint.setShader(blurredShader);
        }
        int scrollY = scrollView != null ? scrollView.getScrollY() : 0;
        float relX = getLeft() + scrollContentOffsetX;
        float relY = getTop() + scrollContentOffsetY - scrollY;
        float sx = backdropView.getWidth() / (float) blurred.getWidth();
        float sy = backdropView.getHeight() / (float) blurred.getHeight();
        bitmapMatrix.setScale(sx, sy);
        bitmapMatrix.postTranslate(-relX, -relY);
        blurredShader.setLocalMatrix(bitmapMatrix);
        canvas.drawRoundRect(fullRect, cornerRadius, cornerRadius, bitmapPaint);
      }
    }

    // Step 2: Translucent glass body fill
    canvas.drawRoundRect(fullRect, cornerRadius, cornerRadius, fillPaint);

    // Step 3: Etched frosted micro-grain noise texture (skipped when nearly clear)
    if (frostPercent > 5) {
      canvas.drawRoundRect(fullRect, cornerRadius, cornerRadius, noisePaint);
    }

    // Step 4: Convex meniscus gloss across upper surface
    canvas.drawRoundRect(fullRect, cornerRadius, cornerRadius, glossPaint);

    // Step 5: Subtle bottom caustic bounce glow
    canvas.drawRoundRect(fullRect, cornerRadius, cornerRadius, causticPaint);

    // Step 6: Inner glass thickness bevel
    float innerRadius = Math.max(2f, cornerRadius - 1.4f * density);
    canvas.drawRoundRect(innerRect, innerRadius, innerRadius, innerRimPaint);

    // Step 7: Crisp outer Fresnel specular rim
    float outerRadius = Math.max(2f, cornerRadius - rimPaint.getStrokeWidth() * 0.5f);
    canvas.drawRoundRect(cardRect, outerRadius, outerRadius, rimPaint);

    super.onDraw(canvas);
  }
}
