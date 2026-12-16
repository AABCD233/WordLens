package com.wordlens.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wordlens.app.data.db.DictPack
import com.wordlens.app.data.db.DictPackManager
import com.wordlens.app.data.db.DictStatus
import com.wordlens.app.data.dict.TranslateEngine
import com.wordlens.app.data.settings.Settings

private const val REPO_URL = "https://github.com/AABCD233/WordLens"

/**
 * 设置页。分组 + 可折叠：常用项默认展开，进阶项默认收起，
 * 免得一屏塞十几行看着乱。
 */
@Composable
fun SettingsScreen(
    settings: Settings,
    dictStatus: DictStatus,
    dictWords: Int,
    ttsReady: Boolean,
    onUpdate: ((Settings) -> Settings) -> Unit,
    onClearCache: () -> Unit,
    packs: List<DictPack>,
    activePackId: String,
    packBusy: String?,
    onInstallPack: (String, String) -> Unit,
    onImportPackFile: (android.net.Uri, String) -> Unit,
    onInstallOfficial: () -> Unit,
    onActivatePack: (DictPack) -> Unit,
    onDeletePack: (DictPack) -> Unit,
    onCheckUpdate: () -> Unit,
    onToggleFloating: (Boolean) -> Boolean,
    onRequestOverlayPermission: () -> Unit,
    onClearHistory: () -> Unit,
    onClearImages: () -> Unit,
    onExportBackup: (android.net.Uri) -> Unit,
    onImportBackup: (android.net.Uri) -> Unit,
    onMessage: (String) -> Unit
) {
    val engine = TranslateEngine.of(settings.translateEngine)
    val context = androidx.compose.ui.platform.LocalContext.current
    Column(Modifier.fillMaxSize()) {
    com.wordlens.app.ui.WlTopAppBar(title = "设置")
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        // ---------- 查词与翻译 ----------
        SectionCard(
            title = "查词与翻译",
            subtitle = "在线词典 · 翻译引擎：${engine.label}",
            defaultExpanded = true
        ) {
            ToggleRow(
                "免费英文词典",
                "dictionaryapi.dev，补英英释义和例句，无需 key",
                settings.useFreeDictionaryApi
            ) { checked -> onUpdate { it.copy(useFreeDictionaryApi = checked) } }

            ToggleRow(
                "机器翻译兜底",
                "离线没收录的词，用下面选的引擎给一句中文",
                settings.useMachineTranslate
            ) { checked -> onUpdate { it.copy(useMachineTranslate = checked) } }

            ToggleRow(
                "有道词典在线补中文",
                "补中文释义和双语例句，离线释义偏薄时很有用（需联网）",
                settings.useYoudaoOnlineDict
            ) { checked -> onUpdate { it.copy(useYoudaoOnlineDict = checked) } }

            Spacer(Modifier.height(10.dp))
            SubTitle("翻译引擎")
            TranslateEngine.values().forEach { e ->
                EngineRow(e, settings.translateEngine == e.id) {
                    onUpdate { it.copy(translateEngine = e.id) }
                }
            }
            when (settings.translateEngine) {
                TranslateEngine.BAIDU.id -> {
                    Spacer(Modifier.height(6.dp))
                    KeyField("百度 APP ID", settings.baiduAppId) { v -> onUpdate { it.copy(baiduAppId = v) } }
                    KeyField("百度密钥", settings.baiduKey) { v -> onUpdate { it.copy(baiduKey = v) } }
                }
                TranslateEngine.YOUDAO.id -> {
                    Spacer(Modifier.height(6.dp))
                    KeyField("有道应用 ID", settings.youdaoAppKey) { v -> onUpdate { it.copy(youdaoAppKey = v) } }
                    KeyField("有道应用密钥", settings.youdaoAppSecret) { v -> onUpdate { it.copy(youdaoAppSecret = v) } }
                }
                TranslateEngine.AZURE.id -> {
                    Spacer(Modifier.height(6.dp))
                    KeyField("Azure 订阅密钥", settings.azureKey) { v -> onUpdate { it.copy(azureKey = v) } }
                    KeyField("Azure 区域（如 eastasia）", settings.azureRegion) { v -> onUpdate { it.copy(azureRegion = v) } }
                }
                TranslateEngine.AI.id -> {
                    Spacer(Modifier.height(6.dp))
                    Hint(
                        if (settings.aiReady) "使用下面「AI」分组里配置的接口翻译。"
                        else "请先到下面「AI」分组里填好接口地址和 Key。",
                        error = !settings.aiReady
                    )
                }
                else -> Unit
            }
        }

        // ---------- 离线词典 ----------
        SectionCard(
            title = "离线词典",
            subtitle = dictSummary(dictStatus, dictWords, activePackId),
            defaultExpanded = false
        ) {
            packs.forEach { pack ->
                val active = if (pack.builtIn) activePackId.isBlank() else activePackId == pack.id
                PackRow(pack, active, { onActivatePack(pack) }, { onDeletePack(pack) })
            }

            Spacer(Modifier.height(10.dp))
            if (packBusy != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.width(16.dp).height(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(packBusy, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(8.dp))
            }
            val officialInstalled = packs.any { !it.builtIn && it.words >= 700_000 }
            OutlinedButton(
                onClick = onInstallOfficial,
                enabled = packBusy == null && !officialInstalled,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    when {
                        officialInstalled -> "官方全量包已下载"
                        else -> "下载官方全量包（下载约 37 MB，占用约 85 MB）"
                    }
                )
            }
            Hint(
                if (officialInstalled) "已装在手机上，占比以列表里显示的为准（解压后约 85 MB）。"
                else "下载的是压缩包（约 37 MB），解压后占 84.6 MB；失败会自动换源。"
            )
            ToggleRow(
                "GitHub 加速下载",
                "走 gh-proxy 等镜像站点，国内更稳；关掉则直连 GitHub",
                settings.githubAccel
            ) { checked -> onUpdate { it.copy(githubAccel = checked) } }

            Spacer(Modifier.height(10.dp))
            val ctxImport = androidx.compose.ui.platform.LocalContext.current
            val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) {
                    // 从文件名里取一个像样的名字
                    val fileName = runCatching {
                        ctxImport.contentResolver.query(uri, null, null, null, null)?.use { c ->
                            val i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                            if (i >= 0 && c.moveToFirst()) c.getString(i) else null
                        }
                    }.getOrNull()
                    val name = (fileName ?: "本地词典")
                        .removeSuffix(".db.gz").removeSuffix(".gz").removeSuffix(".db")
                        .take(40)
                    onImportPackFile(uri, name)
                }
            }
            OutlinedButton(
                onClick = {
                    importLauncher.launch(arrayOf("*/*"))
                },
                enabled = packBusy == null,
                modifier = Modifier.fillMaxWidth()
            ) { Text("从文件导入词典（.db / .db.gz）") }
            Hint("文件必须符合本项目的表结构（word / phonetic / translation 等列），否则会提示「不像词典包」。")

            Spacer(Modifier.height(10.dp))
            SubTitle("或者填自己的词典包地址")
            val url = remember { mutableStateOf("") }
            OutlinedTextField(
                value = url.value,
                onValueChange = { url.value = it },
                label = { Text("http(s)://…（.db 或 .db.gz）", fontSize = 12.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    onClick = { onInstallPack(url.value, "扩展词典包") },
                    enabled = packBusy == null && url.value.isNotBlank()
                ) { Text("下载并切换") }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = {
                    url.value = DictPackManager.OFFICIAL_PACK_URL
                    onMessage("已填入官方包原始地址")
                }) { Text("填入官方地址", fontSize = 12.sp) }
            }


        }

        // ---------- 朗读 ----------
        SectionCard(
            title = "朗读",
            subtitle = if (ttsReady) "系统语音已就绪" else "未检测到英文语音",
            defaultExpanded = false
        ) {
            ToggleRow("点词后自动朗读", null, settings.autoSpeak) { checked ->
                onUpdate { it.copy(autoSpeak = checked) }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "语速 ${"%.1f".format(settings.speechRate)}",
                    modifier = Modifier.width(84.dp),
                    fontSize = 13.sp
                )
                Slider(
                    value = settings.speechRate,
                    onValueChange = { v -> onUpdate { it.copy(speechRate = v) } },
                    valueRange = 0.6f..1.6f,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(8.dp))
            SubTitle("朗读引擎")
            TtsModeRow(
                "系统语音",
                if (ttsReady) "离线、零延迟" else "这台机器没找到英文语音，建议用下面的在线朗读",
                settings.ttsMode == "system"
            ) { onUpdate { it.copy(ttsMode = "system") } }
            TtsModeRow(
                "在线朗读",
                "有道发音，联网即可，不依赖系统语音包",
                settings.ttsMode == "online"
            ) { onUpdate { it.copy(ttsMode = "online") } }


        }

        // ---------- 外观 ----------
        SectionCard(title = "悬浮查词", subtitle = "在任何应用上方查词", defaultExpanded = false) {
            ToggleRow(
                "开启悬浮搜索框",
                "在任何界面上显示一个可拖动的小搜索框，查到的释义就地显示，不用切回词镜",
                settings.floatingButton
            ) { checked ->
                if (!onToggleFloating(checked) && checked) {
                    onMessage("请先允许「显示在其他应用的上层」，再回来打开这个开关")
                    onRequestOverlayPermission()
                }
            }
            Hint("首次使用需要系统权限「显示在其他应用上层」。面板顶栏可拖动，右下角可缩放，点 ✕ 会缩成小球。")
        }

        SectionCard(title = "词卡显示", subtitle = "选择词卡里显示哪些内容", defaultExpanded = false) {
            Hint("单词、音标、中文释义始终显示，下面这些可以按需要关掉。关掉只是不显示，不影响查词。")
            ToggleRow("我的释义", null, settings.cardShowUserNote) { c -> onUpdate { it.copy(cardShowUserNote = c) } }
            ToggleRow("英文释义", null, settings.cardShowEnMeaning) { c -> onUpdate { it.copy(cardShowEnMeaning = c) } }
            ToggleRow("例句", null, settings.cardShowExamples) { c -> onUpdate { it.copy(cardShowExamples = c) } }
            ToggleRow("词组", "本地词典里以这个词开头的短语", settings.cardShowPhrases) { c -> onUpdate { it.copy(cardShowPhrases = c) } }
            ToggleRow("词根词缀", null, settings.cardShowRoot) { c -> onUpdate { it.copy(cardShowRoot = c) } }
            ToggleRow("同根词", null, settings.cardShowFamily) { c -> onUpdate { it.copy(cardShowFamily = c) } }
            ToggleRow("词形变化", "过去式、复数这类", settings.cardShowForms) { c -> onUpdate { it.copy(cardShowForms = c) } }
        }

        SectionCard(title = "外观", subtitle = "主题色 · 沉浸式布局", defaultExpanded = false) {
            ToggleRow(
                "跟随系统主题色",
                "Android 12 及以上按壁纸取色（Material You）；关掉则用品牌青绿",
                settings.dynamicColor
            ) { checked -> onUpdate { it.copy(dynamicColor = checked) } }
            Hint("深色 / 浅色跟随系统设置，这里只控制取色来源。")

            ToggleRow(
                "胶囊底栏",
                "开：底部导航是悬浮胶囊（老样式）；关：标准 Material 3 底部导航栏",
                settings.capsuleBottomBar
            ) { checked -> onUpdate { it.copy(capsuleBottomBar = checked) } }
        }

        // ---------- 数据 ----------
        SectionCard(title = "数据备份与导入", subtitle = "导出 / 恢复生词本、识别记录、自定义释义", defaultExpanded = false) {
            val exportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")
            ) { uri -> if (uri != null) onExportBackup(uri) }
            val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
            ) { uri -> if (uri != null) onImportBackup(uri) }

            Text(
                "备份成一个 JSON 文件，包含：生词本（含复习进度）、识别记录（标题 + 全文 + 词框坐标）、你的自定义释义。\n" +
                    "照片文件不打包（体积太大），恢复到新手机后记录还在，只是没有原图可看。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 19.sp
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    onClick = {
                        val name = "wordlens-backup.json"
                        runCatching { exportLauncher.launch(name) }
                            .onFailure { onMessage("这台手机不支持选择保存位置") }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("导出备份") }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(
                    onClick = {
                        runCatching { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }
                            .onFailure { onMessage("这台手机不支持选择文件") }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("导入备份") }
            }
            Spacer(Modifier.height(6.dp))
            Hint("导入是「合并」不是覆盖：同一个生词保留复习进度较靠后的那条，重复的识别记录会跳过。")

            Spacer(Modifier.height(14.dp))
            SubTitle("清理")
            OutlinedButton(onClick = onClearCache, modifier = Modifier.fillMaxWidth()) {
                Text("清空网络查询缓存")
            }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = onClearImages, modifier = Modifier.fillMaxWidth()) {
                Text("删除本地照片（保留识别文字）")
            }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = onClearHistory, modifier = Modifier.fillMaxWidth()) {
                Text("清空查词历史")
            }
        }

        // ---------- AI ----------
        SectionCard(
            title = "AI",
            subtitle = if (settings.aiReady) "已配置：${settings.aiModel}" else "未配置（可选）",
            defaultExpanded = settings.aiEnabled
        ) {
            ToggleRow(
                "启用 AI",
                "词卡上的「AI 详解 / 例句 / 搭配」和整篇精读都靠它",
                settings.aiEnabled
            ) { checked -> onUpdate { it.copy(aiEnabled = checked) } }
            if (settings.aiEnabled) {
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = settings.aiBaseUrl,
                    onValueChange = { v -> onUpdate { it.copy(aiBaseUrl = v) } },
                    label = { Text("Base URL（OpenAI 兼容，含 /v1）", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = settings.aiModel,
                    onValueChange = { v -> onUpdate { it.copy(aiModel = v) } },
                    label = { Text("模型名", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = settings.aiApiKey,
                    onValueChange = { v -> onUpdate { it.copy(aiApiKey = v) } },
                    label = { Text("API Key", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Hint("Key 只存在本机 App 私有目录的偏好文件里，不上传、不进日志。")
            }
        }

        // ---------- 关于 ----------
        SectionCard(title = "权限自检", subtitle = "相机 · 通知 · 悬浮窗 · 自启动", defaultExpanded = false) {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            val permTick = remember { mutableStateOf(0) }
            val cameraLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
            ) { permTick.value++ }
            val notifLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
            ) { permTick.value++ }

            val camOk = androidx.core.content.ContextCompat.checkSelfPermission(
                ctx, android.Manifest.permission.CAMERA
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            val notifOk = android.os.Build.VERSION.SDK_INT < 33 ||
                androidx.core.content.ContextCompat.checkSelfPermission(
                    ctx, android.Manifest.permission.POST_NOTIFICATIONS
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            val overlayOk = android.provider.Settings.canDrawOverlays(ctx)

            PermRow("相机", "拍照识别", camOk) {
                cameraLauncher.launch(android.Manifest.permission.CAMERA)
            }
            PermRow("通知", "每日提醒、悬浮窗常驻提示", notifOk) {
                if (android.os.Build.VERSION.SDK_INT >= 33) {
                    notifLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            PermRow("显示在其他应用上层", "悬浮查词", overlayOk) {
                onRequestOverlayPermission()
            }
            Spacer(Modifier.height(4.dp))
            Hint("都会在使用对应功能时按需申请；这里只是方便你一次性检查。关掉权限不影响离线查词。")
        }

        SectionCard(title = "关于", subtitle = "词镜 WordLens " + com.wordlens.app.BuildConfig.VERSION_NAME, defaultExpanded = false) {
            Text(
                "照片只在手机本地识别（ML Kit 端侧模型），不上传。\n" +
                    "词典数据来自开源项目 ECDICT（MIT）。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 19.sp
            )
            Spacer(Modifier.height(8.dp))
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = onCheckUpdate, modifier = Modifier.fillMaxWidth()) {
                Text("检查更新")
            }
            ToggleRow(
                "启动时自动检查更新",
                "每次打开 App 静默查一次，有新版本才提示；没网或已是最新都不打扰",
                settings.autoCheckUpdate
            ) { checked -> onUpdate { it.copy(autoCheckUpdate = checked) } }
            Spacer(Modifier.height(10.dp))
            Hint("词素切分来自 CityLex（经 morphoneme 整理），同根词来自 Morpheme Lexicon（morphemelexicon.com），均为非商业引用。若引用方式不妥请联系我们，会立即调整或移除并致歉。")

            Spacer(Modifier.height(10.dp))
            Text(
                "仓库地址",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                REPO_URL,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                lineHeight = 18.sp,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .clip(MaterialTheme.shapes.small)
                    .clickable {
                        runCatching {
                            context.startActivity(
                                android.content.Intent(
                                    android.content.Intent.ACTION_VIEW,
                                    android.net.Uri.parse(REPO_URL)
                                )
                            )
                        }
                    }
                    .padding(vertical = 2.dp)
            )
            Text(
                "问题反馈、Release 下载、源码都在这里。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "签名证书 SHA-256（固定，覆盖安装不会冲突）：\n" +
                    "48:5f:0e:1d:de:10:65:73:4c:a5:08:ca:f3:5c:d0:f2:9f:2d:aa:cf:62:0c:28:e7:24:6b:c9:db:42:20:d0:a7",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 16.sp
            )
        }

        Spacer(Modifier.height(24.dp + com.wordlens.app.ui.LocalBottomBarInset.current))
    }
    }
}

private fun dictSummary(status: DictStatus, words: Int, activePackId: String): String = when (status) {
    DictStatus.READY -> if (activePackId.isBlank()) "内置包 · $words 词" else "扩展包 · $words 词"
    DictStatus.PREPARING -> "正在解包…"
    DictStatus.MISSING -> "不可用（assets/dict.db 缺失）"
    DictStatus.IDLE -> "未加载"
}

// ---------------- 小组件 ----------------

@Composable
private fun SectionCard(
    title: String,
    subtitle: String,
    defaultExpanded: Boolean,
    content: @Composable () -> Unit
) {
    val expanded = remember { mutableStateOf(defaultExpanded) }
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface
        )
    ) {
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { expanded.value = !expanded.value }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    if (expanded.value) "收起" else "展开",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (expanded.value) {
                Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp)) { content() }
            }
        }
    }
}

