package com.example.colorgrader

import android.graphics.Color

data class Grade(
    val brightness: Float = 0f, val contrast: Float = 0f, val gamma: Float = 0f, val fade: Float = 0f,
    val saturation: Float = 0f, val vibrance: Float = 0f, val temp: Float = 0f, val tint: Float = 0f,
    val sharpen: Float = 0f, val vignette: Float = 0f, val grain: Float = 0f,
    val shadowColor: Int = 0xFF1E5A8A.toInt(), val shadowAmt: Float = 0f,
    val highColor: Int = 0xFFF2A65A.toInt(), val highAmt: Float = 0f,
)

class Field(val label: String, val min: Float, val max: Float, val get: (Grade) -> Float, val set: (Grade, Float) -> Grade)

val FIELDS = listOf(
    Field("Brightness", -100f, 100f, { it.brightness }, { g, v -> g.copy(brightness = v) }),
    Field("Contrast", -100f, 100f, { it.contrast }, { g, v -> g.copy(contrast = v) }),
    Field("Gamma (midtones)", -100f, 100f, { it.gamma }, { g, v -> g.copy(gamma = v) }),
    Field("Fade (lifted blacks)", 0f, 100f, { it.fade }, { g, v -> g.copy(fade = v) }),
    Field("Saturation", -100f, 100f, { it.saturation }, { g, v -> g.copy(saturation = v) }),
    Field("Vibrance", -100f, 100f, { it.vibrance }, { g, v -> g.copy(vibrance = v) }),
    Field("Temperature", -100f, 100f, { it.temp }, { g, v -> g.copy(temp = v) }),
    Field("Tint", -100f, 100f, { it.tint }, { g, v -> g.copy(tint = v) }),
    Field("Sharpen", 0f, 100f, { it.sharpen }, { g, v -> g.copy(sharpen = v) }),
    Field("Vignette", 0f, 100f, { it.vignette }, { g, v -> g.copy(vignette = v) }),
    Field("Film grain", 0f, 100f, { it.grain }, { g, v -> g.copy(grain = v) }),
)

val PRESETS = listOf(
    "Reset" to Grade(),
    "Cinematic" to Grade(contrast = 18f, saturation = -10f, temp = -8f, fade = 8f, sharpen = 20f, vignette = 25f,
        shadowColor = 0xFF1B6B7A.toInt(), shadowAmt = 35f, highColor = 0xFFF0A15A.toInt(), highAmt = 30f),
    "Warm" to Grade(temp = 35f, tint = 6f, saturation = 8f, contrast = 8f, brightness = 4f),
    "Vivid game" to Grade(saturation = 30f, vibrance = 35f, contrast = 15f, sharpen = 30f),
    "Crisp" to Grade(sharpen = 60f, contrast = 10f, saturation = 10f),
    "Moody" to Grade(contrast = 25f, brightness = -6f, saturation = -15f, vignette = 40f, shadowAmt = 30f),
    "B&W" to Grade(saturation = -100f, contrast = 20f),
)

/** Colour offset for shadows/highlights: (colour - its average) scaled by amount. */
fun tintOffset(color: Int, amt: Float): FloatArray {
    val r = Color.red(color) / 255f; val g = Color.green(color) / 255f; val b = Color.blue(color) / 255f
    val m = (r + g + b) / 3f; val k = 2f * amt / 100f
    return floatArrayOf((r - m) * k, (g - m) * k, (b - m) * k)
}
