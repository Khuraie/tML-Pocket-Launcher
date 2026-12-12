package app.com.tmlpocket.feature.launcher.ui

import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.Base64
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.com.tmlpocket.feature.mods.TmodReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

internal data class ModLoadSnapshot(
    val active: Boolean = false,
    val reload: Boolean = false,
    val error: Boolean = false,
    val stage: Int = 0,
    val stageFill: Float = 0f,
    val stageLabel: String = "",
    val modId: String = "",
    val modName: String = "",
    val modVersion: String = "",
    val index: Int = 0,
    val total: Int = 0,
    val sub: String = "",
    val cancelling: Boolean = false,
    val percent: Int = -1,
) {
    fun displayTitle(): String {
        if (cancelling) return stageLabel.ifBlank { "Cancelling..." }
        val name = modName.ifBlank { modId }
        return when {
            name.isNotBlank() && modVersion.isNotBlank() -> "$name v$modVersion"
            name.isNotBlank() -> name
            stageLabel.isNotBlank() -> stageLabel
            else -> "Loading Mods..."
        }
    }

    fun readableDetail(): String {
        val label = stageLabel.ifBlank { "Loading Mods" }
        val mod = displayTitle()
        val count = if (index > 0 && total > 0) " ($index/$total)" else ""
        return if (mod.isNotBlank() && mod != label) "$label: $mod$count" else "$label$count"
    }

    fun toBundle(): Bundle = Bundle().apply {
        putBoolean("mod_has", true)
        putBoolean("mod_active", active)
        putBoolean("mod_reload", reload)
        putBoolean("mod_error", error)
        putInt("mod_stage", stage)
        putFloat("mod_stageFill", stageFill)
        putString("mod_stageLabel", stageLabel)
        putString("mod_id", modId)
        putString("mod_name", modName)
        putString("mod_ver", modVersion)
        putInt("mod_index", index)
        putInt("mod_total", total)
        putString("mod_sub", sub)
        putBoolean("mod_cancelling", cancelling)
        putString("detail", readableDetail())
        if (percent in 0..100) putInt("progress", percent)
    }

    companion object {
        fun fromJson(raw: String, progressPercent: Int): ModLoadSnapshot? = runCatching {
            val json = JSONObject(raw)
            ModLoadSnapshot(
                active = json.optBoolean("active", false),
                reload = json.optBoolean("reload", false),
                error = json.optBoolean("error", false),
                stage = json.optInt("stage", 0).coerceIn(0, 4),
                stageFill = json.optDouble("stageFill", 0.0).toFloat().coerceIn(0f, 1f),
                stageLabel = json.optString("stageLabel", ""),
                modId = json.optString("modId", ""),
                modName = json.optString("modName", ""),
                modVersion = json.optString("modVersion", ""),
                index = json.optInt("index", 0).coerceAtLeast(0),
                total = json.optInt("total", 0).coerceAtLeast(0),
                sub = json.optString("sub", ""),
                cancelling = json.optBoolean("cancelling", false),
                percent = progressPercent,
            )
        }.getOrNull()

        fun fromBundle(bundle: Bundle?): ModLoadSnapshot? {
            if (bundle == null || !bundle.getBoolean("mod_has", false)) return null
            return ModLoadSnapshot(
                active = bundle.getBoolean("mod_active", false),
                reload = bundle.getBoolean("mod_reload", false),
                error = bundle.getBoolean("mod_error", false),
                stage = bundle.getInt("mod_stage", 0).coerceIn(0, 4),
                stageFill = bundle.getFloat("mod_stageFill", 0f).coerceIn(0f, 1f),
                stageLabel = bundle.getString("mod_stageLabel", ""),
                modId = bundle.getString("mod_id", ""),
                modName = bundle.getString("mod_name", ""),
                modVersion = bundle.getString("mod_ver", ""),
                index = bundle.getInt("mod_index", 0).coerceAtLeast(0),
                total = bundle.getInt("mod_total", 0).coerceAtLeast(0),
                sub = bundle.getString("mod_sub", ""),
                cancelling = bundle.getBoolean("mod_cancelling", false),
                percent = bundle.getInt("progress", -1),
            )
        }
    }
}

