package com.nuvio.app.features.house

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.library.LibraryDownloadsButton

/** Downloads and history, one next to the other, over the top corner of Home. */
@Composable
internal fun HomeShortcuts(
    onDownloadsClick: () -> Unit,
    onHistoryClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .statusBarsPadding()
            .padding(top = 6.dp, end = 12.dp)
            .background(Color(0xB304130F), RoundedCornerShape(24.dp)),
    ) {
        LibraryDownloadsButton(onClick = onDownloadsClick)
        IconButton(onClick = onHistoryClick) {
            Icon(
                imageVector = Icons.Rounded.History,
                contentDescription = "Histórico",
                tint = Color(0xFFFFC93C),
            )
        }
    }
}
