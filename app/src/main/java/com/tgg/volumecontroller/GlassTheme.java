package com.tgg.volumecontroller;

import android.graphics.Color;

/**
 * Curated glass color themes shared by MainActivity and FloatingVolumeService.
 * Every theme defines backdrop aurora orbs, translucent glass tints, Fresnel specular
 * rim highlights, accent colors, and readable foreground text colors.
 */
final class GlassTheme {
  static final String ID_CRYSTAL = "crystal";
  static final String ID_AURORA = "aurora";
  static final String ID_SUNSET = "sunset";
  static final String ID_AMETHYST = "amethyst";
  static final String ID_OBSIDIAN = "obsidian";
  static final String ID_EMERALD = "emerald";
  static final String ID_PEARL = "pearl";

  final String id;
  final int nameRes;
  final boolean isLight;

  // Aurora backdrop palette
  final int bgBase;
  final int orb1;
  final int orb2;
  final int orb3;

  // Translucent glass surface RGBs (alpha is computed dynamically from frost percent)
  final int cardTintRgb;
  final int overlayTintRgb;
  final int specularTop;
  final int specularBottom;
  final int rimColor;
  final int glossColor;

  // Semantic & interactive palette
  final int accent;
  final int accentDark;
  final int accentGreen;
  final int accentAmber;
  final int accentRed;

  final int textPrimary;
  final int textSecondary;
  final int trackBg;
  final int rippleColor;

  // Active & idle chip / button glass gradients
  final int activeStart;
  final int activeEnd;
  final int activeStroke;
  final int idleStart;
  final int idleEnd;
  final int idleStroke;

  // Danger stop button glass gradients
  final int dangerStart;
  final int dangerEnd;
  final int dangerStroke;

  // Text colors on active/primary/danger solid-glass buttons
  final int onAccentText;

  private GlassTheme(
      String id,
      int nameRes,
      boolean isLight,
      int bgBase,
      int orb1,
      int orb2,
      int orb3,
      int cardTintRgb,
      int overlayTintRgb,
      int specularTop,
      int specularBottom,
      int rimColor,
      int glossColor,
      int accent,
      int accentDark,
      int accentGreen,
      int accentAmber,
      int accentRed,
      int textPrimary,
      int textSecondary,
      int trackBg,
      int rippleColor,
      int activeStart,
      int activeEnd,
      int activeStroke,
      int idleStart,
      int idleEnd,
      int idleStroke,
      int dangerStart,
      int dangerEnd,
      int dangerStroke,
      int onAccentText) {
    this.id = id;
    this.nameRes = nameRes;
    this.isLight = isLight;
    this.bgBase = bgBase;
    this.orb1 = orb1;
    this.orb2 = orb2;
    this.orb3 = orb3;
    this.cardTintRgb = cardTintRgb;
    this.overlayTintRgb = overlayTintRgb;
    this.specularTop = specularTop;
    this.specularBottom = specularBottom;
    this.rimColor = rimColor;
    this.glossColor = glossColor;
    this.accent = accent;
    this.accentDark = accentDark;
    this.accentGreen = accentGreen;
    this.accentAmber = accentAmber;
    this.accentRed = accentRed;
    this.textPrimary = textPrimary;
    this.textSecondary = textSecondary;
    this.trackBg = trackBg;
    this.rippleColor = rippleColor;
    this.activeStart = activeStart;
    this.activeEnd = activeEnd;
    this.activeStroke = activeStroke;
    this.idleStart = idleStart;
    this.idleEnd = idleEnd;
    this.idleStroke = idleStroke;
    this.dangerStart = dangerStart;
    this.dangerEnd = dangerEnd;
    this.dangerStroke = dangerStroke;
    this.onAccentText = onAccentText;
  }

  private static final GlassTheme CRYSTAL = new GlassTheme(
      ID_CRYSTAL, R.string.theme_crystal, false,
      0xFF050A14, 0xFF1F7EFF, 0xFF6B5BFF, 0xFF00D4FF,
      0x1A2C46, 0x102038,
      0xCCFFFFFF, 0x4D94E2FF, 0x6E8FD9FF, 0x42FFFFFF,
      0xFF7CE2FF, 0xFF14649B, 0xFF2FE082, 0xFFFFB547, 0xFFFF6470,
      0xFFF7FBFF, 0xFFB4C8DE, 0x557CA3C9, 0x55B8F0FF,
      0xCC2CA0E6, 0xBF105692, 0xCC9CE9FF,
      0x66304B70, 0x52182942, 0x529BC2EA,
      0xCCF25E71, 0xC4AD2844, 0xCCFFB3BD,
      0xFFFFFFFF);

  private static final GlassTheme AURORA = new GlassTheme(
      ID_AURORA, R.string.theme_aurora, false,
      0xFF040E10, 0xFF00E5A3, 0xFF00A6FF, 0xFF8B5CFF,
      0x122E34, 0x0B2329,
      0xCCECFFF8, 0x5264FFDA, 0x736AFFCC, 0x40E2FFF4,
      0xFF56FFBC, 0xFF0A6E57, 0xFF42F59B, 0xFFFFC14D, 0xFFFF6B7A,
      0xFFF2FFF9, 0xFFA5D2C7, 0x5257998F, 0x558BFFCE,
      0xCC16B88A, 0xBF0B6C63, 0xCC8AFFD2,
      0x66224F56, 0x52122E36, 0x527CD4C8,
      0xCCEF5C6F, 0xC4A82741, 0xCCFFB3BC,
      0xFFFFFFFF);

