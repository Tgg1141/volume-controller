package com.tgg.volumecontroller;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import java.util.Random;

/**
 * Generates shared micro-frost etched glass noise texture, renders themed aurora backdrops,
 * and applies a fast zero-table 3-pass sliding box blur for genuine frosted glass refraction
 * across API 26-34 with minimal CPU and zero GC churn.
 */
final class GlassBackdrop {
  private static Bitmap cachedNoise;
  private static BitmapShader cachedNoiseShader;
  private static int[] blurPix;
  private static int[] blurTemp;

  private GlassBackdrop() {}

  /**
   * Returns a tiny cached 128x128 seamless luminance noise texture used to simulate
   * real etched/frosted glass grain on all surfaces.
   */
  static Bitmap getNoiseBitmap() {
    if (cachedNoise != null && !cachedNoise.isRecycled()) {
      return cachedNoise;
    }
    final int size = 128;
    int[] pixels = new int[size * size];
    Random rng = new Random(0x61A5501L);
    for (int i = 0; i < pixels.length; i++) {
      // Subtle dual-polarity grain around neutral so it reads well on light & dark glass
      int v = rng.nextInt(256);
      int alpha = 8 + rng.nextInt(14); // 3%..8% grain
      int gray = v > 127 ? 255 : 0;
      pixels[i] = (alpha << 24) | (gray << 16) | (gray << 8) | gray;
    }
    Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
    bmp.setPixels(pixels, 0, size, 0, 0, size, size);
    cachedNoise = bmp;
    return bmp;
  }

  /** Shared static BitmapShader for cards/surfaces that do not shift localMatrix. */
  static BitmapShader getNoiseShader() {
    if (cachedNoiseShader == null || cachedNoise == null || cachedNoise.isRecycled()) {
      cachedNoiseShader = new BitmapShader(
          getNoiseBitmap(), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
    }
    return cachedNoiseShader;
  }

  /**
   * Draws a rich, luminous ambient aurora backdrop for the given theme into the canvas.
   * Uses layered overlapping radial gradients for organic depth behind frosted glass cards.
   */
  static void drawAurora(Canvas canvas, int width, int height, GlassTheme theme) {
    if (width <= 0 || height <= 0) {
      return;
    }
    canvas.drawColor(theme.bgBase);
    Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);

    float minDim = Math.min(width, height);
    float maxDim = Math.max(width, height);
    int a1 = theme.isLight ? 0xB8 : 0x7A;
    int a2 = theme.isLight ? 0xA6 : 0x68;
    int a3 = theme.isLight ? 0x9E : 0x5C;

    // Top-left primary orb
    drawOrb(canvas, paint,
        width * 0.14f, height * 0.10f,
        Math.max(minDim * 0.92f, maxDim * 0.42f),
        GlassTheme.withAlpha(theme.orb1, a1),
        GlassTheme.withAlpha(theme.orb1, 0));

    // Top-right secondary orb
    drawOrb(canvas, paint,
        width * 0.90f, height * 0.22f,
        Math.max(minDim * 0.78f, maxDim * 0.36f),
        GlassTheme.withAlpha(theme.orb2, a2),
        GlassTheme.withAlpha(theme.orb2, 0));

    // Mid-left tertiary orb (gives rich refraction as the user scrolls through cards)
    drawOrb(canvas, paint,
        width * 0.08f, height * 0.56f,
        Math.max(minDim * 0.85f, maxDim * 0.38f),
        GlassTheme.withAlpha(theme.orb3, a3),
        GlassTheme.withAlpha(theme.orb3, 0));

    // Bottom-right accent orb
    drawOrb(canvas, paint,
        width * 0.86f, height * 0.84f,
        Math.max(minDim * 0.95f, maxDim * 0.44f),
        GlassTheme.withAlpha(theme.orb1, theme.isLight ? 0x96 : 0x5A),
        GlassTheme.withAlpha(theme.orb1, 0));

    // Lower center soft bridge orb
    drawOrb(canvas, paint,
        width * 0.45f, height * 0.94f,
        Math.max(minDim * 0.72f, maxDim * 0.32f),
        GlassTheme.withAlpha(theme.orb2, theme.isLight ? 0x7A : 0x42),
        GlassTheme.withAlpha(theme.orb2, 0));
  }

  private static void drawOrb(
      Canvas canvas, Paint paint, float cx, float cy, float radius, int startColor, int endColor) {
    RadialGradient grad = new RadialGradient(
        cx, cy, Math.max(1f, radius),
        new int[] {startColor, GlassTheme.withAlpha(startColor, (startColor >>> 25)), endColor},
        new float[] {0f, 0.45f, 1f},
        Shader.TileMode.CLAMP);
    paint.setShader(grad);
    canvas.drawCircle(cx, cy, radius, paint);
    paint.setShader(null);
  }

