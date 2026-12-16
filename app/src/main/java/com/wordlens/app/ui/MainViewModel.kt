package com.wordlens.app.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import com.wordlens.app.AppContainer
import com.wordlens.app.data.db.DocumentRow
import com.wordlens.app.data.dict.AiKind
import com.wordlens.app.data.db.DictPack
import com.wordlens.app.data.db.DictPackManager
import com.wordlens.app.data.db.DictStatus
import com.wordlens.app.data.db.SavedWord
import com.wordlens.app.data.model.Definition
import com.wordlens.app.data.model.OcrResult
import com.wordlens.app.data.settings.Settings
import com.wordlens.app.data.tts.TtsEngine
import com.wordlens.app.data.model.WordNormalizer
import com.wordlens.app.util.ImageFiles
import com.wordlens.app.util.OcrCodec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ReaderUi(
    val loading: Boolean = false,
    val docId: Long = 0,
    val title: String = "",
    val text: String = "",
    val ocr: OcrResult = OcrResult.EMPTY,
    val bitmap: Bitmap? = null,
    val error: String? = null,
    /** 全文译文；null 表示还没翻过 */
    val zhText: String? = null,
    val zhLoading: Boolean = false,
    val zhError: String? = null,
    val aiArticle: String? = null,
    val aiArticleLoading: Boolean = false,
    val aiArticleError: String? = null
)

data class WordUi(
    val visible: Boolean = false,
    val query: String = "",
    val sentence: String? = null,
    val loading: Boolean = false,
    val definition: Definition? = null,
    val aiText: String? = null,
    val aiLoading: Boolean = false,
    val aiError: String? = null,
    /** 当前 AI 结果是哪个维度：explain / examples / collocations */
    val aiKind: String = "",
    /** 同词族派生词（离线，来自 morph.db） */
    val derivatives: List<String> = emptyList(),
    /** 词素切分（来自 CityLex 标注） */
    val morphology: List<com.wordlens.app.data.dict.MorphHint> = emptyList(),
    /** 例句译文：key 是原文 */
    val exampleZh: Map<String, String> = emptyMap(),
    val translatingExample: String? = null
)

data class WordbookUi(
    val items: List<SavedWord> = emptyList(),
    val total: Int = 0,
    val due: Int = 0,
    val query: String = ""
)

enum class DictationStage { SETUP, PRESENT, REVIEW, RESULT }

data class DictationUi(
    val stage: DictationStage = DictationStage.SETUP,
    /** 打乱后的题目（就是用户选中的那些词） */
    val queue: List<SavedWord> = emptyList(),
    /** PRESENT 阶段看到第几个；REVIEW 阶段同样用它 */
    val index: Int = 0,
    /** REVIEW 阶段每个词的对错，顺序与 queue 一致；null = 还没评 */
    val marks: List<Boolean?> = emptyList(),
    /** true = 显示英文（写中文）；false = 显示中文（写英文） */
    val reverse: Boolean = false,
    val pool: List<SavedWord> = emptyList(),
    val selected: Set<String> = emptySet()
) {
    val total: Int get() = queue.size
    val correct: Int get() = marks.count { it == true }
    val wrong: Int get() = marks.count { it == false }
}

data class ReviewUi(
    val active: Boolean = false,
    val queue: List<SavedWord> = emptyList(),
    val index: Int = 0,
    val revealed: Boolean = false,
    val finished: Boolean = false,
    val reviewed: Int = 0
)

