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
    val info: Color,
    val warn: Color,
    val danger: Color,
    val mark: Color,
)

val WhiteColors = MoriColors(
    bg = Color(0xFFFAFBF9),
    surface = Color(0xFFFFFFFF),
    text = Color(0xFF2B302C),
    muted = Color(0xFF68716A),
    line = Color(0xFFE3E8E3),
    accent = Color(0xFF4A7559),
    accentSoft = Color(0xFFE8F0EA),
    info = Color(0xFF3F6C8F),
    warn = Color(0xFF8F6424),
    danger = Color(0xFFA34B42),
    mark = Color(0xFFE3EBC4),
)

val PaperColors = MoriColors(
    bg = Color(0xFFF5EFE0),
    surface = Color(0xFFFBF7EC),
    text = Color(0xFF3B342A),
    muted = Color(0xFF756A58),
    line = Color(0xFFE2D8C2),
    accent = Color(0xFF647240),
    accentSoft = Color(0xFFE9E5CC),
    info = Color(0xFF4C6A80),
    warn = Color(0xFF8A5F22),
    danger = Color(0xFF9B4A3C),
    mark = Color(0xFFE4DDA6),
)

val DarkColors = MoriColors(
    bg = Color(0xFF121413),
    surface = Color(0xFF1B1E1C),
    text = Color(0xFFC9CEC9),
    muted = Color(0xFF8B938C),
    line = Color(0xFF2A2F2B),
    accent = Color(0xFF8DB89A),
    accentSoft = Color(0xFF233029),
    info = Color(0xFF8AB0CC),
    warn = Color(0xFFD0AC74),
    danger = Color(0xFFD99288),
    mark = Color(0xFF3E472B),
)