internal data class OrbitModItem(
    val id: String,
    val bitmap: ImageBitmap?,
    val state: OrbitItemState,
)

internal enum class OrbitItemState { DONE, ACTIVE, QUEUED }

internal data class ModIconIndex(
    val enabledOrder: List<String> = emptyList(),
    val icons: Map<String, ImageBitmap?> = emptyMap(),
)

/** Reads enabled mod order and small 64px bitmaps from .tmod archives asynchronously on IO. */
internal object ModLoadIconLoader {
    private const val MAX_ORBIT_ICONS = 8
    private const val MAX_DECODED_ICONS = 40

    fun resolveModsDir(context: android.content.Context, explicitPath: String): String {
        if (explicitPath.isNotBlank() && File(explicitPath).isDirectory) return explicitPath
        return runCatching {
            File(app.com.tmlpocket.feature.installation.GameStorage(context).userData(), "Mods").absolutePath
        }.getOrDefault("")
    }

    private fun collectTmodFiles(modsDir: File): List<File> {
        val out = ArrayList<File>()
        modsDir.listFiles().orEmpty()
            .filter { it.isFile && it.extension.equals("tmod", ignoreCase = true) }
            .sortedBy { it.name }
            .forEach(out::add)
        // Also scan Workshop mod folder next to Mods/ if present
        val workshopRoot = File(modsDir.parentFile, "workshop/content/1281930")
        if (workshopRoot.isDirectory) {
            workshopRoot.walkTopDown().maxDepth(3)
                .filter { it.isFile && it.extension.equals("tmod", ignoreCase = true) }
                .forEach(out::add)
        }
        return out
    }

    suspend fun load(modsDirPath: String): ModIconIndex = withContext(Dispatchers.IO) {
        if (modsDirPath.isBlank()) return@withContext ModIconIndex()
        val dir = File(modsDirPath)
        if (!dir.isDirectory) return@withContext ModIconIndex()

        val enabledIds = readEnabledIds(File(dir, "enabled.json"))
        val tmodFiles = collectTmodFiles(dir)
        val byLowerName = tmodFiles.associateBy { it.nameWithoutExtension.lowercase() }

        val orderedIds = if (enabledIds.isNotEmpty()) {
            enabledIds.distinct()
        } else {
            tmodFiles.map { it.nameWithoutExtension }.distinct().sorted()
        }

        val icons = LinkedHashMap<String, ImageBitmap?>()
        val pending = orderedIds.take(MAX_DECODED_ICONS).toMutableSet()

        // Fast pass: direct filename match
        for (id in pending.toList()) {
            val file = byLowerName[id.lowercase()] ?: continue
            val decoded = decodeTmodIcon(file, setOf(id))
            if (decoded != null) {
                icons[decoded.first] = decoded.second
                pending.remove(id)
                pending.remove(decoded.first)
            }
        }
        // Fallback pass: match by internal .tmod header id (handles renamed / Workshop files)
        if (pending.isNotEmpty()) {
            for (file in tmodFiles) {
                if (pending.isEmpty()) break
                val decoded = decodeTmodIcon(file, pending) ?: continue
                icons[decoded.first] = decoded.second
                pending.remove(decoded.first)
            }
        }
        ModIconIndex(enabledOrder = orderedIds, icons = icons)
    }

    suspend fun loadSingle(modsDirPath: String, modId: String): ImageBitmap? = withContext(Dispatchers.IO) {
        if (modsDirPath.isBlank() || modId.isBlank()) return@withContext null
        val dir = File(modsDirPath)
        if (!dir.isDirectory) return@withContext null
        val tmodFiles = collectTmodFiles(dir)
        val direct = tmodFiles.firstOrNull { it.nameWithoutExtension.equals(modId, ignoreCase = true) }
        if (direct != null) {
            decodeTmodIcon(direct, setOf(modId))?.second?.let { return@withContext it }
        }
        for (file in tmodFiles) {
            val decoded = decodeTmodIcon(file, setOf(modId)) ?: continue
            return@withContext decoded.second
        }
        null
    }