class MainViewModel(private val app: AppContainer) : ViewModel() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val settings: StateFlow<Settings> = app.settings.state
    val dictStatus: StateFlow<DictStatus> = app.dictStore.status
    /** 词典解包进度 0f–1f，null 表示不确定 */
    val dictProgress: StateFlow<Float?> = app.dictStore.unpackProgress
    val ttsState = app.tts.state

    private val _library = MutableStateFlow<List<DocumentRow>>(emptyList())
    val library: StateFlow<List<DocumentRow>> = _library.asStateFlow()

    /** 本次连拍产生的文档 id（按拍摄顺序），阅读页翻页只在这一组里走 */
    private val batchIds = mutableListOf<Long>()
    private var batchActive = false

    private val _reader = MutableStateFlow(ReaderUi())
    val reader: StateFlow<ReaderUi> = _reader.asStateFlow()

    private val _word = MutableStateFlow(WordUi())
    val word: StateFlow<WordUi> = _word.asStateFlow()

    private val _wordbook = MutableStateFlow(WordbookUi())
    val wordbook: StateFlow<WordbookUi> = _wordbook.asStateFlow()

    private val _dictation = MutableStateFlow(DictationUi())
    val dictation: StateFlow<DictationUi> = _dictation.asStateFlow()

    private val _review = MutableStateFlow(ReviewUi())
    val review: StateFlow<ReviewUi> = _review.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _dictWords = MutableStateFlow(0)
    val dictWords: StateFlow<Int> = _dictWords.asStateFlow()

    private val _packs = MutableStateFlow<List<DictPack>>(emptyList())
    val packs: StateFlow<List<DictPack>> = _packs.asStateFlow()

    /** 下载词典包时的进度文字，null = 空闲 */
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _suggestions = MutableStateFlow<List<String>>(emptyList())
    val suggestions: StateFlow<List<String>> = _suggestions.asStateFlow()

    private var suggestJob: kotlinx.coroutines.Job? = null

    private val _packBusy = MutableStateFlow<String?>(null)
    val packBusy: StateFlow<String?> = _packBusy.asStateFlow()

    private val _packProgress = MutableStateFlow(0L)
    val packProgress: StateFlow<Long> = _packProgress.asStateFlow()

    init {
        scope.launch {
            // 上次选的扩展包还在就继续用它
            val active = app.dictPacks.activeId()
            if (active.isNotBlank()) {
                app.dictPacks.installed().firstOrNull { it.id == active && !it.builtIn }
                    ?.let { app.dictStore.usePack(it.file) }
            }
            app.dictionary.ensureDictReady()
            _dictWords.value = app.dictionary.dictWordCount()
            refreshPacks()
        }
        refreshLibrary()
    }

    // ---------------- 文档 / OCR ----------------

    /** 检查到的新版本（非空时弹窗询问） */
    private val _update = MutableStateFlow<com.wordlens.app.data.UpdateChecker.Latest?>(null)
    val update: StateFlow<com.wordlens.app.data.UpdateChecker.Latest?> = _update.asStateFlow()

    private val _downloading = MutableStateFlow(false)
    val downloading: StateFlow<Boolean> = _downloading.asStateFlow()

    /** 词组二级页：当前词 + 全部词组 */
    data class PhrasePage(val word: String, val items: List<Pair<String, String>>)

    private val _phrasePage = MutableStateFlow<PhrasePage?>(null)
    val phrasePage: StateFlow<PhrasePage?> = _phrasePage.asStateFlow()

    /** 从词组页点进去查词时，记下这一页，关掉词卡后原样还回去 */
    private var phraseReturn: PhrasePage? = null

    /** 词卡叠层：从词卡里再查一个词时把上一张压进来，点「‹ 上一个」能退回去 */
    private val wordStack = ArrayDeque<WordUi>()
    private val _wordCanBack = MutableStateFlow(false)
    val wordCanBack: StateFlow<Boolean> = _wordCanBack.asStateFlow()

    /** 打开「查看全部词组」：重新查一次，上限放宽 */
    fun openPhrases(word: String) {
        scope.launch {
            val items = runCatching { app.dictStore.phrases(word.lowercase(), 300) }
                .getOrDefault(emptyList())
            _phrasePage.value = PhrasePage(word, items)
        }
    }

    fun closePhrases() {
        _phrasePage.value = null
        phraseReturn = null
    }

    /** 词组页里点某条：关掉列表去查词，关词卡时再回来 */
    fun lookupFromPhrase(word: String) {
        phraseReturn = _phrasePage.value
        _phrasePage.value = null
        lookupWord(word, null)
    }

    /** 学习统计（打开统计页时算一次） */
    private val _stats = MutableStateFlow<com.wordlens.app.data.db.AppDatabase.Stats?>(null)
    val stats: StateFlow<com.wordlens.app.data.db.AppDatabase.Stats?> = _stats.asStateFlow()

    private val _statsOpen = MutableStateFlow(false)
    val statsOpen: StateFlow<Boolean> = _statsOpen.asStateFlow()

    fun openStats() {
        _statsOpen.value = true
        scope.launch {
            _stats.value = runCatching { app.database.stats() }.getOrNull()
        }
    }

    fun closeStats() {
        _statsOpen.value = false
    }

    /** 下载进度 0f–1f；null 表示不知道总量 */
    private val _downloadProgress = MutableStateFlow<Float?>(null)
    val downloadProgress: StateFlow<Float?> = _downloadProgress.asStateFlow()

    fun dismissUpdate() { _update.value = null }

    /** 下载并交给系统安装器；装完在下次启动时清掉安装包 */
    fun installUpdate(latest: com.wordlens.app.data.UpdateChecker.Latest, useAccel: Boolean) {
        val apkUrl = latest.apkUrl ?: run {
            _messages.tryEmit("这个版本没有安装包附件，去 Releases 页面手动下载")
            return
        }
        if (_downloading.value) return
        _downloading.value = true
        updateSettings { it.copy(githubAccel = useAccel) }
        scope.launch {
            val dir = java.io.File(app.appContext.cacheDir, "update")
            dir.mkdirs()
            val dest = java.io.File(dir, "wordlens-${latest.tag}.apk")
            _downloadProgress.value = 0f
            val result = app.updates.download(apkUrl, dest) { done, total ->
                _downloadProgress.value = if (total > 0) {
                    (done.toFloat() / total).coerceIn(0f, 1f)
                } else null
            }
            _downloading.value = false
            _downloadProgress.value = null
            result.onSuccess { file ->
                _update.value = null
                launchInstaller(file)
            }.onFailure {
                _messages.tryEmit("下载失败：${it.message ?: "网络不通"}")
            }
        }
    }

    private fun launchInstaller(file: java.io.File) {
        runCatching {
            val uri = androidx.core.content.FileProvider.getUriForFile(
                app.appContext,
                app.appContext.packageName + ".fileprovider",
                file
            )
            val i = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            app.appContext.startActivity(i)
            _messages.tryEmit("已交给系统安装器")
        }.onFailure {
            _messages.tryEmit("打开安装器失败：${it.message}")
        }
    }

    /** 清掉上次下载的安装包（安装完成后没用了） */
    fun clearUpdateCache() {
        runCatching { java.io.File(app.appContext.cacheDir, "update").deleteRecursively() }
    }

    /** 当前生词本里的词（用于词卡判断"已加入"） */
    private val _savedKeys = MutableStateFlow<Set<String>>(emptySet())
    val savedKeys: StateFlow<Set<String>> = _savedKeys.asStateFlow()

    private val _groups = MutableStateFlow<List<String>>(emptyList())
    val groups: StateFlow<List<String>> = _groups.asStateFlow()

    fun refreshSavedKeys() {
        scope.launch {
            _savedKeys.value = runCatching { app.database.allWordNames().map { it.lowercase() }.toSet() }
                .getOrDefault(emptySet())
        }
    }

    fun refreshGroups() {
        scope.launch { _groups.value = runCatching { app.database.customGroups() }.getOrDefault(emptyList()) }
    }

    fun refreshLibrary() {
        scope.launch { _library.value = app.database.recentDocuments(60) }
    }

    /** 拍照（自己落盘的 File）或相册（content://），统一走这里 */
    fun analyzeImage(uri: Uri, ownedFile: File? = null) {
        _reader.value = ReaderUi(loading = true)
        scope.launch { processImage(uri, ownedFile) }
    }

    /**
     * 连拍：一张张串行识别，全部落库后再回到第一张。
     * 串行是关键——并发调用 OCR 会互相覆盖，后面的照片就不会入库。
     */
    fun analyzeBatch(items: List<Pair<Uri, java.io.File?>>) {
        if (items.isEmpty()) return
        _reader.value = ReaderUi(loading = true)
        scope.launch {
            batchIds.clear()
            batchActive = true
            items.forEach { (uri, file) -> processImage(uri, file) }
            batchActive = false
            batchIds.firstOrNull()?.let { openDocument(it) }
            _messages.tryEmit(
                if (batchIds.size > 1) "已识别 ${batchIds.size} 张，可用左右箭头翻页"
                else "已识别 ${batchIds.size} 张"
            )
        }
    }

    /** 识别一张并落库，返回文档 id；失败返回 null */
    private suspend fun processImage(uri: Uri, ownedFile: java.io.File?): Long? {
        return try {
            val result = app.ocr.recognize(uri)
            if (result.wordCount == 0) {
                _reader.value = ReaderUi(
                    loading = false,
                    error = "没有识别到英文文字。试试靠近一点、光线亮一点，或者换一张更清晰的图。"
                )
                return null
            }
            val title = result.lines.firstOrNull { it.text.isNotBlank() }?.text
                ?.take(40)?.trim()
                ?: "识别于 " + SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date())

            val doc = DocumentRow(
                title = title,
                imagePath = ownedFile?.absolutePath,
                fullText = result.fullText,
                wordsJson = OcrCodec.encode(result),
                imageWidth = result.imageWidth,
                imageHeight = result.imageHeight,
                wordCount = result.wordCount,
                createdAt = System.currentTimeMillis()
            )
            val id = app.database.insertDocument(doc)
            if (batchActive) batchIds.add(id)
            _reader.value = ReaderUi(
                loading = false,
                docId = id,
                title = title,
                text = result.fullText,
                ocr = result,
                bitmap = ownedFile?.let { ImageFiles.loadSampled(it, 1600) }
            )
            refreshLibrary()
            id
        } catch (t: Throwable) {
            _reader.value = ReaderUi(
                loading = false,
                error = "识别失败：${t.message ?: t.javaClass.simpleName}"
            )
            null
        }
    }

    /** 当前阅读页是否处于「连拍多张」状态，用来决定要不要显示左右箭头 */
    fun inBatch(): Boolean = batchIds.size > 1

    fun openAdjacent(delta: Int) {
        // 连拍过就只在那一批里翻，不掺历史记录
        if (batchIds.size > 1) {
            val cur = _reader.value.docId
            val idx = batchIds.indexOf(cur)
            if (idx < 0) {
                _messages.tryEmit("这不是连拍里的照片")
                return
            }
            val target = batchIds.getOrNull(idx + delta)
            if (target == null) {
                _messages.tryEmit(
                    if (delta < 0) "已经是本组第一张" else "已经是本组最后一张"
                )
                return
            }
            _messages.tryEmit("本组第 ${idx + delta + 1} / ${batchIds.size} 张")
            openDocument(target)
            return
        }
        scope.launch {
            val docs = app.database.allDocuments()
            if (docs.isEmpty()) return@launch
            val cur = _reader.value.docId
            var idx = docs.indexOfFirst { it.id == cur }
            // docId 对不上时（刚识别完还没落库之类），退化为从最新一张开始
            if (idx < 0) idx = 0
            val target = docs.getOrNull(idx + delta)
            if (target == null) {
                _messages.tryEmit(if (delta < 0) "已经是第一张了" else "已经是最后一张了")
                return@launch
            }
            _messages.tryEmit("第 ${idx + delta + 1} / ${docs.size} 张")
            openDocument(target.id)
        }
    }

    fun openDocument(id: Long) {
        _reader.value = ReaderUi(loading = true, docId = id)
        scope.launch {
            val doc = app.database.document(id)
            if (doc == null) {
                _reader.value = ReaderUi(loading = false, error = "这条记录已经不在了")
                return@launch
            }
            val ocr = OcrCodec.decode(doc.wordsJson)
            _reader.value = ReaderUi(
                loading = false,
                docId = doc.id,
                title = doc.title,
                text = doc.fullText,
                ocr = ocr,
                bitmap = doc.imagePath?.let { path ->
                    val f = File(path)
                    if (f.exists()) ImageFiles.loadSampled(f, 1600) else null
                }
            )
        }
    }

    fun closeReader() {
        _reader.value = ReaderUi()
        wordStack.clear()
        _wordCanBack.value = false
        _word.value = WordUi()
        scheduleOcrRelease()
    }

    fun renameDocument(id: Long, newTitle: String) {
        val title = newTitle.trim().take(80)
        if (title.isEmpty()) {
            _messages.tryEmit("名字不能为空")
            return
        }
        scope.launch {
            app.database.updateDocumentTitle(id, title)
            if (_reader.value.docId == id) _reader.value = _reader.value.copy(title = title)
            refreshLibrary()
            _messages.tryEmit("已改名为「$title」")
        }
    }

    fun deleteDocument(id: Long) {
        scope.launch {
            app.database.document(id)?.imagePath?.let { ImageFiles.deleteQuietly(File(it)) }
            app.database.deleteDocument(id)
            refreshLibrary()
            _messages.tryEmit("已删除这条记录")
        }
    }

    // ---------------- 查词 ----------------

    fun lookupWord(raw: String, sentence: String? = null) {
        // 新查一个词：上一次的词组页到此为止，别跟着新词卡冒出来
        if (phraseReturn == null && _phrasePage.value != null) _phrasePage.value = null
        val key = WordNormalizer.normalize(raw)
        if (key.isEmpty()) return
        val cur = _word.value
        if (cur.visible) {
            // 从词卡里再点一个词：把当前这张压栈（查完能退回来）
            if (!cur.loading && cur.query.isNotBlank() && !cur.query.equals(raw, ignoreCase = true)) {
                wordStack.addLast(cur)
                while (wordStack.size > 20) wordStack.removeFirst()
            }
        } else {
            wordStack.clear()
        }
        _wordCanBack.value = wordStack.isNotEmpty()
        _word.value = WordUi(visible = true, query = raw, sentence = sentence, loading = true)
        scope.launch {
            val def = runCatching { app.dictionary.lookup(raw) }.getOrElse { Definition.empty(raw) }
            val lemma = def.lemma.ifBlank { raw }
            val deriv = runCatching { app.morph.derivatives(lemma) }.getOrDefault(emptyList())
            val morph = runCatching { app.morph.morphology(lemma) }.getOrDefault(emptyList())
            _word.value = _word.value.copy(
                loading = false,
                definition = def,
                query = raw,
                derivatives = deriv,
                morphology = morph
            )
            if (def.onlineFailed) {
                _messages.tryEmit("没联网，只显示了离线释义")
            }
            if (settings.value.autoSpeak) speak(def.lemma)
        }
    }

    /** 直接查词页的输入联想（防抖 180ms，别每敲一个字母就查库） */
    fun onSearchQueryChange(query: String) {
        _searchQuery.value = query
        suggestJob?.cancel()
        val q = query.trim()
        if (q.isEmpty()) {
            _suggestions.value = emptyList()
            return
        }
        suggestJob = scope.launch {
            kotlinx.coroutines.delay(180)
            _suggestions.value = runCatching {
                app.dictionary.suggest(q.lowercase(), 20)
            }.getOrDefault(emptyList())
        }
    }

    fun clearSearch() {
        suggestJob?.cancel()
        _searchQuery.value = ""
        _suggestions.value = emptyList()
    }

    /** 直接查词（不依赖 OCR），顺带记进历史 */
    fun searchWord(raw: String) {
        val q = raw.trim()
        if (q.isEmpty()) return
        val key = q.lowercase()
        val old = history().filter { it.lowercase() != key }
        val next = (listOf(q) + old).take(15)
        updateSettings { it.copy(searchHistory = next.joinToString(",")) }
        lookupWord(q, null)
    }

    /** 查词历史（最新在前） */
    fun history(): List<String> =
        settings.value.searchHistory.split(",").map { it.trim() }.filter { it.isNotEmpty() }

    fun clearHistory() {
        updateSettings { it.copy(searchHistory = "") }
        _messages.tryEmit("已清空查词历史")
    }

    /** 删掉已识别的照片文件，文字记录保留 */
    fun clearImages() {
        scope.launch {
            val dir = java.io.File(app.appContext.filesDir, "documents")
            val n = dir.listFiles()?.count { it.isFile } ?: 0
            dir.listFiles()?.forEach { runCatching { it.delete() } }
            _messages.tryEmit("已删除 $n 张本地照片（文字记录还在）")
        }
    }

    /** 退出阅读页后 2 分钟没人再识别，就释放 ML Kit 识别器（它常驻 30–50MB） */
    private var ocrIdleJob: kotlinx.coroutines.Job? = null

    private fun scheduleOcrRelease() {
        ocrIdleJob?.cancel()
        ocrIdleJob = scope.launch {
            kotlinx.coroutines.delay(120_000)
            app.ocr.close()
        }
    }

    /** 回退到上一张词卡；栈空返回 false */
    fun backToPrevWord(): Boolean {
        val prev = wordStack.removeLastOrNull() ?: return false
        _word.value = prev
        _wordCanBack.value = wordStack.isNotEmpty()
        return true
    }

    fun dismissWord() {
        wordStack.clear()
        _wordCanBack.value = false
        _word.value = WordUi()
        // 只有「从词组点进来」的那次才把列表还回去，避免在别处查词时冒出旧列表
        phraseReturn?.let { _phrasePage.value = it }
        phraseReturn = null
    }

    fun speakCurrent() {
        val w = _word.value.definition?.lemma ?: _word.value.query
        speak(w)
    }

    fun speak(text: String) {
        val s = settings.value
        val mode = if (s.ttsMode == "online") TtsEngine.Mode.ONLINE else TtsEngine.Mode.SYSTEM
        val ok = app.tts.speak(text, s.speechRate, mode)
        if (!ok) {
            _messages.tryEmit(
                if (mode == TtsEngine.Mode.SYSTEM)
                    "系统语音不可用，已尝试在线朗读；仍无声请到设置把朗读引擎切成「在线朗读」"
                else "在线朗读没出声，检查一下网络"
            )
        }
    }

    fun requestAiExplain(kind: String = AiKind.EXPLAIN.id) {
        val current = _word.value
        val word = current.definition?.lemma ?: current.query
        if (word.isBlank()) return
        val k = AiKind.values().firstOrNull { it.id == kind } ?: AiKind.EXPLAIN
        _word.value = current.copy(aiLoading = true, aiError = null, aiKind = k.id, aiText = null)
        scope.launch {
            val result = app.dictionary.aiExplain(word, current.sentence, k)
            _word.value = _word.value.copy(
                aiLoading = false,
                aiText = result.getOrNull(),
                aiError = result.exceptionOrNull()?.message
            )
        }
    }

    /** 整篇 AI 精读 */
    fun analyzeArticle(force: Boolean = false) {
        val state = _reader.value
        if (state.text.isBlank()) {
            _messages.tryEmit("还没有识别到文字")
            return
        }
        if (state.aiArticleLoading) return
        if (!force && !state.aiArticle.isNullOrBlank()) return
        _reader.value = state.copy(aiArticleLoading = true, aiArticleError = null)
        scope.launch {
            val result = app.dictionary.aiAnalyzeArticle(state.text)
            val cur = _reader.value
            _reader.value = result.fold(
                onSuccess = { cur.copy(aiArticleLoading = false, aiArticle = it, aiArticleError = null) },
                onFailure = { cur.copy(aiArticleLoading = false, aiArticleError = it.message ?: "AI 调用失败") }
            )
        }
    }

    /** 翻译点词卡片里的一条英文例句 */
    fun translateExample(example: String) {
        val text = example.trim()
        if (text.isEmpty()) return
        if (_word.value.exampleZh.containsKey(text)) return
        _word.value = _word.value.copy(translatingExample = text)
        scope.launch {
            val result = app.dictionary.translateText(text)
            val current = _word.value
            _word.value = if (result.isSuccess) {
                current.copy(
                    exampleZh = current.exampleZh + (text to result.getOrThrow()),
                    translatingExample = null
                )
            } else {
                _messages.tryEmit("例句翻译失败：" + (result.exceptionOrNull()?.message ?: "未知错误"))
                current.copy(translatingExample = null)
            }
        }
    }

    /** 翻译整篇识别出来的英文 */
    fun translateFullText(force: Boolean = false) {
        val state = _reader.value
        if (state.text.isBlank()) {
            _messages.tryEmit("还没有识别到文字")
            return
        }
        if (state.zhLoading) return
        if (!force && !state.zhText.isNullOrBlank()) return
        _reader.value = state.copy(zhLoading = true, zhError = null)
        scope.launch {
            val result = app.dictionary.translateText(state.text)
            val current = _reader.value
            _reader.value = if (result.isSuccess) {
                current.copy(zhLoading = false, zhText = result.getOrThrow(), zhError = null)
            } else {
                current.copy(
                    zhLoading = false,
                    zhError = result.exceptionOrNull()?.message ?: "翻译失败"
                )
            }
        }
    }

    /** 保存/清除用户自己写的释义，保存后立刻刷新当前词卡 */
    fun saveUserNote(word: String, note: String) {
        val key = word.trim()
        if (key.isEmpty()) return
        scope.launch {
            app.database.setUserNote(key, note)
            val cur = _word.value
            val def = cur.definition
            if (def != null && (def.lemma.equals(key, true) || def.query.equals(key, true))) {
                _word.value = cur.copy(definition = def.copy(userNote = note.trim().ifBlank { null }))
            }
            _messages.tryEmit(if (note.isBlank()) "已清除自定义释义" else "已保存你的释义")
        }
    }

    fun saveCurrentWord() {
        val def = _word.value.definition ?: return
        val word = def.lemma.ifBlank { _word.value.query }
        if (word.isBlank()) return
        scope.launch {
            app.database.saveWord(
                SavedWord(
                    word = word,
                    phonetic = def.phonetic.orEmpty(),
                    translation = def.zhLines.joinToString("\n").ifBlank { def.zhMachine.orEmpty() },
                    definition = def.enMeanings.firstOrNull()?.definitions?.firstOrNull()?.text.orEmpty(),
                    tags = def.tags.joinToString(","),
                    context = _word.value.sentence.orEmpty(),
                    source = "ocr",
                    box = 0,
                    dueAt = System.currentTimeMillis(),
                    addedAt = System.currentTimeMillis()
                )
            )
            refreshWordbook()
            refreshSavedKeys()
            _messages.tryEmit("已加入生词本：$word")
        }
    }

    // ---------------- 生词本 ----------------

    fun refreshWordbook(query: String = _wordbook.value.query) {
        scope.launch {
            val items = app.database.savedWords(query.ifBlank { null }, 500)
            val (total, due) = app.database.wordStats()
            _wordbook.value = WordbookUi(items = items, total = total, due = due, query = query)
        }
    }

    fun searchWordbook(query: String) {
        _wordbook.value = _wordbook.value.copy(query = query)
        refreshWordbook(query)
    }

    fun deleteSaved(word: String) {
        scope.launch {
            app.database.deleteWord(word)
            refreshWordbook()
            refreshSavedKeys()
            _messages.tryEmit("已移出生词本：$word")
        }
    }

    // ---------------- 复习 ----------------

    /**
     * 开始复习。没到期的词也能手动复习：从全部生词里随机抽 20 个，
     * 只是不推进 SRS 间隔（认/忘按钮照常可用）。
     */
    /** 自选单词复习：多选里勾出来的词直接进队列 */
    fun startReviewSelected(words: List<String>) {
        if (words.isEmpty()) return
        scope.launch {
            val all = app.database.allSavedWords().filter { it.word in words }
            if (all.isEmpty()) {
                _messages.tryEmit("这些词已经不在生词本里了")
                return@launch
            }
            _review.value = ReviewUi(
                active = true,
                queue = all.shuffled(),
                index = 0,
                revealed = false
            )
        }
    }

    fun startReview() {
        scope.launch {
            val due = app.database.dueWords(System.currentTimeMillis(), 40)
            val queue = if (due.isNotEmpty()) {
                due
            } else {
                val all = app.database.allSavedWords()
                if (all.isEmpty()) {
                    _messages.tryEmit("生词本还是空的，先拍一页把词加进来")
                    return@launch
                }
                _messages.tryEmit("今天没有到期的词，随机抽 ${minOf(20, all.size)} 个复习")
                all.shuffled().take(20)
            }
            _review.value = ReviewUi(
                active = true,
                queue = queue.shuffled(),
                index = 0,
                revealed = false
            )
        }
    }

    fun revealReview() {
        _review.value = _review.value.copy(revealed = true)
    }

    fun gradeReview(remembered: Boolean) {
        val state = _review.value
        val item = state.queue.getOrNull(state.index) ?: return
        val nextBox = if (remembered) (item.box + 1).coerceAtMost(INTERVALS_DAYS.size - 1) else 0
        val dueAt = if (remembered) {
            System.currentTimeMillis() + INTERVALS_DAYS[nextBox] * 24L * 3600_000L
        } else {
            System.currentTimeMillis() + 10 * 60_000L // 10 分钟后再出现
        }
        scope.launch {
            app.database.applyReview(item.word, nextBox, dueAt, remembered)
            val nextIndex = state.index + 1
            val done = nextIndex >= state.queue.size
            _review.value = state.copy(
                index = nextIndex,
                revealed = false,
                finished = done,
                reviewed = state.reviewed + 1
            )
            if (done) refreshWordbook()
        }
    }

    // ---------------- 生词本分组 / 导出 / 批量删除 ----------------

    /** 批量移动分组：只弹一次提示 */
    fun setWordGroupBatch(words: List<String>, group: String) {
        if (words.isEmpty()) return
        scope.launch {
            words.forEach { app.database.setWordGroup(it, group) }
            refreshWordbook()
            refreshGroups()
            _messages.tryEmit(
                if (group.isBlank()) "已把 ${words.size} 个词移出分组"
                else "已把 ${words.size} 个词归到「$group」"
            )
        }
    }

    fun setWordGroup(word: String, group: String) {
        scope.launch {
            app.database.setWordGroup(word, group)
            refreshWordbook()
            refreshGroups()
            _messages.tryEmit(if (group.isBlank()) "已移出分组" else "已归到「$group」")
        }
    }

    fun deleteWords(words: List<String>) {
        scope.launch {
            val n = app.database.deleteWords(words)
            refreshWordbook()
            _messages.tryEmit("已删除 $n 个生词")
        }
    }

    /** 导出纯英文单词清单（一行一个） */
    fun exportWordList(uri: android.net.Uri) {
        scope.launch {
            runCatching {
                val words = app.database.allWordNames()
                withContext(Dispatchers.IO) {
                    app.appContext.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(words.joinToString("\n").toByteArray())
                    }
                }
                _messages.tryEmit("已导出 ${words.size} 个单词")
            }.onFailure { _messages.tryEmit("导出失败：${it.message}") }
        }
    }

    // ---------------- 识别记录管理 ----------------

    fun deleteDocuments(ids: List<Long>) {
        scope.launch {
            // 先把这些记录对应的照片文件删掉，再删数据库行；
            // 否则文字记录没了、图片还占着空间（设置里的「清理照片」会显示还有一堆）
            val paths = withContext(Dispatchers.IO) {
                runCatching { app.database.imagePathsOf(ids) }.getOrDefault(emptyList())
            }
            val n = app.database.deleteDocuments(ids)
            withContext(Dispatchers.IO) {
                paths.forEach { p -> runCatching { java.io.File(p).takeIf { it.exists() }?.delete() } }
            }
            refreshLibrary()
            _messages.tryEmit("已删除 $n 条记录" + if (paths.isNotEmpty()) "（含 ${paths.size} 张照片）" else "")
        }
    }

    // ---------------- 默写 ----------------

    fun dictationHistory(): List<String> =
        settings.value.dictationHistory.split("\n").map { it.trim() }.filter { it.isNotEmpty() }

    /** 进入默写页时把生词本拉出来，供「自选」用 */
    fun loadDictationPool() {
        scope.launch {
            val all = app.database.allSavedWords()
            _dictation.value = _dictation.value.copy(pool = all)
        }
    }

    fun toggleDictationPick(word: String) {
        val cur = _dictation.value.selected
        _dictation.value = _dictation.value.copy(
            selected = if (word in cur) cur - word else cur + word
        )
    }

    fun clearDictationPicks() {
        _dictation.value = _dictation.value.copy(selected = emptySet())
    }

    fun selectAllDictation() {
        _dictation.value = _dictation.value.copy(
            selected = _dictation.value.pool.map { it.word }.toSet()
        )
    }

    /**
     * 开始默写：出题范围只取用户勾选的词（不勾就用全部生词），整体打乱，不限制数量。
     * 先只显示提示（英文或中文），用户在纸面上写；全部翻完后再逐词自评对错。
     */
    fun startDictation(reverse: Boolean) {
        val st = _dictation.value
        val source = if (st.selected.isNotEmpty()) st.pool.filter { it.word in st.selected } else st.pool
        if (source.isEmpty()) {
            _messages.tryEmit(
                if (st.pool.isEmpty()) "生词本是空的，先加几个词再来默写"
                else "还没勾选单词，勾几个或全选后再开始"
            )
            return
        }
        _dictation.value = st.copy(
            stage = DictationStage.PRESENT,
            queue = source.shuffled(),
            index = 0,
            marks = List(source.size) { null },
            reverse = reverse
        )
    }

    fun nextDictationCard() {
        val st = _dictation.value
        _dictation.value = if (st.index + 1 >= st.total) {
            st.copy(stage = DictationStage.REVIEW, index = 0)
        } else {
            st.copy(index = st.index + 1)
        }
    }

    fun prevDictationCard() {
        val st = _dictation.value
        _dictation.value = st.copy(index = (st.index - 1).coerceAtLeast(0))
    }

    /** REVIEW 阶段标记当前词对/错 */
    fun markDictation(correct: Boolean) {
        val st = _dictation.value
        if (st.index !in st.marks.indices) return
        val marks = st.marks.toMutableList()
        marks[st.index] = correct
        val next = if (st.index + 1 >= st.total) {
            recordDictation(marks.count { it == true }, st.total)
            st.copy(marks = marks, stage = DictationStage.RESULT)
        } else {
            st.copy(marks = marks, index = st.index + 1)
        }
        _dictation.value = next
    }

    /** 结果页之后回到设置页 */
    fun finishDictation() {
        val st = _dictation.value
        _dictation.value = DictationUi(pool = st.pool, selected = st.selected)
    }

    fun restartDictation() {
        val st = _dictation.value
        if (st.queue.isEmpty()) return
        _dictation.value = st.copy(
            stage = DictationStage.PRESENT,
            queue = st.queue.shuffled(),
            index = 0,
            marks = List(st.total) { null }
        )
    }

    private fun recordDictation(correct: Int, total: Int) {
        if (total <= 0) return
        val line = "$correct/$total@${formatTimestamp()}"
        val kept = (listOf(line) + dictationHistory()).take(20)
        updateSettings { it.copy(dictationHistory = kept.joinToString("\n")) }
    }

    private fun formatTimestamp(): String =
        java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
            .format(java.util.Date())

    fun exitReview() {
        _review.value = ReviewUi()
        refreshWordbook()
    }

    /** 检查更新：查到新版本就提示，并给出 Release 地址 */
    /** @param silent 启动时自动检查：没新版本就完全不出声 */
    fun checkUpdate(silent: Boolean = false) {
        scope.launch {
            if (!silent) _messages.tryEmit("正在检查更新…")
            val r = app.updates.check()
            r.onSuccess { latest ->
                if (latest.newer) {
                    _update.value = latest
                    _lastReleaseUrl = latest.url
                } else if (!silent) {
                    _messages.tryEmit("已是最新版本（${com.wordlens.app.BuildConfig.VERSION_NAME}）")
                }
            }.onFailure {
                if (!silent) _messages.tryEmit("检查更新失败：${it.message ?: "网络不通"}")
            }
        }
    }

    /** 检查到的新版本页面，供界面跳转 */
    private var _lastReleaseUrl: String? = null
    fun lastReleaseUrl(): String = _lastReleaseUrl ?: "https://github.com/AABCD233/WordLens/releases"

    /** 开/关悬浮球；返回 false 表示缺少「显示在其他应用上层」权限 */
    fun toggleFloating(on: Boolean): Boolean {
        if (on && !android.provider.Settings.canDrawOverlays(app.appContext)) return false
        updateSettings { it.copy(floatingButton = on) }
        if (on) com.wordlens.app.floating.FloatingService.start(app.appContext)
        else com.wordlens.app.floating.FloatingService.stop(app.appContext)
        return true
    }

    fun acceptDisclaimer() {
        updateSettings { it.copy(disclaimerAccepted = true) }
    }

    // ---------------- 备份 / 恢复 ----------------

    fun exportBackup(uri: android.net.Uri) {
        scope.launch {
            runCatching { app.backup.exportTo(uri) }
                .onSuccess { _messages.tryEmit("备份已导出") }
                .onFailure { _messages.tryEmit("导出失败：${it.message ?: it.javaClass.simpleName}") }
        }
    }

    fun importBackup(uri: android.net.Uri) {
        scope.launch {
            runCatching { app.backup.importFrom(uri) }
                .onSuccess { r ->
                    refreshLibrary()
                    refreshWordbook()
                    _messages.tryEmit(
                        "已导入：记录 ${r.documents} 条、生词 ${r.words} 个、释义 ${r.notes} 条" +
                            if (r.skipped > 0) "（跳过重复 ${r.skipped} 条）" else ""
                    )
                }
                .onFailure { _messages.tryEmit("导入失败：${it.message ?: it.javaClass.simpleName}") }
        }
    }

    // ---------------- 设置 ----------------

    fun updateSettings(transform: (Settings) -> Settings) = app.settings.update(transform)

    fun clearNetworkCache() {
        scope.launch {
            app.database.cacheClear()
            _messages.tryEmit("已清空网络缓存")
        }
    }

    // ---------------- 词典包 ----------------

    fun refreshPacks() {
        scope.launch {
            _packs.value = app.dictPacks.installed()
            _dictWords.value = app.dictionary.dictWordCount()
        }
    }

    /** 从本地文件导入词典包（.db / .db.gz，需符合本项目表结构） */
    fun importPackFromUri(uri: android.net.Uri, name: String) {
        if (_packBusy.value != null) return
        _packBusy.value = "本地导入"
        scope.launch {
            try {
                app.dictPacks.installFromUri(uri, name) { done ->
                    _packProgress.value = done
                }
                // 装完刷一下词数和列表
                refreshPacks()
                _messages.tryEmit("已导入并切换到《$name》")
            } catch (t: Throwable) {
                _messages.tryEmit("导入失败：${t.message ?: "文件格式不对"}")
            } finally {
                _packBusy.value = null
                _packProgress.value = 0
            }
        }
    }

    /** 一键下载官方全量包：多个加速镜像依次尝试 */
    fun installOfficialPack() {
        if (_packBusy.value != null) return
        _packBusy.value = "正在连接…"
        scope.launch {
            val result = runCatching {
                app.dictPacks.install(DictPackManager.OFFICIAL_PACK_MIRRORS, "全量词典包") { done ->
                    _packBusy.value = if (done >= 0) {
                        "已下载 " + String.format("%.1f MB", done / 1e6)
                    } else {
                        "第 ${-done} 个镜像失败，换源重试…"
                    }
                }
            }
            _packBusy.value = null
            result.onSuccess { pack ->
                refreshPacks()
                _messages.tryEmit("已安装并切换到「${pack.name}」（${pack.words} 词）")
            }.onFailure { t ->
                _messages.tryEmit("下载失败：" + (t.message ?: t.javaClass.simpleName))
            }
        }
    }

    fun installPack(url: String, name: String) {
        if (url.isBlank()) {
            _messages.tryEmit("先填一个词典包网址")
            return
        }
        if (_packBusy.value != null) return
        _packBusy.value = "正在连接…"
        scope.launch {
            val result = runCatching {
                app.dictPacks.install(url, name) { done ->
                    _packBusy.value = "已下载 " + String.format("%.1f MB", done / 1e6)
                }
            }
            _packBusy.value = null
            result.onSuccess { pack ->
                refreshPacks()
                _messages.tryEmit("已安装并切换到「${pack.name}」（${pack.words} 词）")
            }.onFailure { t ->
                _messages.tryEmit("安装失败：" + (t.message ?: t.javaClass.simpleName))
            }
        }
    }

    fun activatePack(pack: DictPack) {
        scope.launch {
            app.dictPacks.activate(pack)
            app.dictionary.ensureDictReady()
            refreshPacks()
            _messages.tryEmit("已切换到「${pack.name}」")
        }
    }

    fun deletePack(pack: DictPack) {
        if (pack.builtIn) return
        scope.launch {
            app.dictPacks.delete(pack)
            app.dictionary.ensureDictReady()
            refreshPacks()
            _messages.tryEmit("已删除「${pack.name}」")
        }
    }

    fun reloadDictionary() {
        scope.launch {
            _dictWords.value = app.dictionary.dictWordCount()
        }
    }

    fun toast(message: String) {
        _messages.tryEmit(message)
    }

    override fun onCleared() {
        super.onCleared()
        scope.cancel()
        runCatching { app.ocr.close() }
    }

    companion object {
        /** box 0 表示刚背错/新词，按 10 分钟后再来；其余按天数递增 */
        val INTERVALS_DAYS = intArrayOf(0, 1, 2, 4, 7, 15, 30)
    }
}
