package app.com.tmlpocket.feature.launcher.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private data class ResolutionStage(
    val stage: Int,
    val percent: Int,
    val name: String,
    val pixelBlock: Int,
    val sceneScale: Float,
    val desc: String,
    val clarityTitle: String,
    val claritySub: String,
)

private val RESOLUTION_STAGES = listOf(
    ResolutionStage(1, 25, "像素", 6, 6.0f,
        "超低像素负载（小屏 HUD 可能偏紧凑）。",
        "8-bit 粗颗粒像素滑块",
        "约 6% GPU 像素量 · 低配设备极致提帧。"),
    ResolutionStage(2, 40, "复古", 4, 4.2f,
        "轻度像素复古质感，大幅降低 GPU 填充负载。",
        "复古像素步进轨道",
        "约 16% GPU 像素量 · 低发热高流畅。"),
    ResolutionStage(3, 55, "柔和", 3, 2.9f,
        "细腻像素缩放，适合灾厄等大型 Boss 弹幕战。",
        "细腻像素步进清晰度",
        "约 30% GPU 像素量 · 兼顾可读性与帧率余量。"),
    ResolutionStage(4, 70, "均衡", 2, 2.0f,
        "均衡渲染分辨率，稳定 60–120 FPS 游玩。",
        "清晰混合过渡",
        "约 49% GPU 像素量 · 仅一半像素开销，文字清晰。"),
    ResolutionStage(5, 85, "锐利", 1, 1.35f,
        "接近原生锐度，同时削减约 28% 着色负载。",
        "平滑抗锯齿轨道",
        "约 72% GPU 像素量 · 观感接近原生屏幕。"),
    ResolutionStage(6, 100, "原生", 0, 1.0f,
        "原生全屏分辨率，精灵与文字最锐利。",
        "原生高清高光轨道",
        "100% GPU 像素量 · 完整屏幕清晰度。"),
)

internal fun nearestResolutionStageIndex(percent: Int): Int {
    var bestIdx = RESOLUTION_STAGES.lastIndex
    var bestDiff = Int.MAX_VALUE
    RESOLUTION_STAGES.forEachIndexed { i, stage ->
        val d = kotlin.math.abs(stage.percent - percent)
        if (d < bestDiff) {
            bestDiff = d
            bestIdx = i
        }
    }
    return bestIdx
}

