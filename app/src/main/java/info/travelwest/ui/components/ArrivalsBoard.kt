package info.travelwest.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import info.travelwest.AppConstants
import info.travelwest.data.model.ArrivalInfo
import info.travelwest.data.model.StopArrivals
import info.travelwest.ui.theme.rememberAppColorTheme
import info.travelwest.ui.util.LineColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val timeFormat = DateTimeFormatter.ofPattern(AppConstants.TIME_FORMAT).withZone(ZoneId.systemDefault())

/** Data displayed by the board, grouped so the composable takes a small API. */
data class ArrivalsBoardState(
    val board: StopArrivals?,
    val isLoading: Boolean,
    val error: String?,
    val timetableLabel: String? = null,
)

/** Callbacks for rows and the timetable date label. */
data class ArrivalsBoardActions(
    val onArrivalClick: (ArrivalInfo) -> Unit = {},
    val onTimetableLabelClick: () -> Unit = {},
)

/** Rows are ordered by actual arrival time; line notices stay in-app. */
@Composable
fun ArrivalsBoard(
    state: ArrivalsBoardState,
    actions: ArrivalsBoardActions = ArrivalsBoardActions(),
    modifier: Modifier = Modifier,
) {
    val board = state.board
    val isLoading = state.isLoading
    val error = state.error
    val timetableLabel = state.timetableLabel
    val onArrivalClick = actions.onArrivalClick
    val onTimetableLabelClick = actions.onTimetableLabelClick
    Box(modifier = modifier.fillMaxWidth()) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding =
                androidx.compose.foundation.layout.PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 2.dp,
                    bottom = 8.dp,
                ),
        ) {
            // Only emit this item when there is something to show. An empty leading item
            // still consumes an 8dp arrangement gap above the first card.
            if (isLoading || error != null) {
                item {
                    if (isLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                    error?.let {
                        Text(text = it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                        Spacer(Modifier.height(4.dp))
                    }
                }
            }

            board?.notice?.let { notice ->
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF3CD)),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Row(Modifier.padding(12.dp)) {
                            Icon(Icons.Default.Info, contentDescription = null, tint = Color(0xFF8A6D00))
                            Spacer(Modifier.width(8.dp))
                            NoticeText(notice)
                        }
                    }
                }
            }

            if (board != null && board.arrivals.isEmpty()) {
                item {
                    Text(
                        text = "No upcoming arrivals reported for this stop.",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                }
            }

            board?.arrivals?.let { arrivals ->
                val firstTimetableIndex = arrivals.indexOfFirst { it.isTimetabled }
                itemsIndexed(arrivals) { index, arrival ->
                    if (timetableLabel != null && index == firstTimetableIndex) {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { onTimetableLabelClick() }
                                    .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Timetable: $timetableLabel",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                painter =
                                    androidx.compose.ui.res.painterResource(
                                        info.travelwest.R.drawable.ic_calendar_grid,
                                    ),
                                contentDescription = "Choose date",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    ArrivalRow(arrival, onArrivalClick)
                }
            }
        }
    }
}

private val noticeUrlRegex =
    Regex(
        """(?i)(?:https?://)?(?:[a-z0-9-]+\.)+[a-z]{2,}(?:/[^\s]*)?""",
    )

/** Only allow http(s) links from feed-supplied notice text. */
private fun safeNoticeUrl(raw: String): String? {
    val withScheme = if (raw.contains("://")) raw else "https://$raw"
    val uri = android.net.Uri.parse(withScheme)
    val scheme = uri.scheme?.lowercase()
    return if (scheme == "http" || scheme == "https") {
        uri.toString().takeUnless { uri.host.isNullOrBlank() }
    } else {
        null
    }
}

/** Renders a line notice with only URL spans underlined and clickable. */
@Composable
private fun NoticeText(notice: String) {
    val annotated =
        buildAnnotatedString {
            var cursor = 0
            noticeUrlRegex.findAll(notice).forEach { match ->
                append(notice.substring(cursor, match.range.first))
                val url = match.value.trimEnd('.', ',', ';', '!', '?', ')')
                val spanEnd = match.range.first + url.length
                val href =
                    safeNoticeUrl(url) ?: run {
                        cursor = spanEnd
                        return@forEach
                    }
                withLink(LinkAnnotation.Url(href)) {
                    pushStyle(
                        SpanStyle(
                            color = Color(0xFF0B57D0),
                            textDecoration = TextDecoration.Underline,
                        ),
                    )
                    append(url)
                    pop()
                }
                cursor = spanEnd
            }
            append(notice.substring(cursor))
        }
    Text(text = annotated, color = Color(0xFF5D4700), fontSize = 13.sp)
}

@Composable
private fun ArrivalRow(
    arrival: ArrivalInfo,
    onClick: (ArrivalInfo) -> Unit,
) {
    val theme by rememberAppColorTheme()
    val rowColor =
        when {
            arrival.isCancelled -> Color(0xFF757575)
            arrival.isLate -> Color(0xFFD32F2F)
            else -> MaterialTheme.colorScheme.onSurface
        }
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable { onClick(arrival) },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier =
                    Modifier
                        .background(
                            color =
                                if (arrival.isCancelled) {
                                    Color(
                                        0xFF9E9E9E,
                                    )
                                } else {
                                    LineColors.compose(arrival.lineName, theme)
                                },
                            shape = RoundedCornerShape(6.dp),
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(
                    arrival.lineName.ifBlank { "?" },
                    color = if (arrival.isCancelled) Color.White else LineColors.textColor(arrival.lineName, theme),
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = arrival.displayHeadsign,
                    color = rowColor,
                    fontWeight = if (arrival.isLate || arrival.isCancelled) FontWeight.Bold else FontWeight.Medium,
                    fontSize = 14.sp,
                    maxLines = 1,
                    textDecoration =
                        if (arrival.isCancelled) {
                            androidx.compose.ui.text.style.TextDecoration.LineThrough
                        } else {
                            null
                        },
                )
                val scheduled = arrival.scheduledEpochMs?.let { timeFormat.format(Instant.ofEpochMilli(it)) }
                val status =
                    when {
                        arrival.isLate && scheduled != null -> "Was $scheduled · running late"
                        scheduled != null -> "Scheduled $scheduled"
                        else -> "No schedule available"
                    }
                Text(
                    status,
                    color = rowColor.copy(alpha = 0.8f),
                    fontWeight = if (arrival.isLate) FontWeight.Bold else FontWeight.Normal,
                    fontSize = 11.sp,
                )
                arrival.operator?.takeIf { it.isNotBlank() }?.let { operator ->
                    Text(
                        text = operator,
                        color = rowColor.copy(alpha = 0.6f),
                        fontSize = 10.sp,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = arrival.countdownText,
                color = rowColor,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
            )
        }
    }
}
