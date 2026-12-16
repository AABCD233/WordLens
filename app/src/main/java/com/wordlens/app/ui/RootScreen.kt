package com.wordlens.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import com.wordlens.app.data.db.DictStatus
import com.wordlens.app.data.tts.TtsEngine
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import com.wordlens.app.ui.reader.WordSheet
import com.wordlens.app.ui.search.SearchScreen
import com.wordlens.app.ui.capture.CaptureScreen
import com.wordlens.app.ui.dictation.DictationScreen
import com.wordlens.app.ui.UpdateDialog
import com.wordlens.app.ui.reader.ReaderScreen
import com.wordlens.app.ui.settings.SettingsScreen
import com.wordlens.app.ui.wordbook.ReviewScreen
import com.wordlens.app.ui.wordbook.WordbookScreen

private enum class Tab { Camera, Search, Wordbook, Dictation, Settings }

/**
 * 顶层导航：三页（拍照 / 生词本 / 设置）+ 阅读页 + 复习页。
 * 只有 5 个目的地，自己管路由比引 navigation-compose 更省事也更可控。
 */
@Composable
fun RootScreen(
    vm: MainViewModel,
    quickSearch: Boolean = false,
    onQuickConsumed: () -> Unit = {}
) {
    val library by vm.library.collectAsState()
    val reader by vm.reader.collectAsState()
    val word by vm.word.collectAsState()
    val wordCanBack by vm.wordCanBack.collectAsState()
    val wordbook by vm.wordbook.collectAsState()
    val review by vm.review.collectAsState()
    val dictation by vm.dictation.collectAsState()
    val groups by vm.groups.collectAsState()
    val savedKeys by vm.savedKeys.collectAsState()
    val updateInfo by vm.update.collectAsState()
    LaunchedEffect(Unit) {
        // 启动时静默检查一次更新（设置里可关）
        if (vm.settings.value.autoCheckUpdate) vm.checkUpdate(silent = true)
        vm.refreshSavedKeys()
        // 上次下载的安装包已经没用了，启动时清掉
        vm.clearUpdateCache()
    }

    updateInfo?.let { info ->
        val downloading by vm.downloading.collectAsState()
        val progress by vm.downloadProgress.collectAsState()
        UpdateDialog(
            tag = info.tag,
            accel = vm.settings.value.githubAccel,
            downloading = downloading,
            progress = progress,
            onDismiss = vm::dismissUpdate,
            onConfirm = { accel -> vm.installUpdate(info, accel) }
        )
    }
    val settings by vm.settings.collectAsState()
    val dictStatus by vm.dictStatus.collectAsState()
    val dictProgress by vm.dictProgress.collectAsState()
    val dictWords by vm.dictWords.collectAsState()
    val ttsState by vm.ttsState.collectAsState()
    val packs by vm.packs.collectAsState()
    val packBusy by vm.packBusy.collectAsState()
    val searchQuery by vm.searchQuery.collectAsState()
    val suggestions by vm.suggestions.collectAsState()

    var tab by rememberSaveable { mutableStateOf(Tab.Camera) }
    var reviewing by rememberSaveable { mutableStateOf(false) }
    // 全局提示条：messages 以前根本没人收集，所以所有提示都发进了虚空
    val ctx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) {
        // 系统 Toast：不占布局、不盖住词卡内容、不吃触摸
        vm.messages.collect { msg ->
            android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    var showHistory by remember { mutableStateOf(false) }
    val phrasePage by vm.phrasePage.collectAsState()
    // 放在这里而不是页面内部：页面卸载再挂载时滚动位置还在
    val phraseListState = androidx.compose.foundation.lazy.rememberLazyListState()
    val exportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/plain")
    ) { uri -> uri?.let { vm.exportWordList(it) } }

    var noteWord by remember { mutableStateOf<String?>(null) }
    var renameId by remember { mutableStateOf<Long?>(null) }
    var renameInitial by remember { mutableStateOf("") }
    var deleteId by remember { mutableStateOf<Long?>(null) }
    val clipboard = LocalClipboardManager.current

    val readerVisible = reader.loading || reader.docId != 0L || reader.error != null

    BackHandler(enabled = reviewing) {
        reviewing = false
        vm.exitReview()
    }
    BackHandler(enabled = !reviewing && readerVisible) { vm.closeReader() }
    BackHandler(enabled = !reviewing && !readerVisible && tab != Tab.Camera) { tab = Tab.Camera }

    when {
        showHistory -> {
            // 全面屏返回手势：先回拍照页，而不是直接退到桌面
            androidx.activity.compose.BackHandler(enabled = true) { showHistory = false }
            com.wordlens.app.ui.history.DocumentHistoryScreen(
            docs = library,
            onBack = { showHistory = false },
            onOpen = { id ->
                showHistory = false
                vm.openDocument(id)
            },
            onDelete = { ids -> vm.deleteDocuments(ids) }
            )
        }

        reviewing -> ReviewScreen(
            state = review,
            speechRate = settings.speechRate,
            onSpeak = vm::speak,
            onReveal = vm::revealReview,
            onGrade = vm::gradeReview,
            onExit = {
                reviewing = false
                vm.exitReview()
            }
        )

        readerVisible -> ReaderScreen(
            state = reader,
            word = word,
            settings = settings,
            onBack = vm::closeReader,
            onWordTap = vm::lookupWord,
            onModeChange = { mode -> vm.updateSettings { it.copy(readerMode = mode) } },
            onRename = {
                renameInitial = reader.title
                renameId = reader.docId
            },
            onDeleteDoc = reader.docId.takeIf { it != 0L }?.let { id -> { deleteId = id } },
            onTranslateAll = { vm.translateFullText() },
            onAnalyze = { vm.analyzeArticle(force = reader.aiArticle != null) },
            onManualLookup = { w -> vm.lookupWord(w, null) },
            onPrevDoc = { vm.openAdjacent(-1) },
            onNextDoc = { vm.openAdjacent(+1) },
            showPager = vm.inBatch(),
            onMessage = vm::toast
        )

        else -> {
            val onPick: (Tab) -> Unit = { next ->
                tab = next
                if (next == Tab.Wordbook) vm.refreshWordbook()
            }
            Scaffold(
                // 顶栏各页自己画（TopAppBar 自带状态栏留白），这里只负责底部导航
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    // 胶囊模式不占位：它浮在内容之上，页面自己用 LocalBottomBarInset 留空白
                    if (!settings.capsuleBottomBar) {
                        AppNavigationBar(current = tab, dueCount = wordbook.due, onSelect = onPick)
                    }
                }
            ) { inner ->
                CompositionLocalProvider(
                    LocalBottomBarInset provides if (settings.capsuleBottomBar) 96.dp else 0.dp
                ) {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.fillMaxSize().padding(inner)) {
                            when (tab) {
                    Tab.Camera -> CaptureScreen(
                        recent = library,
                        dictStatus = dictStatus,
                        dictProgress = dictProgress,
                        onOpen = vm::openDocument,
                        onCaptured = vm::analyzeImage,
                        onRename = { doc ->
                            renameInitial = doc.title
                            renameId = doc.id
                        },
                        onDelete = { doc -> deleteId = doc.id },
                        onMessage = vm::toast,
                        onBatch = vm::analyzeBatch,
                        onOpenHistory = { showHistory = true }
                    )

                    Tab.Search -> SearchScreen(
                        query = searchQuery,
                        suggestions = suggestions,
                        dictReady = dictStatus == DictStatus.READY,
                        dictWords = dictWords,
                        onQueryChange = vm::onSearchQueryChange,
                        onSubmit = { q -> vm.searchWord(q) },
                        onPick = { w -> vm.searchWord(w) },
                        history = vm.history(),
                        onClearHistory = vm::clearHistory,
                        onMessage = vm::toast
                    )

                    Tab.Wordbook -> WordbookScreen(
                        state = wordbook,
                        dictReady = dictStatus == DictStatus.READY,
                        onSearch = vm::searchWordbook,
                        onOpenWord = { w -> vm.lookupWord(w) },
                        onDelete = vm::deleteSaved,
                        onStartReview = {
                            reviewing = true
                            vm.startReview()
                        },
                        onRefresh = { vm.refreshWordbook() },
                        onSetGroup = { w, g -> vm.setWordGroup(w, g) },
                        onSetGroupBatch = { ws, g -> vm.setWordGroupBatch(ws, g) },
                        onExportText = { exportLauncher.launch("wordlens-words.txt") },
                        onOpenStats = { vm.openStats() },
                        onDeleteMany = { ws -> vm.deleteWords(ws) },
                        groups = groups,
                        onReviewSelected = { ws ->
                            vm.startReviewSelected(ws)
                            reviewing = true
                        }
                    )

                    Tab.Dictation -> DictationScreen(
                        state = dictation,
                        history = vm.dictationHistory(),
                        onStart = vm::startDictation,
                        onNext = vm::nextDictationCard,
                        onPrev = vm::prevDictationCard,
                        onMark = vm::markDictation,
                        onRestart = vm::restartDictation,
                        onFinish = vm::finishDictation,
                        onSpeak = vm::speak,
                        onTogglePick = vm::toggleDictationPick,
                        onClearPicks = vm::clearDictationPicks,
                        onSelectAll = vm::selectAllDictation
                    )

                    Tab.Settings -> SettingsScreen(
                        settings = settings,
                        dictStatus = dictStatus,
                        dictWords = dictWords,
                        ttsReady = ttsState == TtsEngine.State.READY,
                        onUpdate = vm::updateSettings,
                        onClearCache = vm::clearNetworkCache,
                        packs = packs,
                        activePackId = settings.activePackId,
                        packBusy = packBusy,
                        onInstallPack = vm::installPack,
                        onImportPackFile = { uri, name -> vm.importPackFromUri(uri, name) },
                        onInstallOfficial = vm::installOfficialPack,
                        onActivatePack = vm::activatePack,
                        onDeletePack = vm::deletePack,
                        onClearHistory = vm::clearHistory,
                        onClearImages = vm::clearImages,
                        onCheckUpdate = vm::checkUpdate,
                        onToggleFloating = vm::toggleFloating,
                        onRequestOverlayPermission = {
                            val i = android.content.Intent(
                                android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                android.net.Uri.parse("package:" + ctx.packageName)
                            )
                            runCatching { ctx.startActivity(i) }
                        },
                        onExportBackup = { uri -> vm.exportBackup(uri) },
                        onImportBackup = { uri -> vm.importBackup(uri) },
                        onMessage = vm::toast
                    )
                            }
                        }
                        // 胶囊浮在内容之上，不占高度
                        if (settings.capsuleBottomBar) {
                            CapsuleNavBar(
                                current = tab,
                                dueCount = wordbook.due,
                                onSelect = onPick,
                                modifier = Modifier.align(Alignment.BottomCenter)
                            )
                        }
                    }
                }
            }
        }
    }

    // 悬浮球点进来：直接弹输入框查词
    var showQuickInput by remember { mutableStateOf(false) }
    LaunchedEffect(tab) {
        if (tab == Tab.Dictation) vm.loadDictationPool()
        if (tab == Tab.Wordbook) vm.refreshGroups()
    }

    LaunchedEffect(quickSearch) {
        if (quickSearch) {
            showQuickInput = true
            onQuickConsumed()
        }
    }
    if (showQuickInput) {
        WordInputDialog(
            onDismiss = { showQuickInput = false },
            onConfirm = { w ->
                showQuickInput = false
                vm.searchWord(w)
            }
        )
    }

    if (!settings.disclaimerAccepted) {
        DisclaimerDialog(onAccept = vm::acceptDisclaimer)
    }

    // 词卡：所有页面共用（拍照阅读、直接查词都能弹）
    if (word.visible) {
        WordSheet(
            word = word,
            settings = settings,
            onDismiss = vm::dismissWord,
            onSpeak = vm::speak,
            onSave = vm::saveCurrentWord,
            alreadySaved = word.query.isNotBlank() && word.query.lowercase() in savedKeys,
            onAiExplain = { kind -> vm.requestAiExplain(kind) },
            onTranslateExample = { example -> vm.translateExample(example) },
            onEditNote = { noteWord = word.definition?.lemma?.ifBlank { null } ?: word.query },
            onLookupWord = { w -> vm.lookupWord(w, word.sentence) },
            onOpenPhrases = { vm.openPhrases(word.definition?.lemma?.ifBlank { null } ?: word.query) },
            onCopy = { text ->
                clipboard.setText(AnnotatedString(text))
                vm.toast("已复制")
            },
            canGoBack = wordCanBack,
            onBack = { vm.backToPrevWord() }
        )
    }

    // 词组二级页：独立于词卡，词卡关掉后它还在
    // 必须写在词卡之后，窗口才会叠在词卡上面
    val pp = phrasePage
    if (pp != null) {
        com.wordlens.app.ui.reader.PhraseListScreen(
            word = pp.word,
            phrases = pp.items,
            listState = phraseListState,
            onBack = { vm.closePhrases() },
            onLookup = { w -> vm.lookupFromPhrase(w) }
        )
    }

    // 学习统计：独立窗口，从生词本页进入
    val statsOpen by vm.statsOpen.collectAsState()
    val statsData by vm.stats.collectAsState()
    if (statsOpen) {
        androidx.activity.compose.BackHandler(enabled = true) { vm.closeStats() }
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { vm.closeStats() },
            properties = androidx.compose.ui.window.DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            com.wordlens.app.ui.stats.StatsScreen(
                stats = statsData,
                onBack = { vm.closeStats() }
            )
        }
    }

    noteWord?.let { w ->
        NoteDialog(
            word = w,
            initial = word.definition?.userNote.orEmpty(),
            onDismiss = { noteWord = null },
            onConfirm = { note ->
                vm.saveUserNote(w, note)
                noteWord = null
            }
        )
    }

    renameId?.let { id ->
        RenameDialog(
            initial = renameInitial,
            onDismiss = { renameId = null },
            onConfirm = { newTitle ->
                vm.renameDocument(id, newTitle)
                renameId = null
            }
        )
    }

    deleteId?.let { id ->
        ConfirmDeleteDialog(
            title = "删除这条识别记录？",
            message = "照片和识别结果会一起删掉，删了没法恢复。生词本里的单词不受影响。",
            onDismiss = { deleteId = null },
            onConfirm = {
                vm.deleteDocument(id)
                if (reader.docId == id) vm.closeReader()
                deleteId = null
            }
        )
    }

}