@Composable
private fun PermRow(name: String, why: String, granted: Boolean, onRequest: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(if (granted) "✓" else "✕",
            color = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyMedium)
            Text(why, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!granted) {
            TextButton(onClick = onRequest) { Text("去开启", fontSize = 12.sp) }
        }
    }
}

@Composable
private fun TtsModeRow(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                else Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            if (selected) "◉" else "○",
            fontSize = 15.sp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 17.sp
            )
        }
    }
}

@Composable
private fun SubTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
    )
}

@Composable
private fun Hint(text: String, error: Boolean = false) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        lineHeight = 16.sp,
        modifier = Modifier.padding(top = 6.dp)
    )
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, lineHeight = 22.sp)
            subtitle?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 17.sp
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun EngineRow(engine: TranslateEngine, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                else Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            if (selected) "◉" else "○",
            fontSize = 15.sp,
            color = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(engine.label, style = MaterialTheme.typography.bodyLarge, lineHeight = 21.sp)
            Text(
                engine.hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 17.sp
            )
        }
    }
}

@Composable
private fun PackRow(
    pack: DictPack,
    active: Boolean,
    onActivate: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(
                if (active) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                else Color.Transparent
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                (if (active) "✓ " else "") + pack.name,
                style = MaterialTheme.typography.bodyMedium,
                lineHeight = 20.sp
            )
            val subtitle = if (pack.builtIn) {
                if (pack.words > 0) "随 APK 内置 · ${pack.words} 词" else "随 APK 内置"
            } else {
                "${pack.words} 词 · ${pack.sizeMb}"
            }
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (!active) {
            TextButton(onClick = onActivate) { Text("切换", fontSize = 12.sp) }
        }
        if (!pack.builtIn) {
            TextButton(onClick = onDelete) {
                Text("删除", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun KeyField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, fontSize = 12.sp) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
    )
}
