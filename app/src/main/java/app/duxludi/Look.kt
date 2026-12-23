package app.duxludi

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RippleConfiguration
import androidx.compose.material3.Shapes
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Page, ink and rubric colours. The rubric marks headings, as the red titles in old manuscripts did. */
enum class Look(val label: String, bg: Long, ink: Long, rubric: Long, raised: Long, val dark: Boolean) {
    Oled("OLED black", 0xFF000000, 0xFFE6DED0, 0xFFF0675A, 0xFF000000, true),
    Vellum("Vellum", 0xFFEFE6D3, 0xFF2A211B, 0xFFA3261C, 0xFFE1D5BC, false),
    Paper("White paper", 0xFFFFFFFF, 0xFF1B1B1B, 0xFFB3261E, 0xFFEDEDED, false),
    Slate("Slate", 0xFF1D2126, 0xFFD5DBE1, 0xFF7FB4E6, 0xFF2B3138, true),
    Midnight("Midnight", 0xFF0B1226, 0xFFD3DAF0, 0xFFE8B45A, 0xFF18213C, true),
    Terminal("Green terminal", 0xFF020A04, 0xFF6FE08A, 0xFFC9F7A5, 0xFF0D1D11, true),
    Amber("Amber terminal", 0xFF0C0700, 0xFFFFB547, 0xFFFFDD9E, 0xFF211603, true),
    Night("Red night light", 0xFF000000, 0xFFC2453A, 0xFFFF7A6B, 0xFF000000, true),
    HandheldGreen("Pocket green", 0xFFC4CFA1, 0xFF1F2A13, 0xFF4B5E1C, 0xFFB2BE8C, false),
    Contrast("High contrast", 0xFF000000, 0xFFFFFFFF, 0xFFFFE14D, 0xFF000000, true),
    Damson("Damson", 0xFF1E1024, 0xFFE9D9EC, 0xFFD98BE0, 0xFF2F1B38, true),
    Moss("Moss", 0xFFDDE3D0, 0xFF232B1E, 0xFF3F6B2E, 0xFFCAD3B9, false),
    Ember("Ember", 0xFF1A0F08, 0xFFF0D9C4, 0xFFFF8A3D, 0xFF2C1B10, true),
    Rose("Rose", 0xFFF6E1E1, 0xFF3A2226, 0xFFA82A4B, 0xFFEBCDCF, false),
    Harbour("Harbour", 0xFF0F2A2E, 0xFFD6E8E6, 0xFFF2B88A, 0xFF193B40, true);

    val bg = Color(bg)
    val ink = Color(ink)
    val rubric = Color(rubric)
    val raised = Color(raised)
    /** Panels in these themes are as black as the page, so an outline marks their edges and the pixels stay off. */
    val flat = bg == raised
    val quiet = this.ink.copy(alpha = 0.68f)

    companion object {
        fun of(name: String) = entries.firstOrNull { it.name == name } ?: Oled
    }
}

val FONTS = linkedMapOf("Serif" to FontFamily.Serif, "Sans" to FontFamily.SansSerif, "Mono" to FontFamily.Monospace)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DuxTheme(look: Look, content: @Composable () -> Unit) {
    val base = if (look.dark) darkColorScheme() else lightColorScheme()
    MaterialTheme(
        colorScheme = base.copy(
            primary = look.rubric, onPrimary = look.bg, background = look.bg, onBackground = look.ink,
            surface = look.bg, onSurface = look.ink, onSurfaceVariant = look.quiet, surfaceVariant = look.raised,
            surfaceContainer = look.raised, surfaceContainerHigh = look.raised, surfaceContainerHighest = look.raised,
            surfaceContainerLow = look.raised, outline = look.ink.copy(alpha = 0.45f), outlineVariant = look.ink.copy(alpha = 0.18f),
            secondaryContainer = look.rubric.copy(alpha = 0.22f), onSecondaryContainer = look.ink, secondary = look.rubric,
        ),
        shapes = Shapes(small = RoundedCornerShape(4.dp), medium = RoundedCornerShape(6.dp), large = RoundedCornerShape(8.dp), extraLarge = RoundedCornerShape(10.dp)),
    ) {
        // The controller moves a highlight around, and the usual one is too faint to follow on a small screen.
        CompositionLocalProvider(LocalRippleConfiguration provides RippleConfiguration(look.rubric, RippleAlpha(draggedAlpha = 0.16f, focusedAlpha = 0.38f, hoveredAlpha = 0.08f, pressedAlpha = 0.16f)), content = content)
    }
}

/** The background of a panel, row or tile. */
@Composable
fun Modifier.raised(shape: Shape = RectangleShape): Modifier {
    val colors = MaterialTheme.colorScheme
    val back = clip(shape).background(colors.surfaceVariant)
    return if (colors.surfaceVariant != colors.background) back else back.border(1.dp, colors.outlineVariant, shape)
}

/** The outline a menu or dialog needs when it is as black as what is behind it. */
@Composable
fun edge(): BorderStroke? = MaterialTheme.colorScheme.let { if (it.surfaceVariant == it.background) BorderStroke(1.dp, it.outline) else null }

@Composable
fun Modifier.dialogEdge(): Modifier = edge()?.let { border(it, MaterialTheme.shapes.extraLarge) } ?: this

