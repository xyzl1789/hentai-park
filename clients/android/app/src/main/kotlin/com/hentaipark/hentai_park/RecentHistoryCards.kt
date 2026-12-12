package com.hentaipark.hentai_park

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import uniffi.park_ffi.HistoryPosition
import uniffi.park_ffi.LibraryWork
import uniffi.park_ffi.ProgressStore

@Composable
internal fun RecentHistoryCards(store:ProgressStore,prefs:ReaderPreferences,rows:List<LibraryWork>,
    positions:Map<Pair<String,String>,HistoryPosition>,sites:Map<String,JSONObject>,translated:Boolean,
    changed:()->Unit,openExisting:(String,String)->Unit,open:(LibraryWork,Boolean)->Unit) {
    var actions by remember { mutableStateOf<LibraryWork?>(null) }
    actions?.let { selected ->
        val work=rows.firstOrNull { it.source==selected.source && it.workId==selected.workId }
        val position=positions[selected.source to selected.workId]
        if(work==null || position==null) LaunchedEffect(selected) { actions=null }
        else WorkActions(store,prefs,work.source,work.workId,work.title,sites,
            changed={actions=null;changed()},dismiss={actions=null},details={actions=null;open(work,false)},
            openExisting={source,id->actions=null;openExisting(source,id)},position=position,initialFavorite=work.favorite)
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val configuration = LocalConfiguration.current
        val phone = configuration.smallestScreenWidthDp < 600
        val fontScale = configuration.fontScale
        val minCardWidth = if (fontScale > 1.3f) 216.dp else 196.dp
        val width = ((maxWidth - 32.dp - 10.dp) / 2f).coerceIn(minCardWidth, 250.dp)
        val colors = MaterialTheme.colorScheme
        val cardColor = if (colors.surface.luminance() < colors.onSurface.luminance()) {
            colors.surfaceContainer
        } else {
            colors.surfaceContainerLowest
        }
        val titleStyle = MaterialTheme.typography.titleSmall.copy(
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.SemiBold,
        )
        val bodyStyle = MaterialTheme.typography.bodySmall
        val subtitleStyle = if (phone && fontScale <= 1f) {
            bodyStyle.copy(letterSpacing = (bodyStyle.letterSpacing.value + .15f).sp)
        } else {
            bodyStyle
        }
        fun isLandscape(row: LibraryWork): Boolean =
            row.media in setOf("video", "article") || row.contentDomain in setOf("video", "article", "live")
        fun subtitle(row: LibraryWork): String {
            val site = when (row.source) {
                "local" -> prefs.tr("本地导入")
                "tavern-session" -> prefs.tr("酒馆")
                else -> sites[row.source]?.optString("name")?.takeIf(String::isNotBlank) ?: row.source
            }
            val action = when {
                row.source == "tavern-session" -> "继续对话"
                row.media in setOf("video", "voice") -> "继续播放"
                else -> "继续阅读"
            }
            return "$site · ${prefs.tr(action)}"
        }
        val height = if (phone) {
            val measure = rememberTextMeasurer()
            with(LocalDensity.current) {
                rows.fold(72.dp) { tallest, row ->
                    val coverW = if (isLandscape(row)) 68.dp else 44.dp
                    val coverH = if (isLandscape(row)) 44.dp else 62.dp
                    val textMaxPx = (width - coverW - 26.dp).coerceAtLeast(64.dp).roundToPx()
                    val bounds = Constraints(maxWidth = textMaxPx)
                    val title = measure.measure(
                        row.title,
                        style = titleStyle,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        constraints = bounds,
                    )
                    val meta = measure.measure(
                        subtitle(row),
                        style = subtitleStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        constraints = bounds,
                    )
                    val progress = positions.getValue(row.source to row.workId).pageCount > 0
                    val textHeight = (title.size.height + meta.size.height).toDp() +
                        22.dp + if (progress) 9.dp else 0.dp
                    maxOf(tallest, coverH + 16.dp, textHeight)
                }
            }
        } else {
            76.dp
        }
        val cardShape = RoundedCornerShape(14.dp)
        val thumbShape = RoundedCornerShape(8.dp)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(if (phone) 10.dp else 8.dp),
        ) {
            items(rows, key = { it.source + ":" + it.workId }) { row ->
                val p = positions.getValue(row.source to row.workId)
                val landscape = isLandscape(row)
                val coverW = if (landscape) 68.dp else 44.dp
                val coverH = if (landscape) 44.dp else 62.dp
                Surface(
                    modifier = Modifier.width(width),
                    shape = cardShape,
                    color = cardColor,
                    border = BorderStroke(0.8.dp, colors.outlineVariant),
                ) {
                    val gestures = Modifier.fillMaxWidth().combinedClickable(
                        onLongClick = { actions = row },
                        onClick = { open(row, p.pageCount > 0 || p.position != null) },
                    )
                    Row(
                        modifier = gestures.heightIn(min = height).padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = coverW, height = coverH)
                                .clip(thumbShape)
                                .background(colors.surfaceContainerHigh)
                                .border(coverBorderStroke(colors), thumbShape),
                        ) {
                            LibraryCover(
                                store = store,
                                row = row,
                                prefs = prefs,
                                modifier = Modifier.fillMaxSize(),
                                subduedPlaceholder = phone,
                            )
                        }
                        Column(Modifier.weight(1f).padding(start = 10.dp)) {
                            RemoteText(
                                row.title,
                                translated && row.source !in setOf("local", "tavern-session"),
                                prefs,
                                titleStyle,
                                maxLines = 2,
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                subtitle(row),
                                style = subtitleStyle,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (p.pageCount > 0) {
                                LinearProgressIndicator(
                                    progress = { ((row.historyPage + 1).toFloat() / p.pageCount).coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 6.dp)
                                        .height(3.dp)
                                        .clip(CircleShape),
                                    trackColor = colors.surfaceContainerHighest,
                                    drawStopIndicator = {},
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