    fun buildOrbitWindow(
        index: ModIconIndex,
        activeModId: String,
        seenOrder: List<String>,
    ): List<OrbitModItem> {
        val combined = LinkedHashSet<String>()
        index.enabledOrder.forEach { combined.add(it) }
        seenOrder.forEach { if (it.isNotBlank() && !it.equals("ModLoader", ignoreCase = true)) combined.add(it) }
        if (activeModId.isNotBlank() && !activeModId.equals("ModLoader", ignoreCase = true)) {
            combined.add(activeModId)
        }
        val list = combined.toList()
        if (list.isEmpty()) return emptyList()

        val activePos = list.indexOfFirst { it.equals(activeModId, ignoreCase = true) }
        val windowIds = if (list.size <= MAX_ORBIT_ICONS) {
            list
        } else {
            val pivot = if (activePos >= 0) activePos else 0
            val start = (pivot - 3).coerceIn(0, list.size - MAX_ORBIT_ICONS)
            list.subList(start, start + MAX_ORBIT_ICONS)
        }

        return windowIds.map { id ->
            val pos = list.indexOf(id)
            val state = when {
                activePos >= 0 && pos == activePos -> OrbitItemState.ACTIVE
                activePos >= 0 && pos < activePos -> OrbitItemState.DONE
                else -> OrbitItemState.QUEUED
            }
            val bmp = index.icons.entries.firstOrNull { it.key.equals(id, ignoreCase = true) }?.value
            OrbitModItem(id = id, bitmap = bmp, state = state)
        }
    }

    private fun readEnabledIds(file: File): List<String> {
        if (!file.isFile) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val id = arr.optString(i).trim()
                    if (id.isNotEmpty()) add(id)
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun decodeTmodIcon(file: File, requested: Set<String>): Pair<String, ImageBitmap>? = runCatching {
        val (id, dataUri) = TmodReader.readIcon(file, requested) ?: return null
        val comma = dataUri.indexOf(',')
        if (comma < 0) return null
        val raw = Base64.decode(dataUri.substring(comma + 1), Base64.DEFAULT)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val sample = Integer.highestOneBit((maxOf(bounds.outWidth, bounds.outHeight) / 80).coerceAtLeast(1))
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size, opts)?.asImageBitmap() ?: return null
        id to bmp
    }.getOrNull()
}

@Composable
internal fun rememberModIconIndex(modsDirPath: String, activeModId: String): ModIconIndex {
    val context = androidx.compose.ui.platform.LocalContext.current
    val resolvedDir = remember(modsDirPath) { ModLoadIconLoader.resolveModsDir(context, modsDirPath) }
    var index by remember(resolvedDir) { mutableStateOf(ModIconIndex()) }
    LaunchedEffect(resolvedDir) {
        index = ModLoadIconLoader.load(resolvedDir)
    }
    LaunchedEffect(resolvedDir, activeModId) {
        if (activeModId.isNotBlank() &&
            !activeModId.equals("ModLoader", ignoreCase = true) &&
            index.icons.keys.none { it.equals(activeModId, ignoreCase = true) }
        ) {
            val bmp = ModLoadIconLoader.loadSingle(resolvedDir, activeModId)
            if (bmp != null) {
                index = index.copy(icons = index.icons + (activeModId to bmp))
            }
        }
    }
    return index
}

private val STAGE_LABELS = listOf("Find", "Load", "Setup", "Content", "Recipes")

private fun modAccentColor(id: String): Color {
    val palette = listOf(
        Color(0xFFEF4444),
        Color(0xFFF97316),
        Color(0xFFA855F7),
        Color(0xFF06B6D4),
        Color(0xFF3B82F6),
        Color(0xFFEC4899),
        Color(0xFFEAB308),
        Color(0xFF22C55E),
    )
    return palette[abs(id.lowercase().hashCode()) % palette.size]
}

