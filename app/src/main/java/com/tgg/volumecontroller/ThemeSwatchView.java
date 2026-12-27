package com.tgg.volumecontroller;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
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

  private final RectF cardRect = new RectF();
  private final RectF glassPillRect = new RectF();
  private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint orb1Paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint orb2Paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint pillFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint pillRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint accentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint outerRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

  private float orb1X, orb1Y, orb1R, orb2X, orb2Y, orb2R, pillRadius;
  private float barLeft, barRight, barTop, barBottom, barH, barFillEnd, dotCx, dotCy, dotR;

  ThemeSwatchView(Context context, GlassTheme theme) {
    super(context);
    this.theme = theme;
    this.density = context.getResources().getDisplayMetrics().density;
    this.cornerRadius = 16f * density;
    fillPaint.setColor(theme.bgBase);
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
    float px = cardRect.left + cardRect.width() * 0.16f;
    float py = cardRect.top + cardRect.height() * 0.28f;
    glassPillRect.set(px, py, cardRect.right - cardRect.width() * 0.16f,
        cardRect.bottom - cardRect.height() * 0.26f);

    orb1X = cardRect.left + cardRect.width() * 0.18f;
    orb1Y = cardRect.top + cardRect.height() * 0.20f;
    orb1R = Math.max(1f, cardRect.width() * 0.85f);
    orb1Paint.setShader(new RadialGradient(
        orb1X, orb1Y, orb1R,
        GlassTheme.withAlpha(theme.orb1, theme.isLight ? 0xCC : 0xB8),
        GlassTheme.withAlpha(theme.orb1, 0),
        Shader.TileMode.CLAMP));

    orb2X = cardRect.right - cardRect.width() * 0.14f;
    orb2Y = cardRect.bottom - cardRect.height() * 0.16f;
    orb2R = Math.max(1f, cardRect.width() * 0.78f);
    orb2Paint.setShader(new RadialGradient(
        orb2X, orb2Y, orb2R,
        GlassTheme.withAlpha(theme.orb2, theme.isLight ? 0xC4 : 0xAD),
        GlassTheme.withAlpha(theme.orb2, 0),
        Shader.TileMode.CLAMP));

    pillRadius = glassPillRect.height() * 0.42f;
    pillFillPaint.setShader(new LinearGradient(
        glassPillRect.left, glassPillRect.top,
        glassPillRect.left, glassPillRect.bottom,
        GlassTheme.withAlpha(theme.overlayTintRgb, theme.isLight ? 176 : 122),
        GlassTheme.withAlpha(theme.overlayTintRgb, theme.isLight ? 128 : 148),
        Shader.TileMode.CLAMP));
    pillRimPaint.setShader(new LinearGradient(
        glassPillRect.left, glassPillRect.top,
        glassPillRect.right, glassPillRect.bottom,
        new int[] {theme.specularTop, GlassTheme.withAlpha(theme.rimColor, 100), theme.specularBottom},
        new float[] {0f, 0.5f, 1f},
        Shader.TileMode.CLAMP));

    dotCy = glassPillRect.centerY();
    dotCx = glassPillRect.left + glassPillRect.height() * 0.46f;
    dotR = Math.max(3f, glassPillRect.height() * 0.24f);
    barLeft = glassPillRect.left + glassPillRect.height() * 0.85f;
    barRight = glassPillRect.right - glassPillRect.height() * 0.34f;
    barH = Math.max(2f, 3.2f * density);
    barTop = dotCy - barH * 0.5f;
    barBottom = dotCy + barH * 0.5f;
    barFillEnd = barLeft + (barRight - barLeft) * 0.65f;
  }

  @Override
  protected void onDraw(Canvas canvas) {
    if (cardRect.isEmpty()) {
      return;
    }

    // Rounded backdrop + cached aurora shaders (zero clipPath, zero per-frame allocations)
    canvas.drawRoundRect(cardRect, cornerRadius, cornerRadius, fillPaint);
    canvas.drawRoundRect(cardRect, cornerRadius, cornerRadius, orb1Paint);
    canvas.drawRoundRect(cardRect, cornerRadius, cornerRadius, orb2Paint);

    // Mini frosted glass pill inside swatch
    canvas.drawRoundRect(glassPillRect, pillRadius, pillRadius, pillFillPaint);
    canvas.drawRoundRect(glassPillRect, pillRadius, pillRadius, pillRimPaint);

    // Tiny accent dot representing the theme's active volume slider
    accentPaint.setColor(theme.accent);
    canvas.drawCircle(dotCx, dotCy, dotR, accentPaint);

    // Tiny volume bar inside the mini glass pill
    if (barRight > barLeft) {
      accentPaint.setColor(GlassTheme.withAlpha(theme.textPrimary, theme.isLight ? 48 : 56));
      canvas.drawRoundRect(barLeft, barTop, barRight, barBottom, barH, barH, accentPaint);
      accentPaint.setColor(theme.accent);
      canvas.drawRoundRect(barLeft, barTop, barFillEnd, barBottom, barH, barH, accentPaint);
    }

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
