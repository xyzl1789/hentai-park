package com.hentaipark.hentai_park

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import uniffi.park_ffi.*
import java.io.ByteArrayOutputStream

private fun JSONArray.rows() = List(length()) { getJSONObject(it) }

internal suspend fun <T> nativeRequest(run:(Request)->T):T = coroutineScope {
    val request=Request()
    val watcher=launch(start=CoroutineStart.UNDISPATCHED) {try {awaitCancellation()} finally {request.cancel()} }
    try {withContext(Dispatchers.IO){run(request)}}
    finally {withContext(NonCancellable){watcher.cancelAndJoin();request.close()}}
}

internal suspend fun <T> sourceCall(context:Context,proxy:String,run:(SourceService,Request)->T):T =
    nativeRequest { request ->
        val service = try { AndroidSources.get(context,proxy) }
        catch (e: Exception) { RuntimeJournal.sourceFailure(RuntimeJournal.Event.SourceHost,e); throw e }
        run(service, request)
    }

internal suspend fun checkOfficialPlugins(context: Context, prefs: ReaderPreferences): Pair<List<PluginChange>, String?> =
    sourceCall(context, prefs.proxy) { service, request ->
        service.checkPluginUpdates(request).use { result ->
            val changes = result.items()
            val notice = when {
                result.incomplete() -> "官方站点更新失败"
                changes.isEmpty() -> "官方站点已是最新版本"
                else -> null
            }
            changes to notice
        }
    }

