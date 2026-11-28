package uk.consto.buswhen.widget

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import uk.consto.buswhen.BrandColors
import uk.consto.buswhen.ui.util.abbreviatePlaceName

@Composable
internal fun PreviewCard(state: WidgetPreviewState) {
    val stop = state.stop
    val board = state.board
    val colorMode = state.colorMode
    val opacity = state.opacity
    val canGoPrev = state.canGoPrev
    val canGoNext = state.canGoNext
    val dark =
        when (colorMode) {
            "dark" -> true
            "light" -> false
            else -> androidx.compose.foundation.isSystemInDarkTheme()
        }
    val alpha =
        when (opacity) {
            0 -> 0
            100 -> 254
            else -> ((opacity.coerceIn(0, 100) / 100f) * 254).toInt().coerceIn(1, 254)
        }
    val rgb = if (dark) BrandColors.PRIMARY_DARK.toInt() else BrandColors.BACKGROUND_LIGHT.toInt()
    val bg = Color((alpha shl 24) or (rgb and 0x00FFFFFF))
    val fg = if (dark) Color.White else Color(BrandColors.PRIMARY_DARK.toInt())
    val sub = if (dark) Color(0xFFC2D8FC) else Color(0xFF3B5B88)
    val timeFormat =
        remember {
            java.time.format.DateTimeFormatter.ofPattern("HH:mm")
                .withZone(uk.consto.buswhen.AppConstants.TIMETABLE_ZONE)
        }

    Column {
        Text(
            "Preview",
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 6.dp, bottom = 8.dp),
        )
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(178.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        androidx.compose.ui.graphics.Brush.linearGradient(
                            listOf(
                                Color(0xFF06102B),
                                Color(BrandColors.PRIMARY_DARK.toInt()),
                                Color(BrandColors.PRIMARY.toInt()),
                            ),
                        ),
                    ),
        ) {
            Column(
                modifier =
                    Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth(0.8f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(bg)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (canGoPrev) "‹" else "",
                        color = fg,
                        fontSize = 22.sp,
                        modifier =
                            Modifier.width(24.dp).padding(top = 0.25.dp)
                                .clickable(enabled = canGoPrev) { state.onPrev() },
                    )
                    Text(
                        text = abbreviatePlaceName(board?.stopName ?: stop?.commonName ?: "BusWhen"),
                        color = fg,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = if (canGoNext) "›" else "",
                        color = fg,
                        fontSize = 22.sp,
                        modifier =
                            Modifier.width(24.dp).padding(top = 0.25.dp)
                                .clickable(enabled = canGoNext) { state.onNext() },
                    )
                }
                Spacer(Modifier.height(4.dp))
                val arrivals = board?.arrivals.orEmpty().take(3)
                if (arrivals.isEmpty()) {
                    Text(
                        "No arrivals reported",
                        color = sub,
                        fontSize = 10.sp,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                } else {
                    arrivals.forEach { arrival ->
                        val color = if (arrival.isLate) Color(WidgetLayoutMath.lateText(dark)) else sub
                        val weight =
                            if (arrival.isLate) {
                                androidx.compose.ui.text.font.FontWeight.Bold
                            } else {
                                androidx.compose.ui.text.font.FontWeight.Normal
                            }
                        val time =
                            if (arrival.isCancelled) {
                                "Cancelled"
                            } else {
                                arrival.countdownTargetEpochMs?.let {
                                    timeFormat.format(java.time.Instant.ofEpochMilli(it))
                                } ?: "—"
                            }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = arrival.lineName.ifBlank { "?" },
                                color = color,
                                fontWeight = weight,
                                fontSize = 10.sp,
                                maxLines = 1,
                                modifier = Modifier.width(24.dp),
                            )
                            Text(
                                text =
                                    abbreviatePlaceName(
                                        arrival.headsign.ifBlank {
                                            if (arrival.isTimetabled) "Timetabled" else ""
                                        },
                                    ),
                                color = color,
                                fontWeight = weight,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = time,
                                color = color,
                                fontWeight = weight,
                                fontSize = 10.sp,
                                maxLines = 1,
                                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text =
                            board?.fetchedAt?.let { "Updated ${timeFormat.format(java.time.Instant.ofEpochMilli(it))}" }
                                ?: "No data yet",
                        color = sub,
                        fontSize = 9.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "↻",
                        color = fg,
                        fontSize = 16.sp,
                        modifier = Modifier.clickable { state.onRefresh() },
                    )
                }
            }
        }
    }
}
