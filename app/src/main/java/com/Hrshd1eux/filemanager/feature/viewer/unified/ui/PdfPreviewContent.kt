package com.Hrshd1eux.filemanager.feature.viewer.unified.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.Hrshd1eux.filemanager.feature.viewer.unified.loader.PdfPageMetrics
import com.Hrshd1eux.filemanager.feature.viewer.unified.loader.PdfPageTextLayer
import com.Hrshd1eux.filemanager.feature.viewer.unified.loader.PdfSearchMatch
import com.Hrshd1eux.filemanager.feature.viewer.unified.loader.PdfWordBox
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Google Drive-style PDF reader featuring:
 * - Continuous vertical multi-page scrolling with fixed aspect ratios
 * - Pinch-to-zoom & double-tap zoom with automatic high-DPI vector re-rendering
 * - Long-press & drag interactive on-page word selection + Copy + Select Page + Reader Text sheet
 * - In-PDF search match highlighting & jump-to-page navigation pill
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfPreviewContent(
    file: File,
    pageCount: Int,
    currentPageIndex: Int,
    currentPageBitmap: Bitmap?,
    onPreviousPage: () -> Unit,
    onNextPage: () -> Unit,
    modifier: Modifier = Modifier,
    pageMetrics: List<PdfPageMetrics> = emptyList(),
    renderedPages: Map<Int, Bitmap> = emptyMap(),
    pageTextLayers: Map<Int, PdfPageTextLayer> = emptyMap(),
    searchMatches: List<PdfSearchMatch> = emptyList(),
    activeMatchIndex: Int = -1,
    showReaderTextSheet: Boolean = false,
    onDismissReaderTextSheet: () -> Unit = {},
    onOpenReaderTextSheet: () -> Unit = {},
    onRequestPageRender: (pageIndex: Int, maxDimension: Int) -> Unit = { _, _ -> },
    onRequestPageText: (pageIndex: Int) -> Unit = {},
    onVisiblePageChanged: (Int) -> Unit = {},
    onTapCanvas: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = currentPageIndex.coerceIn(0, max(0, pageCount - 1)))

    var zoomScale by remember(file.absolutePath) { mutableFloatStateOf(1f) }
    var panX by remember(file.absolutePath) { mutableFloatStateOf(0f) }
    var panY by remember(file.absolutePath) { mutableFloatStateOf(0f) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }

    var selectedPageIndex by remember(file.absolutePath) { mutableIntStateOf(-1) }
    var selectionStartWord by remember(file.absolutePath) { mutableIntStateOf(-1) }
    var selectionEndWord by remember(file.absolutePath) { mutableIntStateOf(-1) }
    var showJumpDialog by remember { mutableStateOf(false) }

    val activeVisiblePage by remember(pageCount) {
        derivedStateOf {
            if (pageCount <= 0) 0
            else listState.firstVisibleItemIndex.coerceIn(0, pageCount - 1)
        }
    }

    LaunchedEffect(activeVisiblePage) {
        onVisiblePageChanged(activeVisiblePage)
        onRequestPageText(activeVisiblePage)
    }

    // Scroll to externally requested page (e.g. search match navigation or jump dialog)
    LaunchedEffect(currentPageIndex) {
        if (pageCount > 0 && currentPageIndex in 0 until pageCount && abs(listState.firstVisibleItemIndex - currentPageIndex) > 0) {
            listState.animateScrollToItem(currentPageIndex)
        }
    }

    // Compute desired bitmap resolution tier so zooming in re-renders razor-sharp vector text & curves
    val desiredMaxDimension by remember {
        derivedStateOf {
            when {
                zoomScale >= 2.6f -> 3840
                zoomScale >= 1.6f -> 3072
                else -> 2048
            }
        }
    }

    LaunchedEffect(activeVisiblePage, desiredMaxDimension, pageCount) {
        if (pageCount <= 0) return@LaunchedEffect
        onRequestPageRender(activeVisiblePage, desiredMaxDimension)
        if (activeVisiblePage + 1 < pageCount) {
            onRequestPageRender(activeVisiblePage + 1, min(desiredMaxDimension, 2048))
        }
        if (activeVisiblePage - 1 >= 0) {
            onRequestPageRender(activeVisiblePage - 1, min(desiredMaxDimension, 2048))
        }
    }

    val activeMatch = searchMatches.getOrNull(activeMatchIndex)
    val matchesByPage = remember(searchMatches) {
        searchMatches.withIndex().groupBy { it.value.pageIndex }
    }

    val selectedText by remember(selectedPageIndex, selectionStartWord, selectionEndWord, pageTextLayers) {
        derivedStateOf {
            if (selectedPageIndex < 0 || selectionStartWord < 0 || selectionEndWord < 0) return@derivedStateOf ""
            val layer = pageTextLayers[selectedPageIndex] ?: return@derivedStateOf ""
            val lo = min(selectionStartWord, selectionEndWord).coerceIn(0, layer.words.lastIndex)
            val hi = max(selectionStartWord, selectionEndWord).coerceIn(lo, layer.words.lastIndex)
            if (layer.words.isEmpty()) "" else layer.words.subList(lo, hi + 1).joinToString(" ") { it.text }
        }
    }

    fun copyToClipboard(label: String, text: String) {
        if (text.isBlank()) return
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
    }

    fun clearSelection() {
        selectedPageIndex = -1
        selectionStartWord = -1
        selectionEndWord = -1
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .onSizeChanged { viewportSize = it }
            .pointerInput(file.absolutePath) {
                detectTapGestures(
                    onDoubleTap = {
                        if (zoomScale > 1.15f) {
                            zoomScale = 1f
                            panX = 0f
                            panY = 0f
                        } else {
                            zoomScale = 2.4f
                        }
                    },
                    onTap = {
                        if (selectedPageIndex >= 0) {
                            clearSelection()
                        } else {
                            onTapCanvas()
                        }
                    }
                )
            }
            .pointerInput(file.absolutePath) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pointerCount = event.changes.count { it.pressed }
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()

                        if (pointerCount >= 2 || (zoomScale > 1.03f && abs(zoomChange - 1f) > 0.005f)) {
                            val newScale = (zoomScale * zoomChange).coerceIn(1f, 4f)
                            zoomScale = newScale
                            val maxPanX = (viewportSize.width * (newScale - 1f)) / 2f
                            val maxPanY = (viewportSize.height * (newScale - 1f)) / 2f
                            panX = (panX + panChange.x).coerceIn(-maxPanX, maxPanX)
                            panY = (panY + panChange.y).coerceIn(-maxPanY, maxPanY)
                            event.changes.forEach { it.consume() }
                        } else if (zoomScale > 1.03f && pointerCount == 1) {
                            val maxPanX = (viewportSize.width * (zoomScale - 1f)) / 2f
                            if (maxPanX > 0f && abs(panChange.x) > abs(panChange.y)) {
                                panX = (panX + panChange.x).coerceIn(-maxPanX, maxPanX)
                                event.changes.forEach { it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
    ) {
        if (pageCount <= 0) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "PDF document has no pages.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = zoomScale,
                        scaleY = zoomScale,
                        translationX = panX,
                        translationY = panY
                    )
            ) {
                items(pageCount, key = { it }) { pageIdx ->
                    val metric = pageMetrics.getOrNull(pageIdx)
                    val aspectRatio = if (metric != null && metric.widthPt > 0 && metric.heightPt > 0) {
                        metric.widthPt.toFloat() / metric.heightPt.toFloat()
                    } else {
                        0.707f // A4 fallback ratio until metrics arrive
                    }
                    val pageBitmap = renderedPages[pageIdx]
                        ?: if (pageIdx == currentPageIndex) currentPageBitmap else null
                    val textLayer = pageTextLayers[pageIdx]
                    val pageMatches = matchesByPage[pageIdx].orEmpty()

                    LaunchedEffect(pageIdx, desiredMaxDimension) {
                        onRequestPageRender(pageIdx, desiredMaxDimension)
                        onRequestPageText(pageIdx)
                    }

                    PdfPageCanvasCard(
                        pageIndex = pageIdx,
                        pageCount = pageCount,
                        aspectRatio = aspectRatio,
                        bitmap = pageBitmap,
                        textLayer = textLayer,
                        pageMatches = pageMatches,
                        activeMatchIndex = activeMatchIndex,
                        selectedRange = if (selectedPageIndex == pageIdx && selectionStartWord >= 0 && selectionEndWord >= 0) {
                            min(selectionStartWord, selectionEndWord)..max(selectionStartWord, selectionEndWord)
                        } else {
                            null
                        },
                        onStartWordSelection = { wordIdx ->
                            selectedPageIndex = pageIdx
                            selectionStartWord = wordIdx
                            selectionEndWord = wordIdx
                        },
                        onExtendWordSelection = { wordIdx ->
                            if (selectedPageIndex == pageIdx && selectionStartWord >= 0) {
                                selectionEndWord = wordIdx
                            }
                        }
                    )
                }
            }
        }

        // Top Floating Text Selection Action Toolbar (Drive-style)
        AnimatedVisibility(
            visible = selectedPageIndex >= 0 && selectedText.isNotEmpty(),
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp, start = 16.dp, end = 16.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shadowElevation = 6.dp
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    TextButton(
                        onClick = {
                            copyToClipboard("PDF Selection", selectedText)
                            clearSelection()
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.size(4.dp))
                        Text("Copy", maxLines = 1)
                    }
                    TextButton(
                        onClick = {
                            val layer = pageTextLayers[selectedPageIndex]
                            if (layer != null && layer.words.isNotEmpty()) {
                                selectionStartWord = 0
                                selectionEndWord = layer.words.lastIndex
                            }
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Default.SelectAll, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.size(4.dp))
                        Text("Page", maxLines = 1)
                    }
                    IconButton(
                        onClick = {
                            clearSelection()
                            onOpenReaderTextSheet()
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Default.TextFields, contentDescription = "Open selectable page text")
                    }
                    IconButton(
                        onClick = { clearSelection() },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Clear text selection")
                    }
                }
            }
        }

        // Google Drive-style Floating Page Pill (tap to jump to page)
        if (pageCount > 0) {
            Surface(
                onClick = { showJumpDialog = true },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                shadowElevation = 4.dp,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 16.dp, bottom = 14.dp)
                    .heightIn(min = 48.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = "${activeVisiblePage + 1} / $pageCount",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (zoomScale > 1.05f) {
                        Text(
                            text = "${(zoomScale * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }

    // Go-to-Page Jump Dialog
    if (showJumpDialog && pageCount > 0) {
        var pageInput by remember(activeVisiblePage) { mutableStateOf("${activeVisiblePage + 1}") }
        var sliderPos by remember(activeVisiblePage) { mutableFloatStateOf((activeVisiblePage + 1).toFloat()) }

        AlertDialog(
            onDismissRequest = { showJumpDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .widthIn(max = 460.dp),
            title = {
                Text("Go to Page", fontWeight = FontWeight.Bold)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = pageInput,
                        onValueChange = { raw ->
                            val filtered = raw.filter { it.isDigit() }
                            pageInput = filtered
                            filtered.toIntOrNull()?.let { n ->
                                sliderPos = n.coerceIn(1, pageCount).toFloat()
                            }
                        },
                        label = { Text("Page (1 - $pageCount)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (pageCount > 1) {
                        Slider(
                            value = sliderPos.coerceIn(1f, pageCount.toFloat()),
                            onValueChange = {
                                sliderPos = it
                                pageInput = it.toInt().coerceIn(1, pageCount).toString()
                            },
                            valueRange = 1f..pageCount.toFloat(),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val target = (pageInput.toIntOrNull() ?: (activeVisiblePage + 1)).coerceIn(1, pageCount) - 1
                        showJumpDialog = false
                        scope.launch { listState.scrollToItem(target) }
                        onVisiblePageChanged(target)
                    }
                ) {
                    Text("Jump")
                }
            },
            dismissButton = {
                TextButton(onClick = { showJumpDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Selectable Reader Text Modal Bottom Sheet (full paragraph / accessibility copy mode)
    if (showReaderTextSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val layer = pageTextLayers[activeVisiblePage]
        val extractedText = layer?.fullText.orEmpty()
        ModalBottomSheet(
            onDismissRequest = onDismissReaderTextSheet,
            sheetState = sheetState
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Page ${activeVisiblePage + 1} Selectable Text",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    TextButton(
                        onClick = {
                            if (extractedText.isNotEmpty()) {
                                copyToClipboard("Page ${activeVisiblePage + 1}", extractedText)
                            }
                        },
                        enabled = extractedText.isNotEmpty(),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.size(4.dp))
                        Text("Copy All")
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 140.dp, max = 380.dp)
                        .verticalScroll(rememberScrollState())
                        .background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(10.dp))
                        .padding(14.dp)
                ) {
                    if (extractedText.isBlank()) {
                        Text(
                            text = "No embedded vector text found on this page (scanned/image-based PDF).",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        SelectionContainer {
                            Text(
                                text = extractedText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfPageCanvasCard(
    pageIndex: Int,
    pageCount: Int,
    aspectRatio: Float,
    bitmap: Bitmap?,
    textLayer: PdfPageTextLayer?,
    pageMatches: List<IndexedValue<PdfSearchMatch>>,
    activeMatchIndex: Int,
    selectedRange: IntRange?,
    onStartWordSelection: (Int) -> Unit,
    onExtendWordSelection: (Int) -> Unit
) {
    var pagePixelSize by remember { mutableStateOf(IntSize.Zero) }
    val matchBgColor = Color(0x66FBBF24)
    val activeMatchBgColor = Color(0x99F59E0B)
    val selectionBgColor = Color(0x552196F3)
    val selectionHandleColor = Color(0xFF1976D2)

    Card(
        shape = RoundedCornerShape(6.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(aspectRatio.coerceIn(0.35f, 3.0f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { pagePixelSize = it }
                .pointerInput(pageIndex, textLayer) {
                    val words = textLayer?.words.orEmpty()
                    if (words.isEmpty()) return@pointerInput
                    detectDragGesturesAfterLongPress(
                        onDragStart = { startOffset ->
                            val hit = findNearestWordIndex(words, startOffset, pagePixelSize)
                            if (hit >= 0) {
                                onStartWordSelection(hit)
                            }
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            val hit = findNearestWordIndex(words, change.position, pagePixelSize)
                            if (hit >= 0) {
                                onExtendWordSelection(hit)
                            }
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            if (bitmap != null && !bitmap.isRecycled) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "Page ${pageIndex + 1} of $pageCount",
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                CircularProgressIndicator(
                    modifier = Modifier.size(28.dp),
                    strokeWidth = 2.5.dp
                )
            }

            // Search Match & Text Selection Highlight Vector Overlay
            if (pageMatches.isNotEmpty() || (selectedRange != null && textLayer != null)) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height

                    // 1. Search matches
                    for (indexed in pageMatches) {
                        val isActive = indexed.index == activeMatchIndex
                        val color = if (isActive) activeMatchBgColor else matchBgColor
                        for (box in indexed.value.boxes) {
                            drawRoundRect(
                                color = color,
                                topLeft = Offset(box.left * w, box.top * h),
                                size = Size((box.right - box.left) * w, (box.bottom - box.top) * h),
                                cornerRadius = CornerRadius(3f, 3f)
                            )
                        }
                    }

                    // 2. Selected words + anchor handles
                    if (selectedRange != null && textLayer != null) {
                        val words = textLayer.words
                        val lo = selectedRange.first.coerceIn(0, words.lastIndex)
                        val hi = selectedRange.last.coerceIn(lo, words.lastIndex)
                        if (words.isNotEmpty()) {
                            for (i in lo..hi) {
                                val box = words[i]
                                drawRoundRect(
                                    color = selectionBgColor,
                                    topLeft = Offset(box.left * w, box.top * h),
                                    size = Size((box.right - box.left) * w, (box.bottom - box.top) * h),
                                    cornerRadius = CornerRadius(3f, 3f)
                                )
                            }
                            val firstBox = words[lo]
                            val lastBox = words[hi]
                            drawCircle(
                                color = selectionHandleColor,
                                radius = 7f,
                                center = Offset(firstBox.left * w, firstBox.bottom * h)
                            )
                            drawCircle(
                                color = selectionHandleColor,
                                radius = 7f,
                                center = Offset(lastBox.right * w, lastBox.bottom * h)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun findNearestWordIndex(
    words: List<PdfWordBox>,
    offset: Offset,
    containerSize: IntSize
): Int {
    if (words.isEmpty() || containerSize.width <= 0 || containerSize.height <= 0) return -1
    val nx = (offset.x / containerSize.width.toFloat()).coerceIn(0f, 1f)
    val ny = (offset.y / containerSize.height.toFloat()).coerceIn(0f, 1f)

    // Direct hit check first
    words.forEachIndexed { idx, box ->
        if (nx in (box.left - 0.015f)..(box.right + 0.015f) &&
            ny in (box.top - 0.012f)..(box.bottom + 0.012f)
        ) {
            return idx
        }
    }

    // Nearest centroid fallback for smooth drag across spaces/lines
    var bestIdx = -1
    var bestDist = Float.MAX_VALUE
    words.forEachIndexed { idx, box ->
        val cx = (box.left + box.right) * 0.5f
        val cy = (box.top + box.bottom) * 0.5f
        val dist = hypot(nx - cx, (ny - cy) * 1.4f)
        if (dist < bestDist && dist < 0.18f) {
            bestDist = dist
            bestIdx = idx
        }
    }
    return bestIdx
}
