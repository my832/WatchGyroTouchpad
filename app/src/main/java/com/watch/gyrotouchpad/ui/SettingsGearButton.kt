package com.watch.gyrotouchpad.ui

import android.content.Context
import android.graphics.Path
import kotlin.math.cos
import kotlin.math.sin

internal class SettingsGearButton(context: Context) :
    SettingsGlyph(context, gearOutline(), UiTheme.accentText())

private fun gearOutline() = Path().apply {
    // Same 24-unit grid, rounded joins and stroke as the settings menu.
    for (i in 0 until 8) {
        fun point(degrees: Double, radius: Double) {
            val angle = Math.toRadians(45.0 * i + degrees)
            val x = (12 + radius * cos(angle)).toFloat()
            val y = (12 + radius * sin(angle)).toFloat()
            if (isEmpty) moveTo(x, y) else lineTo(x, y)
        }
        point(-13.0, 8.0)
        point(-8.0, 10.3)
        point(8.0, 10.3)
        point(13.0, 8.0)
    }
    close()
    addCircle(12f, 12f, 3.3f, Path.Direction.CW)
}