internal fun computeEffectiveResolution(
    deviceW: Int,
    deviceH: Int,
    percent: Int,
    fixed1080p: Boolean,
    customEnabled: Boolean,
    customW: Int,
    customH: Int,
): Pair<Int, Int> {
    if (customEnabled && customW > 0 && customH > 0) return customW to customH
    if (fixed1080p) return 2400 to 1080
    val normW = max(deviceW, deviceH).coerceAtLeast(800)
    val normH = min(deviceW, deviceH).coerceAtLeast(480)
    if (percent >= 100) return normW to normH
    val floorW = 480.0
    val floorH = 270.0
    val minScale = max(floorW / normW, floorH / normH)
    val scale = min(1.0, max(percent / 100.0, minScale))
    return min(normW, ceil(normW * scale).toInt()) to min(normH, ceil(normH * scale).toInt())
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MorphingResolutionSlider(
    ui: LauncherUi,
    currentPercent: Int,
    fixed1080p: Boolean,
    customEnabled: Boolean,
    customWidth: Int,
    customHeight: Int,
    onSelectPercent: (Int) -> Unit,
    onSelectPreset1600: () -> Unit,
    onSelectPreset1080p: () -> Unit,
    onEditCustom: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val skin = LocalLauncherSkin.current
    val shape = MaterialTheme.shapes.small
    val btnShape = if (skin == "liquid") RoundedCornerShape(999.dp) else shape
    val context = LocalContext.current
    val metrics = context.resources.displayMetrics
    val devW = max(metrics.widthPixels, metrics.heightPixels).coerceAtLeast(1280)
    val devH = min(metrics.widthPixels, metrics.heightPixels).coerceAtLeast(720)

    val presetKey = when {
        customEnabled && customWidth == 1600 && customHeight == 720 -> "1600x720"
        customEnabled -> "custom"
        fixed1080p -> "1080p"
        else -> null
    }
    var dragIdx by remember(currentPercent, presetKey) {
        mutableIntStateOf(nearestResolutionStageIndex(currentPercent))
    }
    val activeStage = RESOLUTION_STAGES[dragIdx.coerceIn(0, RESOLUTION_STAGES.lastIndex)]
    val (effW, effH) = computeEffectiveResolution(
        devW, devH,
        percent = if (presetKey == null) activeStage.percent else currentPercent,
        fixed1080p = fixed1080p,
        customEnabled = customEnabled,
        customW = customWidth,
        customH = customHeight,
    )
    val gpuPct = (((effW.toLong() * effH.toLong()).toDouble() / (devW.toLong() * devH.toLong()).coerceAtLeast(1L)) * 100.0)
        .roundToInt().coerceIn(1, 200)

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Header row: title + stage badge on left, pixel readout on right
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(ui.t("内部渲染分辨率"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    val badgeText = when (presetKey) {
                        "1600x720" -> ui.t("预设 · 1600×720")
                        "1080p" -> ui.t("预设 · 2400×1080")
                        "custom" -> ui.t("自定义")
                        else -> "${ui.t("档位")} ${activeStage.stage} · ${activeStage.percent}%"
                    }
                    Text(
                        badgeText,
                        Modifier
                            .background(colors.primary, shape)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onPrimary,
                    )
                }
                Text(
                    ui.t(activeStage.desc),
                    fontSize = 12.sp,
                    color = colors.onSurfaceVariant,
                    lineHeight = 16.sp,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    "$effW × $effH",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = colors.onSurface,
                )
                Text(
                    "$gpuPct% ${ui.t("GPU 像素")}",
                    fontSize = 11.sp,
                    color = colors.primary,
                )
            }
        }

        // Morphing Track + Stage Buttons container
        Column(
            Modifier
                .fillMaxWidth()
                .background(colors.surfaceVariant.copy(alpha = 0.35f), shape)
                .border(1.dp, colors.outline, shape)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Interactive Canvas morphing slider
            var widthPx by remember { mutableFloatStateOf(1f) }
            fun pickIndex(x: Float): Int {
                val padX = 16f
                val ratio = ((x - padX) / max(1f, widthPx - padX * 2f)).coerceIn(0f, 1f)
                return (ratio * RESOLUTION_STAGES.lastIndex).roundToInt().coerceIn(0, RESOLUTION_STAGES.lastIndex)
            }

            Box(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            val idx = pickIndex(offset.x)
                            dragIdx = idx
                            onSelectPercent(RESOLUTION_STAGES[idx].percent)
                        }
                    }
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragEnd = { onSelectPercent(RESOLUTION_STAGES[dragIdx].percent) },
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                val idx = pickIndex(change.position.x)
                                if (idx != dragIdx) dragIdx = idx
                            },
                        )
                    },
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    widthPx = size.width
                    drawMorphingTrack(
                        stage = activeStage,
                        stageIndex = dragIdx,
                        stageCount = RESOLUTION_STAGES.size,
                        accent = colors.primary,
                        onAccent = colors.onPrimary,
                        selected = colors.primaryContainer,
                        ink = colors.onSurface,
                        muted = colors.onSurfaceVariant,
                        edge = colors.outline,
                        bg = colors.background,
                        trackBg = colors.surface.copy(alpha = 0.85f),
                    )
                }
            }

            // 6 Stage Quick Buttons
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                RESOLUTION_STAGES.forEachIndexed { idx, st ->
                    val isSelected = presetKey == null && idx == dragIdx
                    val stageShape = if (st.pixelBlock >= 3) RoundedCornerShape(2.dp) else shape
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(stageShape)
                            .background(if (isSelected) colors.primaryContainer else Color.Transparent)
                            .border(
                                if (isSelected) 1.5.dp else 1.dp,
                                if (isSelected) colors.primary else colors.outline,
                                stageShape,
                            )
                            .clickable {
                                dragIdx = idx
                                onSelectPercent(st.percent)
                            }
                            .padding(vertical = 5.dp, horizontal = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            "${st.percent}%",
                            fontSize = 11.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) colors.onSurface else colors.onSurfaceVariant,
                            maxLines = 1,
                        )
                        Text(
                            ui.t(st.name),
                            fontSize = 10.sp,
                            color = if (isSelected) colors.primary else colors.onSurfaceVariant.copy(alpha = 0.8f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // Bottom row: Live clarity preview + Fixed/Custom presets (responsive)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val sideBySide = maxWidth >= 420.dp
            val previewCard: @Composable (Modifier) -> Unit = { mod ->
                Row(
                    mod
                        .background(colors.surfaceVariant.copy(alpha = 0.35f), shape)
                        .border(1.dp, colors.outline, shape)
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Canvas(
                        Modifier
                            .size(width = 104.dp, height = 46.dp)
                            .clip(shape)
                            .border(1.dp, colors.outline, shape),
                    ) {
                        drawClarityScene(activeStage.sceneScale)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            ui.t(activeStage.clarityTitle),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            ui.t(activeStage.claritySub),
                            fontSize = 11.sp,
                            color = colors.onSurfaceVariant,
                            lineHeight = 15.sp,
                        )
                    }
                }
            }
            val presetCard: @Composable (Modifier) -> Unit = { mod ->
                Column(
                    mod
                        .background(colors.surfaceVariant.copy(alpha = 0.35f), shape)
                        .border(1.dp, colors.outline, shape)
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(ui.t("固定 / 自定义预设"), fontSize = 11.sp, color = colors.onSurfaceVariant)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PresetChip("1600×720", presetKey == "1600x720", btnShape, colors, onSelectPreset1600)
                        PresetChip("1080p", presetKey == "1080p", btnShape, colors, onSelectPreset1080p)
                        PresetChip(
                            if (presetKey == "custom") "${customWidth}×${customHeight}" else ui.t("自定义…"),
                            presetKey == "custom",
                            btnShape,
                            colors,
                            onEditCustom,
                        )
                    }
                }
            }
            if (sideBySide) {
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    previewCard(Modifier.weight(1.35f).fillMaxHeight())
                    presetCard(Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    previewCard(Modifier.fillMaxWidth())
                    presetCard(Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun PresetChip(
    label: String,
    active: Boolean,
    shape: Shape,
    colors: androidx.compose.material3.ColorScheme,
    onClick: () -> Unit,
) {
    Text(
        label,
        Modifier
            .clip(shape)
            .background(if (active) colors.primaryContainer else colors.surface)
            .border(if (active) 1.5.dp else 1.dp, if (active) colors.primary else colors.outline, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        color = colors.onSurface,
    )
}

private fun DrawScope.drawMorphingTrack(
    stage: ResolutionStage,
    stageIndex: Int,
    stageCount: Int,
    accent: Color,
    onAccent: Color,
    selected: Color,
    ink: Color,
    muted: Color,
    edge: Color,
    bg: Color,
    trackBg: Color,
) {
    val padX = 16.dp.toPx()
    val cy = size.height / 2f
    val trackW = max(1f, size.width - padX * 2f)
    val t = stageIndex.toFloat() / max(1, stageCount - 1)
    val thumbX = padX + trackW * t

    if (stage.pixelBlock >= 2) {
        // Quantized pixel-art rendering matching stages 1-4 (block sizes 6, 4, 3, 2 dp)
        val unit = (stage.pixelBlock * 0.72f).dp.toPx().coerceAtLeast(2f)
        fun snap(v: Float) = floor(v / unit) * unit
        fun pxRect(gx: Int, gy: Int, gw: Int, gh: Int, color: Color) {
            drawRect(color, Offset(gx * unit, gy * unit), Size(gw * unit, gh * unit))
        }

        val lpX = max(2, (padX / unit).roundToInt())
        val totalCols = max(12, (size.width / unit).toInt())
        val lTrackW = max(6, totalCols - lpX * 2)
        val lcy = max(3, (cy / unit).toInt())
        val lTrackH = max(2, (10.dp.toPx() / unit).roundToInt())
        val topY = lcy - lTrackH / 2
        val lThumbX = (lpX + lTrackW * t).roundToInt()
        val lFillW = max(1, lThumbX - lpX)

        // Outer border + background
        pxRect(lpX - 1, topY - 1, lTrackW + 2, lTrackH + 2, edge)
        pxRect(lpX, topY, lTrackW, lTrackH, trackBg)

        // Filled bar + 1-pixel top bevel highlight
        pxRect(lpX, topY, lFillW, lTrackH, accent)
        pxRect(lpX, topY, lFillW, 1, ink.copy(alpha = 0.85f))

        // Pixel stage notches
        for (i in 0 until stageCount) {
            val nx = (lpX + (lTrackW.toFloat() * i) / (stageCount - 1)).roundToInt()
            val notchColor = if (i <= stageIndex) ink else edge
            pxRect(nx, topY - 2, 1, 1, notchColor)
            pxRect(nx, topY + lTrackH + 1, 1, 1, notchColor)
        }

        // Pixelated stepped square thumb
        val tw = max(4, (22.dp.toPx() / unit).roundToInt())
        val th = max(4, (22.dp.toPx() / unit).roundToInt())
        val tx = lThumbX - tw / 2
        val ty = lcy - th / 2
        pxRect(tx - 1, ty - 1, tw + 2, th + 2, bg)
        pxRect(tx, ty, tw, th, accent)
        pxRect(tx + 1, ty + 1, max(1, tw - 2), 1, ink)
        pxRect(tx + 1, ty + 1, 1, max(1, th - 2), ink)
        pxRect(tx + 1, ty + th - 1, max(1, tw - 1), 1, selected)
        pxRect(lThumbX, lcy, 1, 1, onAccent)
    } else {
        // Stage 5 (Smooth Anti-Aliased) & Stage 6 (Native HD Glossy Specular)
        val isHd = stage.pixelBlock == 0
        val trackH = (if (isHd) 8.dp else 9.dp).toPx()
        val radius = CornerRadius((if (isHd) 4.dp else 3.dp).toPx())

        // Background track
        drawRoundRect(trackBg, Offset(padX, cy - trackH / 2f), Size(trackW, trackH), radius)
        drawRoundRect(edge, Offset(padX, cy - trackH / 2f), Size(trackW, trackH), radius, style = Stroke(1.dp.toPx()))

        // Gradient fill
        val fillW = max(trackH, thumbX - padX)
        val fillBrush = Brush.horizontalGradient(
            colors = listOf(selected, accent, if (isHd) ink else accent.copy(alpha = 0.9f)),
            startX = padX,
            endX = padX + fillW,
        )
        if (isHd) {
            drawRoundRect(
                color = accent.copy(alpha = 0.25f),
                topLeft = Offset(padX - 2.dp.toPx(), cy - trackH / 2f - 2.dp.toPx()),
                size = Size(fillW + 4.dp.toPx(), trackH + 4.dp.toPx()),
                cornerRadius = CornerRadius(6.dp.toPx()),
            )
        }
        drawRoundRect(fillBrush, Offset(padX, cy - trackH / 2f), Size(fillW, trackH), radius)

        // Crisp HD stage tick dots
        val dotR = (if (isHd) 2.2.dp else 2.dp).toPx()
        for (i in 0 until stageCount) {
            val nx = padX + (trackW * i) / (stageCount - 1)
            val activeDot = i <= stageIndex
            drawCircle(
                color = (if (activeDot) onAccent else muted).copy(alpha = if (activeDot) 0.75f else 0.45f),
                radius = dotR,
                center = Offset(nx, cy),
            )
        }

        // Thumb orb
        val thumbR = (if (isHd) 11.5.dp else 10.5.dp).toPx()
        if (isHd) {
            drawCircle(accent.copy(alpha = 0.22f), radius = thumbR + 4.5.dp.toPx(), center = Offset(thumbX, cy))
            val orbBrush = Brush.radialGradient(
                colors = listOf(Color.White, accent, selected),
                center = Offset(thumbX - 3.dp.toPx(), cy - 3.5.dp.toPx()),
                radius = thumbR * 1.15f,
            )
            drawCircle(orbBrush, radius = thumbR, center = Offset(thumbX, cy))
        } else {
            drawCircle(accent, radius = thumbR, center = Offset(thumbX, cy))
        }
        drawCircle(ink, radius = thumbR, center = Offset(thumbX, cy), style = Stroke((if (isHd) 2.dp else 1.5.dp).toPx()))

        if (isHd) {
            drawOval(
                color = Color.White.copy(alpha = 0.72f),
                topLeft = Offset(thumbX - 5.5.dp.toPx(), cy - 6.dp.toPx()),
                size = Size(7.dp.toPx(), 3.6.dp.toPx()),
            )
        }
    }
}

private fun DrawScope.drawClarityScene(sceneScale: Float) {
    val cols = max(14, (64f / sceneScale).roundToInt())
    val rows = max(8, (28f / sceneScale).roundToInt())
    val cw = size.width / cols
    val ch = size.height / rows

    // Pixelated mini Terraria twilight scene
    val groundRow = (rows * 0.72f).roundToInt()
    val grassH = max(1, (rows * 0.11f).roundToInt())
    val treeCol = (cols * 0.22f).roundToInt()
    val slimeCol = (cols * 0.64f).roundToInt()
    val moonCol = (cols * 0.82f).roundToInt()
    val moonRow = (rows * 0.24f).roundToInt()

    for (r in 0 until rows) {
        val skyT = (r.toFloat() / max(1, groundRow)).coerceIn(0f, 1f)
        val skyColor = Color(
            red = (0x10 + (0x5d - 0x10) * skyT) / 255f,
            green = (0x1b + (0x88 - 0x1b) * skyT) / 255f,
            blue = (0x3d + (0xc6 - 0x3d) * skyT) / 255f,
        )
        for (c in 0 until cols) {
            val xRatio = c.toFloat() / cols
            val mountainPeak = when {
                xRatio < 0.26f -> 0.72f - (xRatio / 0.26f) * 0.28f
                xRatio < 0.52f -> 0.44f + ((xRatio - 0.26f) / 0.26f) * 0.24f
                xRatio < 0.76f -> 0.68f - ((xRatio - 0.52f) / 0.24f) * 0.20f
                else -> 0.48f + ((xRatio - 0.76f) / 0.24f) * 0.24f
            }
            val color = when {
                r >= groundRow + grassH -> Color(0xFF6B4423)
                r >= groundRow -> Color(0xFF3FB950)
                // Slime
                kotlin.math.abs(c - slimeCol) <= max(1, cols / 16) && r in (groundRow - max(1, rows / 7)) until groundRow ->
                    Color(0xFF38BDF8)
                // Tree canopy
                kotlin.math.hypot((c - treeCol).toDouble(), (r - rows * 0.40).toDouble()) <= max(1.3, rows * 0.17) ->
                    Color(0xFF2EA043)
                // Tree trunk
                c == treeCol && r in (rows * 0.44f).roundToInt() until groundRow ->
                    Color(0xFF7C4A24)
                // Moon
                kotlin.math.hypot((c - moonCol).toDouble(), (r - moonRow).toDouble()) <= max(1.0, rows * 0.13) ->
                    Color(0xFFFEF08A)
                // Mountain silhouette
                r.toFloat() / rows >= mountainPeak -> Color(0xFF253969)
                else -> skyColor
            }
            drawRect(color, Offset(c * cw, r * ch), Size(cw + 0.6f, ch + 0.6f))
        }
    }

    // Subtle crisp stars on high stages
    if (sceneScale <= 2.9f) {
        val starCoords = listOf(0.15f to 0.18f, 0.36f to 0.12f, 0.56f to 0.22f, 0.68f to 0.14f)
        for ((sx, sy) in starCoords) {
            drawRect(Color.White.copy(alpha = 0.85f), Offset(sx * size.width, sy * size.height), Size(max(1.5f, cw), max(1.5f, ch)))
        }
    }
}
