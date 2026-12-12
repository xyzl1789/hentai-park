package com.hentaipark.hentai_park

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import uniffi.park_ffi.*

internal class HomeShelves {
    var catalog by mutableStateOf<List<JSONObject>?>(null)
    var failed by mutableStateOf(false)
    var revision by mutableIntStateOf(0)
    val previews = mutableStateMapOf<String,HomeFeed>()
    var showBlocked by mutableStateOf(false)
    var translation by mutableStateOf(PageTranslation.Default)
}

private fun JSONArray?.names(): List<String> = buildList {
    val values = this@names ?: return@buildList
    for (i in 0 until values.length()) when (val value = values.opt(i)) {
        is String -> add(value)
        is JSONObject -> add(value.optString("name"))
    }
}.filter(String::isNotBlank)

internal fun JSONObject.filterTags(): List<String> = buildList {
    for (key in listOf("tags", "tagGroups")) {
        val values = optJSONArray(key) ?: continue
        for (i in 0 until values.length()) when (val tag = values.opt(i)) {
            is String -> add(tag)
            is JSONObject -> {
                val namespace = tag.optString("namespace")
                val names = tag.optJSONArray("tags")?.names() ?: listOf(tag.optString("name"))
                for (name in names.filter(String::isNotBlank)) add(if (namespace.isEmpty()) name else "$namespace:$name")
            }
        }
    }
}.distinct()

internal fun JSONObject.filterAuthors(): List<String> = buildList {
    addAll(optJSONArray("authors").names())
    for (key in listOf("uploader", "author")) (opt(key) as? String)?.let(::add)
    for (group in optJSONArray("tagGroups").objects()) if (group.optString("namespace") in setOf("artist","author","group"))
        addAll(group.optJSONArray("tags").names())
}.filter(String::isNotBlank).distinct()

internal fun ContentFilter.matchItem(source: String, item: JSONObject): String? =
    workMatch(source,item.optString("id"),item.optString("title"),item.filterTags(),item.filterAuthors())

@Composable
internal fun LoadHomeSites(home: HomeShelves, prefs: ReaderPreferences, active: Boolean) {
    val context = LocalContext.current
    LaunchedEffect(home, active, home.revision) {
        if (!active || home.catalog != null) return@LaunchedEffect
        home.failed = false
        try {
            home.catalog = JSONArray(sourceCall(context,prefs.proxy) { s,r -> s.discoverySources(r) }).objects()
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { home.failed = true }
    }
}

internal fun LazyListScope.homeShelves(home: HomeShelves, store: ProgressStore, prefs: ReaderPreferences,
                                      domain: String, active: Boolean, enter: (String) -> Unit, open: (String,JSONObject?) -> Unit,
                                      album: (JSONObject,JSONObject)->Unit, directory: () -> Unit) {
    val catalog = home.catalog
    if (catalog == null) {
        item { if (home.failed) Failure("站点加载失败，请重试",prefs::tr) { home.revision++ } else LinearProgressIndicator(Modifier.fillMaxWidth()) }
        return
    }
    val domains = if (domain.isEmpty()) prefs.homeDomains.filter { prefs.homeCategories.isEmpty() || it in prefs.homeCategories } else listOf(domain)
    val ordered = prefs.displayOrder.apply(catalog)
    val configurable = ordered.filter { it.optBoolean("feed") || it.optBoolean("subscription") }
        .groupBy { it.optString("category") }
    val grouped = ordered.filter { site ->
        !site.optBoolean("rankingOnly") && !site.optBoolean("metadata") && !site.optBoolean("reverseOnly") &&
            !site.optBoolean("unavailable") && (prefs.dataSaver || site.optBoolean("feed") || site.optBoolean("subscription"))
    }.groupBy { it.optString("category") }
    var count = 0
    for (category in domains) {
        val sites = grouped[category].orEmpty()
        if (sites.isEmpty()) continue
        val expanded = category in prefs.expandedDomains
        if (domain.isEmpty()) item(key="domain/$category") {
            Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = prefs.tr(domainNames.getValue(category)),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val choices = configurable[category].orEmpty()
                    if (choices.isNotEmpty()) FeaturedSite(home, prefs, choices)
                    if (sites.size > 1) ShelfToggle(prefs, category, true, expanded)
                    TextButton(
                        onClick = { enter(category) },
                        modifier = Modifier.heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        Text(prefs.tr("进入域"), style = MaterialTheme.typography.labelLarge)
                    }
                }
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                )
            }
        }
        val visible = if (domain.isNotEmpty() || expanded) sites else sites.take(1)
        items(visible, key={ "site/"+it.getString("key") }) { site ->
            HomeShelf(home,store,prefs,site,active,open,album)
        }
        count += visible.size
    }
    if (count == 0) item {
        val enabled = ordered.any { site ->
            site.optString("category") in domains && !site.optBoolean("rankingOnly") &&
                !site.optBoolean("metadata") && !site.optBoolean("reverseOnly") && !site.optBoolean("unavailable")
        }
        LibraryEmptyState(prefs, R.drawable.nav_discovery,
            if (enabled) "暂时没有内容" else if (domain.isEmpty()) "还没有启用的站点" else "这个分类还没有启用的站点",
            if (enabled) "可切换分类，或通过站点入口浏览和搜索" else "在站点管理中启用或安装站点") {
            Button(onClick = directory) { Text(prefs.tr(if (enabled) "站点" else "查看全部")) }
        }
    }
}