@Composable
internal fun PluginManager(prefs:ReaderPreferences,initial:List<PluginChange>,checkSoftware:()->Unit,addAtStart:Boolean=false,leave:()->Unit) {
    val context=LocalContext.current
    val version=remember { context.packageManager.getPackageInfo(context.packageName,0).versionName.orEmpty() }
    val scope=rememberCoroutineScope()
    var revision by remember {mutableIntStateOf(0)}
    var busy by remember {mutableStateOf(false)}
    var message by remember {mutableStateOf<String?>(null)}
    var rows by remember {mutableStateOf(emptyList<JSONObject>())}
    var changes by remember(initial) {mutableStateOf(initial)}
    val listState=rememberLazyListState()
    LaunchedEffect(changes){if(changes.isNotEmpty())listState.scrollToItem(0)}
    var offer by remember {mutableStateOf<PluginOffer?>(null)}
    var address by rememberSaveable {mutableStateOf<String?>(if(addAtStart) "" else null)}
    var repository by remember {mutableStateOf<List<JSONObject>?>(null)}
    var selected by rememberSaveable {mutableStateOf<String?>(null)}
    var sorting by rememberSaveable {mutableStateOf(false)}
    DisposableEffect(offer) {val saved=offer;onDispose {saved?.close()}}
    DisposableEffect(changes) {val saved=changes;onDispose {saved.forEach { it.close() }}}
    fun work(action:suspend ()->Unit) {
        if (busy) return
        busy=true
        message=null
        scope.launch {
            try {action()}
            catch (e:CancellationException) {throw e}
            catch (_:Exception) {message="站点加载失败，请重试"}
            finally {busy=false}
        }
    }
    LaunchedEffect(revision) {
        try {
            rows=JSONObject(sourceCall(context,prefs.proxy){s,r->s.pluginRegistry(r)})
                .getJSONArray("sources").rows().sortedBy { it.optInt("order") }
        } catch(e:CancellationException){throw e}
        catch(_:Exception){message="站点加载失败，请重试"}
    }
    val file=rememberLauncherForActivityResult(OpenDocument()){uri->
        if(uri!=null) work {
            offer=sourceCall(context,prefs.proxy){s,r->
                val bytes=requireNotNull(context.contentResolver.openInputStream(uri)).use { input->
                    val out=ByteArrayOutputStream()
                    val buffer=ByteArray(16*1024)
                    while(true) {
                        val count=input.read(buffer)
                        if(count<0) break
                        require(out.size()+count<=4*1024*1024)
                        out.write(buffer,0,count)
                    }
                    out.toByteArray()
                }
                s.previewPluginFile(bytes,version,r)
            }
        }
    }
    if(sorting) { SiteOrderPage(prefs, { sorting=false; address="" }, { found -> changes=found; sorting=false }) { sorting=false; revision++ }; return }
    selected?.let { key ->
        val row = rows.firstOrNull { it.getString("key") == key }
        if (row != null) {
            key(key) { SourceOptions(key,prefs,disabled=!row.optBoolean("enabled",true)) { selected=null; revision++ } }
        } else {
            BackHandler { selected=null }
            if (message == null) CircularProgressIndicator()
            else Failure(message.orEmpty(),prefs::tr) { selected=null; revision++ }
        }
        return
    }
    BackHandler(onBack=leave)
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal=16.dp)) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            TextButton(onClick=leave){Text(prefs.tr("返回"))}
            TextButton(enabled=!busy,onClick=checkSoftware){Text(prefs.tr("软件更新"))}
        }
        Text(prefs.tr("站点管理"),style=MaterialTheme.typography.headlineSmall)
        Row {
            TextButton(enabled=!busy,onClick={sorting=true}){Text(prefs.tr("排序"))}
            TextButton(enabled=!busy,onClick={file.launch(arrayOf("*/*"))}){Text(prefs.tr("文件"))}
            TextButton(enabled=!busy,onClick={address=""}){Text(prefs.tr("添加站点"))}
            TextButton(enabled=!busy,onClick={work {
                val (found, notice) = checkOfficialPlugins(context, prefs)
                changes = found
                message = notice
            }}){Text(prefs.tr("检查更新"))}
        }
        if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        message?.let{Text(prefs.tr(it))}
        LazyColumn(state=listState) {
            items(changes){change->
                val info=remember(change){JSONObject(change.description())}
                val old=info.getJSONObject("existing")
                val next=info.optJSONObject("entry")
                ListItem(headlineContent={Text(next?.optString("name") ?: old.getString("key"))},
                    supportingContent={Text(listOfNotNull(old.optString("version"),next?.optString("version")).joinToString(" → "))},
                    trailingContent={TextButton(enabled=!busy,onClick={work {
                        offer=sourceCall(context,prefs.proxy){s,r->s.previewPluginChange(change,version,r)}
                    }}){Text(prefs.tr(if(next==null)"移除" else "预览"))}})
            }
            items(rows,key={it.getString("key")}) {row->
                ListItem(modifier=Modifier.clickable(enabled=!busy){selected=row.getString("key")},headlineContent={Text(row.getString("key"))},supportingContent={
                    Text(listOfNotNull(row.optString("version"),prefs.tr(when(row.optString("origin","builtin")){
                        "builtin"->"内置站点";"official"->"官方站点仓库";else->"第三方站点"
                    }),prefs.tr("已停用").takeIf{!row.optBoolean("enabled",true)}).joinToString(" · "))
                },trailingContent={Switch(checked=row.optBoolean("enabled",true),enabled=!busy,onCheckedChange={enabled->work {
                    sourceCall(context,prefs.proxy){s,r->s.setPluginEnabled(row.getString("key"),enabled,r)}
                    prefs.displayOrder.clear()
                    revision++
                }})})
            }
        }
    }
    address?.let {url->
        var pasteFailed by remember { mutableStateOf(false) }
        AlertDialog(onDismissRequest={address=null},title={Text(prefs.tr("添加站点"))},text={
            Column {
                OutlinedTextField(value=url,onValueChange={address=it;pasteFailed=false},singleLine=true,label={Text("HTTPS URL")},
                    trailingIcon = {
                        TextButton(onClick = {
                            try {
                                val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                                val clip = clipboard?.primaryClip
                                if (clip != null && clip.itemCount > 0) clip.getItemAt(0).text?.let { address = it.toString().trim() }
                                pasteFailed = false
                            } catch (_: SecurityException) { pasteFailed = true }
                        }) { Text(prefs.tr("粘贴")) }
                    })
                if (pasteFailed) Text(prefs.tr("无法读取剪贴板，请重试"), color=MaterialTheme.colorScheme.error)
            }
        },dismissButton={TextButton(onClick={address=null}){Text(prefs.tr("取消"))}},confirmButton={
            TextButton(enabled=url.isNotBlank(),onClick={address=null;work {
                val target=url.trim()
                if(android.net.Uri.parse(target).lastPathSegment?.endsWith(".json",true)==true) {
                    repository=JSONArray(sourceCall(context,prefs.proxy){s,r->s.pluginRepository(target,r)}).rows()
                } else offer=sourceCall(context,prefs.proxy){s,r->s.previewPluginUrl(target,null,version,r)}
            }}){Text(prefs.tr("预览"))}
        })
    }
    repository?.let{entries->
        AlertDialog(onDismissRequest={repository=null},title={Text(prefs.tr("添加站点"))},text={
            LazyColumn{items(entries){entry->
                TextButton(onClick={repository=null;work {
                    offer=sourceCall(context,prefs.proxy){s,r->s.previewPluginUrl(entry.getString("url"),
                        if(entry.isNull("sha256")) null else entry.getString("sha256"),version,r)}
                }}){Text(entry.getString("name"))}
            }}
        },confirmButton={TextButton(onClick={repository=null}){Text(prefs.tr("取消"))}})
    }
    offer?.let {candidate->
        PluginReview(prefs,candidate,busy,message,{offer=null}) {
            work {
                sourceCall(context,prefs.proxy){s,r->s.confirmPlugin(candidate,AndroidRecoveryBrowser,r)}
                prefs.displayOrder.clear()
                offer=null;changes=emptyList();revision++
            }
        }
    }
}

