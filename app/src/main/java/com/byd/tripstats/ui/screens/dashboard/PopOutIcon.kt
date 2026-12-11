package com.byd.tripstats.ui.screens.dashboard

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * "Float it": a screen with an arrow into the small window in its corner, the picture-in-picture
 * sign phones use (Material Symbols has it as "pip"; the icon set the app bundles doesn't). Drawn in
 * one colour: [androidx.compose.material3.Icon] tints it like any other.
 */
internal val PopOutIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "PopOut",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        val line = SolidColor(Color.Black)
        // The screen, open at its bottom-right corner where the small window sits.
        path(
            stroke = line,
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(10f, 19f)
            lineTo(5.5f, 19f)
            quadTo(3f, 19f, 3f, 16.5f)
            lineTo(3f, 6.5f)
            quadTo(3f, 4f, 5.5f, 4f)
            lineTo(18.5f, 4f)
            quadTo(21f, 4f, 21f, 6.5f)
            lineTo(21f, 10f)
        }
        // The arrow, into the small window.
        path(
            stroke = line,
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(6.5f, 7.5f)
            lineTo(10.5f, 11.5f)
            moveTo(10.5f, 8.3f)
            lineTo(10.5f, 11.5f)
            lineTo(7.3f, 11.5f)
        }
        // The small window, filled.
        path(fill = line) {
            moveTo(14f, 12.5f)
            lineTo(20.5f, 12.5f)
            quadTo(22f, 12.5f, 22f, 14f)
            lineTo(22f, 18.5f)
            quadTo(22f, 20f, 20.5f, 20f)
            lineTo(14f, 20f)
            quadTo(12.5f, 20f, 12.5f, 18.5f)
            lineTo(12.5f, 14f)
            quadTo(12.5f, 12.5f, 14f, 12.5f)
            close()
        }
    }.build()
}