/** Every theme as a sample of its own page. */
@Composable
fun ThemePicker(modifier: Modifier = Modifier, sample: Dp = 104.dp) {
    val picked = Look.of(Library.settings.theme)
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Look.entries.forEach { look ->
            val shape = RoundedCornerShape(6.dp)
            Column(
                Modifier.width(sample).clip(shape).background(look.bg)
                    .border(if (look == picked) 2.dp else 1.dp, if (look == picked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, shape)
                    .selectable(look == picked, role = Role.RadioButton) { Library.update(Library.settings.copy(theme = look.name)) }.padding(10.dp, 8.dp),
            ) {
                Text("1. Start", color = look.rubric, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(tr(look.label), color = look.ink, fontSize = 12.sp, lineHeight = 15.sp, minLines = 2)
            }
        }
    }
}

object Icons {
    private fun icon(path: String) = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(addPathNodes(path), fill = SolidColor(Color.Black)).build()

    val Back = icon("M20,11H7.83l5.59,-5.59L12,4l-8,8 8,8 1.41,-1.41L7.83,13H20z")
    val Contents = icon("M3,9h14V7H3v2zM3,13h14v-2H3v2zM3,17h14v-2H3v2zM19,17h2v-2h-2v2zM19,7v2h2V7h-2zM19,13h2v-2h-2v2z")
    val Search = icon("M15.5,14h-0.79l-0.28,-0.27C15.41,12.59 16,11.11 16,9.5 16,5.91 13.09,3 9.5,3S3,5.91 3,9.5 5.91,16 9.5,16c1.61,0 3.09,-0.59 4.23,-1.57l0.27,0.28v0.79l5,4.99L20.49,19l-4.99,-5zM9.5,14C7.01,14 5,11.99 5,9.5S7.01,5 9.5,5 14,7.01 14,9.5 11.99,14 9.5,14z")
    val Bookmark = icon("M17,3H7C5.9,3 5,3.9 5,5v16l7,-3 7,3V5C19,3.9 18.1,3 17,3z")
    val More = icon("M12,8c1.1,0 2,-0.9 2,-2s-0.9,-2 -2,-2 -2,0.9 -2,2 0.9,2 2,2zM12,10c-1.1,0 -2,0.9 -2,2s0.9,2 2,2 2,-0.9 2,-2 -0.9,-2 -2,-2zM12,16c-1.1,0 -2,0.9 -2,2s0.9,2 2,2 2,-0.9 2,-2 -0.9,-2 -2,-2z")
    val Swap = icon("M16,17.01V10h-2v7.01h-3L15,21l4,-3.99h-3zM9,3L5,6.99h3V14h2V6.99h3L9,3z")
    val Previous = icon("M15.41,7.41L14,6l-6,6 6,6 1.41,-1.41L10.83,12z")
    val Next = icon("M10,6L8.59,7.41 13.17,12l-4.58,4.59L10,18l6,-6z")
    val Close = icon("M19,6.41L17.59,5 12,10.59 6.41,5 5,6.41 10.59,12 5,17.59 6.41,19 12,13.41 17.59,19 19,17.59 13.41,12z")
    val Add = icon("M19,13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z")
    val Tune = icon("M3,17v2h6v-2H3zM3,5v2h10V5H3zM13,21v-2h8v-2h-8v-2h-2v6h2zM7,9v2H3v2h4v2h2V9H7zM21,13v-2H11v2h10zM15,9h2V7h4V5h-4V3h-2v6z")
    val Theme = icon("M12,2a10,10 0,1 0,0,20a10,10 0,1 0,0,-20zM12,20V4a8,8 0,0 1,0,16z")
    val Undo = icon("M12.5,8c-2.65,0 -5.05,0.99 -6.9,2.6L2,7v9h9l-3.62,-3.62c1.39,-1.16 3.16,-1.88 5.12,-1.88 3.54,0 6.55,2.31 7.6,5.5l2.37,-0.78C21.08,11.03 17.15,8 12.5,8z")
    val Ask = icon("M20,2H4c-1.1,0 -2,0.9 -2,2v18l4,-4h14c1.1,0 2,-0.9 2,-2V4C22,2.9 21.1,2 20,2zM20,16H5.17L4,17.17V4h16V16zM7,9h10v2H7zM7,12h7v2H7zM7,6h10v2H7z")
    val Link = icon("M3.9,12c0,-1.71 1.39,-3.1 3.1,-3.1h4V7H7c-2.76,0 -5,2.24 -5,5s2.24,5 5,5h4v-1.9H7c-1.71,0 -3.1,-1.39 -3.1,-3.1zM8,13h8v-2H8v2zM17,7h-4v1.9h4c1.71,0 3.1,1.39 3.1,3.1s-1.39,3.1 -3.1,3.1h-4V17h4c2.76,0 5,-2.24 5,-5s-2.24,-5 -5,-5z")
    val Pen = icon("M3,17.25V21h3.75L17.81,9.94l-3.75,-3.75L3,17.25zM20.71,7.04c0.39,-0.39 0.39,-1.02 0,-1.41l-2.34,-2.34c-0.39,-0.39 -1.02,-0.39 -1.41,0l-1.83,1.83 3.75,3.75 1.83,-1.83z")
}

/** A square icon button that is easy to hit with a thumb on a small screen. */
@Composable
fun Tool(icon: ImageVector, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, tint: Color? = null, onClick: () -> Unit) {
    Box(
        modifier.size(48.dp).clip(RoundedCornerShape(6.dp)).clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
            .alpha(if (enabled) 1f else 0.35f),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = label, tint = tint ?: MaterialTheme.colorScheme.onSurface) }
}
