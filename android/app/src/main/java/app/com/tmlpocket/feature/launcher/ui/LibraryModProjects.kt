package app.com.tmlpocket.feature.launcher.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clip
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import dev.tmod.studio.SourceProjects
import dev.tmod.studio.StudioActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
internal fun LibraryModProjects(ui: LauncherUi) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var projects by remember { mutableStateOf(emptyList<File>()) }
    var busy by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf("") }
    var naming by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    fun reload(change: (SourceProjects) -> Unit = {}) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                projects = withContext(Dispatchers.IO) {
                    val store = SourceProjects(context)
                    change(store)
                    store.list()
                }
                revision++
                error = ""
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                error = failure.localizedMessage ?: "无法读取源码项目"
            } finally {
                busy = false
            }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) reload { it.import(uri) }
    }
    val editor = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { reload() }
    LaunchedEffect(Unit) { reload() }
    LibraryList {
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(ui.t("源码项目"), style = MaterialTheme.typography.titleLarge)
                        Text(ui.t("当前实例 · ModSources"), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(enabled = !busy, onClick = { reload() }) {
                        Icon(Icons.Outlined.Refresh, ui.t("刷新"), Modifier.size(20.dp))
                    }
                }
                Spacer(Modifier.height(10.dp))
                LibraryActions {
                    Button(onClick = { name = ""; naming = true }, enabled = !busy, shape = MaterialTheme.shapes.small) {
                        Icon(Icons.Outlined.Add, null, Modifier.size(17.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(ui.t("新建项目"))
                    }
                    TextButton(onClick = { picker.launch(null) }, enabled = !busy) {
                        Icon(Icons.Outlined.FolderOpen, null, Modifier.size(17.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(ui.t("导入源码目录"))
                    }
                }
            }
        }
        if (busy) item { CatalogLoading(ui.t("正在读取项目…")) }
        if (error.isNotEmpty()) item { Text(ui.t(error), color = MaterialTheme.colorScheme.error) }
        if (!busy && error.isEmpty() && projects.isEmpty()) item { Text(ui.t("还没有源码项目，可新建或导入含 build.txt 的目录。")) }
        items(projects, key = { it.path }) { dir ->
            Surface(onClick = {
                editor.launch(Intent(context, StudioActivity::class.java).putExtra("sourceProject", dir.absolutePath))
            }, enabled = !busy, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(36.dp).background(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.shapes.small),
                        contentAlignment = Alignment.Center) {
                        val icon by produceState<android.graphics.Bitmap?>(null, dir, revision) {
                            value = withContext(Dispatchers.IO) { sourceIcon(dir) }
                        }
                        val bitmap = icon
                        if (bitmap != null) Image(bitmap.asImageBitmap(), ui.t("{name} 图标").replace("{name}", dir.name),
                            Modifier.fillMaxSize().clip(MaterialTheme.shapes.small))
                        else Icon(Icons.Outlined.Code, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(dir.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("ModSources/${dir.name}", style = MaterialTheme.typography.bodySmall, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.Outlined.ChevronRight, ui.t("编辑源码"), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (File(context.filesDir, "editor-session.json").isFile) item {
            TextButton(enabled = !busy, onClick = {
                editor.launch(Intent(context, StudioActivity::class.java))
            }) { Text(ui.t("继续编辑旧版项目")) }
        }
    }
    if (naming) LauncherAlertDialog(onDismissRequest = { naming = false }, title = { Text(ui.t("新建源码项目")) },
        text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(ui.t("模组内部名")) }) },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = {
            naming = false
            val requested = name.trim()
            reload { it.create(requested) }
        }) { Text(ui.t("创建")) } },
        dismissButton = { TextButton(onClick = { naming = false }) { Text(ui.t("取消")) } })
}

private fun sourceIcon(dir: File): android.graphics.Bitmap? {
    for (name in listOf("icon.png", "icon_small.png", "icon_workshop.png")) {
        val file = File(dir, name)
        if (!file.isFile || java.nio.file.Files.isSymbolicLink(file.toPath())) continue
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) continue
        options.inJustDecodeBounds = false
        while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize.coerceAtLeast(1) > 256)
            options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
        BitmapFactory.decodeFile(file.path, options)?.let { return it }
    }
    return null
}