  private static final GlassTheme SUNSET = new GlassTheme(
      ID_SUNSET, R.string.theme_sunset, false,
      0xFF140812, 0xFFFF6B57, 0xFFFFB454, 0xFFD93F87,
      0x341D2A, 0x26131E,
      0xCCFFF5ED, 0x55FFB18F, 0x78FFAD8B, 0x42FFF0E5,
      0xFFFFA57E, 0xFF9E3A2F, 0xFF52E59B, 0xFFFFCE66, 0xFFFF5F73,
      0xFFFFF8F3, 0xFFE0BEC5, 0x559E7080, 0x55FFCBB0,
      0xCCF06B58, 0xBF9C2F51, 0xCCFFC6A8,
      0x66563244, 0x522D1827, 0x52E0A2B2,
      0xCCEB4C65, 0xC49C1F38, 0xCCFFB3BF,
      0xFFFFFFFF);

  private static final GlassTheme AMETHYST = new GlassTheme(
      ID_AMETHYST, R.string.theme_amethyst, false,
      0xFF0A0614, 0xFF9B4DFF, 0xFFFF4DA6, 0xFF3E6EFF,
      0x271940, 0x1A102E,
      0xCCF8F0FF, 0x55C996FF, 0x78C899FF, 0x44F2E3FF,
      0xFFCB96FF, 0xFF5A2D9C, 0xFF4BE89E, 0xFFFFC152, 0xFFFF6680,
      0xFFFBF7FF, 0xFFC7B6E0, 0x558569A8, 0x55DFC2FF,
      0xCC8E52E8, 0xBF4F2796, 0xCCDDBEFF,
      0x66402B63, 0x5223163B, 0x52B495DB,
      0xCCEF5475, 0xC4A32046, 0xCCFFB3C4,
      0xFFFFFFFF);

  private static final GlassTheme OBSIDIAN = new GlassTheme(
      ID_OBSIDIAN, R.string.theme_obsidian, false,
      0xFF050608, 0xFF3B4D66, 0xFF283240, 0xFF5B718F,
      0x1A1E24, 0x12151A,
      0xCCF0F6FF, 0x40A8BCD4, 0x5EB8C9DE, 0x36FFFFFF,
      0xFFDCE8F7, 0xFF3F5168, 0xFF47DF94, 0xFFF5B64C, 0xFFFF626E,
      0xFFF5F8FC, 0xFF9EAAB8, 0x52748294, 0x45DCE8F7,
      0xCC5A6C82, 0xBF2E3947, 0xB8C7D6EA,
      0x612E343E, 0x4D171B21, 0x4D8E9BAE,
      0xCCE65363, 0xC49A2438, 0xC4FFAAB4,
      0xFFFFFFFF);

  private static final GlassTheme EMERALD = new GlassTheme(
      ID_EMERALD, R.string.theme_emerald, false,
      0xFF05110B, 0xFF22C572, 0xFF0E9E8C, 0xFF8BE064,
      0x133022, 0x0B2117,
      0xCCEFFFF6, 0x4D78F0B4, 0x706FE6AC, 0x3EE5FFF1,
      0xFF64E8A5, 0xFF136B42, 0xFF4CF09C, 0xFFFFC252, 0xFFFF6470,
      0xFFF4FFF9, 0xFFA9D1BD, 0x525C9476, 0x558FF2BE,
      0xCC1FAA6B, 0xBF0E6642, 0xCC9AF7C6,
      0x66224A36, 0x5212291E, 0x527DC29E,
      0xCCEB5568, 0xC4A3243C, 0xCCFFB3BD,
      0xFFFFFFFF);

  private static final GlassTheme PEARL = new GlassTheme(
      ID_PEARL, R.string.theme_pearl, true,
      0xFFE8F0FA, 0xFF8EC5FF, 0xFFD0B3FF, 0xFFFFBDD2,
      0xFFFFFF, 0xF5F9FF,
      0xF2FFFFFF, 0x80FFFFFF, 0xA6FFFFFF, 0x6EFFFFFF,
      0xFF0A6FD6, 0xFF084B96, 0xFF0E9F58, 0xFFD97706, 0xFFD92D47,
      0xFF0E1D2F, 0xFF48607A, 0x475A7596, 0x330A6FD6,
      0xDE1D82ED, 0xCC0C5BB8, 0xD9FFFFFF,
      0x85FFFFFF, 0x66E4EEF9, 0xB8FFFFFF,
      0xDEEB4960, 0xCCC42442, 0xCCFFFFFF,
      0xFFFFFFFF);

  private static final GlassTheme[] ALL = {
      CRYSTAL, AURORA, SUNSET, AMETHYST, OBSIDIAN, EMERALD, PEARL
  };

  static GlassTheme[] all() {
    return ALL;
  }

  static GlassTheme byId(String id) {
    if (id != null) {
      for (GlassTheme theme : ALL) {
        if (theme.id.equals(id)) {
          return theme;
        }
      }
    }
    return CRYSTAL;
  }

  static int withAlpha(int colorOrRgb, int alpha) {
    int clamped = Math.max(0, Math.min(255, alpha));
    return (clamped << 24) | (colorOrRgb & 0x00FFFFFF);
  }

  static int lerpColor(int a, int b, float t) {
    float f = Math.max(0f, Math.min(1f, t));
    int aa = Color.alpha(a), ar = Color.red(a), ag = Color.green(a), ab = Color.blue(a);
    int ba = Color.alpha(b), br = Color.red(b), bg = Color.green(b), bb = Color.blue(b);
    return Color.argb(
        Math.round(aa + (ba - aa) * f),
        Math.round(ar + (br - ar) * f),
        Math.round(ag + (bg - ag) * f),
        Math.round(ab + (bb - ab) * f));
  }
}