@Composable
internal fun AdaptiveOrbitStage(
    aspectRatio: Float,
    hasCustomArtwork: Boolean,
    orbitActive: Boolean,
    orbitItems: List<OrbitModItem>,
    motion: Boolean,
    liquid: Boolean,
    accentColor: Color,
    centerContent: @Composable BoxScope.() -> Unit,
) {
    val ratio = aspectRatio.coerceIn(0.55f, 2.2f)
    // Built-in mascot floats large & unboxed like Stable; custom GIF/MP4 scales adaptively by aspect ratio.
    val (artW, artH) = if (!hasCustomArtwork) {
        126.dp to 112.dp
    } else when {
        ratio > 1.25f -> (92f * ratio).coerceIn(116f, 168f).dp to 92.dp
        ratio < 0.85f -> (106f * ratio).coerceIn(66f, 88f).dp to 106.dp
        else -> 108.dp to 108.dp
    }
    val rx = artW / 2 + 30.dp
    val ry = artH / 2 + 24.dp
    val stageW = (rx + 18.dp) * 2
    val stageH = (ry + 18.dp) * 2

    val orbitAlpha by animateFloatAsState(
        targetValue = if (orbitActive && orbitItems.isNotEmpty()) 1f else 0f,
        animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
        label = "orbitAlpha",
    )

    val angleRad: Float = if (motion && orbitActive && orbitItems.isNotEmpty()) {
        val infinite = rememberInfiniteTransition(label = "orbitLoop")
        val deg by infinite.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 18000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "orbitAngle",
        )
        (deg * PI / 180.0).toFloat()
    } else {
        0f
    }

    val auraScale: Float = if (motion) {
        val pulse = rememberInfiniteTransition(label = "auraPulse")
        val v by pulse.animateFloat(
            initialValue = 0.96f,
            targetValue = 1.06f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "auraScale",
        )
        v
    } else 1f

    Box(
        modifier = Modifier.size(width = stageW, height = stageH),
        contentAlignment = Alignment.Center,
    ) {
        // Soft radial aura behind center artwork
        Box(
            Modifier
                .fillMaxSize()
                .scale(auraScale)
                .background(
                    Brush.radialGradient(
                        colors = if (liquid) listOf(
                            accentColor.copy(alpha = 0.30f),
                            Color(0xFF60D5FF).copy(alpha = 0.12f),
                            Color.Transparent,
                        ) else listOf(
                            accentColor.copy(alpha = 0.24f),
                            Color.Transparent,
                        )
                    )
                )
        )

        // Dashed adaptive ellipse path
        if (orbitAlpha > 0.01f) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(orbitAlpha)
            ) {
                val rxPx = rx.toPx()
                val ryPx = ry.toPx()
                val left = (size.width / 2f) - rxPx
                val top = (size.height / 2f) - ryPx
                drawOval(
                    color = Color.White.copy(alpha = 0.22f),
                    topLeft = Offset(left, top),
                    size = Size(rxPx * 2f, ryPx * 2f),
                    style = Stroke(
                        width = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f),
                    ),
                )
            }
        }

        // Center artwork: unboxed & unclipped for transparent mascot/custom GIFs; rounded corners only for wide/custom media.
        val centerModifier = if (hasCustomArtwork) {
            Modifier
                .size(width = artW, height = artH)
                .clip(RoundedCornerShape(14.dp))
        } else {
            Modifier.size(width = artW, height = artH)
        }
        Box(
            modifier = centerModifier,
            contentAlignment = Alignment.Center,
            content = centerContent,
        )

        // Orbiting .tmod icons along the exact ellipse
        if (orbitAlpha > 0.01f && orbitItems.isNotEmpty()) {
            val count = orbitItems.size
            orbitItems.forEachIndexed { idx, item ->
                val theta = angleRad + (idx.toFloat() / count.toFloat()) * (2f * PI.toFloat()) - (PI.toFloat() / 2f)
                val itemAccent = modAccentColor(item.id)
                val iconScale by animateFloatAsState(
                    targetValue = when (item.state) {
                        OrbitItemState.ACTIVE -> 1.24f
                        OrbitItemState.DONE -> 1.0f
                        OrbitItemState.QUEUED -> 0.90f
                    },
                    animationSpec = tween(220),
                    label = "iconScale",
                )
                val itemAlpha = when (item.state) {
                    OrbitItemState.ACTIVE -> 1f
                    OrbitItemState.DONE -> 0.90f
                    OrbitItemState.QUEUED -> 0.40f
                } * orbitAlpha
                val borderColor = when (item.state) {
                    OrbitItemState.ACTIVE -> Color(0xFFFDE047)
                    OrbitItemState.DONE -> Color(0xFF34D399)
                    OrbitItemState.QUEUED -> Color.White.copy(alpha = 0.22f)
                }
                val borderWidth = if (item.state == OrbitItemState.ACTIVE) 2.dp else 1.dp
                val tileBg = if (item.bitmap != null) Color(0xCC121828) else itemAccent.copy(alpha = 0.85f)

                Box(
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                x = (cos(theta) * rx.toPx()).roundToInt(),
                                y = (sin(theta) * ry.toPx()).roundToInt(),
                            )
                        }
                        .scale(iconScale)
                        .alpha(itemAlpha)
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(tileBg)
                        .border(borderWidth, borderColor, RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (item.bitmap != null) {
                        Image(
                            bitmap = item.bitmap,
                            contentDescription = item.id,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        val initials = item.id.filter { it.isLetterOrDigit() }.take(2).uppercase().ifEmpty { "M" }
                        Text(
                            text = initials,
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun SegmentedModProgressBlock(
    title: String,
    counterText: String,
    subDetail: String,
    percent: Int,
    fraction: Float,
    modLoad: ModLoadSnapshot?,
    skin: String,
    modifier: Modifier = Modifier,
) {
    val liquid = skin == "liquid"
    val colors = MaterialTheme.colorScheme
    val trackShape = RoundedCornerShape(if (skin == "tml") 2.dp else 999.dp)
    val trackColor = if (liquid) Color(0xEA232A42) else colors.surfaceVariant
    val fillBrush = Brush.horizontalGradient(
        colors = if (liquid) listOf(
            Color(0xFFFF8EC7),
            Color(0xFFA78BFA),
            Color(0xFF60D5FF),
        ) else listOf(colors.outline, colors.primary),
    )
    val inkColor = if (liquid) Color(0xFFF6F7FB) else colors.onSurface
    val mutedColor = if (liquid) Color(0xFF9AA8C7) else colors.onSurfaceVariant
    val pctColor = if (liquid) Color(0xFFFFCBE5) else colors.primary
    val doneLabelColor = if (liquid) Color(0xFF93C5FD) else colors.primary.copy(alpha = 0.85f)

    val isModActive = modLoad?.active == true

    Column(
        modifier = modifier.width(360.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Single crisp header row: Title + counter (left) | % (right)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Row(
                modifier = Modifier.weight(1f).padding(end = 10.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = title,
                    color = inkColor,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (counterText.isNotEmpty()) {
                    Text(
                        text = counterText,
                        color = pctColor.copy(alpha = 0.82f),
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                    )
                }
            }
            Text(
                text = "${percent.coerceIn(0, 100)}%",
                color = pctColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
            )
        }

        Spacer(Modifier.height(7.dp))

        // Unified 5-segment milestone bar during mod load, or sleek single bar during pre-mod boot
        if (isModActive && modLoad != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                for (i in 0 until 5) {
                    val targetSeg = when {
                        i < modLoad.stage -> 1f
                        i == modLoad.stage -> modLoad.stageFill.coerceIn(0.08f, 1f)
                        else -> 0f
                    }
                    val animSeg by animateFloatAsState(
                        targetValue = targetSeg,
                        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                        label = "segFill_$i",
                    )
                    Box(
                        Modifier
                            .weight(1f)
                            .height(6.dp)
                            .clip(trackShape)
                            .background(trackColor),
                    ) {
                        if (animSeg > 0.005f) {
                            Box(
                                Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(animSeg)
                                    .clip(trackShape)
                                    .background(fillBrush),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(5.dp))

            // Clean borderless micro stage labels aligned under each segment
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                STAGE_LABELS.forEachIndexed { i, label ->
                    val labelColor = when {
                        i == modLoad.stage -> inkColor
                        i < modLoad.stage -> doneLabelColor
                        else -> mutedColor.copy(alpha = 0.50f)
                    }
                    Text(
                        text = label,
                        color = labelColor,
                        fontSize = 11.sp,
                        fontWeight = if (i == modLoad.stage) FontWeight.SemiBold else FontWeight.Normal,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        } else {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(trackShape)
                    .background(trackColor),
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(fraction.coerceIn(0.02f, 1f))
                        .clip(trackShape)
                        .background(fillBrush),
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        Text(
            text = subDetail.ifBlank { "Preparing game..." },
            color = mutedColor,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
