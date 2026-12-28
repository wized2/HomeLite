package com.endroid.home

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.OverScroller
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

class BubbleLauncherView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var onAppClick: ((AppItem) -> Unit)? = null
    var onAppLongPress: ((AppItem, Float, Float) -> Unit)? = null

    private data class BubbleNode(
        val app: AppItem,
        val worldX: Float,
        val worldY: Float,
        val iconBitmap: Bitmap,
        var screenX: Float = 0f,
        var screenY: Float = 0f,
        var drawnRadius: Float = 0f,
        var alpha: Int = 255
    )

    private val nodes = mutableListOf<BubbleNode>()
    private val bitmapCache = mutableMapOf<String, Bitmap>()
    private val drawRect = RectF()
    private val drawOrder = mutableListOf<BubbleNode>()

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(120, 49, 134, 255)
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(72, 0, 0, 0)
    }
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(175, 16, 20, 32)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }

    private val scroller = OverScroller(context)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val maxFlingVelocity = ViewConfiguration.get(context).scaledMaximumFlingVelocity
    private val minFlingVelocity = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private var velocityTracker: VelocityTracker? = null

    private var cameraX = 0f
    private var cameraY = 0f
    private var maxRadiusX = 0f
    private var maxRadiusY = 0f

    private var baseIconSize = 60f
    private var hexSpacing = 68f
    private var iconRenderPx = 96

    private var focusedIndex = 0
    private var showFocusRing = false
    private var isDragging = false
    private var longPressTriggered = false
    private var activePointerDownIndex = -1
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var activeApps: List<AppItem> = emptyList()

    private val handler = Handler(Looper.getMainLooper())
    private val longPressRunnable = Runnable {
        if (!isDragging && activePointerDownIndex in nodes.indices) {
            val node = nodes[activePointerDownIndex]
            longPressTriggered = true
            focusedIndex = activePointerDownIndex
            showFocusRing = true
            invalidate()
            onAppLongPress?.invoke(node.app, node.screenX, node.screenY)
        }
    }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        isClickable = true
    }

    fun setApps(apps: List<AppItem>) {
        val oldKeys = activeApps.map { it.componentKey }
        val newKeys = apps.map { it.componentKey }
        activeApps = apps

        // Clear removed bitmaps
        val keep = newKeys.toSet()
        val iter = bitmapCache.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            if (entry.key !in keep) {
                entry.value.recycle()
                iter.remove()
            }
        }

        if (width > 0 && height > 0) {
            updateMetrics()
        }
        rebuildNodes()

        if (oldKeys != newKeys) {
            focusedIndex = focusedIndex.coerceIn(0, (nodes.size - 1).coerceAtLeast(0))
            clampCamera(immediate = true)
        }
        invalidate()
    }

    fun removeApp(componentKey: String) {
        val updated = activeApps.filter { it.componentKey != componentKey }
        setApps(updated)
    }

    fun getFocusedAppAndPos(): Triple<AppItem, Float, Float>? {
        val idx = if (focusedIndex in nodes.indices) focusedIndex else findNearestToCenter()
        val node = nodes.getOrNull(idx) ?: return null
        return Triple(node.app, node.screenX, node.screenY)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            updateMetrics()
            rebuildNodes()
            clampCamera(immediate = true)
        }
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(longPressRunnable)
        recycleAllBitmaps()
        velocityTracker?.recycle()
        velocityTracker = null
        super.onDetachedFromWindow()
    }

    private fun updateMetrics() {
        val minDim = min(width, height).toFloat()
        // Tuned so ~3 bubbles fit across 240px QVGA and ~5 across larger screens
        val divisor = if (minDim <= 320f) 3.45f else 4.35f
        baseIconSize = (minDim / divisor).coerceIn(48f, 156f)
        hexSpacing = baseIconSize * 1.13f
        iconRenderPx = (baseIconSize * 1.35f).toInt().coerceIn(72, 192)
        labelPaint.textSize = (minDim * 0.056f).coerceIn(12f, 34f)
        ringPaint.strokeWidth = (minDim * 0.012f).coerceIn(2f, 6f)
        glowPaint.strokeWidth = ringPaint.strokeWidth * 2.4f
    }

    private fun rebuildNodes() {
        nodes.clear()
        if (activeApps.isEmpty()) {
            maxRadiusX = 0f
            maxRadiusY = 0f
            return
        }

        val coords = generateHexSpiral(activeApps.size)
        val sqrt3 = sqrt(3f)
        var maxX = 0f
        var maxY = 0f

        for (i in activeApps.indices) {
            val app = activeApps[i]
            val (q, r) = coords[i]
            // Exact pointy-top hex spacing: distance between adjacent centers == hexSpacing
            val x = hexSpacing * (q + r * 0.5f)
            val y = hexSpacing * (r * sqrt3 * 0.5f)
            val bmp = getOrCreateCircularBitmap(app.componentKey, app.icon)
            nodes.add(BubbleNode(app = app, worldX = x, worldY = y, iconBitmap = bmp))
            if (kotlin.math.abs(x) > maxX) maxX = kotlin.math.abs(x)
            if (kotlin.math.abs(y) > maxY) maxY = kotlin.math.abs(y)
        }
        maxRadiusX = maxX
        maxRadiusY = maxY
    }

    private fun generateHexSpiral(count: Int): List<Pair<Int, Int>> {
        val result = ArrayList<Pair<Int, Int>>(count)
        result.add(0 to 0)
        if (count <= 1) return result

        // 6 axial directions for pointy-top hex ring walk
        val dirs = arrayOf(
            1 to 0,
            0 to 1,
            -1 to 1,
            -1 to 0,
            0 to -1,
            1 to -1
        )
        var ring = 1
        while (result.size < count) {
            var q = dirs[4].first * ring
            var r = dirs[4].second * ring
            for (side in 0 until 6) {
                for (step in 0 until ring) {
                    if (result.size >= count) return result
                    result.add(q to r)
                    q += dirs[side].first
                    r += dirs[side].second
                }
            }
            ring++
        }
        return result
    }

    private fun getOrCreateCircularBitmap(key: String, drawable: Drawable): Bitmap {
        bitmapCache[key]?.let { if (!it.isRecycled) return it }

        val size = iconRenderPx
        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)

        // Draw circular backing disc so non-round icons sit neatly inside bubbles
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(115, 255, 255, 255)
        }
        val radius = size / 2f
        val mask = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val maskCanvas = Canvas(mask)
        maskCanvas.drawCircle(radius, radius, radius, bgPaint)

        val content = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val contentCanvas = Canvas(content)
        contentCanvas.drawColor(Color.argb(190, 28, 32, 46))
        drawable.setBounds(0, 0, size, size)
        drawable.draw(contentCanvas)

        val xferPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        }
        canvas.drawBitmap(content, 0f, 0f, null)
        canvas.drawBitmap(mask, 0f, 0f, xferPaint)

        content.recycle()
        mask.recycle()

        bitmapCache[key] = output
        return output
    }

    private fun recycleAllBitmaps() {
        for (bmp in bitmapCache.values) {
            if (!bmp.isRecycled) bmp.recycle()
        }
        bitmapCache.clear()
        nodes.clear()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (nodes.isEmpty() || width == 0 || height == 0) return

        val cx = width / 2f
        val cy = height / 2f
        val lensRadius = min(width, height) * 0.66f
        val maxVisibleDist = hypot(cx, cy) + baseIconSize * 0.6f
        val maxDrawRadius = baseIconSize * 0.56f

        drawOrder.clear()
        var centerNode: BubbleNode? = null
        var centerDist = Float.MAX_VALUE

        for (i in nodes.indices) {
            val node = nodes[i]
            val dx = node.worldX - cameraX
            val dy = node.worldY - cameraY
            val dist = hypot(dx, dy)

            if (dist > maxVisibleDist) {
                node.drawnRadius = 0f
                continue
            }

            // Smoothstep/cosine fisheye falloff for iconic watchOS magnification
            val t = (dist / lensRadius).coerceIn(0f, 1.35f)
            val lens = if (t < 1f) {
                0.5f * (1f + cos(t * Math.PI).toFloat())
            } else {
                0f
            }
            val scale = 0.36f + 0.78f * lens

            // Gentle inward pull toward center so surrounding rings peek in cleanly
            val pull = if (dist > 0.001f) {
                val factor = 1f - 0.24f * (t.coerceAtMost(1f) * t.coerceAtMost(1f))
                factor
            } else {
                1f
            }

            val sx = cx + dx * pull
            val sy = cy + dy * pull
            val radius = maxDrawRadius * scale

            // Edge fade near viewport border
            val edgeDist = min(
                min(sx, width - sx),
                min(sy, height - sy)
            )
            val edgeAlpha = when {
                edgeDist >= radius * 0.4f -> 1f
                edgeDist <= -radius * 0.35f -> 0f
                else -> ((edgeDist + radius * 0.35f) / (radius * 0.75f)).coerceIn(0f, 1f)
            }

            node.screenX = sx
            node.screenY = sy
            node.drawnRadius = radius
            node.alpha = (edgeAlpha * 255f).toInt().coerceIn(0, 255)

            if (node.alpha > 6) {
                drawOrder.add(node)
                if (dist < centerDist) {
                    centerDist = dist
                    centerNode = node
                }
            }
        }

        // Draw smallest outer bubbles first so larger center bubbles sit cleanly on top
        drawOrder.sortBy { it.drawnRadius }

        val focusedNode = if (showFocusRing && focusedIndex in nodes.indices) nodes[focusedIndex] else null

        for (node in drawOrder) {
            val r = node.drawnRadius
            // Subtle drop shadow
            shadowPaint.alpha = (node.alpha * 0.28f).toInt()
            canvas.drawCircle(node.screenX, node.screenY + r * 0.1f, r * 0.99f, shadowPaint)

            // Draw circular icon
            drawRect.set(
                node.screenX - r,
                node.screenY - r,
                node.screenX + r,
                node.screenY + r
            )
            bitmapPaint.alpha = node.alpha
            canvas.drawBitmap(node.iconBitmap, null, drawRect, bitmapPaint)

            // Crisp focus ring for keypad / D-pad or active long-press
            if (node === focusedNode) {
                glowPaint.alpha = (node.alpha * 0.55f).toInt()
                canvas.drawCircle(node.screenX, node.screenY, r + ringPaint.strokeWidth * 0.6f, glowPaint)
                ringPaint.alpha = node.alpha
                canvas.drawCircle(node.screenX, node.screenY, r + ringPaint.strokeWidth * 0.35f, ringPaint)
            }
        }

        // Draw clean pill label at the bottom for the active/centered bubble
        val labelNode = focusedNode ?: centerNode
        if (labelNode != null) {
            drawLabelPill(canvas, labelNode.app.label)
        }
    }

    private fun drawLabelPill(canvas: Canvas, text: String) {
        if (text.isBlank()) return
        val maxTextWidth = width * 0.82f
        var display = text
        if (labelPaint.measureText(display) > maxTextWidth) {
            while (display.length > 3 && labelPaint.measureText("$display…") > maxTextWidth) {
                display = display.dropLast(1)
            }
            display = "$display…"
        }

        val textW = labelPaint.measureText(display)
        val fm = labelPaint.fontMetrics
        val textH = fm.descent - fm.ascent
        val padH = textH * 0.55f
        val padV = textH * 0.22f
        val pillW = textW + padH * 2f
        val pillH = textH + padV * 2f
        val bottomMargin = (height * 0.045f).coerceIn(6f, 28f)
        val cy = height - bottomMargin - pillH / 2f
        val cx = width / 2f

        drawRect.set(cx - pillW / 2f, cy - pillH / 2f, cx + pillW / 2f, cy + pillH / 2f)
        canvas.drawRoundRect(drawRect, pillH / 2f, pillH / 2f, pillPaint)
        val baseline = cy - (fm.ascent + fm.descent) / 2f
        canvas.drawText(display, cx, baseline, labelPaint)
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            cameraX = scroller.currX.toFloat()
            cameraY = scroller.currY.toFloat()
            postInvalidateOnAnimation()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (nodes.isEmpty()) return super.onTouchEvent(event)

        if (velocityTracker == null) {
            velocityTracker = VelocityTracker.obtain()
        }
        velocityTracker?.addMovement(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!scroller.isFinished) scroller.abortAnimation()
                downX = event.x
                downY = event.y
                lastX = event.x
                lastY = event.y
                isDragging = false
                longPressTriggered = false
                activePointerDownIndex = findBubbleAt(event.x, event.y)
                if (activePointerDownIndex >= 0) {
                    handler.removeCallbacks(longPressRunnable)
                    handler.postDelayed(longPressRunnable, ViewConfiguration.getLongPressTimeout().toLong())
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (longPressTriggered) return true
                val totalDx = event.x - downX
                val totalDy = event.y - downY
                if (!isDragging && hypot(totalDx, totalDy) > touchSlop) {
                    isDragging = true
                    showFocusRing = false
                    handler.removeCallbacks(longPressRunnable)
                }
                if (isDragging) {
                    val dx = event.x - lastX
                    val dy = event.y - lastY
                    cameraX -= dx
                    cameraY -= dy
                    // Soft resistance when pulled past cluster edge
                    cameraX = softClamp(cameraX, maxRadiusX)
                    cameraY = softClamp(cameraY, maxRadiusY)
                    lastX = event.x
                    lastY = event.y
                    postInvalidateOnAnimation()
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(longPressRunnable)
                if (longPressTriggered) {
                    resetVelocity()
                    return true
                }
                if (isDragging) {
                    val vt = velocityTracker
                    vt?.computeCurrentVelocity(1000, maxFlingVelocity.toFloat())
                    val vx = vt?.xVelocity ?: 0f
                    val vy = vt?.yVelocity ?: 0f
                    if (hypot(vx, vy) > minFlingVelocity) {
                        val boundX = maxRadiusX.toInt()
                        val boundY = maxRadiusY.toInt()
                        scroller.fling(
                            cameraX.toInt(),
                            cameraY.toInt(),
                            (-vx * 0.85f).toInt(),
                            (-vy * 0.85f).toInt(),
                            -boundX,
                            boundX,
                            -boundY,
                            boundY
                        )
                        postInvalidateOnAnimation()
                    } else {
                        snapToNearestBubble()
                    }
                } else {
                    val hit = findBubbleAt(event.x, event.y)
                    if (hit in nodes.indices) {
                        focusedIndex = hit
                        onAppClick?.invoke(nodes[hit].app)
                    }
                }
                activePointerDownIndex = -1
                isDragging = false
                resetVelocity()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPressRunnable)
                activePointerDownIndex = -1
                isDragging = false
                longPressTriggered = false
                resetVelocity()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (nodes.isEmpty()) return super.onKeyDown(keyCode, event)
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> moveFocusInDirection(0f, -1f)
            KeyEvent.KEYCODE_DPAD_DOWN -> moveFocusInDirection(0f, 1f)
            KeyEvent.KEYCODE_DPAD_LEFT -> moveFocusInDirection(-1f, 0f)
            KeyEvent.KEYCODE_DPAD_RIGHT -> moveFocusInDirection(1f, 0f)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (event.isLongPress) {
                    val idx = if (focusedIndex in nodes.indices) focusedIndex else findNearestToCenter()
                    val node = nodes.getOrNull(idx)
                    if (node != null) {
                        showFocusRing = true
                        onAppLongPress?.invoke(node.app, node.screenX, node.screenY)
                    }
                }
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (nodes.isEmpty()) return super.onKeyUp(keyCode, event)
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (!event.isCanceled) {
                    val idx = if (focusedIndex in nodes.indices) focusedIndex else findNearestToCenter()
                    val node = nodes.getOrNull(idx)
                    if (node != null) {
                        showFocusRing = true
                        onAppClick?.invoke(node.app)
                    }
                }
                true
            }
            KeyEvent.KEYCODE_MENU -> {
                val idx = if (focusedIndex in nodes.indices) focusedIndex else findNearestToCenter()
                val node = nodes.getOrNull(idx)
                if (node != null) {
                    showFocusRing = true
                    onAppLongPress?.invoke(node.app, node.screenX, node.screenY)
                    true
                } else {
                    false
                }
            }
            else -> super.onKeyUp(keyCode, event)
        }
    }

    private fun moveFocusInDirection(dirX: Float, dirY: Float): Boolean {
        showFocusRing = true
        if (focusedIndex !in nodes.indices) {
            focusedIndex = findNearestToCenter()
            smoothScrollToNode(focusedIndex)
            return true
        }
        val current = nodes[focusedIndex]
        var bestIndex = -1
        var bestScore = Float.MAX_VALUE

        for (i in nodes.indices) {
            if (i == focusedIndex) continue
            val candidate = nodes[i]
            val dx = candidate.worldX - current.worldX
            val dy = candidate.worldY - current.worldY
            val forward = dx * dirX + dy * dirY
            if (forward <= hexSpacing * 0.25f) continue

            val dist = hypot(dx, dy)
            val cosAngle = forward / dist
            if (cosAngle < 0.35f) continue // stay within directional cone

            val perp = kotlin.math.abs(dx * dirY - dy * dirX)
            val score = forward + perp * 1.85f
            if (score < bestScore) {
                bestScore = score
                bestIndex = i
            }
        }

        if (bestIndex >= 0) {
            focusedIndex = bestIndex
            smoothScrollToNode(bestIndex)
        } else {
            smoothScrollToNode(focusedIndex)
        }
        return true
    }

    private fun smoothScrollToNode(index: Int) {
        val node = nodes.getOrNull(index) ?: return
        val startX = cameraX.toInt()
        val startY = cameraY.toInt()
        val dx = node.worldX.toInt() - startX
        val dy = node.worldY.toInt() - startY
        scroller.abortAnimation()
        scroller.startScroll(startX, startY, dx, dy, 260)
        postInvalidateOnAnimation()
    }

    private fun snapToNearestBubble() {
        val idx = findNearestToCenter()
        if (idx in nodes.indices) {
            focusedIndex = idx
            smoothScrollToNode(idx)
        }
    }

    private fun findNearestToCenter(): Int {
        var best = -1
        var bestDist = Float.MAX_VALUE
        for (i in nodes.indices) {
            val d = hypot(nodes[i].worldX - cameraX, nodes[i].worldY - cameraY)
            if (d < bestDist) {
                bestDist = d
                best = i
            }
        }
        return best
    }

    private fun findBubbleAt(x: Float, y: Float): Int {
        var best = -1
        var bestDist = Float.MAX_VALUE
        for (i in nodes.indices) {
            val node = nodes[i]
            if (node.drawnRadius <= 0f || node.alpha < 20) continue
            val d = hypot(x - node.screenX, y - node.screenY)
            if (d <= node.drawnRadius * 1.08f && d < bestDist) {
                bestDist = d
                best = i
            }
        }
        return best
    }

    private fun softClamp(value: Float, maxBound: Float): Float {
        val overshoot = hexSpacing * 0.65f
        return value.coerceIn(-maxBound - overshoot, maxBound + overshoot)
    }

    private fun clampCamera(immediate: Boolean) {
        val targetX = cameraX.coerceIn(-maxRadiusX, maxRadiusX)
        val targetY = cameraY.coerceIn(-maxRadiusY, maxRadiusY)
        if (immediate) {
            cameraX = targetX
            cameraY = targetY
        }
    }

    private fun resetVelocity() {
        velocityTracker?.recycle()
        velocityTracker = null
    }
}
