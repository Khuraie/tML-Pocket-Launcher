package app.com.tmlpocket.feature.launcher.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import kotlin.math.roundToInt

@Composable
internal fun GuidedSetupPeDialog(ui: LauncherUi, detected: JSONObject) {
    val version = detected.optString("version").ifBlank { "PE" }
    LauncherAlertDialog(
        onDismissRequest = { ui.dismissGuidedPePromptToManual() },
        title = { Text(ui.t("检测到兼容的 Terraria PE")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    ui.t("已检测到本机安装的兼容 Terraria PE（{version}），是否自动转换游戏资源？")
                        .replace("{version}", version),
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
                Text(
                    ui.t("如果不转换，你也可以留在当前页面手动导入 Steam、GOG 或本地资源。"),
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        dismissButton = {
            LauncherButton(onClick = { ui.dismissGuidedPePromptToManual() }) {
                Text(ui.t("手动导入"))
            }
        },
        confirmButton = {
            LauncherButton(onClick = { ui.startGuidedPeConvert(detected) }, highlighted = true) {
                Text(ui.t("转换资源"))
            }
        },
    )
}

@Composable
internal fun FullScreenPeConversionScreen(ui: LauncherUi) {
    BackHandler {
        ui.action("cancel", params("operation" to "terraria.mobile.convert"))
    }
    val rawProgress = ui.state.optInt("progress", -1)
    val clampedProgress = rawProgress.coerceIn(0, 100)
    val animatedFraction by animateFloatAsState(
        targetValue = if (rawProgress < 0) 0.05f else clampedProgress / 100f,
        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
        label = "peConversionProgress",
    )
    val detail = ui.state.optString("message").ifBlank { ui.t("正在准备转换 Terraria PE 资源…") }
    val liquid = LocalLauncherSkin.current == "liquid"
    val accent = MaterialTheme.colorScheme.primary
    val trackShape = RoundedCornerShape(50)

    Box(Modifier.fillMaxSize()) {
        LoadingAnimation(ui, Modifier.fillMaxSize(), background = true)
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0xA6080B14)),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 460.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                LoadingAnimation(ui, Modifier.size(164.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (liquid) Modifier.launcherGlass(GlassRole.Popup, 26.dp)
                            else Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
                        )
                        .padding(horizontal = 22.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            ui.t("正在转换 Terraria PE 资源"),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            if (rawProgress < 0) "..." else "${(animatedFraction * 100f).roundToInt().coerceIn(0, 100)}%",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = accent,
                        )
                    }
                    Text(
                        ui.t(detail),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(trackShape)
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f))
                    ) {
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(animatedFraction.coerceIn(0.03f, 1f))
                                .clip(trackShape)
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(accent, accent.copy(alpha = 0.78f))
                                    )
                                )
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            ui.t("完成后将自动返回首页"),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(
                            onClick = { ui.action("cancel", params("operation" to "terraria.mobile.convert")) }
                        ) {
                            Text(ui.t("取消"))
                        }
                    }
                }
            }
        }
    }
}
