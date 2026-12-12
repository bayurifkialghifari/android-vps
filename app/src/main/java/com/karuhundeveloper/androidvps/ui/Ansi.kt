package com.karuhundeveloper.androidvps.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import com.karuhundeveloper.androidvps.ui.theme.TextPrimary

/**
 * Minimal ANSI renderer for PTY output.
 *
 * It understands the SGR subset used by shells, `ls`, git, apt, and most CLI tools:
 * reset, bold, dim, italic, underline, inverse, 16/256/true-colour foreground and
 * background. Other CSI/OSC sequences (cursor movement, titles, bracketed paste) are
 * dropped because the transcript is rendered as static lines.
 */
private val TerminalInk = Color(0xFF07080A)

private val AnsiPalette = listOf(
    Color(0xFF5C6370), // black
    Color(0xFFE06C75), // red
    Color(0xFF98C379), // green
    Color(0xFFE5C07B), // yellow
    Color(0xFF61AFEF), // blue
    Color(0xFFC678DD), // magenta
    Color(0xFF56B6C2), // cyan
    Color(0xFFABB2BF), // white
    Color(0xFF7F848E), // bright black
    Color(0xFFFF7B86), // bright red
    Color(0xFFB5E890), // bright green
    Color(0xFFFFD68A), // bright yellow
    Color(0xFF82C7FF), // bright blue
    Color(0xFFE29BF0), // bright magenta
    Color(0xFF7FDBE0), // bright cyan
    Color(0xFFFFFFFF), // bright white
)

private data class AnsiState(
    val foreground: Color? = null,
    val background: Color? = null,
    val bold: Boolean = false,
    val dim: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val inverse: Boolean = false,
)

fun ansiAnnotated(raw: String): AnnotatedString {
    if (raw.indexOf('\u001B') < 0) return AnnotatedString(raw)

    val builder = AnnotatedString.Builder()
    var state = AnsiState()
    var runStart = 0
    var index = 0

    fun closeRun(end: Int) {
        if (end <= runStart) return
        val style = spanFor(state)
        if (style != SpanStyle()) builder.addStyle(style, runStart, end)
    }

    while (index < raw.length) {
        val ch = raw[index]
        if (ch != '\u001B') {
            builder.append(ch)
            index++
            continue
        }
        closeRun(builder.length)
        if (index + 1 >= raw.length) break
        when (val kind = raw[index + 1]) {
            '[' -> {
                var end = index + 2
                while (end < raw.length && raw[end] !in '@'..'~') end++
                if (end >= raw.length) {
                    index = raw.length
                    break
                }
                if (raw[end] == 'm') {
                    state = applySgr(state, raw.substring(index + 2, end))
                }
                index = end + 1
            }
            ']' -> {
                var end = index + 2
                while (end < raw.length) {
                    if (raw[end] == '\u0007') {
                        end++
                        break
                    }
                    if (raw[end] == '\u001B' && end + 1 < raw.length && raw[end + 1] == '\\') {
                        end += 2
                        break
                    }
                    end++
                }
                index = end
            }
            '(', ')', '*', '+' -> index += 3
            else -> index += 2
        }
        runStart = builder.length
    }
    closeRun(builder.length)
    return builder.toAnnotatedString()
}

private fun spanFor(state: AnsiState): SpanStyle {
    val fg = when {
        state.inverse -> TerminalInk
        state.foreground != null -> state.foreground
        else -> TextPrimary
    }
    val bg = when {
        state.inverse -> state.foreground ?: TextPrimary
        state.background != null -> state.background
        else -> Color.Unspecified
    }
    return SpanStyle(
        color = if (state.dim) fg.copy(alpha = 0.68f) else fg,
        background = bg,
        fontWeight = if (state.bold) FontWeight.Bold else null,
        fontStyle = if (state.italic) FontStyle.Italic else null,
        textDecoration = if (state.underline) TextDecoration.Underline else null,
    )
}

private fun applySgr(initial: AnsiState, rawParams: String): AnsiState {
    val params = if (rawParams.isEmpty()) {
        listOf(0)
    } else {
        rawParams.split(';').map { it.toIntOrNull() ?: 0 }
    }
    var state = initial
    var i = 0
    while (i < params.size) {
        when (val p = params[i]) {
            0 -> state = AnsiState()
            1 -> state = state.copy(bold = true)
            2 -> state = state.copy(dim = true)
            3 -> state = state.copy(italic = true)
            4 -> state = state.copy(underline = true)
            7 -> state = state.copy(inverse = true)
            22 -> state = state.copy(bold = false, dim = false)
            23 -> state = state.copy(italic = false)
            24 -> state = state.copy(underline = false)
            27 -> state = state.copy(inverse = false)
            30, 31, 32, 33, 34, 35, 36, 37 ->
                state = state.copy(foreground = AnsiPalette[p - 30])
            39 -> state = state.copy(foreground = null)
            40, 41, 42, 43, 44, 45, 46, 47 ->
                state = state.copy(background = AnsiPalette[p - 40])
            49 -> state = state.copy(background = null)
            90, 91, 92, 93, 94, 95, 96, 97 ->
                state = state.copy(foreground = AnsiPalette[8 + p - 90])
            100, 101, 102, 103, 104, 105, 106, 107 ->
                state = state.copy(background = AnsiPalette[8 + p - 100])
            38, 48 -> {
                val isForeground = p == 38
                when {
                    i + 2 < params.size && params[i + 1] == 5 -> {
                        val color = color256(params[i + 2])
                        state = if (isForeground) state.copy(foreground = color)
                        else state.copy(background = color)
                        i += 2
                    }
                    i + 4 < params.size && params[i + 1] == 2 -> {
                        val color = Color(
                            red = params[i + 2].coerceIn(0, 255),
                            green = params[i + 3].coerceIn(0, 255),
                            blue = params[i + 4].coerceIn(0, 255),
                        )
                        state = if (isForeground) state.copy(foreground = color)
                        else state.copy(background = color)
                        i += 4
                    }
                }
            }
        }
        i++
    }
    return state
}

private fun color256(index: Int): Color {
    val n = index.coerceIn(0, 255)
    if (n < 16) return AnsiPalette[n]
    if (n in 16..231) {
        val value = n - 16
        val r = value / 36
        val g = (value % 36) / 6
        val b = value % 6
        fun level(v: Int): Int = if (v == 0) 0 else 55 + v * 40
        return Color(level(r), level(g), level(b))
    }
    val gray = 8 + (n - 232) * 10
    return Color(gray, gray, gray)
}
