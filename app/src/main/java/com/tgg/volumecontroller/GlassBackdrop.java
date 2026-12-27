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
 * and applies a fast pure-Java StackBlur for genuine frosted glass refraction across API 26-34.
 */
final class GlassBackdrop {
  private static Bitmap cachedNoise;
  private static BitmapShader cachedNoiseShader;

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
   * Produces a creamy blurred copy of the aurora backdrop bitmap using a fast in-place StackBlur.
   * Works identically across Android 8.0 through 14 with zero RenderScript dependency.
   */
  static Bitmap createBlurredAurora(int targetW, int targetH, GlassTheme theme, int frostPercent) {
    int scaledW = Math.max(84, Math.min(144, targetW / 5));
    int scaledH = Math.max(84, Math.round(scaledW * (targetH / (float) Math.max(1, targetW))));
    Bitmap bmp = Bitmap.createBitmap(scaledW, scaledH, Bitmap.Config.ARGB_8888);
    Canvas canvas = new Canvas(bmp);
    drawAurora(canvas, scaledW, scaledH, theme);
    int radius = blurRadiusForFrost(frostPercent);
    stackBlur(bmp, radius);
    return bmp;
  }

  static int blurRadiusForFrost(int frostPercent) {
    return Math.max(4, Math.min(20, 4 + Math.round(frostPercent * 0.16f)));
  }

  /** Fast Mario Klingemann StackBlur adapted for ARGB_8888 bitmaps. */
  private static void stackBlur(Bitmap bitmap, int radius) {
    if (radius < 1) {
      return;
    }
    int w = bitmap.getWidth();
    int h = bitmap.getHeight();
    int[] pix = new int[w * h];
    bitmap.getPixels(pix, 0, w, 0, 0, w, h);

    int wm = w - 1;
    int hm = h - 1;
    int wh = w * h;
    int div = radius + radius + 1;

    int[] r = new int[wh];
    int[] g = new int[wh];
    int[] b = new int[wh];
    int rsum, gsum, bsum, x, y, i, p, yp, yi, yw;
    int[] vmin = new int[Math.max(w, h)];

    int divsum = (div + 1) >> 1;
    divsum *= divsum;
    int[] dv = new int[256 * divsum];
    for (i = 0; i < 256 * divsum; i++) {
      dv[i] = i / divsum;
    }

    yw = yi = 0;
    int[][] stack = new int[div][3];
    int stackpointer;
    int stackstart;
    int[] sir;
    int rbs;
    int r1 = radius + 1;
    int routsum, goutsum, boutsum;
    int rinsum, ginsum, binsum;

    for (y = 0; y < h; y++) {
      rinsum = ginsum = binsum = routsum = goutsum = boutsum = rsum = gsum = bsum = 0;
      for (i = -radius; i <= radius; i++) {
        p = pix[yi + Math.min(wm, Math.max(i, 0))];
        sir = stack[i + radius];
        sir[0] = (p & 0xFF0000) >> 16;
        sir[1] = (p & 0x00FF00) >> 8;
        sir[2] = p & 0x0000FF;
        rbs = r1 - Math.abs(i);
        rsum += sir[0] * rbs;
        gsum += sir[1] * rbs;
        bsum += sir[2] * rbs;
        if (i > 0) {
          rinsum += sir[0];
          ginsum += sir[1];
          binsum += sir[2];
        } else {
          routsum += sir[0];
          goutsum += sir[1];
          boutsum += sir[2];
        }
      }
      stackpointer = radius;

      for (x = 0; x < w; x++) {
        r[yi] = dv[rsum];
        g[yi] = dv[gsum];
        b[yi] = dv[bsum];

        rsum -= routsum;
        gsum -= goutsum;
        bsum -= boutsum;

        stackstart = stackpointer - radius + div;
        sir = stack[stackstart % div];

        routsum -= sir[0];
        goutsum -= sir[1];
        boutsum -= sir[2];

        if (y == 0) {
          vmin[x] = Math.min(x + radius + 1, wm);
        }
        p = pix[yw + vmin[x]];

        sir[0] = (p & 0xFF0000) >> 16;
        sir[1] = (p & 0x00FF00) >> 8;
        sir[2] = p & 0x0000FF;

        rinsum += sir[0];
        ginsum += sir[1];
        binsum += sir[2];

        rsum += rinsum;
        gsum += ginsum;
        bsum += binsum;

        stackpointer = (stackpointer + 1) % div;
        sir = stack[stackpointer % div];

        routsum += sir[0];
        goutsum += sir[1];
        boutsum += sir[2];

        rinsum -= sir[0];
        ginsum -= sir[1];
        binsum -= sir[2];

        yi++;
      }
      yw += w;
    }

    for (x = 0; x < w; x++) {
      rinsum = ginsum = binsum = routsum = goutsum = boutsum = rsum = gsum = bsum = 0;
      yp = -radius * w;
      for (i = -radius; i <= radius; i++) {
        yi = Math.max(0, yp) + x;
        sir = stack[i + radius];
        sir[0] = r[yi];
        sir[1] = g[yi];
        sir[2] = b[yi];
        rbs = r1 - Math.abs(i);
        rsum += r[yi] * rbs;
        gsum += g[yi] * rbs;
        bsum += b[yi] * rbs;
        if (i > 0) {
          rinsum += sir[0];
          ginsum += sir[1];
          binsum += sir[2];
        } else {
          routsum += sir[0];
          goutsum += sir[1];
          boutsum += sir[2];
        }
        if (i < hm) {
          yp += w;
        }
      }
      yi = x;
      stackpointer = radius;
      for (y = 0; y < h; y++) {
        pix[yi] = (0xFF000000 & pix[yi]) | (dv[rsum] << 16) | (dv[gsum] << 8) | dv[bsum];

        rsum -= routsum;
        gsum -= goutsum;
        bsum -= boutsum;

        stackstart = stackpointer - radius + div;
        sir = stack[stackstart % div];

        routsum -= sir[0];
        goutsum -= sir[1];
        boutsum -= sir[2];

        if (x == 0) {
          vmin[y] = Math.min(y + r1, hm) * w;
        }
        p = x + vmin[y];

        sir[0] = r[p];
        sir[1] = g[p];
        sir[2] = b[p];

        rinsum += sir[0];
        ginsum += sir[1];
        binsum += sir[2];

        rsum += rinsum;
        gsum += ginsum;
        bsum += binsum;

        stackpointer = (stackpointer + 1) % div;
        sir = stack[stackpointer];

        routsum += sir[0];
        goutsum += sir[1];
        boutsum += sir[2];

        rinsum -= sir[0];
        ginsum -= sir[1];
        binsum -= sir[2];

        yi += w;
      }
    }

    bitmap.setPixels(pix, 0, w, 0, 0, w, h);
  }
}
