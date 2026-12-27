package com.tgg.volumecontroller;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.widget.LinearLayout;

/**
 * Real frosted liquid-glass card container.
 * Samples the exact blurred region of GlassBackdropView directly behind this card's
 * screen position, then composites translucent tint, micro-frost noise grain, curved
 * top meniscus gloss, opposite bottom caustic reflection, and a diagonal Fresnel rim.
 */
public class GlassCardView extends LinearLayout {
  private static final float CORNER_RADIUS_DP = 24f;

  private GlassTheme theme = GlassTheme.byId(GlassTheme.ID_CRYSTAL);
  private int frostPercent = GlassPreferences.DEFAULT_FROST_PERCENT;
  private GlassBackdropView backdropView;

  private final float density;
  private final float cornerRadius;
  private final Path clipPath = new Path();
  private final RectF cardRect = new RectF();
  private final RectF innerRect = new RectF();
  private final RectF glossRect = new RectF();
  private final Rect srcRect = new Rect();
  private final RectF dstRect = new RectF();
  private final int[] selfLoc = new int[2];
  private final int[] backdropLoc = new int[2];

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
    Bitmap noise = GlassBackdrop.getNoiseBitmap();
    noisePaint.setShader(new BitmapShader(noise, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
  }

  void setBackdropSource(GlassBackdropView view) {
    this.backdropView = view;
    invalidate();
  }

  void applyTheme(GlassTheme newTheme, int newFrostPercent) {
    if (newTheme == null) {
      return;
    }
    this.theme = newTheme;
    this.frostPercent = Math.max(0, Math.min(100, newFrostPercent));
    shadersDirty = true;
    invalidate();
  }

  @Override
  protected void onSizeChanged(int w, int h, int oldw, int oldh) {
    super.onSizeChanged(w, h, oldw, oldh);
    float halfStroke = rimPaint.getStrokeWidth() * 0.5f;
    cardRect.set(halfStroke, halfStroke, w - halfStroke, h - halfStroke);
    float inset = 1.4f * density;
    innerRect.set(inset, inset, Math.max(inset, w - inset), Math.max(inset, h - inset));
    glossRect.set(0f, 0f, w, Math.min(h * 0.52f, 110f * density));
    clipPath.reset();
    clipPath.addRoundRect(new RectF(0f, 0f, w, h), cornerRadius, cornerRadius, Path.Direction.CW);
    shadersDirty = true;
  }

  private void rebuildShaders(int w, int h) {
    if (w <= 0 || h <= 0) {
      return;
    }
    float frost = frostPercent / 100f;

    // 1. Translucent tinted glass body (clearer at 0%, milkier frosted at 100%)
    int topAlpha = theme.isLight
        ? Math.round(92 + frost * 96)   // 36%..74% bright milky glass
        : Math.round(62 + frost * 92);  // 24%..60% dark translucent glass
    int bottomAlpha = theme.isLight
        ? Math.round(68 + frost * 88)
        : Math.round(88 + frost * 96);
    fillPaint.setShader(new LinearGradient(
        0f, 0f, 0f, h,
        GlassTheme.withAlpha(theme.cardTintRgb, topAlpha),
        GlassTheme.withAlpha(theme.cardTintRgb, bottomAlpha),
        Shader.TileMode.CLAMP));

    // 2. Micro-frost etched grain intensity scales gently with frost
    noisePaint.setAlpha(Math.round(52 + frost * 145));

    // 3. Curved top convex meniscus gloss highlight
    glossPaint.setShader(new LinearGradient(
        0f, 0f, 0f, Math.max(1f, glossRect.height()),
        GlassTheme.withAlpha(theme.glossColor, Math.round((theme.isLight ? 120 : 62) + frost * 26)),
        GlassTheme.withAlpha(theme.glossColor, 0),
        Shader.TileMode.CLAMP));

    // 4. Opposite bottom caustic bounce light
    float causticTop = Math.max(0f, h - Math.min(h * 0.28f, 44f * density));
    causticPaint.setShader(new LinearGradient(
        0f, causticTop, 0f, h,
        GlassTheme.withAlpha(theme.accent, 0),
        GlassTheme.withAlpha(theme.accent, theme.isLight ? 24 : 30),
        Shader.TileMode.CLAMP));

    // 5. Diagonal Fresnel specular rim (bright catchlight top-left, crisp medium rim bottom-right)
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

    // 6. Subtle recessed inner glass thickness highlight along top edge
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

    int save = canvas.save();
    canvas.clipPath(clipPath);

    // Step 1: Real blurred aurora backdrop slice behind this card's exact window coordinates
    if (backdropView != null && backdropView.getWidth() > 0 && backdropView.getHeight() > 0) {
      Bitmap blurred = backdropView.getBlurredBitmap();
      if (blurred != null && !blurred.isRecycled()) {
        getLocationInWindow(selfLoc);
        backdropView.getLocationInWindow(backdropLoc);
        float relX = selfLoc[0] - backdropLoc[0];
        float relY = selfLoc[1] - backdropLoc[1];
        float sx = blurred.getWidth() / (float) backdropView.getWidth();
        float sy = blurred.getHeight() / (float) backdropView.getHeight();
        int left = Math.max(0, Math.min(blurred.getWidth() - 1, Math.round(relX * sx)));
        int top = Math.max(0, Math.min(blurred.getHeight() - 1, Math.round(relY * sy)));
        int right = Math.max(left + 1, Math.min(blurred.getWidth(), Math.round((relX + w) * sx)));
        int bottom = Math.max(top + 1, Math.min(blurred.getHeight(), Math.round((relY + h) * sy)));
        srcRect.set(left, top, right, bottom);
        dstRect.set(0f, 0f, w, h);
        canvas.drawBitmap(blurred, srcRect, dstRect, bitmapPaint);
      }
    }

    // Step 2: Translucent glass body fill
    canvas.drawRect(0f, 0f, w, h, fillPaint);

    // Step 3: Etched frosted micro-grain noise texture
    canvas.drawRect(0f, 0f, w, h, noisePaint);

    // Step 4: Convex meniscus gloss across upper surface
    canvas.drawRect(glossRect, glossPaint);

    // Step 5: Subtle bottom caustic bounce glow
    canvas.drawRect(0f, 0f, w, h, causticPaint);

    canvas.restoreToCount(save);

    // Step 6: Inner glass thickness bevel
    float innerRadius = Math.max(2f, cornerRadius - 1.4f * density);
    canvas.drawRoundRect(innerRect, innerRadius, innerRadius, innerRimPaint);

    // Step 7: Crisp outer Fresnel specular rim
    float outerRadius = Math.max(2f, cornerRadius - rimPaint.getStrokeWidth() * 0.5f);
    canvas.drawRoundRect(cardRect, outerRadius, outerRadius, rimPaint);

    super.onDraw(canvas);
  }
}
