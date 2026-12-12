package com.hentaipark.hentai_park

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import org.json.JSONObject
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.os.SystemClock
import uniffi.park_ffi.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OfflineLibrary(store: ProgressStore, prefs: ReaderPreferences, restored: () -> Unit) {
    var works by remember { mutableStateOf<List<LibraryWork>?>(null) }
    var favoriteStats by remember { mutableStateOf(org.json.JSONObject()) }
    var failure by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var homeDomain by rememberSaveable { mutableStateOf("") }
    var sourceRevision by remember { mutableIntStateOf(0) }
    val shelves = remember(store,prefs,sourceRevision) { HomeShelves() }
    var confirmHomeTranslation by rememberSaveable { mutableStateOf(false) }
    if (confirmHomeTranslation) PageTranslationSheet(prefs, shelves.translation, { confirmHomeTranslation=false }) { shelves.translation=it }
    var homeScopeSheet by rememberSaveable { mutableStateOf(false) }
    if (homeScopeSheet) HomeScopeSheet(prefs, homeDomain, { homeDomain = it }) { homeScopeSheet = false }
    val domainStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    var history by rememberSaveable { mutableStateOf(false) }
    var aggregate by rememberSaveable { mutableStateOf(false) }
    var specialty by rememberSaveable { mutableStateOf("") }
    var homeAlbum by rememberSaveable { mutableStateOf<String?>(null) }
    val lists = rootLabels.map { rememberLazyListState() }
    // 站点详情会暂时替换发现页。保留每个分区的列表状态，使返回时仍能按条目键定位。
    val homeLists = prefs.homeDomains.associateWith { domain -> key(domain) { rememberLazyListState() } }
    LaunchedEffect(history) { if (!history) domainStates.removeState("full-history") }
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val importComic = rememberComicImport(store,prefs) { retry++ }
    var source by rememberSaveable { mutableStateOf<String?>(null) }
    var workId by rememberSaveable { mutableStateOf<String?>(null) }
    var chapterId by rememberSaveable { mutableStateOf<String?>(null) }
    var openingDownload by rememberSaveable { mutableStateOf(false) }
    var detail by rememberSaveable { mutableStateOf(false) }
    var backups by rememberSaveable { mutableStateOf(false) }
    var settings by rememberSaveable { mutableStateOf<String?>(null) }
    var siteOrder by rememberSaveable { mutableStateOf(false) }
    var plugins by rememberSaveable { mutableStateOf(false) }
    var shelfUpdates by rememberSaveable { mutableStateOf(false) }
    var authorPlaylists by rememberSaveable { mutableStateOf(false) }
    var libraryUpdates by rememberSaveable { mutableStateOf(false) }
    val unseenChapters by UnseenLibraryUpdates.count.collectAsState()
    LaunchedEffect(libraryUpdates, tab, shelfUpdates, unseenChapters) { if (libraryUpdates || tab == 1 && shelfUpdates) UnseenLibraryUpdates.seen() }
    var subscriptions by rememberSaveable { mutableStateOf(false) }
    var subscriptionEvents by rememberSaveable { mutableStateOf(false) }
    var subscriptionEventKey by rememberSaveable { mutableStateOf<String?>(null) }
    var subscriptionPost by rememberSaveable { mutableStateOf(false) }
    var subscriptionDetail by remember { mutableStateOf<org.json.JSONObject?>(null) }
    var subscriptionNotificationEntry by rememberSaveable { mutableStateOf(false) }
    fun closeSubscriptions() {
        if (subscriptionEvents && !subscriptionNotificationEntry) subscriptionEvents = false
        else {
            subscriptions = false
            subscriptionEvents = false
            subscriptionNotificationEntry = false
            retry++
        }
    }
    var recordings by rememberSaveable { mutableStateOf(false) }
    var exportFiles by rememberSaveable { mutableStateOf(false) }
    var concurrencySheet by rememberSaveable { mutableStateOf(false) }
    var categories by rememberSaveable { mutableStateOf(false) }
    var recordingId by rememberSaveable { mutableStateOf<String?>(null) }
    var recordingVolume by rememberSaveable { mutableIntStateOf(0) }
    var recordingsRevision by remember { mutableIntStateOf(0) }
    val activity=androidx.activity.compose.LocalActivity.current as? MainActivity
    var discover by rememberSaveable { mutableStateOf(false) }
    var onlinePreview by remember { mutableStateOf<org.json.JSONObject?>(null) }
    var onlineSource by rememberSaveable { mutableStateOf<String?>(null) }
    var onlineId by rememberSaveable { mutableStateOf<String?>(null) }
    var onlineEpisode by rememberSaveable { mutableStateOf<String?>(null) }
    var incomingChanges by remember {mutableStateOf(emptyList<PluginChange>())}
    var manualUpdate by remember {mutableIntStateOf(0)}
    val appUpdateCheck = remember { AppUpdateCheck() }
    var tavern by rememberSaveable { mutableStateOf(false) }
    var session by rememberSaveable { mutableStateOf<String?>(null) }
    val favoritesFilters = rememberLibraryFilters()
    val downloadsFilters = rememberLibraryFilters()
    val filters = if (tab == 2) downloadsFilters else favoritesFilters
    var selectionMode by rememberSaveable(tab) { mutableStateOf(false) }
    var selectedWorks by remember(tab) { mutableStateOf<Set<Pair<String, String>>>(emptySet()) }
    var confirmingDownloads by remember(tab) { mutableStateOf<List<LibraryWork>>(emptyList()) }
    var individualDelete by remember(tab) { mutableStateOf(false) }
    var favoriteAction by remember(tab) { mutableStateOf("") }
    var migration by remember { mutableStateOf(emptyList<LibraryWork>()) }
    var bulkWorking by remember { mutableStateOf(false) }
    var bulkError by remember { mutableStateOf(false) }
    var lastBackAt by remember { mutableLongStateOf(0L) }
    LaunchedEffect(tab, homeDomain, discover, settings, chapterId, history) { lastBackAt = 0L }
    LaunchedEffect(activity?.libraryLink) {
        if(activity?.libraryLink==true) {
            tab=1;shelfUpdates=true
            activity.consumeLibraryLink()
        }
    }
    LaunchedEffect(activity?.subscriptionLink){
        if(activity?.subscriptionLink==true){
            discover=false;tavern=false;session=null;plugins=false;backups=false;libraryUpdates=false;subscriptions=true
            subscriptionEvents=true;subscriptionNotificationEntry=true
            activity.consumeSubscriptionLink()
        }
    }
    val monitorQueueFilter = tab == 2 && !detail && chapterId == null && settings == null &&
        downloadsFilters.status in listOf("0", "1")
    LaunchedEffect(store, retry, DownloadChanges.revision, monitorQueueFilter) {
        failure = false
        try {
            val (list,stats) = withContext(Dispatchers.IO) { store.libraryWorks() to org.json.JSONObject(store.favoriteCardStats()) }
            favoriteStats=stats
            works=list
            var current = list
            while (monitorQueueFilter && current.any { it.downloadStatus in listOf(0, 1) }) {
                kotlinx.coroutines.delay(1500)
                current = withContext(Dispatchers.IO) { store.libraryWorks() }
                works = current
            }
        } catch (error: StorageException) {
            failure = true
        }
    }
    val catalog = works
    val gameQueue by rememberGameQueue(store,retry,tab==2)
    val gameTasks = gameQueue?.getOrNull().orEmpty()
    val queueOnline = DownloadQueue(prefs, catalog, gameTasks)
    val selected = catalog?.find { it.source == source && it.workId == workId }
    val chapter = selected?.chapters?.find { it.id == chapterId }
    fun back() {
        openingDownload = false
        if (chapterId != null) {
            chapterId = null
            if (!detail) { source = null; workId = null }
            retry++
        } else { detail = false; source = null; workId = null }
    }
    BackHandler(true) {
        when {
            siteOrder -> siteOrder = false
            settings != null -> settings = null
            openingDownload || detail || chapterId != null -> back()
            history -> history = false
            selectionMode -> { selectionMode = false; selectedWorks = emptySet() }
            tab != 0 -> tab = 0
            homeDomain.isNotEmpty() -> homeDomain = ""
            else -> {
                val now = SystemClock.elapsedRealtime()
                if (lastBackAt != 0L && now - lastBackAt < 2_000L) activity?.finish() else {
                    lastBackAt = now
                    activity?.let { android.widget.Toast.makeText(it, prefs.tr("再按一次返回键退出"), android.widget.Toast.LENGTH_SHORT).show() }
                }
            }
        }
    }
    ClientUpdates(prefs,manualUpdate,appUpdateCheck,homeVisible=!discover && !plugins && !libraryUpdates && !authorPlaylists && !subscriptions && !backups && settings == null && !tavern && session==null && !detail && chapterId==null,
        pluginsVisible=plugins,aboutVisible=settings=="关于",onReview={incomingChanges=it;plugins=true})
    if (authorPlaylists) {
        SavedAuthorPlaylists(store, prefs) { authorPlaylists = false }
        return
    }
    if (migration.isNotEmpty()) {
        FavoriteMigration(store,prefs,migration) { migration=emptyList();selectionMode=false;selectedWorks=emptySet();retry++ }
        return
    }
    if (plugins) { PluginManager(prefs,incomingChanges,{manualUpdate++},addAtStart=siteOrder && incomingChanges.isEmpty()) { incomingChanges=emptyList();plugins=false;sourceRevision++ }; return }
    if (siteOrder) { SiteOrderPage(prefs, { plugins=true }, { found -> incomingChanges=found; plugins=true }) { siteOrder = false; sourceRevision++ }; return }
    homeAlbum?.let { snapshot ->
        val route=remember(snapshot) { JSONObject(snapshot) }
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            MediaAlbum(store,prefs,route.getString("source"),route.getString("title"),route.getJSONObject("scope").toString()) { homeAlbum=null }
        }
        return
    }
    if (discover) {
        domainStates.SaveableStateProvider("discovery-route") {
        val notificationRead = if (subscriptions) subscriptionEventKey?.let { key ->
            SubscriptionRead(key, onlineSource.orEmpty(), onlineId.orEmpty(), onlineEpisode, subscriptionPost, subscriptionDetail)
        } else null
        CompositionLocalProvider(LocalSubscriptionRead provides notificationRead) {
        Discovery(store,prefs,onlineSource,onlineId,onlineEpisode,aggregate,homeDomain,onlinePreview,specialty, manageSites={siteOrder=true},enterDomain = { chosen ->
            domainStates.removeState("discovery-route")
            homeDomain = chosen; tab = 0; history = false; discover = false; aggregate = false
            specialty = ""
            subscriptionEventKey = null
            subscriptionDetail = null
            onlineSource = null; onlineId = null; onlineEpisode = null
        }) {
            domainStates.removeState("discovery-route")
            discover=false;onlineSource=null;onlineId=null;onlineEpisode=null;onlinePreview=null;aggregate=false;specialty="";subscriptionEventKey=null;subscriptionDetail=null;retry++
        }
        }
        }
        return
    }
    if (tavern || session != null) {
        TavernLibrary(store, prefs, session) { tavern=false; session=null; retry++ }
        return
    }
    if(libraryUpdates){
        LibraryUpdates(store,prefs,{retry++},{s,id->onlineSource=s;onlineId=id;discover=true}){libraryUpdates=false;retry++}
        return
    }
    if(subscriptions){
        SubscriptionUpdates(store,prefs,subscriptionEvents,{subscriptionEvents=true},
            {event ->
                onlineSource=event.source;onlineId=event.work;onlineEpisode=event.chapter
                subscriptionEventKey=event.key;subscriptionPost=event.post;subscriptionDetail=event.detail;discover=true
            },::closeSubscriptions)
        return
    }
    if(recordings){RecordingLibrary(store,prefs,recordingId,recordingVolume){
        recordings=false; recordingId=null; recordingsRevision++
    };return}
    if (exportFiles) { ExportLibrary(prefs) { exportFiles=false }; return }
    if (backups) { Backups(store,prefs,restored) { backups=false; retry++ }; return }
    if (categories) { CategoryManager(store, prefs) { categories = false; retry++ }; return }
    settings?.let { section ->
        if (section == "存储") {
            StoragePage(store, prefs, {
                shelves.previews.clear()
                shelves.revision++
                retry++
            }) { settings = null; retry++ }
            return
        }
        SettingsPage(prefs, section, appUpdateCheck, { settings = null }, { backups = true },
            { libraryUpdates = true }, { subscriptions = true }, { categories = true })
        return
    }
    if (failure) { Failure("加载失败", prefs::tr) { retry++ }; return }
    if (catalog == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val libraryPage: @Composable () -> Unit = {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            if (selected != null && detail) {
                TextButton(onClick = ::back) { Text(prefs.tr("返回")) }
                Text(selected.title, Modifier.padding(20.dp), style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Serif)
                if (tab == 1 && selected.source != "local") TextButton(onClick = {
                    onlineSource=selected.source;onlineId=selected.workId;discover=true
                }) { Text(prefs.tr("作品详情")) }
                if (selected.media == "comic" && selected.chapters.isNotEmpty()) ComicExports(selected, prefs)
                if (selected.downloaded && tab == 2) {
                    DownloadActions(store, selected, prefs) { whole ->
                        if (whole) back()
                        retry++
                    }
                }
                if (selected.invalidDownload || selected.chapters.isEmpty()) {
                    Text(prefs.tr(if (selected.invalidDownload) "下载记录恢复失败" else "未完成"), Modifier.padding(16.dp))
                }
                LazyColumn {
                    items(selected.chapters) { row ->
                        ListItem(headlineContent = { Text(row.title) }, modifier = Modifier.clickable { chapterId = row.id })
                    }
                }
                return@Column
            }
            fun open(row: LibraryWork) {
                if (row.source == "tavern-session") {
                    session = row.workId
                } else if (!row.downloaded && (tab == 1 || row.media != "video" || row.contentDomain in setOf("shortvideo","aiDrama","asmr"))) {
                    onlineEpisode = row.historyChapter.takeIf { tab == 0 && (row.media in setOf("comic", "novel") || row.contentDomain in setOf("aiDrama","asmr")) }
                    onlineSource = row.source; onlineId = row.workId; discover = true
                } else {
                    source = row.source; workId = row.workId
                    val resume = row.chapters.find { it.id == row.historyChapter } ?: row.chapters.firstOrNull().takeIf { row.historyChapter == null }
                    detail = tab != 0 || resume == null
                    chapterId = if (detail) null else resume?.id
                }
            }
            fun openDownload(row: LibraryWork, direct: Boolean) {
                source=row.source
                workId=row.workId
                chapterId=null
                detail=!direct
                openingDownload=direct
            }
            val tabRows = remember(catalog, tab) {
                catalog.filter { row ->
                    when(tab) { 0 -> row.historyMs != null; 1 -> row.favorite; 2 -> row.downloaded; else -> false }
                }
            }
            val restrictHistory = tab == 0 && prefs.hasBlockRules && !shelves.showBlocked
            val visibleHistory = key(tabRows, restrictHistory, prefs.filterJson) {
                produceState<Result<List<LibraryWork>>?>(if (restrictHistory) null else Result.success(tabRows), retry) {
                    if (restrictHistory) value = try {
                        Result.success(withContext(Dispatchers.IO) {
                            prefs.contentFilter().use { filter ->
                                tabRows.filter { row ->
                                    val raw = store.storedWork(row.source, row.workId)
                                    val item = raw?.let { org.json.JSONObject(it) } ?: org.json.JSONObject()
                                    filter.workMatch(row.source,row.workId,row.title,item.filterTags(),item.filterAuthors()) == null
                                }
                            }
                        })
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (e: Exception) { Result.failure(e) }
                }
            }
            val siteByKey = remember(shelves.catalog) { shelves.catalog.orEmpty().associateBy { it.getString("key") } }
            val missingKinds = remember(tab, tabRows, siteByKey, filters.media.isNotEmpty()) {
                if (tab != 2 || filters.media.isEmpty()) emptySet() else tabRows.asSequence()
                    .filter { !it.invalidDownload && it.itemKind == null && it.source !in siteByKey }
                    .map { it.source }.toSet()
            }
            val sourceKinds by key(missingKinds, shelves.revision, retry) {
                produceState<Result<Map<String, String>>?>(if (missingKinds.isEmpty()) Result.success(emptyMap()) else null) {
                    if (missingKinds.isNotEmpty()) value = try {
                        Result.success(sourceCall(context, prefs.proxy) { service, request ->
                            service.librarySourceKinds(missingKinds.toList(), request)
                        })
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (e: Exception) { Result.failure(e) }
                }
            }
            val damagedRows = if (tab == 2) tabRows.filter { row ->
                row.invalidDownload && (filters.status.isEmpty() || filters.status == "4") &&
                    (filters.source.isEmpty() || filters.source == row.source) &&
                    (filters.domain.isEmpty() || filters.domain == siteByKey[row.source]?.optString("category"))
            } else emptyList()
            val entries by remember(tab, tabRows, filters, visibleHistory, favoriteStats, siteByKey, missingKinds, sourceKinds) { derivedStateOf {
                if (tab == 0) return@derivedStateOf visibleHistory.value?.getOrNull().orEmpty()
                val rows = tabRows.filter {
                    (tab != 2 || !it.invalidDownload) &&
                        (it.itemKind != null || it.source !in missingKinds || sourceKinds?.isSuccess == true) &&
                        filters.matches(it, siteByKey[it.source]?.optString("type") ?: sourceKinds?.getOrNull()?.get(it.source))
                }
                if (tab == 1) return@derivedStateOf prefs.favoriteRows(rows,favoriteStats)
                when (filters.sort) {
                    "title" -> rows.sortedBy { it.title.lowercase() }
                    "source" -> rows.sortedWith(compareBy<LibraryWork> { it.source }.thenBy { it.title.lowercase() })
                    else -> rows
                }
            } }
            fun keyOf(row: LibraryWork) = row.source to row.workId
            fun toggleSelection(row: LibraryWork) {
                val key = keyOf(row)
                selectedWorks = if (key in selectedWorks) selectedWorks - key else selectedWorks + key
                if (tab == 1 && selectedWorks.isEmpty()) selectionMode = false
            }
            fun clearSelection() {
                selectedWorks = emptySet()
                selectionMode = false
            }
            val selectedRows = (if (tab == 2) tabRows else entries).filter { keyOf(it) in selectedWorks }
            var refreshing by remember(tab) { mutableStateOf(false) }
            fun refresh(allFavorites: Boolean = false) {
                if(refreshing)return
                if(tab==0) {
                    if (prefs.dataSaver) return
                    shelves.previews.clear();shelves.catalog=null;shelves.revision++;retry++
                    return
                }
                refreshing=true
                scope.launch {
                    val message=try {
                        val selectedCategory=when {
                            allFavorites -> null
                            filters.uncategorized -> 0L
                            filters.category.isEmpty() -> null
                            else -> withContext(Dispatchers.IO) { store.libraryCategories(null,null).first { it.name==filters.category }.id }
                        }
                        val raw=sourceCall(context,prefs.proxy){s,r->s.checkFavorites(store,selectedCategory,downloadDirectory(context,prefs.downloadDirectory),true,r)}
                        prefs.updateOutcome(org.json.JSONObject(raw))
                    }catch(e:kotlinx.coroutines.CancellationException){throw e}
                    catch(_:Exception){prefs.tr("站点加载失败，请重试")}
                    finally {refreshing=false;retry++}
                    android.widget.Toast.makeText(context,message,android.widget.Toast.LENGTH_LONG).show()
                }
            }
            val isGrid = if (tab == 2) prefs.downloadsGrid else prefs.favoritesGrid
            val recordingsData by rememberRecordings(store, tab == 2, recordingsRevision)
            val recordingRows = if (tab == 2 && !selectionMode)
                recordingsData?.getOrNull().orEmpty().filter { filters.matchesRecording(it, catalog) } else emptyList()
            val visibleGames = if (tab == 2 && !selectionMode) gameTasks.filter { filters.matchesGame(it,catalog) } else emptyList()
            val enabledSiteCount by produceState<Int?>(null, tab, sourceRevision) {
                if (tab != 3) return@produceState
                value = try {
                    org.json.JSONObject(sourceCall(context,prefs.proxy) { service,request -> service.pluginRegistry(request) })
                        .getJSONArray("sources").objects().count { it.optBoolean("enabled",true) }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { null }
            }
            val configuration=LocalConfiguration.current
            val phoneLibrary=configuration.smallestScreenWidthDp < 600 && tab in 1..2
            val effectiveWidth=configuration.screenWidthDp / configuration.fontScale.coerceIn(1f,1.5f)
            val columns = prefs.gridColumns.takeIf { it in 2..4 } ?: when {
                effectiveWidth >= 1200 -> 7
                effectiveWidth >= 900 -> 5
                effectiveWidth >= 600 -> 4
                effectiveWidth >= 360 -> 3
                else -> 2
            }
            if(tab==1 && filters.advanced) FavoriteOptions(prefs,tabRows){filters.advanced=false}
            if(tab==2 && filters.advanced) DownloadFilters(filters,prefs)
            if(tab==2 && concurrencySheet) DownloadLimitSheet(prefs) { concurrencySheet=false }
            suspend fun runBulk(rows: List<LibraryWork> = selectedRows, keepSelection: Boolean = false, action: (LibraryWork) -> Unit) {
                if (bulkWorking) return
                bulkWorking = true
                bulkError = false
                try {
                    for (row in rows) {
                        withContext(Dispatchers.IO) { action(row) }
                        if (!keepSelection) selectedWorks = selectedWorks - keyOf(row)
                    }
                    if (!keepSelection) clearSelection()
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { bulkError = true }
                finally { bulkWorking = false; retry++ }
            }
            if (confirmingDownloads.isNotEmpty()) {
                val targets = confirmingDownloads
                AlertDialog(
                    onDismissRequest = { confirmingDownloads = emptyList() },
                    title = { Text(prefs.tr("删除下载？")) },
                    text = { Text(prefs.tr(if (individualDelete && targets.singleOrNull()?.source == "local") "导入的本地文件会被删除。" else "已下载的文件也会一并删除。")) },
                    dismissButton = { TextButton(onClick = { confirmingDownloads = emptyList() }) { Text(prefs.tr("取消")) } },
                    confirmButton = { TextButton(onClick = {
                        confirmingDownloads = emptyList()
                        scope.launch { runBulk(targets) { row -> store.deleteDownload(row.source, row.workId, emptyList()) } }
                    }) { Text(prefs.tr("删除")) } },
                )
            }
            if (favoriteAction == "remove") {
                AlertDialog(onDismissRequest = { favoriteAction = "" },
                    title = { Text(prefs.tr("取消收藏 {value0} 部作品？", mapOf("value0" to selectedRows.size.toString()))) },
                    dismissButton = { TextButton(onClick = { favoriteAction = "" }) { Text(prefs.tr("取消")) } },
                    confirmButton = { TextButton(onClick = {
                        favoriteAction = ""
                        scope.launch { runBulk { row -> store.saveWorkSummary(row.source, row.favoriteSummary(), false) } }
                    }) { Text(prefs.tr("取消收藏")) } })
            }
            if (favoriteAction == "categories") {
                val single = selectedRows.singleOrNull()
                FavoriteCategories(store, prefs, single?.source, single?.workId, { favoriteAction = "" }) { ids ->
                    favoriteAction = ""
                    scope.launch { runBulk { row -> store.favoriteWithCategories(row.source, row.favoriteSummary(), ids) } }
                }
            }
            fun openDetails(row: LibraryWork) {
                if (row.source == "local" || row.downloaded && shelves.catalog?.none { it.optString("key") == row.source } == true) {
                    source = row.source; workId = row.workId; detail = true
                } else if (row.source == "tavern-session") session = row.workId
                else { onlineSource = row.source; onlineId = row.workId; onlineEpisode = null; discover = true }
            }
            val limitedOverview = if (homeDomain.isEmpty() && (prefs.homeMedia != "all" || prefs.homeDimension != "all")) prefs.homeDomains.toSet() else null
            if (history) {
                domainStates.SaveableStateProvider("full-history") {
                    TranslationPage(homeDomain) {
                        HistoryPage(store, prefs, tabRows, shelves.catalog.orEmpty(), homeDomain, retry, limitedOverview,
                            resume = ::open, details = ::openDetails, changed = { retry++ }, back = { history = false })
                    }
                }
                return@Column
            }
            fun openShelf(site: String, item: org.json.JSONObject?) {
                onlineSource=site; onlineId=item?.getString("id"); onlinePreview=item; discover=true
            }
            fun openAlbum(site: JSONObject, selection: JSONObject) {
                homeAlbum=JSONObject().put("source",site.getString("key")).put("title",site.getString("name")).put("scope",selection).toString()
            }
            RootNavigation(tab, prefs, { lastBackAt = 0L; tab = it }, badges = listOf(0, unseenChapters, 0, 0)) {
                LoadHomeSites(shelves,prefs,tab != 3 && chapterId == null)
                if (tab == 1 && shelfUpdates) {
                    LibraryUpdates(store, prefs, { retry++ },
                        { s, id ->
                            val row=catalog.firstOrNull { it.source==s && it.workId==id }
                            if(row!=null) openDetails(row) else { onlineSource=s; onlineId=id; discover=true }
                        }, shelfChapter={ s, id, episode ->
                            val local=catalog.firstOrNull { it.source==s && it.workId==id && it.downloaded && it.chapters.any { ch -> ch.id==episode } }
                            if (local!=null) { source=s; workId=id; detail=false; chapterId=episode }
                            else { onlineSource=s; onlineId=id; onlineEpisode=episode; discover=true }
                        },
                        subscriptions={ subscriptionEvents=true; subscriptions=true }) { shelfUpdates=false }
                    return@RootNavigation
                }
                val openRankings = { specialty = "排行榜"; discover = true }
                val openReverseSearch = { specialty = "图片反搜"; discover = true }
                val openAllSites = { specialty = ""; aggregate = false; onlineSource = null; onlineId = null; discover = true }
                val openSearch = { aggregate = true; discover = true }
                val toggleBlocked = {
                    val next = !shelves.showBlocked
                    shelves.showBlocked = next
                    android.widget.Toast.makeText(
                        context,
                        prefs.tr(if (next) "已显示屏蔽内容" else "已隐藏屏蔽内容"),
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                }
                fun returnHome() { homeDomain="" }
                val recentPositions by produceState<Result<Map<Pair<String,String>,HistoryPosition>>?>(null,tab,retry,prefs.dataSaver,tabRows) {
                    if (tab == 0 && !prefs.dataSaver || tab == 1 && phoneLibrary && isGrid) value = try { Result.success(withContext(Dispatchers.IO) {
                        store.historyPositions().associateBy { it.source to it.work }
                    }) } catch (e:kotlinx.coroutines.CancellationException){throw e} catch(e:Exception){Result.failure(e)}
                }
                fun LazyListScope.recentHistory() {
                    if (prefs.dataSaver) {
                        item {
                            Column(Modifier.padding(horizontal=16.dp, vertical=8.dp)) {
                                Text(prefs.tr("省流量模式"), style=MaterialTheme.typography.labelLarge)
                                Text(prefs.tr(if (prefs.dataSavingMode=="super") "主页和域页仅显示站点入口；站点页不自动加载作品，只响应搜索"
                                    else "主页和域页仅显示站点入口，进入站点后再加载作品"),style=MaterialTheme.typography.bodySmall)
                            }
                        }
                        return
                    }
                    if (visibleHistory.value?.isFailure==true || recentPositions?.isFailure==true) {
                        item { Failure("加载失败",prefs::tr) { retry++ } };return
                    }
                    val positions=recentPositions?.getOrNull().orEmpty()
                    val rows=entries.filter { row ->
                        val domain=row.contentDomain ?: siteByKey[row.source]?.optString("category")
                        (row.source to row.workId) in positions && (homeDomain.isEmpty() || domain==homeDomain) &&
                            (limitedOverview==null || domain in limitedOverview)
                    }.take(20)
                    if (rows.isEmpty()) return
                    item {
                        ParkSectionHeader(
                            title = prefs.tr("继续看"),
                            modifier = Modifier.padding(top = ParkGap.s, bottom = ParkGap.xs),
                        ) {
                            TextButton(
                                onClick = { domainStates.removeState("full-history"); history = true },
                                modifier = Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp),
                            ) {
                                Text(prefs.tr("全部"), style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                    item { RecentHistoryCards(store,prefs,rows,positions,siteByKey,shelves.translation.enabled(prefs),
                        changed={retry++},openExisting={site,id->
                            val match=catalog.firstOrNull { it.source==site && it.workId==id }
                            if(match!=null) openDetails(match)
                            else { onlineSource=site;onlineId=id;onlineEpisode=null;discover=true }
                        }) { row, resume ->
                        if (resume) open(row) else openDetails(row)
                    } }
                }
                val phoneHome = tab==0 && configuration.smallestScreenWidthDp < 600
                if (tab == 0 && homeDomain.isNotEmpty() && homeDomain in prefs.homeDomains) {
                    domainStates.SaveableStateProvider(homeDomain) {
                        Column(Modifier.fillMaxSize()) {
                            if (phoneHome) {
                                HomeBar(
                                    prefs = prefs,
                                    onHome = ::returnHome,
                                    onRankings = openRankings,
                                    onReverseSearch = openReverseSearch,
                                    onSearch = openSearch,
                                    onOpenScope = { homeScopeSheet = true },
                                    onAllSites = openAllSites,
                                    onTranslate = { confirmHomeTranslation = true },
                                    showBlocked = shelves.showBlocked,
                                    onToggleBlocked = toggleBlocked,
                                    onTavern = { tavern = true },
                                )
                                DomainLinks(
                                    prefs = prefs,
                                    current = homeDomain,
                                    subscriptions = { subscriptions = true },
                                    allSites = openAllSites,
                                    openScope = { homeScopeSheet = true },
                                ) { homeDomain = it }
                                ActiveScopeBar(
                                    prefs = prefs,
                                    current = homeDomain,
                                    openSheet = { homeScopeSheet = true },
                                ) { homeDomain = it }
                            }
                            PullToRefreshBox(isRefreshing=refreshing,onRefresh={ refresh() }) {
                                LazyColumn(
                                    state = homeLists.getValue(homeDomain),
                                    contentPadding = PaddingValues(bottom = 16.dp),
                                ) {
                                    if (!phoneHome) {
                                        item {
                                            HomeBar(
                                                prefs = prefs,
                                                onHome = ::returnHome,
                                                onRankings = openRankings,
                                                onReverseSearch = openReverseSearch,
                                                onSearch = openSearch,
                                                onOpenScope = { homeScopeSheet = true },
                                                onAllSites = openAllSites,
                                                onTranslate = { confirmHomeTranslation = true },
                                                showBlocked = shelves.showBlocked,
                                                onToggleBlocked = toggleBlocked,
                                                onTavern = { tavern = true },
                                            )
                                        }
                                        item {
                                            DomainLinks(
                                                prefs = prefs,
                                                current = homeDomain,
                                                subscriptions = { subscriptions = true },
                                                allSites = openAllSites,
                                                openScope = { homeScopeSheet = true },
                                            ) { homeDomain = it }
                                        }
                                        item {
                                            ActiveScopeBar(
                                                prefs = prefs,
                                                current = homeDomain,
                                                openSheet = { homeScopeSheet = true },
                                            ) { homeDomain = it }
                                        }
                                    }
                                    recentHistory()
                                    homeShelves(shelves,store,prefs,homeDomain,chapterId==null,{homeDomain=it},::openShelf,::openAlbum) { discover=true }
                                }
                            }
                        }
                    }
                    return@RootNavigation
                }
                val palette=MaterialTheme.colorScheme
                val cardColor=if(palette.surface.luminance()<palette.onSurface.luminance()) palette.surfaceContainer else palette.surfaceContainerLowest
                val content: @Composable ()->Unit = { LazyColumn(state = lists[tab], modifier = Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, contentPadding = PaddingValues(top=if(configuration.smallestScreenWidthDp >= 600) 8.dp else 0.dp,bottom=12.dp)) {
                    if (!phoneHome) item {
                        if (tab == 0) {
                            HomeBar(
                                prefs = prefs,
                                onHome = ::returnHome,
                                onRankings = openRankings,
                                onReverseSearch = openReverseSearch,
                                onSearch = openSearch,
                                onOpenScope = { homeScopeSheet = true },
                                onAllSites = openAllSites,
                                onTranslate = { confirmHomeTranslation = true },
                                showBlocked = shelves.showBlocked,
                                onToggleBlocked = toggleBlocked,
                                onTavern = { tavern = true },
                            )
                        }
                        else if (tab == 1 || tab == 2 && selectionMode) Unit
                        else if (tab == 2) {
                            LibraryHeader(rootLabels[tab], prefs, filters, isGrid, !bulkWorking, {
                                scope.launch {
                                    try { prefs.setLibraryGrid(true, !isGrid); bulkError = false }
                                    catch (_: StorageException) { bulkError = true }
                                }
                            }, listOf("批量选择" to { selectionMode = true; selectedWorks = emptySet() },
                                "导入本地漫画" to importComic, "导出文件" to { exportFiles=true },
                                "下载并发设置" to { concurrencySheet=true }, "管理分类" to { categories=true },
                                "录制分卷" to { recordings=true }))
                        }
                        else Row(Modifier.fillMaxWidth().then(if(configuration.smallestScreenWidthDp < 600) Modifier.height(64.dp) else Modifier).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(prefs.tr(rootLabels[tab]), Modifier.weight(1f).then(if(configuration.smallestScreenWidthDp >= 600) Modifier.padding(vertical=12.dp) else Modifier),
                                style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Serif,
                                letterSpacing = if(configuration.smallestScreenWidthDp<600 && configuration.fontScale>1f) (-.25).sp else 0.sp)
                            if (tab == 3) {
                                Text(
                                    text = "HentaiPark",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontFamily = FontFamily.Serif,
                                )
                            }
                        }
                    }
                    when (tab) {
                        0 -> {
                            if (!phoneHome) {
                                item {
                                    DomainLinks(
                                        prefs = prefs,
                                        current = "",
                                        subscriptions = { subscriptions = true },
                                        allSites = openAllSites,
                                        openScope = { homeScopeSheet = true },
                                    ) { homeDomain = it }
                                }
                                item {
                                    ActiveScopeBar(
                                        prefs = prefs,
                                        current = "",
                                        openSheet = { homeScopeSheet = true },
                                    ) { homeDomain = it }
                                }
                            }
                            recentHistory()
                        }
                        2 -> if (tabRows.isNotEmpty() || gameTasks.isNotEmpty()) item {
                            FlowRow(
                                Modifier.fillMaxWidth().padding(horizontal = if (phoneLibrary) 16.dp else 12.dp,
                                    vertical = if (phoneLibrary) 8.dp else 0.dp),
                                horizontalArrangement = Arrangement.spacedBy(if (phoneLibrary) 8.dp else 0.dp),
                            ) {
                                for (resume in listOf(false, true)) {
                                    val allowed = if (resume) setOf(2, 4) else setOf(0, 1)
                                    val targets = tabRows.filter { it.downloadStatus in allowed }
                                    val gameTargets = gameTasks.filter { it.getString("status") in (if (resume) setOf("paused","failed") else setOf("queued","running")) }
                                    TextButton(contentPadding = if (phoneLibrary) PaddingValues(horizontal = 8.dp) else ButtonDefaults.TextButtonContentPadding,
                                        enabled = (targets.isNotEmpty() || gameTargets.isNotEmpty()) && !bulkWorking, onClick = {
                                        scope.launch {
                                            try {
                                                for (row in gameTargets) {
                                                    val key = row.gameKey()
                                                    withContext(Dispatchers.IO) { store.changeGameDownload(key.parts(),if (resume) "resume" else "pause") }
                                                    if (!resume) GameQueueGrants.take(key)?.close()
                                                }
                                                runBulk(targets) { row -> store.setDownloadQueued(row.source, row.workId, resume) }
                                            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                            catch (_:Exception) { bulkError=true }
                                            finally { DownloadChanges.notifyQueued() }
                                        }
                                    }) {
                                        if (phoneLibrary) {
                                            Icon(painterResource(if (resume) R.drawable.play_action else R.drawable.pause_action), null, Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                        }
                                        Text(prefs.tr(if (resume) "全部继续" else "全部暂停"),
                                            style = if (phoneLibrary) MaterialTheme.typography.labelMedium else LocalTextStyle.current)
                                    }
                                }
                            }
                        }
                        3 -> {
                            item {
                                var failed by remember { mutableStateOf(false) }
                                var saving by remember { mutableStateOf(false) }
                                Box(Modifier.widthIn(max=760.dp).padding(start=16.dp, end=16.dp, top=12.dp)) {
                                val toggle = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).toggleable(prefs.incognito, enabled=!saving, role=Role.Switch) { enabled ->
                                        saving = true
                                        scope.launch {
                                            try { prefs.setPrivateMode(enabled); failed = false }
                                            catch (_: StorageException) { failed = true }
                                            finally { saving = false }
                                        }
                                    }
                                if (configuration.smallestScreenWidthDp < 600) {
                                    val extraScale=(LocalDensity.current.fontScale - 1f).coerceIn(0f,1f)
                                    val verticalInset = (8f + .6f * extraScale).dp
                                    val descriptionLine=(16f+.5f*extraScale).sp
                                    Row(toggle.background(cardColor).heightIn(min=64.dp).padding(start=16.dp,end=20.dp,top=verticalInset,bottom=verticalInset),
                                        verticalAlignment=Alignment.CenterVertically) {
                                        Icon(painterResource(R.drawable.visibility_off), null)
                                        Spacer(Modifier.width(16.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(prefs.tr("无痕模式"), fontSize=14.sp,lineHeight=16.sp,letterSpacing=0.sp)
                                            Text(prefs.tr("暂停记录历史、阅读进度与已读状态"),fontSize=14.sp,lineHeight=descriptionLine,letterSpacing=0.sp,
                                                color=palette.onSurfaceVariant)
                                        }
                                        Spacer(Modifier.width(16.dp))
                                        Switch(prefs.incognito, enabled=!saving, onCheckedChange=null)
                                    }
                                } else ListItem(modifier=toggle, colors = ListItemDefaults.colors(containerColor = cardColor),
                                    leadingContent = { Icon(painterResource(R.drawable.visibility_off),null) },
                                    headlineContent = { Text(prefs.tr("无痕模式")) },
                                    supportingContent = { Text(prefs.tr("暂停记录历史、阅读进度与已读状态")) },
                                    trailingContent = { Switch(prefs.incognito, enabled = !saving, onCheckedChange = null) })
                                }
                                if (failed) Text(prefs.tr("保存失败，请重试"), Modifier.padding(horizontal = 16.dp))
                            }
                            for ((group, sections) in settingsGroups) {
                                item { Text(prefs.tr(group), Modifier.widthIn(max=760.dp).fillMaxWidth().padding(start=20.dp,end=20.dp,top=24.dp,bottom=8.dp),
                                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                items(sections) { section ->
                                    val summary=if(section=="站点") enabledSiteCount?.let { prefs.tr("{count} 个站点已启用", mapOf("count" to it.toString())) }.orEmpty()
                                        else prefs.sectionSummary(section)
                                    val top=if(section==sections.first())16.dp else 0.dp
                                    val bottom=if(section==sections.last())16.dp else 0.dp
                                    val open = { when(section) { "备份" -> backups=true; "站点" -> siteOrder=true; else -> settings=section } }
                                    if (configuration.smallestScreenWidthDp < 600) {
                                        Box(Modifier.padding(horizontal=16.dp)) {
                                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(top,top,bottom,bottom))
                                                .background(cardColor).clickable(onClick=open).padding(horizontal=16.dp,vertical=12.dp),
                                                verticalAlignment=Alignment.CenterVertically) {
                                                Box(Modifier.size(36.dp).background(palette.secondaryContainer,MaterialTheme.shapes.small),
                                                    contentAlignment=Alignment.Center) {
                                                    Icon(painterResource(settingsIcon(section)),null,Modifier.size(21.dp),tint=palette.onSecondaryContainer)
                                                }
                                                Spacer(Modifier.width(16.dp))
                                                Column(Modifier.weight(1f)) {
                                                    Text(prefs.tr(section),style=MaterialTheme.typography.bodyLarge)
                                                    if (summary.isNotEmpty()) {
                                                        Spacer(Modifier.height(2.dp))
                                                        Text(summary,style=MaterialTheme.typography.bodyMedium, color=palette.onSurfaceVariant,
                                                            maxLines=1,overflow=TextOverflow.Ellipsis)
                                                    }
                                                }
                                                Spacer(Modifier.width(12.dp))
                                                Icon(painterResource(R.drawable.settings_next),null,Modifier.size(24.dp),tint=palette.onSurfaceVariant)
                                            }
                                        }
                                    } else ListItem(headlineContent = { Text(prefs.tr(section)) }, supportingContent=summary.takeIf(String::isNotEmpty)?.let {{Text(it,maxLines=1,overflow=TextOverflow.Ellipsis)}},
                                        leadingContent={
                                            Box(Modifier.size(36.dp).background(MaterialTheme.colorScheme.secondaryContainer,MaterialTheme.shapes.small),
                                                contentAlignment=Alignment.Center) {
                                                Icon(painterResource(settingsIcon(section)),null,Modifier.size(21.dp),tint=MaterialTheme.colorScheme.onSecondaryContainer)
                                            }
                                        }, trailingContent={Icon(painterResource(R.drawable.settings_next),null,Modifier.size(18.dp))},
                                        modifier = Modifier.widthIn(max=760.dp).padding(horizontal = 16.dp).clip(RoundedCornerShape(top,top,bottom,bottom)).clickable(onClick=open), colors = ListItemDefaults.colors(containerColor = cardColor))
                                    if(section!=sections.last()) HorizontalDivider(Modifier.widthIn(max=760.dp).padding(horizontal=24.dp),color=palette.outlineVariant,thickness=if(configuration.smallestScreenWidthDp < 600) 1.dp else androidx.compose.ui.unit.Dp.Hairline)
                                }
                            }
                        }
                    }
                    if (tab == 1 || tab == 2) {
                        item(key = "filters/$tab") {
                            if (tab == 2 && filters.searching) OutlinedTextField(value = filters.query, onValueChange = { filters.query = it },
                                label = { Text(prefs.tr("搜索书库")) }, singleLine = true,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                            if(phoneLibrary && tab==2 && tabRows.isEmpty() && gameTasks.isEmpty()) Spacer(Modifier.height(16.dp))
                            LibraryScopeChoices(tabRows, filters, prefs,store,shelves.catalog.orEmpty(),retry,
                                if (tab == 2) recordingsData?.getOrNull().orEmpty() else emptyList(), if (tab == 2) gameTasks else emptyList())
                            if(phoneLibrary) Spacer(Modifier.height(if(tab==2) 8.dp else 16.dp))
                        }
                    }
                    if (bulkError && tab in 1..2) item { Text(prefs.tr("保存失败，请重试"), Modifier.padding(horizontal=16.dp), color=palette.error) }
                    if (tab == 2 && recordingsData?.isFailure == true) item {
                        Failure("无法读取录制文件", prefs::tr) { recordingsRevision++ }
                    }
                    if (tab == 2 && gameQueue?.isFailure == true) item { Failure("下载记录恢复失败", prefs::tr) { retry++ } }
                    if (missingKinds.isNotEmpty() && sourceKinds == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    if (sourceKinds?.isFailure == true) item { Failure("站点加载失败，请重试", prefs::tr) { retry++ } }
                    if (tab == 2) items(damagedRows, key = { "invalid/" + it.source + ":" + it.workId }) { row ->
                        InvalidDownloadActions(store, row, prefs) { retry++ }
                    }
                    if (tab in 1..2 && entries.isEmpty() && recordingRows.isEmpty() && visibleGames.isEmpty() && (tab != 2 || (gameQueue?.isSuccess == true && sourceKinds?.isSuccess == true && recordingsData?.isSuccess == true && damagedRows.isEmpty()))) item {
                        val filtered = tab != 0 && (filters.active || tab==1 && (prefs.favoriteKind!="all" ||
                            prefs.favoriteSources.isNotEmpty() || prefs.favoriteOptions["libraryFilterDownloaded"]==true || prefs.favoriteOptions["libraryFilterUnread"]==true))
                        LibraryEmptyState(prefs, if (tab==1) R.drawable.nav_favorites else R.drawable.nav_downloads,
                            if (filtered) "没有符合条件的作品" else if (tab==1) "还没有收藏" else "没有下载任务",
                            if (filtered) "调整搜索或筛选条件试试" else if (tab==1) "在作品详情页点“收藏”，作品就会出现在这里"
                            else "在作品详情页点击下载按钮，下载后可离线阅读或观看\n也可以导入本地的 CBZ / ZIP 漫画")
                    }
                    if (tab == 2) items(recordingRows, key={ "recording/" + it.getString("id") }) { row ->
                        RecordingEntry(store, prefs, row, { recordingsRevision++ }) { id, volume ->
                            recordingId=id; recordingVolume=volume; recordings=true
                        }
                    }
                    if (tab == 2) items(visibleGames,key={ "game/"+it.getJSONArray("key").toString() }) { row -> GameDownloadEntry(row,store,prefs) }
                    when {
                        tab in 1..2 && isGrid && (tab!=1 || entries.none { row ->
                            row.media=="novel" || row.contentDomain=="novel" || shelves.catalog?.any { it.optString("key")==row.source && it.optString("type")=="novel" }==true
                        }) -> items(entries.chunked(columns)) { group ->
                            val phoneFavorites = tab==1 && phoneLibrary
                            Row(Modifier.fillMaxWidth().padding(start=16.dp,end=16.dp,top=if(phoneFavorites) 0.dp else 4.dp,
                                bottom=if(phoneFavorites) 16.dp else 4.dp), horizontalArrangement = Arrangement.spacedBy(if(phoneFavorites) 12.dp else 8.dp)) {
                                for (row in group) {
                                    if (phoneFavorites) {
                                        val stats=favoriteStats.optJSONObject(row.source+":"+row.workId)
                                        val count=recentPositions?.getOrNull()?.get(row.source to row.workId)?.pageCount ?: 0L
                                        val progress=if(count>0) ((row.historyPage+1).toFloat()/count).coerceIn(0f,1f) else 0f
                                        val readLabel=prefs.lastReadLabel(row.historyMs)
                                        val progressLabel=if(progress>0) prefs.tr("已读 {value0}%",mapOf("value0" to (progress*100).toInt().toString())) else ""
                                        Column(Modifier.weight(1f).combinedClickable(
                                            onClick={if(selectionMode)toggleSelection(row) else open(row)},
                                            onLongClick={selectionMode=true;toggleSelection(row)}).semantics {
                                                stateDescription=listOf(readLabel,progressLabel).filter { it.isNotEmpty() }.joinToString(", ")
                                            }) {
                                            Box {
                                                LibraryCover(store,row,prefs,Modifier.fillMaxWidth().aspectRatio(.7f),subduedPlaceholder=true)
                                                Box(Modifier.padding(2.dp)) { FavoriteBadges(prefs,stats) }
                                                if(progress>0) LinearProgressIndicator(progress={progress}, modifier=Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp),
                                                    trackColor=androidx.compose.ui.graphics.Color.Black.copy(alpha=.24f),drawStopIndicator={})
                                                if(selectionMode) Checkbox(keyOf(row) in selectedWorks,null,modifier=Modifier.align(Alignment.TopEnd))
                                            }
                                            val titleStyle=MaterialTheme.typography.bodySmall.copy(fontFamily=FontFamily.Serif,
                                                fontWeight=FontWeight.Medium,lineHeight=15.6.sp)
                                            val density=LocalDensity.current
                                            val labelStyle=MaterialTheme.typography.labelSmall
                                            val metaStyle=labelStyle.copy(fontWeight=FontWeight.Normal,
                                                letterSpacing=with(density) {
                                                    ((labelStyle.letterSpacing.value.dp+labelStyle.letterSpacing.toDp())/2).toSp()
                                                })
                                            val reserve=with(density) {
                                                titleStyle.fontSize.toDp()*2.6f + metaStyle.fontSize.toDp()*
                                                    (metaStyle.lineHeight.value/metaStyle.fontSize.value)
                                            }+14.dp
                                            Column(Modifier.heightIn(min=reserve).padding(top=6.dp,bottom=2.dp)) {
                                                RemoteText(row.title,filters.translation.enabled(prefs) && row.source!="local" && row.source!="tavern-session",
                                                    prefs,titleStyle,maxLines=2)
                                                val metadata=buildList {
                                                    if(prefs.favoriteOptions["badgeSource"]==true) add(siteByKey[row.source]?.optString("name",row.source) ?: row.source)
                                                    addAll(row.categoryNames)
                                                }
                                                if(metadata.isNotEmpty()) Text(metadata.joinToString(" · "),Modifier.padding(top=if(configuration.fontScale>1f) 1.dp else 2.dp),
                                                    style=metaStyle,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                        continue
                                    }
                                    Card(modifier = Modifier.weight(1f).combinedClickable(
                                        onClick={if(selectionMode)toggleSelection(row) else open(row)},
                                        onLongClick={selectionMode=true;toggleSelection(row)})) {
                                        Box(if(tab==2 && !selectionMode) Modifier.clickable { openDownload(row,true) } else Modifier) {
                                            LibraryCover(store, row, prefs, Modifier.fillMaxWidth().aspectRatio(0.7f),
                                                description = if(tab==2) prefs.tr("继续看") else null)
                                            if(tab==1) FavoriteBadges(prefs,favoriteStats.optJSONObject(row.source+":"+row.workId))
                                        }
                                        Column(Modifier.padding(10.dp)) {
                                            if (selectionMode) Checkbox(checked = keyOf(row) in selectedWorks, onCheckedChange = null)
                                            RemoteText(row.title, (filters.translation.enabled(prefs)) && row.source!="local" && row.source!="tavern-session",
                                                prefs, LocalTextStyle.current.copy(fontFamily=FontFamily.Serif), maxLines=3)
                                            if(tab!=1 || prefs.favoriteOptions["badgeSource"]==true)
                                                Text(row.categoryNames.firstOrNull() ?: row.source, style = MaterialTheme.typography.bodySmall)
                                            if(tab==1)Text(prefs.lastReadLabel(row.historyMs),style=MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                                repeat(columns - group.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                        tab != 0 -> libraryRows(store, prefs, entries, ::open, selectionMode, selectedWorks, ::toggleSelection,
                            filters.translation.enabled(prefs), if(tab==1)favoriteStats else null,
                            downloadOpen=if(tab==2) { row, direct -> if(direct || row.media=="bundle")openDownload(row,true) else openDetails(row) } else null,
                            queueOnline=queueOnline,
                            menu=if(tab==2) { row, info -> DownloadTaskMenu(store,row,info,prefs,
                                chapters={openDownload(row,true)},delete={individualDelete=true;confirmingDownloads=listOf(row)},
                                changed={retry++}) } else null, sites=shelves.catalog.orEmpty().associateBy{it.getString("key")}) { row ->
                            selectionMode=true;toggleSelection(row)
                        }
                    }
                    if (tab == 0) {
                        homeShelves(shelves,store,prefs,"",chapterId==null,{homeDomain=it},::openShelf,::openAlbum) { discover=true }
                    }
                } }
                if (tab == 1) {
                    Column(Modifier.fillMaxSize()) {
                        if (selectionMode) {
                            FavoriteSelectionHeader(prefs, selectedRows.size, !bulkWorking, ::clearSelection,
                                { favoriteAction = "categories" }, {
                                    scope.launch { runBulk { row -> store.markFavoriteRead(row.source, row.workId, row.media in setOf("video","voice")) } }
                                }, { migration = selectedRows.toList() }, { favoriteAction = "remove" })
                            content()
                        } else {
                            val actions = buildList<Pair<String, () -> Unit>> {
                                add("播放列表" to { authorPlaylists = true })
                                if (filters.uncategorized || filters.category.isNotEmpty()) add("检查当前分类的更新" to { refresh() })
                                add("检查全部更新" to { refresh(allFavorites = true) })
                                add("管理分类" to { categories = true })
                            }
                            LibraryHeader(rootLabels[tab], prefs, filters, isGrid, !bulkWorking, {
                                scope.launch {
                                    try { prefs.setLibraryGrid(false, !isGrid); bulkError = false }
                                    catch (_: StorageException) { bulkError = true }
                                }
                            }, actions, onUpdates={ shelfUpdates=true })
                            PullToRefreshBox(isRefreshing=refreshing,onRefresh={refresh()}) { content() }
                        }
                    }
                } else if (tab == 2 && selectionMode) {
                    Column(Modifier.fillMaxSize()) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = ::clearSelection) {
                                Icon(painterResource(R.drawable.close_action), prefs.tr("取消选择"))
                            }
                            Text(prefs.tr("已选 {value0}", mapOf("value0" to selectedRows.size.toString())),
                                modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            PageTranslationAction(prefs, filters.translation, true) { filters.translation = it }
                            fun changeQueue(resume: Boolean) {
                                val rows = selectedRows.filter { if (resume) it.downloadStatus in listOf(2,4) else it.downloadStatus in listOf(0,1) }
                                scope.launch { runBulk(rows, keepSelection = true) { store.setDownloadQueued(it.source, it.workId, resume) } }
                            }
                            IconButton(enabled = !bulkWorking, onClick = { changeQueue(false) }) {
                                Icon(painterResource(R.drawable.pause_action), prefs.tr("暂停"))
                            }
                            IconButton(enabled = !bulkWorking, onClick = { changeQueue(true) }) {
                                Icon(painterResource(R.drawable.play_action), prefs.tr("继续"))
                            }
                            IconButton(enabled = !bulkWorking && selectedRows.isNotEmpty(), onClick = { individualDelete=false; confirmingDownloads = selectedRows }) {
                                Icon(painterResource(R.drawable.delete_action), prefs.tr("删除"))
                            }
                        }
                        content()
                    }
                } else if (phoneHome) Column(Modifier.fillMaxSize()) {
                    HomeBar(
                        prefs = prefs,
                        onHome = ::returnHome,
                        onRankings = openRankings,
                        onReverseSearch = openReverseSearch,
                        onSearch = openSearch,
                        onOpenScope = { homeScopeSheet = true },
                        onAllSites = openAllSites,
                        onTranslate = { confirmHomeTranslation = true },
                        showBlocked = shelves.showBlocked,
                        onToggleBlocked = toggleBlocked,
                        onTavern = { tavern = true },
                    )
                    DomainLinks(
                        prefs = prefs,
                        current = "",
                        subscriptions = { subscriptions = true },
                        allSites = openAllSites,
                        openScope = { homeScopeSheet = true },
                    ) { homeDomain = it }
                    ActiveScopeBar(
                        prefs = prefs,
                        current = "",
                        openSheet = { homeScopeSheet = true },
                    ) { homeDomain = it }
                    PullToRefreshBox(isRefreshing=refreshing,onRefresh={ refresh() },modifier=Modifier.weight(1f)) { content() }
                } else if(tab==0) PullToRefreshBox(isRefreshing=refreshing,onRefresh={ refresh() },modifier=Modifier.fillMaxSize()) { content() }
                else content()
            }
        }
    }
    if (selected != null && chapter != null) {
        key(source, workId) {
            when (selected.media) {
                "novel" -> key(chapter.id) { NovelReader(store, selected, chapter, prefs, ::back) }
                "video" -> VideoReader(store, selected, chapter, prefs, { chapterId = it }, ::back)
                "bundle" -> key(chapter.id) { BundleReader(store, selected, chapter, prefs, ::back) }
                else -> ReaderBackPreview(::back, libraryPage) { ChapterReader(store, selected, chapter, prefs, ::back) { chapterId=it } }
            }
        }
        return
    }
    libraryPage()
    if (openingDownload && selected != null) {
        DownloadChapterPicker(store, selected, prefs, dismiss = ::back, changed = { back(); retry++ }) { id ->
            openingDownload = false
            if (selected.chapters.any { it.id == id }) chapterId = id
            else {
                onlineSource = selected.source; onlineId = selected.workId; onlineEpisode = id
                source = null; workId = null; discover = true
            }
        }
    }
}

private fun LibraryWork.favoriteSummary(): String = org.json.JSONObject()
    .put("id",workId).put("title",title).toString()

private fun LazyListScope.libraryRows(
    store: ProgressStore,
    prefs: ReaderPreferences,
    entries: List<LibraryWork>,
    open: (LibraryWork) -> Unit,
    selectionMode: Boolean = false,
    selected: Set<Pair<String, String>> = emptySet(),
    toggleSelection: (LibraryWork) -> Unit = {},
    translate: Boolean = false,
    favoriteStats: org.json.JSONObject? = null,
    downloadOpen: ((LibraryWork, Boolean)->Unit)? = null,
    queueOnline: Boolean = true,
    menu: (@Composable (LibraryWork, DownloadRowInfo?) -> Unit)? = null,
    sites: Map<String,org.json.JSONObject> = emptyMap(),
    longPress: ((LibraryWork)->Unit)? = null,
) {
    items(entries, key = { it.source + ":" + it.workId }) { row ->
        val info = if(downloadOpen!=null) rememberDownloadInfo(store,row,queueOnline) else null
        if (downloadOpen != null && LocalConfiguration.current.smallestScreenWidthDp < 600) {
            Row(Modifier.fillMaxWidth().combinedClickable(onLongClick=longPress?.let { { it(row) } },
                onClick={ if(selectionMode) toggleSelection(row) else downloadOpen(row,true) })
                .padding(horizontal=16.dp,vertical=12.dp), verticalAlignment=Alignment.CenterVertically) {
                LibraryCover(store,row,prefs,Modifier.size(56.dp,78.dp).clickable { downloadOpen(row,false) },
                    description=prefs.tr("详情"), subduedPlaceholder=true)
                Checkbox(checked=(row.source to row.workId) in selected,
                    onCheckedChange={ if(selectionMode) toggleSelection(row) else longPress?.invoke(row) })
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    RemoteText(row.title,translate && row.source!="local" && row.source!="tavern-session",prefs,
                        MaterialTheme.typography.bodyMedium.copy(fontWeight=FontWeight.SemiBold),maxLines=2)
                    if(row.categoryNames.isNotEmpty()) Text(row.categoryNames.joinToString(" · "),style=MaterialTheme.typography.labelSmall)
                    Spacer(Modifier.height(4.dp))
                    DownloadTaskStatus(store,row,info,queueOnline,prefs,selectionMode) { SiteMark(row.source,sites[row.source],prefs,16.dp) }
                }
                if (!selectionMode) menu?.invoke(row,info)
            }
            return@items
        }
        val novel = favoriteStats!=null && (row.media=="novel" || row.contentDomain=="novel" || sites[row.source]?.optString("type")=="novel")
        ListItem(leadingContent = if(novel && !selectionMode)null else {
            {
            if (downloadOpen!=null) Row(verticalAlignment=Alignment.CenterVertically) {
                LibraryCover(store,row,prefs,Modifier.size(width=56.dp,height=78.dp).clickable { downloadOpen(row,false) },
                    description=prefs.tr("详情"))
                Checkbox(checked=(row.source to row.workId) in selected, onCheckedChange={
                    if (selectionMode) toggleSelection(row) else longPress?.invoke(row)
                })
            }
            else if (selectionMode) Checkbox(checked = (row.source to row.workId) in selected, onCheckedChange = { toggleSelection(row) })
            else LibraryCover(store, row, prefs, Modifier.size(width = 44.dp, height = 62.dp))
            }
        },
            headlineContent = { RemoteText(row.title, translate && row.source!="local" && row.source!="tavern-session", prefs,
                if(favoriteStats!=null) MaterialTheme.typography.bodyMedium else LocalTextStyle.current.copy(fontFamily = FontFamily.Serif)) },
            supportingContent = {
                Column {
                if(favoriteStats==null)
                    Text(row.categoryNames.ifEmpty { listOf(row.source) }.joinToString(" · "))
                if(favoriteStats!=null) Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    if(prefs.favoriteOptions["badgeSource"]==true) SiteMark(row.source,sites[row.source],prefs,16.dp)
                    Text(prefs.lastReadLabel(row.historyMs),style=MaterialTheme.typography.labelSmall)
                }
                if(downloadOpen!=null) DownloadTaskStatus(store,row,info,queueOnline,prefs,selectionMode)
                }
            },
            trailingContent=when {
                menu!=null && !selectionMode -> {{menu(row,info)}}
                favoriteStats!=null -> {{FavoriteBadges(prefs,favoriteStats.optJSONObject(row.source+":"+row.workId))}}
                else -> null
            },
            modifier = (if (downloadOpen!=null) Modifier.widthIn(max=960.dp) else Modifier).combinedClickable(onLongClick=longPress?.let { { it(row) } },
                onClick={if(selectionMode)toggleSelection(row) else if(downloadOpen!=null)downloadOpen(row,true) else open(row)}))
    }
}

@Composable
internal fun LibraryEmptyState(prefs: ReaderPreferences, icon: Int, title: String, hint: String,
                               action: (@Composable () -> Unit)? = null) {
    val extraActionSpace = if(action!=null && LocalConfiguration.current.smallestScreenWidthDp<600)
        (15f*(LocalDensity.current.fontScale-1f).coerceIn(0f,1f)).dp else 0.dp
    Box(Modifier.fillMaxWidth().padding(start=24.dp,end=24.dp,top=64.dp,bottom=32.dp+extraActionSpace), contentAlignment=Alignment.TopCenter) {
        Column(Modifier.widthIn(max=400.dp), horizontalAlignment=Alignment.CenterHorizontally) {
            Surface(shape=androidx.compose.foundation.shape.CircleShape, color=MaterialTheme.colorScheme.surfaceContainerHigh) {
                Box(Modifier.size(72.dp),contentAlignment=Alignment.Center) {
                    Icon(painterResource(icon),null,Modifier.size(32.dp),tint=MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(16.dp))
            val titleStyle=MaterialTheme.typography.titleLarge
            Text(prefs.tr(title),style=titleStyle,fontFamily=FontFamily.Serif,fontWeight=androidx.compose.ui.text.font.FontWeight.SemiBold,
                lineHeight=if(extraActionSpace>0.dp) titleStyle.lineHeight*.98f else titleStyle.lineHeight,
                letterSpacing=if(LocalConfiguration.current.smallestScreenWidthDp >= 600) 0.sp else if(LocalDensity.current.fontScale > 1f) .07.sp else .035.sp,
                textAlign=androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(prefs.tr(hint),style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign=androidx.compose.ui.text.style.TextAlign.Center)
            if (action != null) {
                Spacer(Modifier.height(24.dp))
                action()
            }
        }
    }
}