/** 悬浮胶囊底栏：不贴边、圆角、浮在内容上（旧样式，做成可选项） */
@Composable
private fun CapsuleNavBar(
    current: Tab,
    dueCount: Int,
    onSelect: (Tab) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 30.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(30.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 3.dp,
            shadowElevation = 8.dp
        ) {
            Row(
                Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CapsuleNavItem(NavIconKind.Camera, "拍照", current == Tab.Camera) { onSelect(Tab.Camera) }
                CapsuleNavItem(NavIconKind.Search, "查词", current == Tab.Search) { onSelect(Tab.Search) }
                CapsuleNavItem(
                    NavIconKind.Book,
                    if (dueCount > 0) "复习 $dueCount" else "生词本",
                    current == Tab.Wordbook
                ) { onSelect(Tab.Wordbook) }
                CapsuleNavItem(NavIconKind.Pen, "默写", current == Tab.Dictation) { onSelect(Tab.Dictation) }
                CapsuleNavItem(NavIconKind.Settings, "设置", current == Tab.Settings) { onSelect(Tab.Settings) }
            }
        }
    }
}

@Composable
private fun CapsuleNavItem(kind: NavIconKind, label: String, selected: Boolean, onClick: () -> Unit) {
    val bg by androidx.compose.animation.animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.secondaryContainer
        else Color.Transparent,
        label = "navBg"
    )
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(24.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        NavIcon(
            kind = kind,
            tint = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
            else MaterialTheme.colorScheme.onSurfaceVariant,
            sizeDp = 22
        )
        Spacer(Modifier.height(3.dp))
        Text(
            label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
            else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** 标准 MD3 底部导航：贴底、全宽，选中项自带胶囊指示器 */
@Composable
private fun AppNavigationBar(
    current: Tab,
    dueCount: Int,
    onSelect: (Tab) -> Unit
) {
    NavigationBar {
        NavigationBarItem(
            selected = current == Tab.Camera,
            onClick = { onSelect(Tab.Camera) },
            icon = { NavIcon(NavIconKind.Camera, LocalContentColor.current) },
            label = { Text("拍照") }
        )
        NavigationBarItem(
            selected = current == Tab.Search,
            onClick = { onSelect(Tab.Search) },
            icon = { NavIcon(NavIconKind.Search, LocalContentColor.current) },
            label = { Text("查词") }
        )
        NavigationBarItem(
            selected = current == Tab.Wordbook,
            onClick = { onSelect(Tab.Wordbook) },
            icon = {
                if (dueCount > 0) {
                    BadgedBox(badge = { Badge { Text("$dueCount") } }) {
                        NavIcon(NavIconKind.Book, LocalContentColor.current)
                    }
                } else {
                    NavIcon(NavIconKind.Book, LocalContentColor.current)
                }
            },
            label = { Text("生词本") }
        )
        NavigationBarItem(
            selected = current == Tab.Dictation,
            onClick = { onSelect(Tab.Dictation) },
            icon = { NavIcon(NavIconKind.Pen, LocalContentColor.current) },
            label = { Text("默写") }
        )
        NavigationBarItem(
            selected = current == Tab.Settings,
            onClick = { onSelect(Tab.Settings) },
            icon = { NavIcon(NavIconKind.Settings, LocalContentColor.current) },
            label = { Text("设置") }
        )
    }
}

@Composable
private fun Emoji(emoji: String) {
    Text(emoji, textAlign = TextAlign.Center)
}
