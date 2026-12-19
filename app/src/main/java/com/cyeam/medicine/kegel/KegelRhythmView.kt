package com.cyeam.medicine.kegel

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import com.cyeam.medicine.R
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 音游/打击乐风格的下落式提肛节奏轨道视图。
 *
 * 时间坐标映射：
 * - 判定线位于高度的 78% 处（judgeY）
 * - 顶部（y = 0）到判定线（judgeY）对应固定 4,500ms 预览窗口
 * - 恒定下落速度 pxPerMs = judgeY / PREVIEW_WINDOW_MS
 * - 音符 [startMs, endMs] 的底边在 y(startMs)，顶边在 y(endMs)，长度严格按持续时间等比绘制
 */
class KegelRhythmView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    companion object {
        private const val PREVIEW_WINDOW_MS = 4_500L
        private const val JUDGE_LINE_RATIO = 0.78f
        private const val FAST_RIPPLE_DURATION_MS = 650L
    }

    private var timeline: KegelTimeline = KegelProtocol.buildTimeline(KegelDifficulty.STANDARD)
    private var evalState: KegelEvalState = timeline.evaluate(0L, isStarted = false)

    private val density = resources.displayMetrics.density

    private fun spToPx(sp: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, resources.displayMetrics)

    private val labelSlow: String = context.getString(R.string.kegel_note_slow_label)
    private val labelFast: String = context.getString(R.string.kegel_note_fast_label)
    private val labelRestBand: String = context.getString(R.string.kegel_rest_band_label)

    // 预分配画笔与矩形，避免 onDraw 中产生 GC 抖动
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0B1120")
        style = Paint.Style.FILL
    }

    private val laneBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#131D33")
        style = Paint.Style.FILL
    }

    private val laneBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#243352")
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
    }

    private val centerGuidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1A2B48")
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        pathEffect = DashPathEffect(floatArrayOf(6f * density, 8f * density), 0f)
    }

    private val beatGridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1C2A45")
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }

    private val restBandFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#3310B981")
        style = Paint.Style.FILL
    }

    private val restBandBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#8834D399")
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
        pathEffect = DashPathEffect(floatArrayOf(8f * density, 6f * density), 0f)
    }

    private val restBandTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#A7F3D0")
        textSize = spToPx(13f)
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    private val slowFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val slowSweepPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#4DFFF7ED")
        style = Paint.Style.FILL
    }

    private val slowStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FDBA74")
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
    }

    private val fastFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val fastStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#BAE6FD")
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
    }

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
    }

    private val noteTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = spToPx(14f)
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    private val judgeLineBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#334155")
        style = Paint.Style.FILL
    }

    private val judgeLineCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val judgeRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
    }

    private val judgeDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val laneRect = RectF()
    private val noteRect = RectF()
    private val activeHighlightRect = RectF()
    private val restRect = RectF()
    private val judgeSlotRect = RectF()

    private var cachedWidth = 0
    private var cachedHeight = 0
    private var laneLeft = 0f
    private var laneRight = 0f
    private var judgeY = 0f
    private var pxPerMs = 0f

    fun setTimeline(newTimeline: KegelTimeline, initialState: KegelEvalState) {
        timeline = newTimeline
        evalState = initialState
        invalidate()
    }

    fun updateState(state: KegelEvalState) {
        evalState = state
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        cachedWidth = w
        cachedHeight = h

        val maxLaneWidth = 280f * density
        val laneWidth = min(w * 0.66f, maxLaneWidth)
        laneLeft = (w - laneWidth) * 0.5f
        laneRight = laneLeft + laneWidth
        laneRect.set(laneLeft, 0f, laneRight, h.toFloat())

        judgeY = h * JUDGE_LINE_RATIO
        pxPerMs = judgeY / PREVIEW_WINDOW_MS.toFloat()

        // 预创建重提与轻提渐变着色器
        slowFillPaint.shader = LinearGradient(
            laneLeft, 0f, laneRight, 0f,
            intArrayOf(
                Color.parseColor("#EA580C"),
                Color.parseColor("#FB923C"),
                Color.parseColor("#F59E0B")
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        fastFillPaint.shader = LinearGradient(
            laneLeft, 0f, laneRight, 0f,
            intArrayOf(
                Color.parseColor("#0284C7"),
                Color.parseColor("#38BDF8"),
                Color.parseColor("#22D3EE")
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (cachedWidth <= 0 || cachedHeight <= 0 || pxPerMs <= 0f) return

        val elapsedMs = evalState.elapsedMs

        // 1. 背景与轨道
        canvas.drawRect(0f, 0f, cachedWidth.toFloat(), cachedHeight.toFloat(), bgPaint)
        canvas.drawRect(laneRect, laneBgPaint)
        canvas.drawLine(laneLeft, 0f, laneLeft, cachedHeight.toFloat(), laneBorderPaint)
        canvas.drawLine(laneRight, 0f, laneRight, cachedHeight.toFloat(), laneBorderPaint)

        val centerX = (laneLeft + laneRight) * 0.5f
        canvas.drawLine(centerX, 0f, centerX, cachedHeight.toFloat(), centerGuidePaint)

        // 2. 每秒滚动节奏网格线（增强恒定下落速度感）
        drawBeatGrid(canvas, elapsedMs)

        // 可见时间范围
        val pastVisibleMs = ((cachedHeight - judgeY) / pxPerMs).toLong() + 500L
        val minVisibleTimeMs = elapsedMs - pastVisibleMs
        val maxVisibleTimeMs = elapsedMs + PREVIEW_WINDOW_MS + 500L

        // 3. 绘制组间休息带
        drawRestBands(canvas, elapsedMs, minVisibleTimeMs, maxVisibleTimeMs, centerX)

        // 4. 绘制下落音符条（长条=慢肌重提，短块=快肌轻提）
        drawNotes(canvas, elapsedMs, minVisibleTimeMs, maxVisibleTimeMs, centerX)

        // 5. 绘制底部判定线与实时反馈光效
        drawJudgeLine(canvas, centerX)
    }

    private fun drawBeatGrid(canvas: Canvas, elapsedMs: Long) {
        val stepMs = 1_000L
        val firstGridMs = ((elapsedMs - 1_500L) / stepMs) * stepMs
        var t = max(0L, firstGridMs)
        val endMs = elapsedMs + PREVIEW_WINDOW_MS + stepMs
        while (t <= endMs) {
            val y = timeToY(t, elapsedMs)
            if (y in 0f..cachedHeight.toFloat()) {
                canvas.drawLine(laneLeft + 6f * density, y, laneRight - 6f * density, y, beatGridPaint)
            }
            t += stepMs
        }
    }

    private fun drawRestBands(
        canvas: Canvas,
        elapsedMs: Long,
        minVisibleTimeMs: Long,
        maxVisibleTimeMs: Long,
        centerX: Float
    ) {
        for (band in timeline.restBands) {
            if (band.endMs < minVisibleTimeMs || band.startMs > maxVisibleTimeMs) continue
            val bottomY = timeToY(band.startMs, elapsedMs)
            val topY = timeToY(band.endMs, elapsedMs)
            val clampedTop = max(-40f, topY)
            val clampedBottom = min(cachedHeight + 40f, bottomY)
            if (clampedBottom <= clampedTop) continue

            restRect.set(laneLeft + 2f * density, clampedTop, laneRight - 2f * density, clampedBottom)
            canvas.drawRect(restRect, restBandFillPaint)
            if (topY in 0f..cachedHeight.toFloat()) {
                canvas.drawLine(laneLeft, topY, laneRight, topY, restBandBorderPaint)
            }
            if (bottomY in 0f..cachedHeight.toFloat()) {
                canvas.drawLine(laneLeft, bottomY, laneRight, bottomY, restBandBorderPaint)
            }

            // 在可见区域中心显示休息标签
            val visibleTop = max(24f * density, clampedTop)
            val visibleBottom = min(judgeY - 16f * density, clampedBottom)
            if (visibleBottom - visibleTop > 28f * density) {
                val textY = (visibleTop + visibleBottom) * 0.5f + 5f * density
                val sec = (band.durationMs / 1000L).toInt()
                canvas.drawText("$labelRestBand · ${sec}s", centerX, textY, restBandTextPaint)
            }
        }
    }

    private fun drawNotes(
        canvas: Canvas,
        elapsedMs: Long,
        minVisibleTimeMs: Long,
        maxVisibleTimeMs: Long,
        centerX: Float
    ) {
        val horizontalInset = 18f * density
        val noteLeft = laneLeft + horizontalInset
        val noteRight = laneRight - horizontalInset
        val cornerRadius = 16f * density

        for (note in timeline.notes) {
            if (note.endMs < minVisibleTimeMs || note.startMs > maxVisibleTimeMs) continue

            val bottomY = timeToY(note.startMs, elapsedMs)
            val topY = timeToY(note.endMs, elapsedMs)
            val isActive = elapsedMs >= note.startMs && elapsedMs < note.endMs
            val isPast = elapsedMs >= note.endMs

            // 已经完全越过判定线的音符逐渐淡出
            val alphaFactor = when {
                isPast -> {
                    val pastDist = (topY - judgeY).coerceAtLeast(0f)
                    val fadeRange = (cachedHeight - judgeY).coerceAtLeast(1f)
                    (0.32f * (1f - pastDist / fadeRange)).coerceIn(0.05f, 0.32f)
                }
                else -> 1f
            }
            val alphaInt = (255 * alphaFactor).toInt().coerceIn(0, 255)

            noteRect.set(noteLeft, topY, noteRight, bottomY)

            if (note.type == KegelNoteType.SLOW) {
                // 激活态暖橙光晕
                if (isActive) {
                    val pulse = 0.5f + 0.5f * sin(elapsedMs * 0.008).toFloat()
                    glowPaint.color = Color.argb((70 + 40 * pulse).toInt(), 251, 146, 60)
                    val expand = 8f * density + 4f * density * pulse
                    activeHighlightRect.set(
                        noteLeft - expand,
                        max(topY, -expand),
                        noteRight + expand,
                        min(bottomY, judgeY + expand * 0.5f)
                    )
                    canvas.drawRoundRect(activeHighlightRect, cornerRadius + expand * 0.5f, cornerRadius + expand * 0.5f, glowPaint)
                }

                slowFillPaint.alpha = alphaInt
                slowStrokePaint.alpha = alphaInt
                canvas.drawRoundRect(noteRect, cornerRadius, cornerRadius, slowFillPaint)

                // 经过判定线时的平滑进度扫光（高亮已消化段）
                if (isActive) {
                    val progress = ((elapsedMs - note.startMs).toFloat() / note.durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
                    val sweepTop = max(topY, judgeY - 12f * density)
                    val sweepBottom = min(bottomY, judgeY + 18f * density)
                    if (sweepBottom > sweepTop) {
                        activeHighlightRect.set(noteLeft + 3f * density, sweepTop, noteRight - 3f * density, sweepBottom)
                        canvas.drawRoundRect(activeHighlightRect, cornerRadius * 0.6f, cornerRadius * 0.6f, slowSweepPaint)
                    }
                    // 底部已收缩区域叠一层柔光进度
                    val doneTop = judgeY
                    if (bottomY > doneTop) {
                        slowSweepPaint.alpha = (55 + 40 * progress).toInt()
                        activeHighlightRect.set(noteLeft, doneTop, noteRight, bottomY)
                        canvas.drawRoundRect(activeHighlightRect, cornerRadius, cornerRadius, slowSweepPaint)
                        slowSweepPaint.alpha = 77
                    }
                }

                canvas.drawRoundRect(noteRect, cornerRadius, cornerRadius, slowStrokePaint)

                // 音符内部文字（仅在可见高度足够时绘制）
                val visibleCenterY = ((max(topY, 0f) + min(bottomY, judgeY)) * 0.5f)
                if (!isPast && min(bottomY, judgeY) - max(topY, 0f) > 34f * density) {
                    noteTextPaint.alpha = alphaInt
                    canvas.drawText(labelSlow, centerX, visibleCenterY + 5f * density, noteTextPaint)
                }
            } else {
                // FAST 快肌轻提短块
                if (isActive) {
                    glowPaint.color = Color.argb(115, 56, 189, 248)
                    val expand = 8f * density
                    activeHighlightRect.set(
                        noteLeft - expand,
                        topY - expand * 0.6f,
                        noteRight + expand,
                        bottomY + expand * 0.6f
                    )
                    canvas.drawRoundRect(activeHighlightRect, cornerRadius + expand * 0.4f, cornerRadius + expand * 0.4f, glowPaint)
                }

                fastFillPaint.alpha = alphaInt
                fastStrokePaint.alpha = alphaInt
                canvas.drawRoundRect(noteRect, cornerRadius, cornerRadius, fastFillPaint)
                canvas.drawRoundRect(noteRect, cornerRadius, cornerRadius, fastStrokePaint)

                if (!isPast && bottomY - topY > 24f * density && bottomY > 0f && topY < judgeY) {
                    noteTextPaint.alpha = alphaInt
                    val textY = (topY + bottomY) * 0.5f + 5f * density
                    canvas.drawText(labelFast, centerX, textY, noteTextPaint)
                }

                // 快肌命中判定线时触发脉冲涟漪
                val sinceHit = elapsedMs - note.startMs
                if (sinceHit in 0L..FAST_RIPPLE_DURATION_MS) {
                    val rippleProgress = sinceHit.toFloat() / FAST_RIPPLE_DURATION_MS
                    val radius = (18f + 56f * rippleProgress) * density
                    val rippleAlpha = ((1f - rippleProgress) * 200f).toInt().coerceIn(0, 200)
                    ripplePaint.color = Color.argb(rippleAlpha, 56, 189, 248)
                    canvas.drawCircle(centerX, judgeY, radius, ripplePaint)
                }
            }
        }
    }

    private fun drawJudgeLine(canvas: Canvas, centerX: Float) {
        val phase = evalState.phase
        val slotHeight = 6f * density
        val slotLeft = laneLeft - 14f * density
        val slotRight = laneRight + 14f * density

        judgeSlotRect.set(slotLeft, judgeY - slotHeight * 0.5f, slotRight, judgeY + slotHeight * 0.5f)
        canvas.drawRoundRect(judgeSlotRect, slotHeight, slotHeight, judgeLineBgPaint)

        val coreColor: Int
        val glowR: Int
        val glowG: Int
        val glowB: Int
        val ringRadius: Float

        when (phase) {
            KegelPhase.HOLD_SLOW -> {
                coreColor = Color.parseColor("#FB923C")
                glowR = 251
                glowG = 146
                glowB = 60
                ringRadius = 18f * density + 5f * density * evalState.phaseProgress
            }
            KegelPhase.HOLD_FAST -> {
                coreColor = Color.parseColor("#38BDF8")
                glowR = 56
                glowG = 189
                glowB = 248
                ringRadius = 20f * density
            }
            KegelPhase.SET_REST, KegelPhase.COOLDOWN -> {
                coreColor = Color.parseColor("#34D399")
                glowR = 52
                glowG = 211
                glowB = 153
                ringRadius = 13f * density
            }
            else -> {
                // 放松/准备/空闲柔和呼吸态
                val breath = 0.5f + 0.5f * sin(evalState.elapsedMs * 0.003).toFloat()
                coreColor = Color.parseColor("#64748B")
                glowR = 148
                glowG = 163
                glowB = 184
                ringRadius = 11f * density + 3f * density * breath
            }
        }

        // 收缩中判定线发光带与进度扩张
        if (phase == KegelPhase.HOLD_SLOW || phase == KegelPhase.HOLD_FAST) {
            glowPaint.color = Color.argb(85, glowR, glowG, glowB)
            activeHighlightRect.set(slotLeft - 4f * density, judgeY - 12f * density, slotRight + 4f * density, judgeY + 12f * density)
            canvas.drawRoundRect(activeHighlightRect, 12f * density, 12f * density, glowPaint)

            judgeLineCorePaint.color = coreColor
            canvas.drawRoundRect(judgeSlotRect, slotHeight, slotHeight, judgeLineCorePaint)
        } else {
            judgeLineCorePaint.color = coreColor
            val halfW = (slotRight - slotLeft) * 0.5f
            activeHighlightRect.set(centerX - halfW * 0.85f, judgeY - 2f * density, centerX + halfW * 0.85f, judgeY + 2f * density)
            canvas.drawRoundRect(activeHighlightRect, 2f * density, 2f * density, judgeLineCorePaint)
        }

        // 中央判定指示环
        judgeRingPaint.color = coreColor
        canvas.drawCircle(centerX, judgeY, ringRadius, judgeRingPaint)

        judgeDotPaint.color = if (phase == KegelPhase.HOLD_SLOW || phase == KegelPhase.HOLD_FAST) {
            Color.WHITE
        } else {
            coreColor
        }
        val dotRadius = if (phase == KegelPhase.HOLD_SLOW || phase == KegelPhase.HOLD_FAST) 6f * density else 4.5f * density
        canvas.drawCircle(centerX, judgeY, dotRadius, judgeDotPaint)

        // 若距离下一音符不足 600ms，给予微弱预警外圈
        val nextNote = evalState.nextNote
        if (nextNote != null && evalState.activeNote == null) {
            val delta = nextNote.startMs - evalState.elapsedMs
            if (delta in 1L..600L) {
                val factor = 1f - abs(delta) / 600f
                val alpha = (factor * 140f).toInt().coerceIn(0, 140)
                ripplePaint.color = if (nextNote.type == KegelNoteType.SLOW) {
                    Color.argb(alpha, 251, 146, 60)
                } else {
                    Color.argb(alpha, 56, 189, 248)
                }
                canvas.drawCircle(centerX, judgeY, ringRadius + (1f - factor) * 18f * density, ripplePaint)
            }
        }
    }

    private fun timeToY(timeMs: Long, elapsedMs: Long): Float {
        return judgeY - (timeMs - elapsedMs) * pxPerMs
    }
}
