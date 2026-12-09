package app.com.tmlpocket.feature.launcher.ui

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.com.tmlpocket.BuildConfig
import app.com.tmlpocket.R
import app.com.tmlpocket.feature.releases.ChannelRelease
import app.com.tmlpocket.feature.releases.ChannelReleaseRepository
import app.com.tmlpocket.feature.releases.ChannelReleasesCatalog
import app.com.tmlpocket.feature.releases.PreviewKeyManager
import app.com.tmlpocket.feature.releases.ReleaseRelation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal object PreviewGateState {
    var gateVersion by mutableIntStateOf(0)
    fun notifyChanged() { gateVersion++ }
}

private fun isPackageInstalled(context: Context, packageName: String): Boolean =
    runCatching { context.packageManager.getLaunchIntentForPackage(packageName) != null }.getOrDefault(false)

private fun openInstalledPackage(context: Context, packageName: String): Boolean {
    val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return runCatching { context.startActivity(intent); true }.getOrDefault(false)
}

private fun readClipboardText(context: Context): String {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return ""
    return cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
}

@Composable
internal fun PreviewKeyGateScreen(
    ui: LauncherUi,
    onUnlocked: () -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.small
    var keyDraft by rememberSaveable { mutableStateOf("") }
    var feedback by remember { mutableStateOf(ui.t("ECDSA P-256 离线签名校验 · 无需联网")) }
    var isError by remember { mutableStateOf(false) }
    val stableInstalled = remember { isPackageInstalled(context, PreviewKeyManager.STABLE_PACKAGE) }

    fun submit() {
        when (val res = PreviewKeyManager.unlock(context, keyDraft)) {
            is PreviewKeyManager.VerifyResult.Valid -> {
                isError = false
                feedback = ui.t("已解锁测试版") + " · ${res.key.displayLabel}"
                onUnlocked()
            }
            is PreviewKeyManager.VerifyResult.Invalid -> {
                isError = true
                feedback = ui.t(res.reason)
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(colors.background)
            .imePadding()
            .padding(20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .background(colors.surface, shape)
                .border(1.5.dp, colors.primary, shape)
                .verticalScroll(rememberScrollState())
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier
                        .size(44.dp)
                        .background(colors.primaryContainer, shape)
                        .border(1.dp, colors.primary, shape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Lock, contentDescription = null, tint = colors.primary, modifier = Modifier.size(22.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text("tML Pocket Preview", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Android · ${BuildConfig.VERSION_NAME}-preview",
                        fontSize = 12.sp,
                        color = colors.primary,
                    )
                }
            }

            Text(
                ui.t("预览测试版仅限受邀测试者使用。请输入签名的测试密钥以解锁启动器。"),
                fontSize = 13.sp,
                color = colors.onSurfaceVariant,
                lineHeight = 19.sp,
            )

            OutlinedTextField(
                value = keyDraft,
                onValueChange = {
                    keyDraft = it
                    isError = false
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(ui.t("测试密钥")) },
                placeholder = { Text("TMLP1.eyJrIjoi...", fontFamily = FontFamily.Monospace, fontSize = 12.sp) },
                textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
            )

            Text(
                feedback,
                fontSize = 12.sp,
                color = if (isError) colors.error else colors.onSurfaceVariant,
            )

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        val clip = readClipboardText(context)
                        if (clip.isNotEmpty()) {
                            keyDraft = clip
                            isError = false
                        }
                    }) {
                        Text(ui.t("粘贴密钥"))
                    }
                    if (stableInstalled) {
                        TextButton(onClick = { openInstalledPackage(context, PreviewKeyManager.STABLE_PACKAGE) }) {
                            Text(ui.t("打开稳定版"))
                        }
                    }
                }
                LauncherButton(onClick = ::submit) {
                    Text(ui.t("解锁"))
                }
            }
        }
    }
}

