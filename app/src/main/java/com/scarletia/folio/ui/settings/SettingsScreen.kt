package com.scarletia.folio.ui.settings

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.scarletia.folio.AppContainer
import com.scarletia.folio.domain.model.ThemePreference
import com.scarletia.folio.domain.model.TranslationEngine
import com.scarletia.folio.ui.components.CapsuleButton
import com.scarletia.folio.ui.components.FilterChip
import com.scarletia.folio.ui.theme.LocalFolioColors
import com.scarletia.folio.ui.theme.SerifTitle
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(container: AppContainer, onBack: () -> Unit) {
    val c = LocalFolioColors.current
    val settings by container.settings.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var llmBase by remember { mutableStateOf(settings.llmBaseUrl) }
    var llmKey by remember { mutableStateOf(settings.llmApiKey) }
    var llmModel by remember { mutableStateOf(settings.llmModel) }
    val summary = container.logger.summary()

    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        context.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(container.logger.exportText().toByteArray())
        }
    }

    Column(
        Modifier.fillMaxSize().background(c.background).statusBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp),
    ) {
        TextButton(onClick = onBack) { Text("返回", color = c.accent) }
        Text("设置", style = SerifTitle, color = c.ink)
        Spacer(Modifier.height(16.dp))
        Text("外观", color = c.ink, fontSize = 16.sp)
        Row {
            FilterChip("跟随系统", settings.theme == ThemePreference.SYSTEM) { scope.launch { container.prefs.setTheme(ThemePreference.SYSTEM) } }
            Spacer(Modifier.padding(4.dp))
            FilterChip("浅色暖纸", settings.theme == ThemePreference.LIGHT) { scope.launch { container.prefs.setTheme(ThemePreference.LIGHT) } }
            Spacer(Modifier.padding(4.dp))
            FilterChip("深色纯黑", settings.theme == ThemePreference.DARK) { scope.launch { container.prefs.setTheme(ThemePreference.DARK) } }
        }
        Spacer(Modifier.height(16.dp))
        Text("下载并发 ${settings.concurrentDownloads}", color = c.ink)
        Slider(
            value = settings.concurrentDownloads.toFloat(),
            onValueChange = { scope.launch { container.prefs.setConcurrent(it.toInt()) } },
            valueRange = 1f..5f,
            steps = 3,
        )
        Spacer(Modifier.height(8.dp))
        Text("翻译引擎", color = c.ink, fontSize = 16.sp)
        Row {
            FilterChip("ML Kit", settings.translationEngine == TranslationEngine.MLKIT) { scope.launch { container.prefs.setEngine(TranslationEngine.MLKIT) } }
            Spacer(Modifier.padding(4.dp))
            FilterChip("公开接口", settings.translationEngine == TranslationEngine.PUBLIC) { scope.launch { container.prefs.setEngine(TranslationEngine.PUBLIC) } }
            Spacer(Modifier.padding(4.dp))
            FilterChip("LLM", settings.translationEngine == TranslationEngine.LLM) { scope.launch { container.prefs.setEngine(TranslationEngine.LLM) } }
        }
        Spacer(Modifier.height(8.dp))
        Field("Base URL", llmBase) { llmBase = it }
        Field("API Key", llmKey) { llmKey = it }
        Field("Model", llmModel) { llmModel = it }
        CapsuleButton("保存 LLM 配置") { scope.launch { container.prefs.setLlm(llmBase, llmKey, llmModel) } }
        Spacer(Modifier.height(20.dp))
        Text("使用日志", color = c.ink, fontSize = 16.sp)
        Text("${summary.first} 条 · ${summary.second} 字节", color = c.secondary, fontSize = 13.sp)
        Row {
            TextButton(onClick = {
                val name = "folio-usage-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())}.log"
                saver.launch(name)
            }) { Text("导出日志") }
            TextButton(onClick = {
                val dir = File(context.filesDir, "usage_logs").apply { mkdirs() }
                val file = File(dir, "folio-usage-share.log")
                file.writeText(container.logger.exportText())
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.usagelog.fileprovider", file)
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(intent, "分享日志"))
            }) { Text("分享日志") }
            TextButton(onClick = { container.logger.clear() }) { Text("清空") }
        }
        Spacer(Modifier.height(24.dp))
        Text("本应用仅作为个人书目管理与资源下载工具，不内置任何未授权站点。自定义书源与 OPDS 由用户自行配置并承担合规责任。", color = c.secondary, fontSize = 12.sp)
    }
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit) {
    val c = LocalFolioColors.current
    Text(label, color = c.secondary, fontSize = 12.sp)
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = TextStyle(color = c.ink, fontSize = 14.sp),
        cursorBrush = SolidColor(c.accent),
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(10.dp)).background(c.card).padding(10.dp),
    )
}