@Composable
private fun FeaturedSite(home: HomeShelves, prefs: ReaderPreferences, sites: List<JSONObject>) {
    var choosing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    IconButton(onClick={choosing=true}) {
        Icon(
            painterResource(R.drawable.tune),
            prefs.tr("选择展示站点"),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (!choosing) return
    AlertDialog(onDismissRequest={if(!saving) choosing=false}, title={Text(prefs.tr("选择展示站点"))}, text={
        Column {
            if (failed) Text(prefs.tr("保存失败，请重试"))
            LazyColumn {
                items(sites,key={it.getString("key")}) { site ->
                    val id = site.getString("key")
                    Row(Modifier.fillMaxWidth().clickable(enabled=!saving) {
                        saving=true
                        scope.launch {
                            try {
                                val first = home.catalog.orEmpty().first { it.optString("category") == site.optString("category") }
                                sourceCall(context,prefs.proxy) { s,r -> s.movePlugin(id,first.getString("key"),false,r) }
                                prefs.displayOrder.clear()
                                home.catalog=null
                                home.revision++
                                choosing=false
                            } catch (e: CancellationException) { throw e }
                            catch (_: Exception) { failed=true }
                            finally { saving=false }
                        }
                    }.padding(vertical=8.dp), verticalAlignment=Alignment.CenterVertically) {
                        RadioButton(site === sites.first(),onClick=null)
                        Text(site.optString("name",id),Modifier.padding(start=12.dp))
                    }
                }
            }
        }
    },confirmButton={TextButton(enabled=!saving,onClick={choosing=false}) { Text(prefs.tr("取消")) }})
}

@Composable
private fun ShelfToggle(prefs: ReaderPreferences, id: String, domain: Boolean, selected: Boolean) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var failed by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val action = if (domain) {
        if (selected) "收起为仅显示首个站点" else "展开域内全部站点"
    } else if (selected) "隐藏该站点的作品并停止自动加载" else "显示该站点的作品并自动加载"
    val run = {
        saving = true
        val targetVisible = !selected
        scope.launch {
            try {
                prefs.toggleHomeSection(id, domain)
                failed = false
                if (!domain) {
                    val toastText = prefs.tr(
                        if (targetVisible) "显示该站点的作品并自动加载"
                        else "隐藏该站点的作品并停止自动加载"
                    )
                    android.widget.Toast.makeText(context, toastText, android.widget.Toast.LENGTH_SHORT).show()
                }
            } catch (_: StorageException) {
                failed = true
            } finally {
                saving = false
            }
        }
        Unit
    }
    if (domain) {
        TextButton(
            onClick = run,
            enabled = !saving,
            modifier = Modifier.heightIn(min = 48.dp),
            contentPadding = PaddingValues(horizontal = 8.dp),
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
        ) {
            Text(prefs.tr(if (selected) "收起" else "展开"), style = MaterialTheme.typography.labelLarge)
        }
    } else {
        IconButton(onClick = run, enabled = !saving) {
            Icon(
                painterResource(if (selected) R.drawable.visibility else R.drawable.visibility_off),
                prefs.tr(action),
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (failed) Text(prefs.tr("保存失败，请重试"), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun HomeShelf(home: HomeShelves, store: ProgressStore, prefs: ReaderPreferences, site: JSONObject,
                      active: Boolean, open: (String,JSONObject?) -> Unit, album:(JSONObject,JSONObject)->Unit) {
    val id = site.getString("key")
    val visible = id !in prefs.hiddenHomeSources
    val arguments = remember(site) { site.entryArguments() }
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SiteMark(id, site, prefs, 22.dp)
        Text(
            text = site.optString("name", id),
            modifier = Modifier.weight(1f).padding(start = 8.dp),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        ShelfToggle(prefs, id, false, visible)
        if (visible && !prefs.dataSaver && site.optBoolean("album") && arguments != null) {
            TextButton(
                onClick = {
                    val args = JSONArray(arguments)
                    album(site, JSONObject().put("feed", args.getString(0)).put("options", args.getJSONObject(1).getJSONObject("options")))
                },
                modifier = Modifier.heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 8.dp),
            ) {
                Text(prefs.tr("相册"), style = MaterialTheme.typography.labelLarge)
            }
        }
        TextButton(
            onClick = { open(id, null) },
            modifier = Modifier.heightIn(min = 48.dp),
            contentPadding = PaddingValues(horizontal = 8.dp),
        ) {
            Text(prefs.tr("进入"), style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.width(2.dp))
            Icon(painterResource(R.drawable.settings_next), null, Modifier.size(16.dp))
        }
    }
    LaunchedEffect(visible) { if (!visible) home.previews.remove(id) }
    if (prefs.dataSaver || !visible || arguments == null) return
    val context = LocalContext.current
    val session = remember(id, arguments, prefs.proxy, home.revision) {
        home.previews[id]?.takeIf { it.arguments == arguments && it.proxy == prefs.proxy }
            ?: HomeFeed(arguments,prefs.proxy).also { home.previews[id] = it }
    }
    val position = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val retry = { scope.launch { session.load(context,id,retry=true) }; Unit }
    val rows by remember(session,home.showBlocked,prefs.filterJson) {
        derivedStateOf {
            if (home.showBlocked || !prefs.hasBlockRules) session.items.toList()
            else prefs.contentFilter().use { filter -> session.items.filter { filter.matchItem(id,it)==null } }
        }
    }
    LaunchedEffect(session,active,home.showBlocked,prefs.filterJson) {
        if (!active) return@LaunchedEffect
        var fills = 0
        var first = -1
        snapshotFlow {
            val layout = position.layoutInfo
            val last = layout.visibleItemsInfo.lastOrNull()
            val nearEnd = rows.isEmpty() || (last != null && last.index >= rows.lastIndex &&
                last.offset + last.size - layout.viewportEndOffset < layout.viewportSize.width / 2)
            Triple(position.firstVisibleItemIndex,rows.size,nearEnd)
        }.collect { (index,_,nearEnd) ->
            if (index != first) { first=index; fills=0 }
            if (nearEnd && fills < 3) { fills++; session.load(context,id) }
        }
    }
    var images by remember { mutableStateOf<SourceImages?>(null) }
    val needsImages by remember(session) {
        derivedStateOf { session.items.any { it.optString("cover").startsWith("https://") } }
    }
    LaunchedEffect(session,active,needsImages) {
        if (!active || !needsImages) return@LaunchedEffect
        try {
            receiveHandle(context,prefs.proxy,{ s,r -> s.sourceImages(id,store,r) }) { images=it }
            awaitCancellation()
        } catch (e: CancellationException) { throw e }
        catch (_: SourceFailure) { images=null }
        finally { images?.close(); images=null }
    }
    session.error?.let { Failure(it,prefs::tr,retry) }
    val kind = site.optString("type")
    val category = site.optString("category")
    if (rows.isEmpty()) {
        if (session.loading) {
            val defaultAspect = shelfGridAspect(emptyList(), kind, category)
            val fontScale = LocalConfiguration.current.fontScale
            BoxWithConstraints(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                val skeletonWidth = if (defaultAspect > 1f) {
                    ((maxWidth - 32.dp - 10.dp) / 2f).coerceIn(156.dp, 224.dp)
                } else {
                    ((maxWidth - 32.dp - 16.dp) / 3f).coerceIn(100.dp, 136.dp)
                }
                ShelfSkeletonRow(
                    aspect = defaultAspect,
                    cardWidth = skeletonWidth,
                    count = if (defaultAspect > 1f) 2 else 3,
                    showTextLines = category != "live" && (defaultAspect <= 1f || fontScale > 1.3f),
                )
            }
        } else if (session.error == null) {
            Failure("暂时没有内容", prefs::tr, retry)
        }
    } else {
        SiteWorkShelf(
            site = site,
            rows = rows,
            images = images,
            prefs = prefs,
            translated = home.translation.enabled(prefs),
            overlayWideTitles = true,
            position = position,
            tail = {
                if (session.more || session.error != null) item("tail/$id") {
                    Box(Modifier.width(104.dp).padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                        if (session.loading) CircularProgressIndicator(Modifier.size(24.dp))
                        else OutlinedButton(onClick = retry) {
                            Text(prefs.tr(if (session.error == null) "加载更多" else "重试"))
                        }
                    }
                }
            },
        ) { open(id, it) }
    }
}

@Composable
internal fun SiteWorkShelf(
    site: JSONObject,
    rows: List<JSONObject>,
    images: SourceImages?,
    prefs: ReaderPreferences,
    translated: Boolean,
    wide: Dp = Dp.Unspecified,
    narrow: Dp = Dp.Unspecified,
    overlayWideTitles: Boolean = false,
    position: LazyListState = rememberLazyListState(),
    tail: LazyListScope.() -> Unit = {},
    open: (JSONObject) -> Unit,
) {
    val configuration = LocalConfiguration.current
    val fontScale = configuration.fontScale
    val kind = site.optString("type")
    val category = site.optString("category")
    val live = category == "live"
    val shelfAspect = shelfGridAspect(rows, kind, category)
    val translatedActive = translated && !live
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wideWidth = if (wide.isSpecified) {
            wide
        } else {
            ((maxWidth - 32.dp - 10.dp) / 2f).coerceIn(if (fontScale > 1.4f) 168.dp else 156.dp, 224.dp)
        }
        val narrowWidth = if (narrow.isSpecified) {
            narrow
        } else {
            ((maxWidth - 32.dp - 16.dp) / 3f).coerceIn(if (fontScale > 1.4f) 118.dp else 100.dp, 136.dp)
        }
        val titleStyle = if (shelfAspect > 1f) {
            MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Serif)
        } else {
            MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Serif)
        }
        LazyRow(
            state = position,
            contentPadding = PaddingValues(horizontal = ParkGap.page, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(if (shelfAspect > 1f) 10.dp else 8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            items(rows, key = { it.getString("id") }) { row ->
                val title = row.optString("title")
                val aspect = itemCoverAspect(row, kind, category)
                val duration = row.optString("duration").ifBlank { row.optString("length") }
                val badge = if (live) "" else row.optString("badge")
                val useOverlay = overlayWideTitles && aspect > 1f && !live && fontScale <= 1.3f
                Column(
                    modifier = Modifier
                        .width(if (aspect > 1f) wideWidth else narrowWidth)
                        .clickable { open(row) }
                        .padding(bottom = 6.dp),
                ) {
                    WorkCoverBox(
                        images = images,
                        url = row.optString("cover"),
                        title = title,
                        kind = kind,
                        prefs = prefs,
                        aspect = aspect,
                        sourceBlurred = row.optBoolean("coverBlurred"),
                        live = live,
                        duration = duration,
                        badge = badge,
                        overlayTitle = useOverlay,
                        translated = translatedActive,
                    )
                    if (!live && !useOverlay) {
                        Spacer(Modifier.height(5.dp))
                        RemoteText(title, translatedActive, prefs, style = titleStyle, maxLines = 2)
                    }
                }
            }
            tail()
        }
    }
}
