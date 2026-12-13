package eu.kanade.tachiyomi.ui.manga

import android.content.Context
import android.graphics.Canvas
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

    private val horizontalInset = 8.dpToPx.toFloat()
    private val outerRadius = 20.dpToPx.toFloat()
    private val dividerInset = 16.dpToPx.toFloat()

    private val surfacePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getResourceColor(R.attr.colorSurfaceContainerLow)
        style = Paint.Style.FILL
    }
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getResourceColor(R.attr.colorOutlineVariant)
        strokeWidth = 1.dpToPx.toFloat()
    }

    private val rect = RectF()
    private val path = Path()
    private val radii = FloatArray(8)

    override fun onDraw(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        for (index in 0 until parent.childCount) {
            val child = parent.getChildAt(index)
            val position = parent.getChildAdapterPosition(child)
            if (position == RecyclerView.NO_POSITION || adapter.getItem(position) !is ChapterItem) continue

            val first = position == 0 || adapter.getItem(position - 1) !is ChapterItem
            val last = position == adapter.itemCount - 1 ||
                adapter.getItem(position + 1) !is ChapterItem

            rect.set(
                child.left + horizontalInset,
                child.top.toFloat(),
                child.right - horizontalInset,
                child.bottom.toFloat(),
            )
            val topRadius = if (first) outerRadius else 0f
            val bottomRadius = if (last) outerRadius else 0f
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
        }
    }

    override fun onDrawOver(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        for (index in 0 until parent.childCount - 1) {
            val child = parent.getChildAt(index)
            val next = parent.getChildAt(index + 1)
            val position = parent.getChildAdapterPosition(child)
            val nextPosition = parent.getChildAdapterPosition(next)
            if (position == RecyclerView.NO_POSITION ||
                nextPosition != position + 1 ||
                adapter.getItem(position) !is ChapterItem ||
                adapter.getItem(nextPosition) !is ChapterItem
            ) continue

            val y = child.bottom.toFloat()
            canvas.drawLine(
                child.left + horizontalInset + dividerInset,
                y,
                child.right - horizontalInset - dividerInset,
                y,
                dividerPaint,
            )
        }
    }
}
