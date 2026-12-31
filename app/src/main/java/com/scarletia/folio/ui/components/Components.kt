package com.scarletia.folio.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.scarletia.folio.ui.theme.LocalFolioColors
import com.scarletia.folio.ui.theme.SerifBook

@Composable
fun Hairline(modifier: Modifier = Modifier) {
    val c = LocalFolioColors.current
    Box(modifier.fillMaxWidth().height(0.5.dp).background(c.hairline))
}

@Composable
fun BookCover(
    url: String?,
    modifier: Modifier = Modifier,
    format: String? = null,
    downloaded: Boolean = false,
) {
    val c = LocalFolioColors.current
    Box(
        modifier
            .aspectRatio(0.70f)
            .shadow(10.dp, RoundedCornerShape(8.dp), ambientColor = Color.Black.copy(0.18f), spotColor = Color.Black.copy(0.22f))
            .clip(RoundedCornerShape(8.dp))
            .background(c.chip),
    ) {
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .width(7.dp)
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        listOf(Color.White.copy(0.28f), Color.Transparent),
                    ),
                ),
        )
        Row(
            Modifier
                .align(Alignment.TopStart)
                .padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (!format.isNullOrBlank()) Badge(format)
            if (downloaded) Badge("已下载")
        }
    }
}

@Composable
fun Badge(text: String) {
    Box(
        Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color.Black.copy(0.55f))
            .padding(horizontal = 5.dp, vertical = 2.dp),
    ) {
        Text(text, color = Color.White, fontSize = 9.sp, maxLines = 1, softWrap = false)
    }
}

@Composable
fun CapsuleButton(
    text: String,
    filled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = LocalFolioColors.current
    Box(
        modifier
            .clip(RoundedCornerShape(22.dp))
            .background(if (filled) c.ink else c.chip)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (filled) c.background else c.ink,
            fontWeight = FontWeight.SemiBold,
            fontSize = 15.sp,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
fun FilterChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val c = LocalFolioColors.current
    Box(
        Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) c.ink else c.chip)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text,
            color = if (selected) c.background else c.ink,
            fontSize = 13.sp,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
fun SegmentedTwo(
    left: String,
    right: String,
    leftSelected: Boolean,
    onLeft: () -> Unit,
    onRight: () -> Unit,
) {
    val c = LocalFolioColors.current
    Row(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(c.chip)
            .padding(3.dp),
    ) {
        SegItem(left, leftSelected, Modifier.weight(1f), onLeft)
        SegItem(right, !leftSelected, Modifier.weight(1f), onRight)
    }
}

@Composable
private fun SegItem(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = LocalFolioColors.current
    Box(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) c.card else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = c.ink, fontSize = 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, softWrap = false)
    }
}

@Composable
fun EmptyState(title: String, subtitle: String, action: String, onAction: () -> Unit) {
    val c = LocalFolioColors.current
    Column(
        Modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = SerifBook, color = c.ink)
        Spacer(Modifier.height(8.dp))
        Text(subtitle, color = c.secondary, fontSize = 14.sp)
        Spacer(Modifier.height(16.dp))
        CapsuleButton(action, onClick = onAction)
    }
}

@Composable
fun BookGridCard(
    title: String,
    subtitle: String?,
    coverUrl: String?,
    format: String? = null,
    downloaded: Boolean = false,
    onClick: () -> Unit,
) {
    val c = LocalFolioColors.current
    Column(Modifier.clickable(onClick = onClick)) {
        BookCover(coverUrl, Modifier.fillMaxWidth(), format, downloaded)
        Spacer(Modifier.height(8.dp))
        Text(
            title,
            style = SerifBook.copy(fontSize = 15.sp),
            color = c.ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (!subtitle.isNullOrBlank()) {
            Text(subtitle, color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontFamily = FontFamily.SansSerif)
        }
    }
}
