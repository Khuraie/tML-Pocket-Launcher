package app.com.tmlpocket.feature.game

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import app.com.tmlpocket.feature.launcher.LauncherStrings
import app.com.tmlpocket.feature.launcher.LauncherSettings
import app.com.tmlpocket.feature.launcher.ui.*
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

class ControlPropertiesActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val token = intent.getStringExtra("session")?.takeIf { it.matches(Regex("[0-9a-f]{32}")) } ?: return finish()
        val file = File(cacheDir, "control-$token.json")
        val snapshot = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return finish()
        val launcher = LauncherSettings(this)
        val preferences = launcher.read()
        val language = launcher.localizedContext().resources.configuration.locales[0].language
        val strings = LauncherStrings(resources)
        val ui = object : ControlUi {
            override fun t(source: String) = strings.translate(language, source)
            override fun run(block: suspend () -> Unit) {
                lifecycleScope.launch {
                    try {
                        block()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Toast.makeText(this@ControlPropertiesActivity, t(e.localizedMessage.orEmpty()), Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
        val metrics = resources.displayMetrics
        window.setLayout(minOf((440 * metrics.density).toInt(), metrics.widthPixels * 9 / 10), metrics.heightPixels * 4 / 5)
        setContent {
            var control by remember { mutableStateOf(snapshot.getJSONObject("control")) }
            val aspect = snapshot.getDouble("aspect").toFloat()
            val size = control.num("Size", 1f)
            val data = control.launcherData
            val width = (data?.num("width", .16f) ?: snapshot.getDouble("baseWidth").toFloat()) * size / aspect
            val height = (data?.num("height", .16f) ?: snapshot.getDouble("baseHeight").toFloat()) * size
            val bounds = ControlBounds(control.num("X", .5f) + if (data == null) 0f else width / 2,
                control.num("Y", .5f) + if (data == null) 0f else height / 2, width, height)
            LauncherTheme(preferences) {
                Surface {
                    Column(Modifier.fillMaxSize().padding(14.dp)) {
                        Text(ui.t("更多属性"), style = MaterialTheme.typography.titleMedium)
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            ControlProperties(ui, control, bounds, aspect) { control = it }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { finish() }) { Text(ui.t("取消")) }
                            TextButton(onClick = {
                                ui.run {
                                    if (control !== snapshot.getJSONObject("control")) {
                                        withContext(Dispatchers.IO) { file.writeText(control.toString()) }
                                        setResult(RESULT_OK, Intent().putExtra("session", token))
                                    }
                                    finish()
                                }
                            }) { Text(ui.t("确定")) }
                        }
                    }
                }
            }
        }
    }
}
