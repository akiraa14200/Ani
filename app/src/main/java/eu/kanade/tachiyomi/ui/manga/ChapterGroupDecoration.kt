package eu.kanade.tachiyomi.ui.manga

import android.content.Context
import android.graphics.Canvas
import androidx.core.graphics.ColorUtils
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.recyclerview.widget.RecyclerView
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.manga.chapter.ChapterItem
import eu.kanade.tachiyomi.util.system.dpToPx
import eu.kanade.tachiyomi.util.system.getResourceColor

/** Draws consecutive chapter rows as one continuous, themed Material 3 surface. */
class ChapterGroupDecoration(
    context: Context,
    private val adapter: MangaDetailsAdapter,
) : RecyclerView.ItemDecoration() {

    private val horizontalInset = 16.dpToPx.toFloat()
    private val rowGap = 3.dpToPx.toFloat()
    private val outerRadius = 18.dpToPx.toFloat()
    private val innerRadius = 6.dpToPx.toFloat()

    private val baseSurfaceColor = context.getResourceColor(R.attr.colorSurfaceContainerLow)
    private val baseOutlineColor = context.getResourceColor(R.attr.colorOutlineVariant)
    private val surfacePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = baseSurfaceColor
        style = Paint.Style.FILL
    }
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = baseOutlineColor
        strokeWidth = 1.dpToPx.toFloat()
    }

    private val rect = RectF()
    private val path = Path()
    private val radii = FloatArray(8)

    override fun onDraw(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        // Reuse the native cover palette on the chapter group without sacrificing text contrast.
        val coverAccent = adapter.controller.accentColor()
        surfacePaint.color = coverAccent?.let { ColorUtils.blendARGB(baseSurfaceColor, it, 0.10f) } ?: baseSurfaceColor
        dividerPaint.color = coverAccent?.let { ColorUtils.blendARGB(baseOutlineColor, it, 0.16f) } ?: baseOutlineColor
        for (index in 0 until parent.childCount) {
            val child = parent.getChildAt(index)
            val position = parent.getChildAdapterPosition(child)
            if (position == RecyclerView.NO_POSITION || adapter.getItem(position) !is ChapterItem) continue

            val first = position == 0 || adapter.getItem(position - 1) !is ChapterItem
            val last = position == adapter.itemCount - 1 ||
                adapter.getItem(position + 1) !is ChapterItem

            // Match SettingsCommonWidget: separate rounded surfaces with a 3dp gap.
            rect.set(
                child.left + horizontalInset,
                child.top + if (first) 0f else rowGap / 2f,
                child.right - horizontalInset,
                child.bottom - if (last) 0f else rowGap / 2f,
            )
            val topRadius = if (first) outerRadius else innerRadius
            val bottomRadius = if (last) outerRadius else innerRadius
            radii[0] = topRadius
            radii[1] = topRadius
            radii[2] = topRadius
            radii[3] = topRadius
            radii[4] = bottomRadius
            radii[5] = bottomRadius
            radii[6] = bottomRadius
            radii[7] = bottomRadius

            path.reset()
            path.addRoundRect(rect, radii, Path.Direction.CW)
            canvas.drawPath(path, surfacePaint)

            // Keep the shared chapter surface readable while using the active theme outline.
            val hasNextChapter = position < adapter.itemCount - 1 &&
                adapter.getItem(position + 1) is ChapterItem
            if (hasNextChapter) {
                val dividerY = child.bottom.toFloat()
                canvas.drawLine(
                    rect.left + 20.dpToPx,
                    dividerY,
                    rect.right - 20.dpToPx,
                    dividerY,
                    dividerPaint,
                )
            }
        }
    }

}
