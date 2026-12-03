package io.github.podplayer

import androidx.compose.ui.graphics.Color

enum class Layout { RING, ROW, WHEEL }

class ModelColor(val name: String, val body: Color, val wheel: Color, val center: Color, val glyph: Color)

class ScreenStyle(
    val bg: Color,
    val fg: Color,
    val headerBg: Color,
    val selBg: Color,
    val selBg2: Color,
    val selFg: Color,
    val color: Boolean,
)

class IpodModel(
    val name: String,
    val year: String,
    val layout: Layout,
    val screen: ScreenStyle?,
    val aspect: Float,        // body width / height
    val screenW: Float,       // screen width as fraction of body width
    val screenWeight: Float,  // share of body height used by the screen block
    val wheelFrac: Float,     // wheel diameter as fraction of body width
    val metal: Boolean,
    val colors: List<ModelColor>,
)

private fun c(n: String, body: Long, wheel: Long, center: Long, glyph: Long) =
    ModelColor(n, Color(body), Color(wheel), Color(center), Color(glyph))

private fun lcd(bg: Long, fg: Long): ScreenStyle {
    val b = Color(bg)
    val f = Color(fg)
    return ScreenStyle(b, f, b, f, f, b, false)
}

private val COLOR_UI = ScreenStyle(
    bg = Color.White,
    fg = Color(0xFF111111),
    headerBg = Color(0xFFD9DEE5),
    selBg = Color(0xFF6DAEF7),
    selBg2 = Color(0xFF1B5FCB),
    selFg = Color.White,
    color = true,
)

private val WHITE = c("White", 0xFFF3F3EF, 0xFFEDEDE9, 0xFFF7F7F4, 0xFF8E8E8E)
private val U2 = c("U2 Black/Red", 0xFF1A1A1C, 0xFFC4161C, 0xFF1A1A1C, 0xFFF1F1F1)
private val BLACK = c("Black", 0xFF1D1D1F, 0xFF29292C, 0xFF29292C, 0xFFD9D9DC)

private val MINI = listOf(
    c("Silver", 0xFFC8CACC, 0xFFD6D8DA, 0xFFD6D8DA, 0xFF676B70),
    c("Gold", 0xFFE5CE94, 0xFFEDDDB0, 0xFFEDDDB0, 0xFF8A7A4E),
    c("Pink", 0xFFF3A9C2, 0xFFF7BFD2, 0xFFF7BFD2, 0xFF9B5A70),
    c("Blue", 0xFF8BBCEB, 0xFFA5CBEF, 0xFFA5CBEF, 0xFF4D7396),
    c("Green", 0xFFA9D86E, 0xFFBCE38A, 0xFFBCE38A, 0xFF5E8038),
)

private val ALU = listOf(
    c("Silver", 0xFFD2D4D6, 0xFFDEE0E2, 0xFFDEE0E2, 0xFF6A6E73),
    c("Blue", 0xFF63B6E8, 0xFF84C6EE, 0xFF84C6EE, 0xFF2F6E96),
    c("Green", 0xFF9ED35A, 0xFFB4DE7C, 0xFFB4DE7C, 0xFF5B8A2B),
    c("Pink", 0xFFF277A4, 0xFFF59AB9, 0xFFF59AB9, 0xFF9A3F63),
    c("Red", 0xFFD7323A, 0xFFE0565C, 0xFFE0565C, 0xFF7F161B),
)

val MODELS: List<IpodModel> = listOf(
    IpodModel("iPod 1G", "2001", Layout.RING, lcd(0xFFB9C7AB, 0xFF1D2A1B), 0.60f, 0.84f, 0.40f, 0.78f, false, listOf(WHITE)),
    IpodModel("iPod 3G", "2003", Layout.ROW, lcd(0xFFD3E2F0, 0xFF0C1E31), 0.60f, 0.84f, 0.40f, 0.74f, false, listOf(WHITE)),
    IpodModel("iPod 4G", "2004", Layout.WHEEL, lcd(0xFFDDE3E7, 0xFF14181B), 0.60f, 0.84f, 0.40f, 0.82f, false, listOf(WHITE, U2)),
    IpodModel("iPod mini", "2004", Layout.WHEEL, lcd(0xFFC8D1D6, 0xFF10181C), 0.58f, 0.74f, 0.34f, 0.84f, true, MINI),
    IpodModel("iPod photo", "2004", Layout.WHEEL, COLOR_UI, 0.60f, 0.86f, 0.40f, 0.82f, false, listOf(WHITE, U2)),
    IpodModel("iPod video", "2005", Layout.WHEEL, COLOR_UI, 0.585f, 0.86f, 0.40f, 0.82f, false, listOf(WHITE, BLACK)),
    IpodModel("iPod nano 1G", "2005", Layout.WHEEL, COLOR_UI, 0.50f, 0.80f, 0.30f, 0.74f, false, listOf(WHITE, BLACK)),
    IpodModel("iPod nano 2G", "2006", Layout.WHEEL, COLOR_UI, 0.52f, 0.78f, 0.30f, 0.76f, true, ALU),
    IpodModel(
        "iPod classic", "2007", Layout.WHEEL, COLOR_UI, 0.585f, 0.86f, 0.40f, 0.82f, true,
        listOf(
            c("Silver", 0xFFCBCDD0, 0xFFF1F1F2, 0xFFF1F1F2, 0xFF8B8E92),
            c("Black", 0xFF222224, 0xFF1A1A1C, 0xFF1A1A1C, 0xFFC9C9CC),
        ),
    ),
    IpodModel("iPod nano 3G", "2007", Layout.WHEEL, COLOR_UI, 0.74f, 0.88f, 0.46f, 0.64f, true, ALU),
    IpodModel("iPod shuffle 2G", "2006", Layout.WHEEL, null, 0.80f, 0.0f, 0.0f, 0.86f, true, ALU),
)
