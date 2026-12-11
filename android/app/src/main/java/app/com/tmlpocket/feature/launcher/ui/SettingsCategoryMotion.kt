package app.com.tmlpocket.feature.launcher.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateValueAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

internal val settingsIndicatorTravel = tween<Rect>(400, easing = CubicBezierEasing(.32f, .08f, .24f, 1f))
private val slideIn = tween<Float>(460, easing = CubicBezierEasing(.22f, .61f, .36f, 1f))
private val fadeOut = tween<Float>(150, easing = FastOutLinearInEasing)
private val fadeIn = tween<Float>(230, easing = LinearOutSlowInEasing)

private fun DrawScope.drawCategoryFrame(
    bounds: Rect, shape: Shape, fill: Color, line: Color, stroke: Float, scratch: Path,
) {
    if (bounds.isEmpty) return
    translate(bounds.left, bounds.top) {
        val path = when (val outer = shape.createOutline(bounds.size, layoutDirection, this)) {
            is Outline.Rectangle -> scratch.apply { reset(); addRect(outer.rect) }
            is Outline.Rounded -> scratch.apply { reset(); addRoundRect(outer.roundRect) }
            is Outline.Generic -> outer.path
        }
        drawPath(path, fill)
        if (line.alpha > 0f) clipPath(path) {
            // The inner half of this centered stroke supplies the full requested border width.
            drawPath(path, line, style = Stroke(2f * stroke))
        }
    }
}

private class CategoryFeedback(
    val pressed: State<Boolean>, val focused: State<Boolean>, val hovered: State<Boolean>,
) {
    val alpha: Float get() = when {
        pressed.value -> .16f
        focused.value -> .12f
        hovered.value -> .08f
        else -> 0f
    }
}

/** Draw in the scrolling list's own coordinates so the marker also follows scrolling and variable chip widths. */
@Composable
internal fun Modifier.settingsCategoryTrack(
    bounds: Map<String, Rect>, inputs: Map<String, MutableInteractionSource>, selected: String,
    visible: Boolean, compact: Boolean, motion: Boolean, shape: Shape,
    surface: Color, outline: Color, selectedFill: Color, accent: Color,
): Modifier {
    val feedback = inputs.mapValues { (_, input) ->
        CategoryFeedback(input.collectIsPressedAsState(), input.collectIsFocusedAsState(), input.collectIsHoveredAsState())
    }
    val target = bounds[selected]
    val marker = if (motion && target != null) animateValueAsState(
        target, Rect.VectorConverter, settingsIndicatorTravel, label = "settings category selection",
    ) else null
    val scratch = remember { Path() }
    return drawBehind {
        bounds.forEach { (name, rect) ->
            // An unselected tab still needs its own focus cue before the user activates it.
            val alpha = if (visible && name == selected) 0f else feedback.getValue(name).alpha
            if (compact || alpha > 0f) {
                val base = if (compact) surface else Color.Transparent
                val tint = accent.copy(alpha = alpha).compositeOver(base)
                drawCategoryFrame(rect, shape, tint, if (compact) outline else Color.Transparent, 1.dp.toPx(), scratch)
            }
        }
        if (visible) (marker?.value ?: target)?.let { rect ->
            // Bake press/focus/hover into the marker fill so feedback follows every intermediate frame.
            val tint = accent.copy(alpha = feedback.getValue(selected).alpha).compositeOver(selectedFill)
            drawCategoryFrame(rect, shape, tint, accent, 2.dp.toPx(), scratch)
        }
    }
}

/** Only the displayed section owns controls and scroll state. A new request cancels the in-flight transition. */
@Stable
internal class SettingsPaneMotion(initialSection: String?, animate: Boolean) {
    var section by mutableStateOf(initialSection)
        private set
    private val opacity = Animatable(if (animate) 0f else 1f)
    private val rightOffset = Animatable(if (animate) 1f else 0f)
    val alpha get() = opacity.value
    fun offsetPx(width: Int) = (width * rightOffset.value).roundToInt()

    suspend fun show(next: String?, animate: Boolean) {
        if (!animate) {
            section = next
            rightOffset.snapTo(0f)
            opacity.snapTo(1f)
            return
        }
        if (next != section) {
            if (alpha > 0f) opacity.animateTo(0f, fadeOut)
            rightOffset.snapTo(1f)
            section = next
        }
        coroutineScope {
            if (alpha < 1f) launch { opacity.animateTo(1f, fadeIn) }
            if (rightOffset.value > 0f) rightOffset.animateTo(0f, slideIn)
        }
    }
}

@Composable
internal fun rememberSettingsPane(requested: String?, motion: Boolean): SettingsPaneMotion {
    val pane = remember { SettingsPaneMotion(requested, motion) }
    LaunchedEffect(requested, motion) { pane.show(requested, motion) }
    return pane
}

@Composable
internal fun SettingsPaneViewport(
    pane: SettingsPaneMotion, requested: String?, motion: Boolean, content: @Composable (String?) -> Unit,
) {
    val section = if (motion) pane.section else requested
    val placement = if (!motion) Modifier else Modifier.layout { measurable, constraints ->
        val child = measurable.measure(constraints)
        layout(child.width, child.height) {
            // Place the actual controls and their glass tracking bounds together. Positive X is screen right.
            child.placeWithLayer(pane.offsetPx(child.width), 0) {
                alpha = pane.alpha
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
        }
    }
    Box(Modifier.fillMaxWidth().clipToBounds()) {
        Box(placement.blockPopupInput(section != requested)) {
            val glassOpacity = LocalGlassMaterialize.current * if (motion) pane.alpha else 1f
            CompositionLocalProvider(LocalGlassMaterialize provides glassOpacity) {
                key(section) { content(section) }
            }
        }
    }
}