  /**
   * Renders a creamy blurred aurora into the caller-supplied reusable bitmap/canvas using a
   * fast zero-allocation 3-pass sliding box blur (Gaussian approximation).
   */
  static void renderBlurredAurora(
      Bitmap bmp, Canvas canvas, GlassTheme theme, int frostPercent) {
    int w = bmp.getWidth();
    int h = bmp.getHeight();
    drawAurora(canvas, w, h, theme);
    int radius = blurRadiusForFrost(frostPercent);
    fastBoxBlur3(bmp, radius);
  }

  static int blurRadiusForFrost(int frostPercent) {
    return Math.max(2, Math.min(9, 2 + Math.round(frostPercent * 0.07f)));
  }

  /** Fast O(w*h) 3-pass sliding-window integer box blur with reusable pixel buffers. */
  private static void fastBoxBlur3(Bitmap bitmap, int radius) {
    if (radius < 1) {
      return;
    }
    int w = bitmap.getWidth();
    int h = bitmap.getHeight();
    int wh = w * h;
    if (blurPix == null || blurPix.length < wh) {
      blurPix = new int[wh];
      blurTemp = new int[wh];
    }
    int[] src = blurPix;
    int[] dst = blurTemp;
    bitmap.getPixels(src, 0, w, 0, 0, w, h);

    // 3 passes approximate a smooth Gaussian without any division table allocation.
    for (int pass = 0; pass < 3; pass++) {
      boxBlurH(src, dst, w, h, radius);
      boxBlurV(dst, src, w, h, radius);
    }

    bitmap.setPixels(src, 0, w, 0, 0, w, h);
  }

  private static void boxBlurH(int[] src, int[] dst, int w, int h, int radius) {
    int div = radius + radius + 1;
    int wm = w - 1;
    for (int y = 0; y < h; y++) {
      int row = y * w;
      int first = src[row];
      int last = src[row + wm];
      int rsum = ((first >> 16) & 0xFF) * (radius + 1);
      int gsum = ((first >> 8) & 0xFF) * (radius + 1);
      int bsum = (first & 0xFF) * (radius + 1);
      for (int i = 1; i <= radius; i++) {
        int p = src[row + Math.min(i, wm)];
        rsum += (p >> 16) & 0xFF;
        gsum += (p >> 8) & 0xFF;
        bsum += p & 0xFF;
      }
      for (int x = 0; x < w; x++) {
        dst[row + x] = 0xFF000000
            | ((rsum / div) << 16)
            | ((gsum / div) << 8)
            | (bsum / div);
        int pIn = (x + radius + 1 <= wm) ? src[row + x + radius + 1] : last;
        int pOut = (x - radius >= 0) ? src[row + x - radius] : first;
        rsum += ((pIn >> 16) & 0xFF) - ((pOut >> 16) & 0xFF);
        gsum += ((pIn >> 8) & 0xFF) - ((pOut >> 8) & 0xFF);
        bsum += (pIn & 0xFF) - (pOut & 0xFF);
      }
    }
  }

  private static void boxBlurV(int[] src, int[] dst, int w, int h, int radius) {
    int div = radius + radius + 1;
    int hm = h - 1;
    for (int x = 0; x < w; x++) {
      int first = src[x];
      int last = src[hm * w + x];
      int rsum = ((first >> 16) & 0xFF) * (radius + 1);
      int gsum = ((first >> 8) & 0xFF) * (radius + 1);
      int bsum = (first & 0xFF) * (radius + 1);
      for (int i = 1; i <= radius; i++) {
        int p = src[Math.min(i, hm) * w + x];
        rsum += (p >> 16) & 0xFF;
        gsum += (p >> 8) & 0xFF;
        bsum += p & 0xFF;
      }
      for (int y = 0; y < h; y++) {
        dst[y * w + x] = 0xFF000000
            | ((rsum / div) << 16)
            | ((gsum / div) << 8)
            | (bsum / div);
        int pIn = (y + radius + 1 <= hm) ? src[(y + radius + 1) * w + x] : last;
        int pOut = (y - radius >= 0) ? src[(y - radius) * w + x] : first;
        rsum += ((pIn >> 16) & 0xFF) - ((pOut >> 16) & 0xFF);
        gsum += ((pIn >> 8) & 0xFF) - ((pOut >> 8) & 0xFF);
        bsum += (pIn & 0xFF) - (pOut & 0xFF);
      }
    }
  }
}
