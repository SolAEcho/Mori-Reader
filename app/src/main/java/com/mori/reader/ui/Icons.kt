package com.mori.reader.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** 统一的细线图标，24 × 24，线宽 1.5。 */
object MoriIcons {
    val Reading = icon("M12 6c-2-1.5-5-2-8-2v14c3 0 6 .5 8 2c2-1.5 5-2 8-2V4c-3 0-6 .5-8 2zM12 6v14")
    val Folder = icon("M3 6h6l2 2h10v11H3z")
    val Document = icon("M6 3h8l4 4v14H6zM9 12h6M9 16h6")
    val Diagram = icon("M4 4h6v5H4zM14 15h6v5h-6zM7 9v8.5h7")
    val Sheet = icon("M4 5h16v14H4zM4 10h16M4 14.5h16M10 5v14")
    val Image = icon("M4 5h16v14H4zM4 16.5l5-5l4 4l2.5-2.5l4.5 4.5M16.5 9.5a1.2 1.2 0 1 1-2.4 0a1.2 1.2 0 1 1 2.4 0")
    val Search = icon("M17 10.5a6.5 6.5 0 1 1-13 0a6.5 6.5 0 1 1 13 0M15.2 15.2L20 20")
    val Close = icon("M6 6l12 12M18 6L6 18")
    val Settings = icon("M4 7h9.5M18.5 7h1.5M4 17h1.5M10.5 17h9.5M18.5 7a2.5 2.5 0 1 1-5 0a2.5 2.5 0 1 1 5 0M10.5 17a2.5 2.5 0 1 1-5 0a2.5 2.5 0 1 1 5 0")
    val Contents = icon("M4 6h16M4 12h11M4 18h14")
    val Previous = icon("M17.5 6l-6 6l6 6M6.5 6v12")
    val Next = icon("M6.5 6l6 6l-6 6M17.5 6v12")
    val Rotate = icon("M19 5v5h-5M19 10a7.5 7.5 0 1 0 .5 5")
    val Fit = icon("M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5")
    val Down = icon("M6 9.5l6 6l6-6")
    val Right = icon("M9.5 6l6 6l-6 6")
    val Back = icon("M14.5 6l-6 6l6 6")
    val Plus = icon("M12 5v14M5 12h14")
    val Check = icon("M5 12.5l4.5 4.5L19 7.5")

    private fun icon(path: String): ImageVector =
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(
                pathData = addPathNodes(path),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
            .build()
}
