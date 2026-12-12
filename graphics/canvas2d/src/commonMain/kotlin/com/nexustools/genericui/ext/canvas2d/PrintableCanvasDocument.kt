package com.nexustools.genericui.ext.canvas2d

import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.media.Canvas2D
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer2DContext
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.image.ImageBuffer

/**
 * Multi-page high-resolution printable 2D canvas document (default A4 `2480 x 3508`).
 *
 * Supports:
 * - Creating fixed and dynamic overflow pages ([createPage], [createOverflowTextPages]).
 * - Rendering generic multi-up `columns x rows` grid layouts with optional continuation items
 *   ([renderMultiUpGrid]).
 * - Triggering document print ([printDocument]).
 */
open class PrintableCanvasDocument(
    val pageWidthPx: Int = 2480,
    val pageHeightPx: Int = 3508
) : VStack() {

    private val _pages = mutableListOf<Canvas2D>()
    val pages: List<Canvas2D>
        get() = _pages

    var printCount: Int = 0
        private set

    var onPrintRequested: ((List<Canvas2D>) -> Unit)? = null

    init {
        addClass("printable-canvas-document")
    }

    fun clearPages() {
        _pages.clear()
        clearChildren()
    }

    /**
     * Appends a new [Canvas2D] page (`pageWidthPx x pageHeightPx`), optionally drawing
     * [backgroundImage] and invoking [renderBlock] on its [ImageBuffer2DContext].
     */
    fun createPage(
        backgroundImage: ImageBuffer? = null,
        renderBlock: ((ImageBuffer2DContext) -> Unit)? = null
    ): Canvas2D {
        val surface = Canvas2D(pageWidthPx, pageHeightPx).apply {
            addClass("printable-page")
        }
        val ctx = surface.resolveRenderingContext()
        if (ctx != null) {
            if (backgroundImage != null) {
                Canvas2DExtension.drawImage(ctx, backgroundImage, 0f, 0f)
            }
            renderBlock?.invoke(ctx)
        }
        _pages.add(surface)
        addChild(surface)
        return surface
    }

    /**
     * Renders [initialOverflowText] across as many continuation pages as needed until no overflow
     * remains.
     */
    fun createOverflowTextPages(
        initialOverflowText: String,
        textBounds: Rect,
        backgroundImage: ImageBuffer? = null,
        fontFamily: String = "serif",
        fontSizePx: Float = 36f,
        maxContinuationPages: Int = 16,
        perPageHeaderRender: ((ImageBuffer2DContext, Int) -> Unit)? = null
    ): List<Canvas2D> {
        var remaining = initialOverflowText
        val created = mutableListOf<Canvas2D>()
        var pageIdx = 0
        while (remaining.isNotEmpty() && pageIdx < maxContinuationPages) {
            val currentIdx = pageIdx++
            val page = createPage(backgroundImage) { ctx ->
                perPageHeaderRender?.invoke(ctx, currentIdx)
                val nextRemaining = CanvasTextLayoutHelper.fillTextAreaWithOverflow(
                    ctx = ctx,
                    text = remaining,
                    bounds = textBounds,
                    fontFamily = fontFamily,
                    fontSizePx = fontSizePx
                )
                remaining = if (nextRemaining == remaining) "" else nextRemaining
            }
            created.add(page)
        }
        return created
    }

    /**
     * Renders [items] across multi-up grid pages (`columns x rows` cells per page), invoking
     * [renderCell] with each cell's [ImageBuffer2DContext], cell [Rect] bounds, and current item.
     *
     * When [renderCell] returns a non-null continuation item, that continuation item is scheduled
     * immediately into the next grid cell before advancing to subsequent items in [items].
     */
    fun <T> renderMultiUpGrid(
        items: List<T>,
        columns: Int = 2,
        rows: Int = 2,
        renderCell: (ImageBuffer2DContext, Rect, T) -> T?
    ): List<Canvas2D> {
        if (items.isEmpty()) return emptyList()
        val safeCols = columns.coerceAtLeast(1)
        val safeRows = rows.coerceAtLeast(1)
        val cellsPerPage = safeCols * safeRows
        val cellW = (pageWidthPx / safeCols).coerceAtLeast(1)
        val cellH = (pageHeightPx / safeRows).coerceAtLeast(1)

        val queue = ArrayDeque<T>(items)
        val createdPages = mutableListOf<Canvas2D>()

        while (queue.isNotEmpty()) {
            val page = createPage { ctx ->
                for (slot in 0 until cellsPerPage) {
                    val item = queue.removeFirstOrNull() ?: break
                    val col = slot % safeCols
                    val row = slot / safeCols
                    val cellBounds = Rect(
                        x = col * cellW,
                        y = row * cellH,
                        width = cellW,
                        height = cellH
                    )
                    val continuation = renderCell(ctx, cellBounds, item)
                    if (continuation != null) {
                        queue.addFirst(continuation)
                    }
                }
            }
            createdPages.add(page)
        }
        return createdPages
    }

    fun printDocument() {
        printCount++
        onPrintRequested?.invoke(_pages)
    }
}
