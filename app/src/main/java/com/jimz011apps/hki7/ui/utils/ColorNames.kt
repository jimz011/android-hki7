package com.jimz011apps.hki7.ui.utils

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.jimz011apps.hki7.R

/*
 * Human colour names for the light dialog, ported from HKI Elements' button card
 * (https://github.com/jimz011/hki-elements, src/hki-button-card.js: _getColorName, _getHueName and
 * _getTempName). HKI Elements is MIT licensed, Copyright (c) 2025 Jimmy (jimz011). The thresholds
 * below are the same as there; only the words are string resources so they can be translated.
 */

/** How strongly saturated a colour is, which picks the word in front of its hue. */
enum class ColorSaturationTier { White, LightGray, Pale, Light, Plain, Bright, Vivid }

data class ColorNameParts(val tier: ColorSaturationTier, @StringRes val hue: Int)

/** [hue] in degrees (0–360) and [saturationPercent] in 0–100, as HKI Elements takes them. */
fun colorNameParts(hue: Float, saturationPercent: Float): ColorNameParts {
    val tier = when {
        saturationPercent < 5f -> ColorSaturationTier.White
        saturationPercent < 15f -> ColorSaturationTier.LightGray
        saturationPercent < 25f -> ColorSaturationTier.Pale
        saturationPercent < 40f -> ColorSaturationTier.Light
        saturationPercent > 90f -> ColorSaturationTier.Vivid
        saturationPercent > 75f -> ColorSaturationTier.Bright
        else -> ColorSaturationTier.Plain
    }
    return ColorNameParts(tier, hueNameRes(hue))
}

@StringRes
fun hueNameRes(hue: Float): Int {
    val h = ((hue % 360f) + 360f) % 360f
    return when {
        h < 10f -> R.string.color_hue_red
        h < 20f -> R.string.color_hue_scarlet
        h < 35f -> R.string.color_hue_orange_red
        h < 50f -> R.string.color_hue_orange
        h < 60f -> R.string.color_hue_gold
        h < 70f -> R.string.color_hue_yellow
        h < 80f -> R.string.color_hue_yellow_green
        h < 100f -> R.string.color_hue_chartreuse
        h < 130f -> R.string.color_hue_green
        h < 150f -> R.string.color_hue_spring_green
        h < 170f -> R.string.color_hue_cyan
        h < 190f -> R.string.color_hue_turquoise
        h < 210f -> R.string.color_hue_sky_blue
        h < 230f -> R.string.color_hue_azure
        h < 250f -> R.string.color_hue_blue
        h < 270f -> R.string.color_hue_indigo
        h < 290f -> R.string.color_hue_purple
        h < 310f -> R.string.color_hue_violet
        h < 330f -> R.string.color_hue_magenta
        h < 345f -> R.string.color_hue_pink
        else -> R.string.color_hue_rose
    }
}

@StringRes
fun colorTemperatureNameRes(kelvin: Int): Int = when {
    kelvin < 2000 -> R.string.color_temp_candle
    kelvin < 2500 -> R.string.color_temp_very_warm
    kelvin < 2900 -> R.string.color_temp_warm_white
    kelvin < 3500 -> R.string.color_temp_soft_white
    kelvin < 4500 -> R.string.color_temp_neutral
    kelvin < 5500 -> R.string.color_temp_cool_white
    kelvin < 6500 -> R.string.color_temp_daylight
    else -> R.string.color_temp_cool_daylight
}

/** Hue (0–360) and saturation (0–100) of an RGB colour. */
fun rgbHueSaturation(rgb: List<Int>): Pair<Float, Float> {
    val hsv = FloatArray(3)
    android.graphics.Color.RGBToHSV(rgb[0].coerceIn(0, 255), rgb[1].coerceIn(0, 255), rgb[2].coerceIn(0, 255), hsv)
    return hsv[0] to hsv[1] * 100f
}

@Composable
fun colorName(rgb: List<Int>?): String {
    if (rgb == null || rgb.size < 3) return stringResource(R.string.color_name_white)
    val (hue, sat) = rgbHueSaturation(rgb)
    val parts = colorNameParts(hue, sat)
    val hueName = stringResource(parts.hue)
    return when (parts.tier) {
        ColorSaturationTier.White -> stringResource(R.string.color_name_white)
        ColorSaturationTier.LightGray -> stringResource(R.string.color_name_light_gray)
        ColorSaturationTier.Pale -> stringResource(R.string.color_name_pale, hueName)
        ColorSaturationTier.Light -> stringResource(R.string.color_name_light, hueName)
        ColorSaturationTier.Plain -> hueName
        ColorSaturationTier.Bright -> stringResource(R.string.color_name_bright, hueName)
        ColorSaturationTier.Vivid -> stringResource(R.string.color_name_vivid, hueName)
    }
}
