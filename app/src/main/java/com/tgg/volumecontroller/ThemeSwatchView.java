package com.tgg.volumecontroller;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/**
 * Miniature live glass preview swatch rendered inside MainActivity's horizontal theme gallery.
 */
final class ThemeSwatchView extends View {
  private final GlassTheme theme;
  private final float density;
  private final float cornerRadius;
  private boolean selected;

  private final Path clipPath = new Path();
  private final RectF cardRect = new RectF();
  private final RectF glassPillRect = new RectF();
  private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint orbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint pillFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint pillRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint accentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint outerRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

  ThemeSwatchView(Context context, GlassTheme theme) {
    super(context);
    this.theme = theme;
    this.density = context.getResources().getDisplayMetrics().density;
    this.cornerRadius = 16f * density;
    pillRimPaint.setStyle(Paint.Style.STROKE);
    pillRimPaint.setStrokeWidth(Math.max(1f, 1.1f * density));
    outerRingPaint.setStyle(Paint.Style.STROKE);
  }

  void setSelectedState(boolean isSelected) {
    if (this.selected != isSelected) {
      this.selected = isSelected;
      invalidate();
    }
  }

  @Override
  protected void onSizeChanged(int w, int h, int oldw, int oldh) {
    super.onSizeChanged(w, h, oldw, oldh);
    float inset = 2.5f * density;
    cardRect.set(inset, inset, Math.max(inset, w - inset), Math.max(inset, h - inset));
    clipPath.reset();
    clipPath.addRoundRect(cardRect, cornerRadius, cornerRadius, Path.Direction.CW);
    float px = cardRect.left + cardRect.width() * 0.16f;
    float py = cardRect.top + cardRect.height() * 0.28f;
    glassPillRect.set(px, py, cardRect.right - cardRect.width() * 0.16f,
        cardRect.bottom - cardRect.height() * 0.26f);
  }

  @Override
  protected void onDraw(Canvas canvas) {
    if (cardRect.isEmpty()) {
      return;
    }

    int save = canvas.save();
    canvas.clipPath(clipPath);

    // Mini themed backdrop + aurora orbs
    fillPaint.setColor(theme.bgBase);
    canvas.drawRect(cardRect, fillPaint);

    float r1 = cardRect.width() * 0.85f;
    orbPaint.setShader(new RadialGradient(
        cardRect.left + cardRect.width() * 0.18f,
        cardRect.top + cardRect.height() * 0.20f,
        Math.max(1f, r1),
        GlassTheme.withAlpha(theme.orb1, theme.isLight ? 0xCC : 0xB8),
        GlassTheme.withAlpha(theme.orb1, 0),
        Shader.TileMode.CLAMP));
    canvas.drawCircle(cardRect.left + cardRect.width() * 0.18f,
        cardRect.top + cardRect.height() * 0.20f, r1, orbPaint);

    float r2 = cardRect.width() * 0.78f;
    orbPaint.setShader(new RadialGradient(
        cardRect.right - cardRect.width() * 0.14f,
        cardRect.bottom - cardRect.height() * 0.16f,
        Math.max(1f, r2),
        GlassTheme.withAlpha(theme.orb2, theme.isLight ? 0xC4 : 0xAD),
        GlassTheme.withAlpha(theme.orb2, 0),
        Shader.TileMode.CLAMP));
    canvas.drawCircle(cardRect.right - cardRect.width() * 0.14f,
        cardRect.bottom - cardRect.height() * 0.16f, r2, orbPaint);
    orbPaint.setShader(null);

    // Mini frosted glass pill inside swatch
    float pr = glassPillRect.height() * 0.42f;
    pillFillPaint.setShader(new LinearGradient(
        glassPillRect.left, glassPillRect.top,
        glassPillRect.left, glassPillRect.bottom,
        GlassTheme.withAlpha(theme.overlayTintRgb, theme.isLight ? 176 : 122),
        GlassTheme.withAlpha(theme.overlayTintRgb, theme.isLight ? 128 : 148),
        Shader.TileMode.CLAMP));
    canvas.drawRoundRect(glassPillRect, pr, pr, pillFillPaint);

    pillRimPaint.setShader(new LinearGradient(
        glassPillRect.left, glassPillRect.top,
        glassPillRect.right, glassPillRect.bottom,
        new int[] {theme.specularTop, GlassTheme.withAlpha(theme.rimColor, 100), theme.specularBottom},
        new float[] {0f, 0.5f, 1f},
        Shader.TileMode.CLAMP));
    canvas.drawRoundRect(glassPillRect, pr, pr, pillRimPaint);

    // Tiny accent dot representing the theme's active volume slider
    accentPaint.setColor(theme.accent);
    float cy = glassPillRect.centerY();
    float dotR = Math.max(3f, glassPillRect.height() * 0.24f);
    canvas.drawCircle(glassPillRect.left + glassPillRect.height() * 0.46f, cy, dotR, accentPaint);

    // Tiny volume bar inside the mini glass pill
    float barLeft = glassPillRect.left + glassPillRect.height() * 0.85f;
    float barRight = glassPillRect.right - glassPillRect.height() * 0.34f;
    float barH = Math.max(2f, 3.2f * density);
    if (barRight > barLeft) {
      accentPaint.setColor(GlassTheme.withAlpha(theme.textPrimary, theme.isLight ? 48 : 56));
      canvas.drawRoundRect(barLeft, cy - barH * 0.5f, barRight, cy + barH * 0.5f, barH, barH,
          accentPaint);
      accentPaint.setColor(theme.accent);
      float fillEnd = barLeft + (barRight - barLeft) * 0.65f;
      canvas.drawRoundRect(barLeft, cy - barH * 0.5f, fillEnd, cy + barH * 0.5f, barH, barH,
          accentPaint);
    }

    canvas.restoreToCount(save);

    // Outer frame border (glowing accent border when selected, delicate glass rim otherwise)
    if (selected) {
      outerRingPaint.setStrokeWidth(2.4f * density);
      outerRingPaint.setColor(theme.accent);
    } else {
      outerRingPaint.setStrokeWidth(1.1f * density);
      outerRingPaint.setColor(GlassTheme.withAlpha(theme.specularTop, theme.isLight ? 180 : 95));
    }
    canvas.drawRoundRect(cardRect, cornerRadius, cornerRadius, outerRingPaint);
  }
}