@Composable
internal fun UnlockPreviewDialog(
    ui: LauncherUi,
    onDismiss: () -> Unit,
    onUnlocked: (PreviewKeyManager.VerifiedKey) -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var keyDraft by rememberSaveable { mutableStateOf("") }
    var feedback by remember { mutableStateOf(ui.t("ECDSA P-256 离线签名校验 · 无需联网")) }
    var isError by remember { mutableStateOf(false) }

    fun submit() {
        when (val res = PreviewKeyManager.unlock(context, keyDraft)) {
            is PreviewKeyManager.VerifyResult.Valid -> {
                isError = false
                onUnlocked(res.key)
            }
            is PreviewKeyManager.VerifyResult.Invalid -> {
                isError = true
                feedback = ui.t(res.reason)
            }
        }
    }

    LauncherAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(ui.t("解锁预览频道")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    ui.t("预览测试构建与更新日志仅限测试者访问。请输入签名测试密钥解锁。"),
                    fontSize = 12.sp,
                    color = colors.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = keyDraft,
                    onValueChange = {
                        keyDraft = it
                        isError = false
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("TMLP1.eyJrIjoi...", fontFamily = FontFamily.Monospace, fontSize = 11.sp) },
                    textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        feedback,
                        Modifier.weight(1f),
                        fontSize = 11.sp,
                        color = if (isError) colors.error else colors.onSurfaceVariant,
                    )
                    TextButton(onClick = {
                        val clip = readClipboardText(context)
                        if (clip.isNotEmpty()) {
                            keyDraft = clip
                            isError = false
                        }
                    }) {
                        Text(ui.t("粘贴"), fontSize = 12.sp)
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(ui.t("取消")) }
        },
        confirmButton = {
            LauncherButton(onClick = ::submit) { Text(ui.t("解锁")) }
        },
    )
}

