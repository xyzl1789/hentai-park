package com.hentaipark.hentai_park

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import uniffi.park_ffi.SourceImages

internal object ParkGap {
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
    val page = 16.dp
}

internal object ParkRadii {
    val tiny = 6.dp
    val small = 10.dp
    val medium = 16.dp
    val large = 24.dp
}

internal val parkShapes = Shapes(
    extraSmall = RoundedCornerShape(ParkRadii.tiny),
    small = RoundedCornerShape(ParkRadii.small),
    medium = RoundedCornerShape(ParkRadii.medium),
    large = RoundedCornerShape(ParkRadii.medium),
    extraLarge = RoundedCornerShape(ParkRadii.large),
)

internal object ParkScrims {
    val strong = Color(0xB3000000)
    val medium = Color(0x80000000)
    val soft = Color(0x4D000000)
    val faint = Color(0x26000000)
    val onScrim = Color(0xFFFFFFFF)
    val control = Color(0x33FFFFFF)
}

internal fun coverBorderStroke(colors: ColorScheme) =
    BorderStroke(0.5.dp, colors.onSurface.copy(alpha = 0.08f))

internal fun itemCoverAspect(row: JSONObject, kind: String, category: String): Float {
    val declared = row.optDouble("coverAspect")
    if (declared.isFinite() && declared > 0.0) return declared.toFloat().coerceIn(0.45f, 2.4f)
    return if (category == "live" || kind in setOf("video", "article")) 16f / 9f else 0.7f
}

internal fun shelfGridAspect(rows: List<JSONObject>, kind: String, category: String): Float {
    if (kind == "novel") return 0.7f
    val aspects = rows.mapNotNull { row ->
        row.optDouble("coverAspect").takeIf { it.isFinite() && it > 0.0 }?.toFloat()
    }.sorted()
    if (aspects.isEmpty()) {
        return if (category == "live" || kind in setOf("video", "article")) 16f / 9f else 0.7f
    }
    return aspects[aspects.size / 2].coerceIn(0.5f, 1.9f)
}

internal fun adaptiveGridColumns(
    screenWidthDp: Int,
    fontScale: Float,
    fixedColumns: Int,
    landscape: Boolean,
): Int {
    if (fixedColumns in 2..4) return fixedColumns
    val effective = screenWidthDp / fontScale.coerceIn(1f, 1.5f)
    return if (landscape) {
        when {
            effective >= 1200f -> 5
            effective >= 900f -> 4
            effective >= 600f -> 3
            else -> 2
        }
    } else {
        when {
            effective >= 1200f -> 7
            effective >= 900f -> 5
            effective >= 600f -> 4
            effective >= 360f -> 3
            else -> 2
        }
    }
}

