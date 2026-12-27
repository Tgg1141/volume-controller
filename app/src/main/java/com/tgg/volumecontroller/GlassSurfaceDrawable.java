package com.tgg.volumecontroller;

import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.OvalShape;
import android.graphics.drawable.shapes.RoundRectShape;
import java.util.Arrays;

/**
 * Custom Canvas-rendered optical liquid glass Drawable used for floating overlays,
 * the bubble (with optional live volume arc), pill, top slider, chips, and buttons.
 */
final class GlassSurfaceDrawable extends Drawable {
  static final int SHAPE_RECT = 0;
  static final int SHAPE_OVAL = 1;

  static final int STYLE_OVERLAY = 0;
  static final int STYLE_BUBBLE = 1;
  static final int STYLE_ACTIVE = 2;
  static final int STYLE_IDLE = 3;
  static final int STYLE_DANGER = 4;

  private final int shape;
  private int style;
  private final float density;
  private final float cornerRadiusPx;

  private GlassTheme theme;
  private int frostPercent;
  private float specularShiftX; // -1..1
  private float specularShiftY; // -1..1
  private boolean showProgressRing;
  private float progressFraction; // 0..1
  private int progressRingColor;
  private float boostGlowFraction; // 0..1 (for boost > 100%)
  private int boostGlowColor;

  private final Path clipPath = new Path();
  private final RectF boundsRect = new RectF();
  private final RectF strokeRect = new RectF();
  private final RectF innerRect = new RectF();
  private final RectF ringRect = new RectF();
  private final Matrix shaderMatrix = new Matrix();

  private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint noisePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint glossPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint causticPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint innerRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint ringTrackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint boostGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

  private boolean shadersDirty = true;
  private int masterAlpha = 255;

