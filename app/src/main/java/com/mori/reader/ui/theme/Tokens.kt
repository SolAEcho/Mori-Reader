// 由 design/tokens.json 生成，请勿手改。
package com.mori.reader.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

@Immutable
data class MoriColors(
    val bg: Color,
    val surface: Color,
    val text: Color,
    val muted: Color,
    val line: Color,
    val accent: Color,
    val accentSoft: Color,
)

val WhiteColors = MoriColors(
    bg = Color(0xFFFAFBF9),
    surface = Color(0xFFFFFFFF),
    text = Color(0xFF2B302C),
    muted = Color(0xFF68716A),
    line = Color(0xFFE3E8E3),
    accent = Color(0xFF4A7559),
    accentSoft = Color(0xFFE8F0EA),
)

val PaperColors = MoriColors(
    bg = Color(0xFFF5EFE0),
    surface = Color(0xFFFBF7EC),
    text = Color(0xFF3B342A),
    muted = Color(0xFF756A58),
    line = Color(0xFFE2D8C2),
    accent = Color(0xFF647240),
    accentSoft = Color(0xFFE9E5CC),
)

val DarkColors = MoriColors(
    bg = Color(0xFF121413),
    surface = Color(0xFF1B1E1C),
    text = Color(0xFFC9CEC9),
    muted = Color(0xFF8B938C),
    line = Color(0xFF2A2F2B),
    accent = Color(0xFF8DB89A),
    accentSoft = Color(0xFF233029),
)