internal fun workMetadataSummary(row: JSONObject, prefs: ReaderPreferences): String = buildList {
    row.optString("language").takeIf(String::isNotBlank)?.let(::add)
    row.optString("category").takeIf(String::isNotBlank)?.let(::add)
    val pages = row.optInt("pages")
    if (pages > 0) add(prefs.tr("{value0} 页", mapOf("value0" to pages.toString())))
    val rating = row.optDouble("rating")
    if (rating.isFinite() && rating > 0.0) {
        add(prefs.tr("评分 {rating}", mapOf("rating" to "%.1f".format(java.util.Locale.ROOT, rating))))
    }
}.joinToString(" · ")

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ParkCapsuleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    leadingIcon: Int? = null,
    isTab: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val shape = CircleShape
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .semantics {
                if (isTab) role = Role.Tab else role = Role.Button
                this.selected = selected
            },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = shape,
            color = if (selected) colors.secondaryContainer else colors.surfaceContainerLow,
            contentColor = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
            border = BorderStroke(
                width = if (selected) 1.dp else 0.8.dp,
                color = if (selected) colors.primary else colors.outlineVariant,
            ),
        ) {
            Row(
                modifier = Modifier
                    .heightIn(min = 36.dp)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (leadingIcon != null) {
                    Icon(painterResource(leadingIcon), null, Modifier.size(16.dp))
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun ParkMenuChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .combinedClickable(onClick = onClick)
            .semantics { role = Role.Button; selected = active },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = if (active) colors.secondaryContainer else colors.surfaceContainerHigh,
            contentColor = if (active) colors.onSecondaryContainer else colors.onSurface,
        ) {
            Row(
                modifier = Modifier
                    .heightIn(min = 36.dp)
                    .padding(start = 14.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Icon(painterResource(R.drawable.dropdown_arrow), null, Modifier.size(20.dp))
            }
        }
    }
}

@Composable
internal fun CoverTagPill(
    text: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(ParkRadii.tiny),
        color = ParkScrims.strong,
        contentColor = ParkScrims.onScrim,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
internal fun WorkCoverBox(
    images: SourceImages?,
    url: String,
    title: String,
    kind: String,
    prefs: ReaderPreferences,
    aspect: Float,
    sourceBlurred: Boolean,
    live: Boolean,
    duration: String = "",
    badge: String = "",
    overlayTitle: Boolean = false,
    translated: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(ParkRadii.small)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(aspect.coerceIn(0.45f, 2.4f))
            .clip(shape)
            .background(colors.surfaceContainerHigh)
            .border(coverBorderStroke(colors), shape),
    ) {
        if (url.startsWith("https://")) {
            OnlinePicture(
                images = images,
                url = url,
                title = title,
                prefs = prefs,
                cover = true,
                sourceBlurred = sourceBlurred,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            CoverPlaceholder(kind, if (live) title else null, Modifier.fillMaxSize(), subdued = true)
        }
        if (!live && badge.isNotEmpty()) {
            CoverTagPill(
                text = badge,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp),
            )
        }
        if (!live && overlayTitle) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Transparent,
                            0.4f to Color(0x66000000),
                            1.0f to Color(0xD9000000),
                        )
                    )
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.weight(1f)) {
                        RemoteText(
                            original = title,
                            active = translated,
                            prefs = prefs,
                            style = MaterialTheme.typography.labelMedium.copy(
                                color = ParkScrims.onScrim,
                                fontWeight = FontWeight.Medium,
                            ),
                            maxLines = 1,
                        )
                    }
                    if (duration.isNotEmpty()) {
                        Text(
                            text = duration,
                            style = MaterialTheme.typography.labelSmall,
                            color = ParkScrims.onScrim.copy(alpha = 0.9f),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        } else if (!live && duration.isNotEmpty()) {
            CoverTagPill(
                text = duration,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp),
            )
        }
    }
}

@Composable
internal fun ShelfSkeletonRow(
    aspect: Float,
    cardWidth: Dp,
    count: Int = 3,
    showTextLines: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(ParkRadii.small)
    LazyRow(
        userScrollEnabled = false,
        contentPadding = PaddingValues(horizontal = ParkGap.page),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(count) {
            Column(Modifier.width(cardWidth)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(aspect.coerceIn(0.45f, 2.4f))
                        .clip(shape)
                        .background(colors.surfaceContainerHigh)
                )
                if (showTextLines) {
                    Spacer(Modifier.height(6.dp))
                    Box(
                        Modifier
                            .fillMaxWidth(0.88f)
                            .height(11.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(colors.surfaceContainerHigh)
                    )
                    Spacer(Modifier.height(4.dp))
                    Box(
                        Modifier
                            .fillMaxWidth(0.55f)
                            .height(10.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(colors.surfaceContainerHigh)
                    )
                }
            }
        }
    }
}

@Composable
internal fun ParkSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    titleStyle: TextStyle = MaterialTheme.typography.titleMedium.copy(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.SemiBold,
    ),
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = ParkGap.page, end = ParkGap.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = titleStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) {
            Spacer(Modifier.width(ParkGap.s))
            trailing()
        }
    }
}