@Composable
internal fun ReleaseChannelSection(
    ui: LauncherUi,
    onRevoked: () -> Unit = {},
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.small
    val skin = LocalLauncherSkin.current
    val btnShape = if (skin == "liquid") RoundedCornerShape(999.dp) else shape

    var verifiedKey by remember { mutableStateOf(PreviewKeyManager.currentVerifiedKey(context)) }
    val unlocked = verifiedKey != null
    val inPreview = BuildConfig.IS_PREVIEW
    val stableInstalled = remember { isPackageInstalled(context, PreviewKeyManager.STABLE_PACKAGE) }
    val previewInstalled = remember { isPackageInstalled(context, PreviewKeyManager.PREVIEW_PACKAGE) }

    var showUnlockModal by rememberSaveable { mutableStateOf(false) }
    var sheetTab by rememberSaveable { mutableStateOf("") } // "", "stable", "preview", "logs"

    fun openReleasesSheet(tab: String) {
        if (tab == "preview" && !unlocked) {
            showUnlockModal = true
            return
        }
        sheetTab = tab
    }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Section header + tester badge
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(ui.t("发布频道"), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text(
                    ui.t(
                        if (unlocked) "稳定版与预览版可并存安装，随时查看历史版本与更新日志。"
                        else "预览构建与更新日志需要测试邀请密钥，不影响稳定版使用。",
                    ),
                    fontSize = 12.sp,
                    color = colors.onSurfaceVariant,
                )
            }
            verifiedKey?.let { key ->
                Text(
                    "${ui.t("测试者")} · ${key.displayLabel}",
                    Modifier
                        .background(colors.primaryContainer, shape)
                        .border(1.dp, colors.primary, shape)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.primary,
                )
            }
        }

        // Responsive 2-column channel cards
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val sideBySide = maxWidth >= 420.dp
            val stableCard: @Composable (Modifier) -> Unit = { mod ->
                ChannelCard(
                    modifier = mod,
                    title = ui.t("稳定版"),
                    packageId = PreviewKeyManager.STABLE_PACKAGE,
                    badge = ui.t(if (!inPreview) "当前" else if (stableInstalled) "已安装" else "可安装"),
                    badgeHighlight = !inPreview,
                    active = !inPreview,
                    locked = false,
                    description = ui.t("日常游玩的正式稳定版本。"),
                    leftActionLabel = ui.t("版本与日志"),
                    onLeftAction = { openReleasesSheet("stable") },
                    rightActionLabel = ui.t(
                        when {
                            !inPreview -> "使用中"
                            stableInstalled -> "打开稳定版"
                            else -> "获取稳定版"
                        },
                    ),
                    rightEnabled = inPreview,
                    rightHighlight = inPreview,
                    onRightAction = {
                        if (stableInstalled) {
                            if (!openInstalledPackage(context, PreviewKeyManager.STABLE_PACKAGE)) {
                                ui.notify(ui.t("无法启动稳定版"))
                            }
                        } else {
                            openReleasesSheet("stable")
                        }
                    },
                    btnShape = btnShape,
                )
            }
            val previewCard: @Composable (Modifier) -> Unit = { mod ->
                ChannelCard(
                    modifier = mod,
                    title = ui.t("预览版"),
                    packageId = PreviewKeyManager.PREVIEW_PACKAGE,
                    badge = ui.t(
                        when {
                            !unlocked -> "测试密钥"
                            inPreview -> "当前"
                            previewInstalled -> "已安装"
                            else -> "可下载"
                        },
                    ),
                    badgeHighlight = inPreview && unlocked,
                    active = inPreview && unlocked,
                    locked = !unlocked,
                    description = ui.t(
                        if (unlocked) "抢先体验性能优化与新功能，与稳定版并存安装。"
                        else "受邀测试版本。输入测试密钥后可解锁浏览与下载。",
                    ),
                    leftActionLabel = if (unlocked) ui.t("版本与日志") else ui.t("已锁定"),
                    onLeftAction = if (unlocked) ({ openReleasesSheet("preview") }) else null,
                    rightActionLabel = ui.t(
                        when {
                            !unlocked -> "解锁…"
                            inPreview -> "使用中"
                            previewInstalled -> "打开预览版"
                            else -> "下载预览版"
                        },
                    ),
                    rightEnabled = !unlocked || !inPreview,
                    rightHighlight = !unlocked || !inPreview,
                    onRightAction = {
                        when {
                            !unlocked -> showUnlockModal = true
                            previewInstalled -> {
                                if (!openInstalledPackage(context, PreviewKeyManager.PREVIEW_PACKAGE)) {
                                    ui.notify(ui.t("无法启动预览版"))
                                }
                            }
                            else -> openReleasesSheet("preview")
                        }
                    },
                    btnShape = btnShape,
                )
            }

            if (sideBySide) {
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    stableCard(Modifier.weight(1f).fillMaxHeight())
                    previewCard(Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    stableCard(Modifier.fillMaxWidth())
                    previewCard(Modifier.fillMaxWidth())
                }
            }
        }

        // Shared storage info box + Lock Preview action
        Row(
            Modifier
                .fillMaxWidth()
                .background(colors.surfaceVariant.copy(alpha = 0.35f), shape)
                .border(1.dp, colors.outline, shape)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                ui.t("共享目录：/sdcard/tML Pocket Launcher · 两个频道共用存档、角色与模组。"),
                Modifier.weight(1f),
                fontSize = 11.sp,
                color = colors.onSurfaceVariant,
                lineHeight = 16.sp,
            )
            if (unlocked) {
                TextButton(
                    onClick = {
                        PreviewKeyManager.lock(context)
                        verifiedKey = null
                        PreviewGateState.notifyChanged()
                        ui.notify(ui.t("已锁定预览频道"))
                        if (BuildConfig.IS_PREVIEW) onRevoked()
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(ui.t("锁定预览"), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = colors.primary)
                }
            }
        }

        // Versions, Patch Notes & Logs action bar
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(ui.t("版本、更新日志与诊断"), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Text(
                    ui.t("浏览稳定版与预览版历史版本、更新说明以及本机运行日志。"),
                    fontSize = 12.sp,
                    color = colors.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = { openReleasesSheet("logs") }) { Text(ui.t("日志"), fontSize = 12.sp) }
                LauncherButton(onClick = { openReleasesSheet(if (inPreview && unlocked) "preview" else "stable") }) {
                    Text(ui.t("浏览版本"), fontSize = 12.sp)
                }
            }
        }
    }

    if (showUnlockModal) {
        UnlockPreviewDialog(
            ui = ui,
            onDismiss = { showUnlockModal = false },
            onUnlocked = { key ->
                verifiedKey = key
                showUnlockModal = false
                ui.notify("${ui.t("已解锁预览频道")} · ${key.displayLabel}")
            },
        )
    }

    if (sheetTab.isNotEmpty()) {
        ReleasesAndLogsSheet(
            ui = ui,
            initialTab = sheetTab,
            previewUnlocked = unlocked,
            onRequestUnlock = { showUnlockModal = true },
            onRevoked = {
                verifiedKey = null
                sheetTab = ""
                PreviewGateState.notifyChanged()
                onRevoked()
            },
            onClose = { sheetTab = "" },
        )
    }
}

