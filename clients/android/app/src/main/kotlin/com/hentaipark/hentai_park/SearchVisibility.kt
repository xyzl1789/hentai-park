package com.hentaipark.hentai_park

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import org.json.JSONObject

internal fun JSONObject.onlyPreviews(): Boolean {
    if (opt("previewOnly") == true) return true
    val media = optJSONArray("media").objects()
    return media.isNotEmpty() && media.all { it.opt("previewOnly") == true }
}

@Composable
internal fun SearchVisibilityOptions(
    prefs: ReaderPreferences, showBlocked: Boolean, hidePreviews: Boolean,
    blocked: (Boolean) -> Unit, previews: ((Boolean) -> Unit)? = null
) {
    var open by remember { mutableStateOf(false) }
    Box {
        ParkMenuChip(
            label = prefs.tr("内容过滤"),
            active = showBlocked || hidePreviews,
            onClick = { open = true },
        )
        DropdownMenu(expanded=open,onDismissRequest={ open=false }) {
            DropdownMenuItem(text={ Text(prefs.tr(if (showBlocked) "隐藏被过滤内容" else "显示被过滤内容")) },
                onClick={ blocked(!showBlocked);open=false })
            if (previews != null) DropdownMenuItem(text={ Text(prefs.tr(if (hidePreviews) "显示预览内容" else "隐藏预览内容")) },
                onClick={ previews(!hidePreviews);open=false })
        }
    }
}

@Composable
internal fun SearchDomainChoice(prefs: ReaderPreferences, domain: String, change: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        ParkMenuChip(
            label = prefs.tr(domainNames[domain] ?: "全部分类"),
            active = domain.isNotEmpty(),
            onClick = { open = true },
        )
        DropdownMenu(expanded=open,onDismissRequest={ open=false }) {
            for (key in listOf("") + prefs.domainOrder) {
                DropdownMenuItem(text={ Text(prefs.tr(domainNames[key] ?: "全部分类")) },onClick={ change(key);open=false })
            }
        }
    }
}
