package com.Hrshd1eux.filemanager.feature.viewer.unified.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.Hrshd1eux.filemanager.core.storage.util.FileFormatter
import com.Hrshd1eux.filemanager.feature.viewer.unified.model.TextSearchMatch
import java.io.File
import kotlin.math.abs

/**
 * Text and code preview content with line numbers, monospace toggle, search highlighting,
 * auto-scrolling to active search matches, and truncation guard.
 */
@Composable
fun TextPreviewContent(
    file: File,
    lines: List<String>,
    isTruncated: Boolean,
    totalLines: Int,
    totalBytes: Long,
    showLineNumbers: Boolean,
    wordWrap: Boolean,
    isMonospace: Boolean,
    modifier: Modifier = Modifier,
    searchMatches: List<TextSearchMatch> = emptyList(),
    activeMatchIndex: Int = -1
) {
    val hScrollState = rememberScrollState()
    val listState = rememberLazyListState()
    val fontFamily = if (isMonospace) FontFamily.Monospace else FontFamily.Default

    val activeMatch = searchMatches.getOrNull(activeMatchIndex)
    val matchesByLine = remember(searchMatches) {
        searchMatches.withIndex().groupBy { it.value.lineIndex }
    }

    LaunchedEffect(activeMatchIndex, searchMatches, file.absolutePath) {
        val targetLine = activeMatch?.lineIndex ?: return@LaunchedEffect
        if (targetLine in lines.indices) {
            val distance = abs(listState.firstVisibleItemIndex - targetLine)
            if (distance > 80) {
                listState.scrollToItem(targetLine)
            } else {
                listState.animateScrollToItem(targetLine)
            }
        }
    }

    val matchBgColor = Color(0x66FBBF24)
    val activeMatchBgColor = Color(0xFFF59E0B)
    val activeMatchTextColor = Color(0xFF111827)
    val activeLineTint = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        if (isTruncated) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Showing first ${lines.size} of $totalLines lines (${FileFormatter.formatFileSize(totalBytes)}). Large file truncated for preview performance.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
            }
        }

        val contentModifier = if (!wordWrap) {
            Modifier
                .fillMaxSize()
                .horizontalScroll(hScrollState)
        } else {
            Modifier.fillMaxSize()
        }

        Box(modifier = contentModifier) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                itemsIndexed(lines, key = { index, _ -> index }) { index, lineText ->
                    val lineMatches = matchesByLine[index]
                    val isActiveLine = activeMatch?.lineIndex == index

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (isActiveLine) activeLineTint else Color.Transparent)
                    ) {
                        if (showLineNumbers) {
                            Text(
                                text = "${index + 1}",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    lineHeight = 18.sp
                                ),
                                color = if (isActiveLine) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                },
                                fontWeight = if (isActiveLine) FontWeight.Bold else null,
                                textAlign = TextAlign.End,
                                modifier = Modifier
                                    .width(42.dp)
                                    .padding(end = 10.dp)
                            )
                        }

                        if (lineMatches.isNullOrEmpty()) {
                            Text(
                                text = if (lineText.isEmpty()) " " else lineText,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = fontFamily,
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp
                                ),
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        } else {
                            val annotated = remember(lineText, lineMatches, activeMatchIndex, activeMatchBgColor, matchBgColor, activeMatchTextColor) {
                                buildAnnotatedString {
                                    append(lineText)
                                    for (indexedMatch in lineMatches) {
                                        val m = indexedMatch.value
                                        val start = m.start.coerceIn(0, lineText.length)
                                        val end = m.endExclusive.coerceIn(start, lineText.length)
                                        if (start < end) {
                                            val isActive = indexedMatch.index == activeMatchIndex
                                            addStyle(
                                                style = SpanStyle(
                                                    background = if (isActive) activeMatchBgColor else matchBgColor,
                                                    color = if (isActive) activeMatchTextColor else Color.Unspecified,
                                                    fontWeight = if (isActive) FontWeight.SemiBold else null
                                                ),
                                                start = start,
                                                end = end
                                            )
                                        }
                                    }
                                }
                            }
                            Text(
                                text = annotated,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = fontFamily,
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp
                                ),
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                }
            }
        }
    }
}