  GlassSurfaceDrawable(
      GlassTheme theme,
      int frostPercent,
      int shape,
      int style,
      float cornerRadiusDp,
      float density) {
    this.theme = theme;
    this.frostPercent = Math.max(0, Math.min(100, frostPercent));
    this.shape = shape;
    this.style = style;
    this.density = density > 0f ? density : 1f;
    this.cornerRadiusPx = cornerRadiusDp * this.density;
    this.progressRingColor = theme.accent;

    rimPaint.setStyle(Paint.Style.STROKE);
    float rimWidthDp = style == STYLE_BUBBLE ? 1.65f : (style == STYLE_OVERLAY ? 1.35f : 1.05f);
    rimPaint.setStrokeWidth(Math.max(1f, rimWidthDp * this.density));

    innerRimPaint.setStyle(Paint.Style.STROKE);
    innerRimPaint.setStrokeWidth(Math.max(1f, 0.85f * this.density));

    ringTrackPaint.setStyle(Paint.Style.STROKE);
    ringTrackPaint.setStrokeCap(Paint.Cap.ROUND);
    ringTrackPaint.setStrokeWidth(Math.max(1.5f, 2.5f * this.density));

    ringPaint.setStyle(Paint.Style.STROKE);
    ringPaint.setStrokeCap(Paint.Cap.ROUND);
    ringPaint.setStrokeWidth(Math.max(1.5f, 2.75f * this.density));

    boostGlowPaint.setStyle(Paint.Style.STROKE);
    boostGlowPaint.setStrokeWidth(Math.max(1.5f, 2.4f * this.density));

    Bitmap noise = GlassBackdrop.getNoiseBitmap();
    noisePaint.setShader(new BitmapShader(noise, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
  }

  static Drawable wrapRipple(GlassSurfaceDrawable content, int rippleColor) {
    ShapeDrawable mask;
    if (content.shape == SHAPE_OVAL) {
      mask = new ShapeDrawable(new OvalShape());
    } else {
      float[] radii = new float[8];
      Arrays.fill(radii, content.cornerRadiusPx);
      mask = new ShapeDrawable(new RoundRectShape(radii, null, null));
    }
    mask.getPaint().setColor(0xFFFFFFFF);
    return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
  }

  void setStyle(int newStyle) {
    if (this.style != newStyle) {
      this.style = newStyle;
      float rimWidthDp = newStyle == STYLE_BUBBLE ? 1.65f
          : (newStyle == STYLE_OVERLAY ? 1.35f : 1.05f);
      rimPaint.setStrokeWidth(Math.max(1f, rimWidthDp * this.density));
      shadersDirty = true;
      invalidateSelf();
    }
  }

  void updateTheme(GlassTheme newTheme, int newFrostPercent) {
    if (newTheme == null) {
      return;
    }
    int clamped = Math.max(0, Math.min(100, newFrostPercent));
    if (this.theme == newTheme && this.frostPercent == clamped) {
      return;
    }
    this.theme = newTheme;
    this.frostPercent = clamped;
    this.shadersDirty = true;
    invalidateSelf();
  }

  void setSpecularShift(float dx, float dy) {
    float cx = Math.max(-1f, Math.min(1f, dx));
    float cy = Math.max(-1f, Math.min(1f, dy));
    if (Math.abs(cx - specularShiftX) > 0.01f || Math.abs(cy - specularShiftY) > 0.01f) {
      specularShiftX = cx;
      specularShiftY = cy;
      shadersDirty = true;
      invalidateSelf();
    }
  }

  void setProgressRing(boolean show, float fraction, int color) {
    float f = Math.max(0f, Math.min(1f, fraction));
    if (showProgressRing == show
        && Math.abs(progressFraction - f) < 0.005f
        && progressRingColor == color) {
      return;
    }
    showProgressRing = show;
    progressFraction = f;
    progressRingColor = color;
    invalidateSelf();
  }

  void setBoostGlow(float fraction, int color) {
    float f = Math.max(0f, Math.min(1f, fraction));
    if (Math.abs(boostGlowFraction - f) < 0.01f && boostGlowColor == color) {
      return;
    }
    boostGlowFraction = f;
    boostGlowColor = color;
    invalidateSelf();
  }

  @Override
  protected void onBoundsChange(Rect bounds) {
    super.onBoundsChange(bounds);
    float w = bounds.width();
    float h = bounds.height();
    boundsRect.set(bounds);
    float halfStroke = rimPaint.getStrokeWidth() * 0.5f;
    strokeRect.set(
        bounds.left + halfStroke,
        bounds.top + halfStroke,
        bounds.right - halfStroke,
        bounds.bottom - halfStroke);
    float inset = 1.6f * density;
    innerRect.set(
        bounds.left + inset,
        bounds.top + inset,
        Math.max(bounds.left + inset, bounds.right - inset),
        Math.max(bounds.top + inset, bounds.bottom - inset));
    float ringInset = 3.2f * density;
    ringRect.set(
        bounds.left + ringInset,
        bounds.top + ringInset,
        Math.max(bounds.left + ringInset, bounds.right - ringInset),
        Math.max(bounds.top + ringInset, bounds.bottom - ringInset));

    clipPath.reset();
    if (shape == SHAPE_OVAL) {
      clipPath.addOval(boundsRect, Path.Direction.CW);
    } else {
      clipPath.addRoundRect(boundsRect, cornerRadiusPx, cornerRadiusPx, Path.Direction.CW);
    }
    shadersDirty = true;
  }

  private void rebuildShaders(Rect bounds) {
    float w = bounds.width();
    float h = bounds.height();
    if (w <= 0f || h <= 0f) {
      return;
    }
    float left = bounds.left;
    float top = bounds.top;
    float right = bounds.right;
    float bottom = bounds.bottom;
    float frost = frostPercent / 100f;

    float shiftX = specularShiftX * w * 0.28f;
    float shiftY = specularShiftY * h * 0.28f;

    if (style == STYLE_ACTIVE) {
      fillPaint.setShader(new LinearGradient(
          left, top, right * 0.25f + left * 0.75f, bottom,
          theme.activeStart, theme.activeEnd, Shader.TileMode.CLAMP));
      rimPaint.setShader(new LinearGradient(
          left + shiftX, top + shiftY, right + shiftX, bottom + shiftY,
          new int[] {0xE6FFFFFF, theme.activeStroke, theme.activeStroke},
          new float[] {0f, 0.48f, 1f},
          Shader.TileMode.CLAMP));
      noisePaint.setAlpha(Math.round(32 + frost * 52));
    } else if (style == STYLE_DANGER) {
      fillPaint.setShader(new LinearGradient(
          left, top, left, bottom,
          theme.dangerStart, theme.dangerEnd, Shader.TileMode.CLAMP));
      rimPaint.setShader(new LinearGradient(
          left + shiftX, top + shiftY, right + shiftX, bottom + shiftY,
          new int[] {0xE6FFFFFF, theme.dangerStroke, theme.dangerStroke},
          new float[] {0f, 0.5f, 1f},
          Shader.TileMode.CLAMP));
      noisePaint.setAlpha(Math.round(28 + frost * 44));
    } else if (style == STYLE_IDLE) {
      fillPaint.setShader(new LinearGradient(
          left, top, left, bottom,
          theme.idleStart, theme.idleEnd, Shader.TileMode.CLAMP));
      rimPaint.setShader(new LinearGradient(
          left + shiftX, top + shiftY, right + shiftX, bottom + shiftY,
          new int[] {
              GlassTheme.withAlpha(0xFFFFFF, theme.isLight ? 210 : 120),
              theme.idleStroke,
              GlassTheme.withAlpha(theme.rimColor, theme.isLight ? 90 : 54)
          },
          new float[] {0f, 0.45f, 1f},
          Shader.TileMode.CLAMP));
      noisePaint.setAlpha(Math.round(38 + frost * 85));
    } else {
      // STYLE_OVERLAY & STYLE_BUBBLE: genuine crystal-to-frosted translucent glass
      int topAlpha = theme.isLight
          ? Math.round(138 + frost * 86)  // 54%..88% crisp milky glass over any app
          : Math.round(118 + frost * 88); // 46%..80% deep liquid glass over any app
      int bottomAlpha = theme.isLight
          ? Math.round(112 + frost * 84)
          : Math.round(142 + frost * 84);
      fillPaint.setShader(new LinearGradient(
          left, top, right * 0.2f + left * 0.8f, bottom,
          GlassTheme.withAlpha(theme.overlayTintRgb, topAlpha),
          GlassTheme.withAlpha(theme.overlayTintRgb, bottomAlpha),
          Shader.TileMode.CLAMP));
      noisePaint.setAlpha(Math.round(62 + frost * 145));
      rimPaint.setShader(new LinearGradient(
          left + shiftX, top + shiftY, right + shiftX, bottom + shiftY,
          new int[] {
              theme.specularTop,
              GlassTheme.withAlpha(theme.rimColor, theme.isLight ? 150 : 98),
              GlassTheme.withAlpha(theme.rimColor, theme.isLight ? 92 : 48),
              theme.specularBottom
          },
          new float[] {0f, 0.30f, 0.68f, 1f},
          Shader.TileMode.CLAMP));
    }

    // Convex lens / meniscus specular sheen
    if (shape == SHAPE_OVAL) {
      float cx = left + w * (0.34f + specularShiftX * 0.14f);
      float cy = top + h * (0.24f + specularShiftY * 0.12f);
      float r = Math.max(w, h) * 0.68f;
      int alpha = style == STYLE_BUBBLE
          ? Math.round((theme.isLight ? 185 : 108) + frost * 26)
          : Math.round(theme.isLight ? 130 : 72);
      glossPaint.setShader(new RadialGradient(
          cx, cy, Math.max(1f, r),
          new int[] {
              GlassTheme.withAlpha(0xFFFFFF, alpha),
              GlassTheme.withAlpha(0xFFFFFF, alpha / 4),
              GlassTheme.withAlpha(0xFFFFFF, 0)
          },
          new float[] {0f, 0.42f, 1f},
          Shader.TileMode.CLAMP));
    } else {
      float glossH = Math.min(h * 0.56f, 44f * density);
      int alpha = (style == STYLE_ACTIVE || style == STYLE_DANGER)
          ? 78
          : Math.round((theme.isLight ? 142 : 76) + frost * 20);
      glossPaint.setShader(new LinearGradient(
          left, top, left, top + glossH,
          GlassTheme.withAlpha(0xFFFFFF, alpha),
          GlassTheme.withAlpha(0xFFFFFF, 0),
          Shader.TileMode.CLAMP));
    }

    // Opposite bottom caustic reflection
    float causticStart = Math.max(top, bottom - Math.min(h * 0.34f, 26f * density));
    int causticAlpha = style == STYLE_DANGER ? 34 : (theme.isLight ? 38 : 48);
    causticPaint.setShader(new LinearGradient(
        left, causticStart, left, bottom,
        GlassTheme.withAlpha(theme.accent, 0),
        GlassTheme.withAlpha(style == STYLE_DANGER ? 0xFFFFB8C0 : theme.accent, causticAlpha),
        Shader.TileMode.CLAMP));

    // Subtle recessed inner bevel rim
    innerRimPaint.setShader(new LinearGradient(
        left, top, left, bottom,
        GlassTheme.withAlpha(0xFFFFFF, theme.isLight ? 160 : 62),
        GlassTheme.withAlpha(0xFFFFFF, 0),
        Shader.TileMode.CLAMP));

    // Keep noise shader aligned to drawable origin
    shaderMatrix.setTranslate(left, top);
    if (noisePaint.getShader() != null) {
      noisePaint.getShader().setLocalMatrix(shaderMatrix);
    }

    shadersDirty = false;
  }

  @Override
  public void draw(Canvas canvas) {
    Rect bounds = getBounds();
    if (bounds.isEmpty()) {
      return;
    }
    if (shadersDirty) {
      rebuildShaders(bounds);
    }

    int save = canvas.save();
    canvas.clipPath(clipPath);

    // 1. Translucent liquid glass body fill
    canvas.drawRect(boundsRect, fillPaint);

    // 2. Micro-frost etched glass noise texture
    canvas.drawRect(boundsRect, noisePaint);

    // 3. Convex meniscus gloss sheen
    canvas.drawRect(boundsRect, glossPaint);

    // 4. Opposite bottom caustic glow
    canvas.drawRect(boundsRect, causticPaint);

    canvas.restoreToCount(save);

    // 5. Recessed inner rim bevel
    if (shape == SHAPE_OVAL) {
      canvas.drawOval(innerRect, innerRimPaint);
    } else {
      float ir = Math.max(2f, cornerRadiusPx - 1.6f * density);
      canvas.drawRoundRect(innerRect, ir, ir, innerRimPaint);
    }

    // 6. Optional live audio volume ring inside bubble perimeter
    if (shape == SHAPE_OVAL && showProgressRing) {
      ringTrackPaint.setColor(GlassTheme.withAlpha(theme.textPrimary, theme.isLight ? 36 : 42));
      ringTrackPaint.setAlpha(Math.round(ringTrackPaint.getAlpha() * (masterAlpha / 255f)));
      canvas.drawOval(ringRect, ringTrackPaint);
      if (progressFraction > 0.005f) {
        ringPaint.setColor(progressRingColor);
        ringPaint.setAlpha(Math.round(235 * (masterAlpha / 255f)));
        canvas.drawArc(ringRect, -90f, progressFraction * 360f, false, ringPaint);
      }
    }

    // 7. Optional boost > 100% glowing rim aura on bubble
    if (shape == SHAPE_OVAL && boostGlowFraction > 0.01f) {
      boostGlowPaint.setColor(GlassTheme.withAlpha(
          boostGlowColor, Math.round((85 + boostGlowFraction * 135) * (masterAlpha / 255f))));
      canvas.drawOval(strokeRect, boostGlowPaint);
    }

    // 8. Diagonal Fresnel specular rim
    if (shape == SHAPE_OVAL) {
      canvas.drawOval(strokeRect, rimPaint);
    } else {
      float or = Math.max(2f, cornerRadiusPx - rimPaint.getStrokeWidth() * 0.5f);
      canvas.drawRoundRect(strokeRect, or, or, rimPaint);
    }
  }

  @Override
  public void setAlpha(int alpha) {
    masterAlpha = Math.max(0, Math.min(255, alpha));
    fillPaint.setAlpha(masterAlpha);
    glossPaint.setAlpha(masterAlpha);
    causticPaint.setAlpha(masterAlpha);
    rimPaint.setAlpha(masterAlpha);
    innerRimPaint.setAlpha(masterAlpha);
    invalidateSelf();
  }

  @Override
  public void setColorFilter(ColorFilter colorFilter) {
    fillPaint.setColorFilter(colorFilter);
    rimPaint.setColorFilter(colorFilter);
    invalidateSelf();
  }

  @Override
  public void getOutline(Outline outline) {
    Rect bounds = getBounds();
    if (bounds.isEmpty()) {
      outline.setEmpty();
      return;
    }
    if (shape == SHAPE_OVAL) {
      outline.setOval(bounds);
    } else {
      outline.setRoundRect(bounds, cornerRadiusPx);
    }
    outline.setAlpha(0.75f);
  }

  @Override
  public int getOpacity() {
    return PixelFormat.TRANSLUCENT;
  }
}