@Composable
private fun ChannelCard(
    modifier: Modifier,
    title: String,
    packageId: String,
    badge: String,
    badgeHighlight: Boolean,
    active: Boolean,
    locked: Boolean,
    description: String,
    leftActionLabel: String,
    onLeftAction: (() -> Unit)?,
    rightActionLabel: String,
    rightEnabled: Boolean,
    rightHighlight: Boolean,
    onRightAction: () -> Unit,
    btnShape: Shape,
) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.small
    Column(
        modifier
            .background(if (active) colors.primaryContainer else colors.surfaceVariant.copy(alpha = 0.48f), shape)
            .border(if (active) 2.dp else 1.dp, if (active) colors.primary else colors.outline, shape)
            .padding(12.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (locked) {
                        Icon(Icons.Rounded.Lock, null, Modifier.size(14.dp), tint = colors.primary)
                    }
                    Text(title, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Text(
                    badge,
                    Modifier
                        .background(if (badgeHighlight) colors.primary else colors.primaryContainer, shape)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (badgeHighlight) colors.onPrimary else colors.onSurfaceVariant,
                )
            }
            Text(packageId, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(description, fontSize = 12.sp, color = colors.onSurfaceVariant, lineHeight = 16.sp)
        }
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onLeftAction != null) {
                Text(
                    leftActionLabel,
                    Modifier
                        .clip(btnShape)
                        .background(colors.surface)
                        .border(1.dp, colors.outline, btnShape)
                        .clickable(onClick = onLeftAction)
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.onSurface,
                )
            } else {
                Text(leftActionLabel, fontSize = 11.sp, color = colors.onSurfaceVariant)
            }
            Text(
                rightActionLabel,
                Modifier
                    .clip(btnShape)
                    .background(
                        when {
                            !rightEnabled -> colors.surface.copy(alpha = 0.55f)
                            rightHighlight -> colors.primary
                            else -> colors.surface
                        },
                    )
                    .border(
                        1.dp,
                        if (rightEnabled && rightHighlight) colors.primary else colors.outline,
                        btnShape,
                    )
                    .clickable(enabled = rightEnabled, onClick = onRightAction)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = when {
                    !rightEnabled -> colors.onSurfaceVariant
                    rightHighlight -> colors.onPrimary
                    else -> colors.onSurface
                },
            )
        }
    }
}

