package com.nuvio.app.features.house

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal object HouseColors {
    val jade = Color(0xFF19D3A2)
    val yellow = Color(0xFFFFC93C)
    val ink = Color(0xFF04130F)
    val background = Color(0xFF061A15)
    val elevated = Color(0xFF0B2A22)
    val card = Color(0xFF0E3329)
    val selected = Color(0xFF14523F)
    val text = Color(0xFFF4FFFB)
    val muted = Color(0xFF9DBDB2)
}

/** The same backdrop as on the TV: a jade light coming from the top corner. */
internal fun Modifier.houseBackground(): Modifier = background(HouseColors.background).background(
    Brush.radialGradient(
        colors = listOf(Color(0xFF0E5A49), Color.Transparent),
        center = Offset(0f, 0f),
        radius = 1400f,
    )
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HouseButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    container: Color = Color.Transparent,
    corner: Dp = 10.dp,
    onLongClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(corner)
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (selected) HouseColors.selected else container)
            .then(if (selected) Modifier.border(1.5.dp, HouseColors.yellow, shape) else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        content = content,
    )
}

@Composable
internal fun HouseMessage(text: String, modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text = text, color = HouseColors.muted, fontSize = 16.sp, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun HouseSectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        color = HouseColors.text,
        fontSize = 19.sp,
        fontWeight = FontWeight.SemiBold,
    )
}

/** "EM CARTAZ" */
@Composable
internal fun NowPlayingLabel(modifier: Modifier = Modifier) {
    Text(
        text = "EM CARTAZ",
        modifier = modifier
            .padding(6.dp)
            .background(HouseColors.yellow, RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 1.dp),
        color = HouseColors.ink,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
    )
}

/** Rating in yellow, only when there is one. */
@Composable
internal fun RatingLabel(rating: String?, modifier: Modifier = Modifier) {
    if ((rating?.toFloatOrNull() ?: 0f) <= 0f) return
    Text(
        text = "★ $rating",
        modifier = modifier
            .padding(6.dp)
            .background(Color(0xCC04130F), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 1.dp),
        color = HouseColors.yellow,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
    )
}
