package com.Hrshd1eux.filemanager.feature.viewer.unified.loader

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.Hrshd1eux.filemanager.ArcaApplication
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

data class PdfPageMetrics(
    val pageIndex: Int,
    val widthPt: Int,
    val heightPt: Int
)

data class PdfWordBox(
    val pageIndex: Int,
    val wordIndex: Int,
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

data class PdfPageTextLayer(
    val pageIndex: Int,
    val words: List<PdfWordBox>,
    val fullText: String
)

data class PdfSearchMatch(
    val pageIndex: Int,
    val wordIndices: List<Int>,
    val boxes: List<PdfWordBox>
)

/**
 * Google Drive-style high-definition PDF page renderer and vector text extractor.
 * Combines Android's native [PdfRenderer] (for zoom-adaptive razor-sharp vector rasterization)
 * with offline Apache PDFBox-Android (for normalized word bounding boxes, selection, and search).
 */
class PdfPreviewRenderer(
    private val file: File
) : AutoCloseable {

    private var fileDescriptor: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null
    private var pdDocument: PDDocument? = null

    private val renderMutex = Mutex()
    private val textMutex = Mutex()

    private val pageMetricsList = mutableListOf<PdfPageMetrics>()
    private val textLayerCache = ConcurrentHashMap<Int, PdfPageTextLayer>()

    private val maxCachedBitmaps = 14
    private val bitmapCache = object : LinkedHashMap<Pair<Int, Int>, Bitmap>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<Int, Int>, Bitmap>?): Boolean {
            return size > maxCachedBitmaps
        }
    }

    val pageCount: Int
        get() = renderer?.pageCount ?: 0

    suspend fun open(): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            ensurePdfBoxInitialized()
            val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                ?: throw java.io.IOException("Unable to open file descriptor for ${file.path}")
            try {
                val r = PdfRenderer(pfd)
                fileDescriptor = pfd
                renderer = r

                pageMetricsList.clear()
                for (idx in 0 until r.pageCount) {
                    r.openPage(idx).use { page ->
                        pageMetricsList.add(
                            PdfPageMetrics(
                                pageIndex = idx,
                                widthPt = page.width.coerceAtLeast(1),
                                heightPt = page.height.coerceAtLeast(1)
                            )
                        )
                    }
                }
                r.pageCount
            } catch (e: Throwable) {
                runCatching { pfd.close() }
                throw e
            }
        }
    }

    fun getAllPageMetrics(): List<PdfPageMetrics> = pageMetricsList.toList()

    /**
     * Renders [pageIndex] at a scale appropriate for [maxDimension] pixels.
     * Zooming in calls this with higher [maxDimension] tiers so vector glyphs & lines stay crisp.
     */
    suspend fun renderPage(pageIndex: Int, maxDimension: Int = 2048): Result<Bitmap> = withContext(Dispatchers.IO) {
        runCatching {
            val clampedMaxDim = maxDimension.coerceIn(720, 4096)
            renderMutex.withLock {
                val cacheKey = pageIndex to clampedMaxDim
                bitmapCache[cacheKey]?.takeIf { !it.isRecycled }?.let { cached ->
                    return@withLock cached
                }

                val r = renderer ?: throw IllegalStateException("PdfRenderer not initialized")
                if (pageIndex !in 0 until r.pageCount) {
                    throw IndexOutOfBoundsException("Page index $pageIndex out of bounds for pageCount ${r.pageCount}")
                }

                val bitmap = r.openPage(pageIndex).use { page ->
                    val origWidth = page.width.coerceAtLeast(1)
                    val origHeight = page.height.coerceAtLeast(1)
                    val maxOrig = maxOf(origWidth, origHeight).toFloat()
                    val scale = (clampedMaxDim.toFloat() / maxOrig).coerceIn(1.0f, 5.0f)

                    val renderWidth = (origWidth * scale).toInt().coerceAtLeast(1)
                    val renderHeight = (origHeight * scale).toInt().coerceAtLeast(1)

                    Bitmap.createBitmap(renderWidth, renderHeight, Bitmap.Config.ARGB_8888).also { bmp ->
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                }
                bitmapCache[cacheKey] = bitmap
                bitmap
            }
        }
    }

    /**
     * Extracts normalized [0f..1f] word bounding boxes and plain reading text for [pageIndex].
     */
    suspend fun extractPageTextLayer(pageIndex: Int): PdfPageTextLayer = withContext(Dispatchers.IO) {
        textLayerCache[pageIndex]?.let { return@withContext it }

        textMutex.withLock {
            textLayerCache[pageIndex]?.let { return@withLock it }
            val result = extractPageTextInternal(pageIndex)
            textLayerCache[pageIndex] = result
            result
        }
    }

    /**
     * Searches all pages for [query] using extracted word layers and returns highlight bounding boxes.
     */
    suspend fun searchDocument(
        query: String,
        caseSensitive: Boolean = false
    ): List<PdfSearchMatch> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty() || pageCount <= 0) return@withContext emptyList()

        val queryTokens = trimmed.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (queryTokens.isEmpty()) return@withContext emptyList()

        val matches = mutableListOf<PdfSearchMatch>()
        for (pageIndex in 0 until pageCount) {
            val layer = extractPageTextLayer(pageIndex)
            val words = layer.words
            if (words.isEmpty()) continue

            if (queryTokens.size == 1) {
                val needle = queryTokens[0]
                words.forEachIndexed { idx, w ->
                    if (w.text.contains(needle, ignoreCase = !caseSensitive)) {
                        matches.add(
                            PdfSearchMatch(
                                pageIndex = pageIndex,
                                wordIndices = listOf(idx),
                                boxes = listOf(w)
                            )
                        )
                    }
                }
            } else {
                val maxStart = words.size - queryTokens.size
                var idx = 0
                while (idx <= maxStart) {
                    var allMatch = true
                    for (offset in queryTokens.indices) {
                        val candidate = words[idx + offset].text
                        val token = queryTokens[offset]
                        val matched = when (offset) {
                            0 -> candidate.endsWith(token, ignoreCase = !caseSensitive) ||
                                candidate.equals(token, ignoreCase = !caseSensitive) ||
                                candidate.contains(token, ignoreCase = !caseSensitive)
                            queryTokens.lastIndex -> candidate.startsWith(token, ignoreCase = !caseSensitive) ||
                                candidate.equals(token, ignoreCase = !caseSensitive) ||
                                candidate.contains(token, ignoreCase = !caseSensitive)
                            else -> candidate.equals(token, ignoreCase = !caseSensitive)
                        }
                        if (!matched) {
                            allMatch = false
                            break
                        }
                    }
                    if (allMatch) {
                        val matchedIndices = (idx until idx + queryTokens.size).toList()
                        val matchedBoxes = matchedIndices.map { words[it] }
                        matches.add(
                            PdfSearchMatch(
                                pageIndex = pageIndex,
                                wordIndices = matchedIndices,
                                boxes = matchedBoxes
                            )
                        )
                        idx += queryTokens.size
                    } else {
                        idx++
                    }
                }
            }
        }
        matches
    }

    private fun extractPageTextInternal(pageIndex: Int): PdfPageTextLayer {
        return runCatching {
            ensurePdfBoxInitialized()
            val doc = pdDocument ?: PDDocument.load(file).also { pdDocument = it }
            if (pageIndex !in 0 until doc.numberOfPages) {
                return PdfPageTextLayer(pageIndex, emptyList(), "")
            }

            val pdPage = doc.getPage(pageIndex)
            val cropBox = pdPage.cropBox ?: pdPage.mediaBox
            val pageWidth = cropBox.width.takeIf { it > 0f } ?: 1f
            val pageHeight = cropBox.height.takeIf { it > 0f } ?: 1f

            val extractedWords = mutableListOf<PdfWordBox>()
            val stripper = object : PDFTextStripper() {
                init {
                    sortByPosition = true
                    startPage = pageIndex + 1
                    endPage = pageIndex + 1
                }

                override fun writeString(text: String?, textPositions: MutableList<TextPosition>?) {
                    super.writeString(text, textPositions)
                    if (textPositions.isNullOrEmpty()) return
                    var currentToken = StringBuilder()
                    val currentGlyphs = mutableListOf<TextPosition>()

                    fun flushToken() {
                        if (currentToken.isEmpty() || currentGlyphs.isEmpty()) {
                            currentToken.clear()
                            currentGlyphs.clear()
                            return
                        }
                        var minL = Float.MAX_VALUE
                        var minT = Float.MAX_VALUE
                        var maxR = 0f
                        var maxB = 0f
                        for (tp in currentGlyphs) {
                            val gxLeft = tp.xDirAdj
                            val gxRight = gxLeft + tp.widthDirAdj.coerceAtLeast(1f)
                            val gHeight = tp.heightDir.coerceAtLeast(6f)
                            val gyBottom = tp.yDirAdj + gHeight * 0.28f
                            val gyTop = tp.yDirAdj - gHeight * 1.08f
                            if (gxLeft < minL) minL = gxLeft
                            if (gyTop < minT) minT = gyTop
                            if (gxRight > maxR) maxR = gxRight
                            if (gyBottom > maxB) maxB = gyBottom
                        }
                        val wordText = currentToken.toString().trim()
                        if (wordText.isNotEmpty() && minL < maxR && minT < maxB) {
                            extractedWords.add(
                                PdfWordBox(
                                    pageIndex = pageIndex,
                                    wordIndex = extractedWords.size,
                                    text = wordText,
                                    left = (minL / pageWidth).coerceIn(0f, 1f),
                                    top = (minT / pageHeight).coerceIn(0f, 1f),
                                    right = (maxR / pageWidth).coerceIn(0f, 1f),
                                    bottom = (maxB / pageHeight).coerceIn(0f, 1f)
                                )
                            )
                        }
                        currentToken = StringBuilder()
                        currentGlyphs.clear()
                    }

                    for (tp in textPositions) {
                        val unicode = tp.unicode ?: ""
                        if (unicode.isBlank()) {
                            flushToken()
                        } else {
                            currentToken.append(unicode)
                            currentGlyphs.add(tp)
                        }
                    }
                    flushToken()
                }
            }

            val extractedFullText = stripper.getText(doc).trim()
            val fullText = extractedFullText.ifEmpty {
                extractedWords.joinToString(" ") { it.text }
            }
            PdfPageTextLayer(
                pageIndex = pageIndex,
                words = extractedWords,
                fullText = fullText
            )
        }.getOrElse {
            PdfPageTextLayer(pageIndex, emptyList(), "")
        }
    }

    override fun close() {
        runCatching { pdDocument?.close() }
        pdDocument = null
        bitmapCache.clear()
        textLayerCache.clear()
        pageMetricsList.clear()
        runCatching { renderer?.close() }
        runCatching { fileDescriptor?.close() }
        renderer = null
        fileDescriptor = null
    }

    companion object {
        private val pdfBoxReady = AtomicBoolean(false)

        private fun ensurePdfBoxInitialized() {
            if (!pdfBoxReady.get()) {
                val app = ArcaApplication.instance ?: return
                runCatching {
                    PDFBoxResourceLoader.init(app)
                    pdfBoxReady.set(true)
                }
            }
        }
    }
}