@Composable
internal fun ReleasesAndLogsSheet(
    ui: LauncherUi,
    initialTab: String,
    previewUnlocked: Boolean,
    onRequestUnlock: () -> Unit,
    onRevoked: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.small
    val skin = LocalLauncherSkin.current
    val btnShape = if (skin == "liquid") RoundedCornerShape(999.dp) else shape

    var activeTab by rememberSaveable { mutableStateOf(initialTab) }
    var catalog by remember { mutableStateOf<ChannelReleasesCatalog?>(null) }
    var loading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf("") }
    var selectedIdx by remember { mutableIntStateOf(0) }

    // Download & Save-As state
    var pendingDownloadRelease by remember { mutableStateOf<ChannelRelease?>(null) }
    var downgradeConfirmRelease by remember { mutableStateOf<ChannelRelease?>(null) }
    var downloadingTag by remember { mutableStateOf<String?>(null) }
    var downloadProgress by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    var savedApkUri by remember { mutableStateOf<Uri?>(null) }
    var savedApkTag by remember { mutableStateOf<String?>(null) }

    val saveApkPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/vnd.android.package-archive"),
    ) { uri ->
        val rel = pendingDownloadRelease
        pendingDownloadRelease = null
        if (uri == null || rel == null || rel.apkUrl.isNullOrBlank()) return@rememberLauncherForActivityResult
        downloadingTag = rel.tag
        downloadProgress = 0L to rel.apkSizeBytes
        savedApkUri = null
        savedApkTag = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    ChannelReleaseRepository.downloadApkToUri(context, rel.apkUrl, uri) { done, total ->
                        downloadProgress = done to total
                    }
                }
            }
            downloadingTag = null
            result.onSuccess {
                savedApkUri = uri
                savedApkTag = rel.tag
                ui.notify("${ui.t("APK 已保存")} (${rel.tag})")
            }.onFailure { err ->
                ui.notify("${ui.t("下载失败")}：${err.message ?: "Error"}")
            }
        }
    }

    fun startSaveAsDownload(release: ChannelRelease) {
        if (release.apkUrl.isNullOrBlank()) {
            ui.open(release.htmlUrl)
            return
        }
        pendingDownloadRelease = release
        saveApkPicker.launch(release.apkName ?: "tML-Pocket-${release.tag}.apk")
    }

    fun loadCatalog(force: Boolean) {
        scope.launch {
            loading = true
            errorMsg = ""
            val res = withContext(Dispatchers.IO) { runCatching { ChannelReleaseRepository.fetch(context, force) } }
            loading = false
            res.onSuccess { cat ->
                catalog = cat
                if (previewUnlocked && !PreviewKeyManager.isUnlocked(context)) {
                    ui.notify(ui.t("此测试密钥已被吊销"))
                    onRevoked()
                }
            }.onFailure { err ->
                errorMsg = err.message ?: ui.t("无法获取发布列表")
            }
        }
    }

    LaunchedEffect(Unit) { loadCatalog(false) }

    LauncherPopup(onClose, LauncherPopupKind.Sheet) {
        Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // Sheet Header
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(ui.t("版本与日志"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(4.dp))
                    SheetTabPill(ui.t("稳定版"), activeTab == "stable", btnShape) { activeTab = "stable"; selectedIdx = 0 }
                    SheetTabPill(
                        if (previewUnlocked) ui.t("预览版") else ui.t("预览版（锁定）"),
                        activeTab == "preview",
                        btnShape,
                    ) {
                        if (!previewUnlocked) onRequestUnlock()
                        else { activeTab = "preview"; selectedIdx = 0 }
                    }
                    SheetTabPill(ui.t("会话日志"), activeTab == "logs", btnShape) { activeTab = "logs" }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (activeTab != "logs") {
                        TextButton(onClick = { loadCatalog(true) }, enabled = !loading) {
                            Text(ui.t("刷新"), fontSize = 12.sp)
                        }
                    }
                    PackButton("×", accessibility = ui.t("关闭"), click = onClose)
                }
            }

            HorizontalDivider(color = colors.outline)

            if (activeTab == "logs") {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DiagnosticLogs(ui)
                }
            } else {
                val items = when (activeTab) {
                    "preview" -> catalog?.preview.orEmpty()
                    else -> catalog?.stable.orEmpty()
                }
                when {
                    loading && catalog == null -> {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.5.dp)
                                Text(ui.t("正在读取发布版本…"), fontSize = 12.sp, color = colors.onSurfaceVariant)
                            }
                        }
                    }
                    errorMsg.isNotEmpty() && items.isEmpty() -> {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(errorMsg, fontSize = 13.sp, color = colors.error)
                                LauncherButton(onClick = { loadCatalog(true) }) { Text(ui.t("重试")) }
                            }
                        }
                    }
                    items.isEmpty() -> {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text(ui.t("该频道暂无已发布版本。"), fontSize = 13.sp, color = colors.onSurfaceVariant)
                        }
                    }
                    else -> {
                        val safeIdx = selectedIdx.coerceIn(0, items.lastIndex)
                        val selected = items[safeIdx]
                        val relation = ChannelReleaseRepository.relationToInstalled(selected)

                        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                            val wide = maxWidth >= 520.dp
                            val listPane: @Composable (Modifier) -> Unit = { mod ->
                                Column(
                                    mod.verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    items.forEachIndexed { idx, rel ->
                                        val relState = ChannelReleaseRepository.relationToInstalled(rel)
                                        val isSel = idx == safeIdx
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .clip(shape)
                                                .background(if (isSel) colors.primaryContainer else colors.surfaceVariant.copy(alpha = 0.4f))
                                                .border(if (isSel) 2.dp else 1.dp, if (isSel) colors.primary else colors.outline, shape)
                                                .clickable { selectedIdx = idx }
                                                .padding(10.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text(rel.tag, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                val sizeTxt = if (rel.apkSizeBytes > 0) " · ${librarySize(rel.apkSizeBytes)}" else ""
                                                Text("${rel.shortDate}$sizeTxt", fontSize = 11.sp, color = colors.onSurfaceVariant)
                                            }
                                            val badgeTxt = when (relState) {
                                                ReleaseRelation.CURRENT -> ui.t("当前版本")
                                                ReleaseRelation.NEWER -> ui.t("最新")
                                                ReleaseRelation.OLDER -> ui.t("历史")
                                            }
                                            Text(
                                                badgeTxt,
                                                Modifier
                                                    .background(if (relState == ReleaseRelation.NEWER) colors.primary else colors.surface, shape)
                                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                                fontSize = 10.sp,
                                                color = if (relState == ReleaseRelation.NEWER) colors.onPrimary else colors.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }

                            val detailPane: @Composable (Modifier) -> Unit = { mod ->
                                Column(mod, verticalArrangement = Arrangement.SpaceBetween) {
                                    Column(
                                        Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Text(selected.tag, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                                SettingsBadge(if (selected.isPrerelease) ui.t("预览版") else ui.t("稳定版"))
                                            }
                                            val sizeTxt = if (selected.apkSizeBytes > 0) " · ${librarySize(selected.apkSizeBytes)}" else ""
                                            Text("${selected.shortDate}$sizeTxt", fontSize = 11.sp, color = colors.onSurfaceVariant)
                                        }
                                        if (selected.notes.isEmpty()) {
                                            Text(ui.t("暂无更新说明。"), fontSize = 12.sp, color = colors.onSurfaceVariant)
                                        } else {
                                            selected.notes.forEach { line ->
                                                Text("• $line", fontSize = 12.sp, color = colors.onSurfaceVariant, lineHeight = 18.sp)
                                            }
                                        }
                                    }

                                    Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        HorizontalDivider(color = colors.outline)
                                        if (downloadingTag == selected.tag) {
                                            val (done, total) = downloadProgress ?: (0L to 0L)
                                            val progress = if (total > 0) (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) else null
                                            if (progress != null) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                                            else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                            Text(
                                                "${ui.t("正在保存 APK…")} ${librarySize(done)}${if (total > 0) " / ${librarySize(total)}" else ""}",
                                                fontSize = 11.sp,
                                                color = colors.primary,
                                            )
                                        }
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            val hintText = when {
                                                savedApkTag == selected.tag && savedApkUri != null -> ui.t("APK 已保存，点击即可打开安装。")
                                                relation == ReleaseRelation.CURRENT -> ui.t("此版本为当前已安装版本。")
                                                relation == ReleaseRelation.NEWER -> ui.t("下载前将弹出「另存为」选择保存位置。")
                                                else -> ui.t("旧版本需先卸载当前应用再安装（共享目录存档不受影响）。")
                                            }
                                            Text(hintText, Modifier.weight(1f).padding(end = 8.dp), fontSize = 11.sp, color = colors.onSurfaceVariant)
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                if (savedApkTag == selected.tag && savedApkUri != null) {
                                                    LauncherButton(onClick = {
                                                        val install = Intent(Intent.ACTION_VIEW)
                                                            .setDataAndType(savedApkUri, "application/vnd.android.package-archive")
                                                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                                                        runCatching { context.startActivity(install) }
                                                            .onFailure { ui.notify(ui.t("无法调起系统安装器，请在文件管理器中打开已保存的 APK")) }
                                                    }) { Text(ui.t("安装 APK"), fontSize = 12.sp) }
                                                }
                                                LauncherButton(
                                                    onClick = {
                                                        if (relation == ReleaseRelation.OLDER) downgradeConfirmRelease = selected
                                                        else startSaveAsDownload(selected)
                                                    },
                                                    enabled = downloadingTag == null,
                                                ) {
                                                    Text(
                                                        ui.t(
                                                            when (relation) {
                                                                ReleaseRelation.CURRENT -> "重新下载"
                                                                ReleaseRelation.NEWER -> "另存 APK"
                                                                ReleaseRelation.OLDER -> "降级下载…"
                                                            },
                                                        ),
                                                        fontSize = 12.sp,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            if (wide) {
                                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    listPane(Modifier.weight(0.42f).fillMaxHeight())
                                    detailPane(Modifier.weight(0.58f).fillMaxHeight())
                                }
                            } else {
                                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    listPane(Modifier.heightIn(max = 160.dp).fillMaxWidth())
                                    HorizontalDivider(color = colors.outline)
                                    detailPane(Modifier.weight(1f).fillMaxWidth())
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    downgradeConfirmRelease?.let { rel ->
        val sharedActive = ui.state.optBoolean("storageGranted")
        LauncherAlertDialog(
            onDismissRequest = { downgradeConfirmRelease = null },
            title = { Text(ui.t("降级安装提醒")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        ui.t("Android 不支持直接覆盖安装旧版本。请先另存目标 APK，再卸载当前应用并安装保存的 APK。"),
                        fontSize = 12.sp,
                        color = colors.onSurfaceVariant,
                    )
                    Text(
                        ui.t(
                            if (sharedActive) "已开启共享存储目录（/sdcard/tML Pocket Launcher）：卸载不会删除你的世界、角色和模组。"
                            else "警告：尚未启用共享存储目录！直接卸载可能丢失私有目录内的存档，建议先前往「设置 → 存储」开启共享存储或备份存档。",
                        ),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (sharedActive) colors.primary else colors.error,
                    )
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { downgradeConfirmRelease = null }) { Text(ui.t("取消")) }
                    TextButton(onClick = {
                        downgradeConfirmRelease = null
                        val uninstall = Intent(Intent.ACTION_DELETE, Uri.parse("package:${context.packageName}"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        runCatching { context.startActivity(uninstall) }
                    }) { Text(ui.t("卸载当前应用")) }
                }
            },
            confirmButton = {
                LauncherButton(onClick = {
                    downgradeConfirmRelease = null
                    startSaveAsDownload(rel)
                }) { Text(ui.t("先另存 APK")) }
            },
        )
    }
}

@Composable
private fun SheetTabPill(
    label: String,
    active: Boolean,
    shape: Shape,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Text(
        label,
        Modifier
            .clip(shape)
            .background(if (active) colors.primaryContainer else colors.surface)
            .border(1.dp, if (active) colors.primary else colors.outline, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        color = if (active) colors.primary else colors.onSurface,
    )
}