@Composable
internal fun PluginReview(prefs: ReaderPreferences, candidate: PluginOffer, busy: Boolean,
                          message: String?, cancel: () -> Unit, confirm: () -> Unit) {
        val info=remember(candidate){JSONObject(candidate.description())}
        val manifest=info.optJSONObject("manifest")
        val old=info.optJSONObject("existing")
        val withdraw=info.optBoolean("withdrawn")
        val action=when { info.optBoolean("personal")->"卸载";withdraw->"移除";info.optString("origin")=="builtin"->"恢复内置版本";else->"安装" }
        AlertDialog(onDismissRequest={if(!busy)cancel()},title={Text(manifest?.optString("name") ?: old?.optString("key").orEmpty())},
            text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                val key = manifest?.optString("key").orEmpty().ifBlank { old?.optString("key").orEmpty() }
                if (key.isNotEmpty()) ReviewField(key)
                ReviewField(listOfNotNull(old?.optString("version"),manifest?.optString("version")).joinToString(" → "))
                if(withdraw) Text(prefs.tr("这个站点的设置、登录信息与 Cookie 都会被删除。书架中的收藏与下载不受影响。"))
                else {
                    ReviewField(info.optString("url").ifBlank {prefs.tr("文件")})
                    ReviewField("SHA-256 "+info.optString("sha256"))
                    val domains=manifest?.optJSONArray("domains")?:JSONArray()
                    if(domains.length()>0) ReviewField(prefs.tr("所属站点")+"\n"+List(domains.length()){domains.getString(it)}.joinToString(", "))
                    Text(prefs.tr("站点脚本会以你的身份访问上述站点。只安装你信任的来源。"))
                }
                if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                message?.let{Text(prefs.tr(it))}
            }},dismissButton={TextButton(enabled=!busy,onClick=cancel){Text(prefs.tr("取消"))}},
            confirmButton={Button(enabled=!busy,onClick=confirm){Text(prefs.tr(action))}})
}


@Composable
private fun ReviewField(value: String) {
    androidx.compose.foundation.text.selection.SelectionContainer { Text(value) }
}

@Composable
internal fun PluginMaintenance(source:String,prefs:ReaderPreferences,leave:()->Unit,updated:()->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var record by remember(source){mutableStateOf<JSONObject?>(null)}
    var file by remember(source){mutableStateOf<String?>(null)}
    var attempt by remember(source){mutableIntStateOf(0)}
    var active by remember(source){mutableStateOf(false)}
    var error by remember(source){mutableStateOf<String?>(null)}
    var offer by remember(source){mutableStateOf<PluginOffer?>(null)}
    DisposableEffect(offer){val previous=offer;onDispose{previous?.close()}}
    LaunchedEffect(source,attempt) {
        error=null
        try {
            record=JSONObject(sourceCall(context,prefs.proxy){s,r->s.pluginRegistry(r)}).getJSONArray("sources").objects().find {it.optString("key")==source}
            file=withContext(Dispatchers.IO){
                val text=context.assets.open("sources/index.json").bufferedReader().use {it.readText()}
                JSONObject(text).getJSONArray("sources").objects().find {it.getString("key")==source}?.getString("file")
            }
        } catch(e:CancellationException){throw e}
        catch(_:Exception){error="站点加载失败，请重试"}
    }
    val row=record
    val managed=row?.optString("origin","builtin") in setOf("builtin","official")
    fun select(action:String) {
        if(active || row==null) return
        active=true;error=null
        scope.launch {
            try {
                val version=context.packageManager.getPackageInfo(context.packageName,0).versionName.orEmpty()
                val bytes=if(action=="restore") withContext(Dispatchers.IO){
                    val name=requireNotNull(file)
                    require(name==name.substringAfterLast('/') && name==name.substringAfterLast('\\') && name.endsWith(".js"))
                    context.assets.open("sources/"+name).use {it.readBytes()}
                } else null
                offer=sourceCall(context,prefs.proxy){s,r->s.previewInstalledPlugin(row.toString(),action,bytes,version,r)}
            } catch(e:CancellationException){throw e}
            catch(_:Exception){error="站点加载失败，请重试"}
            finally{active=false}
        }
    }
    if(row!=null) {
        if(managed && file!=null) TextButton(enabled=!active,onClick={select("restore")}){Text(prefs.tr("恢复内置版本"))}
        if(!managed) {
            if(row.optString("url").isNotBlank()) TextButton(enabled=!active,onClick={select("update")}){Text(prefs.tr("从原地址更新"))}
            TextButton(enabled=!active,onClick={select("uninstall")}){Text(prefs.tr("卸载"))}
        }
    }
    if(offer==null) error?.let{Failure(it,prefs::tr){attempt++}}
    offer?.let { chosen->
        PluginReview(prefs,chosen,active,error,{offer=null}) {
            active=true
            scope.launch {
                try {
                    val removing=JSONObject(chosen.description()).optBoolean("personal")
                    sourceCall(context,prefs.proxy){s,r->s.confirmPlugin(chosen,AndroidRecoveryBrowser,r)}
                    prefs.displayOrder.clear();offer=null
                    if(removing) leave() else {attempt++;updated()}
                } catch(e:CancellationException){throw e}
                catch(_:Exception){error="站点加载失败，请重试"}
                finally{active=false}
            }
        }
    }
}
