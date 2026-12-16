package eu.kanade.tachiyomi.ui.manga.chapter

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.view.View
import androidx.core.animation.doOnEnd
import androidx.core.animation.doOnStart
import androidx.core.view.isVisible
import androidx.core.widget.TextViewCompat
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.databinding.ChaptersItemBinding
import eu.kanade.tachiyomi.domain.manga.models.Manga
import eu.kanade.tachiyomi.ui.manga.MangaDetailsAdapter
import eu.kanade.tachiyomi.util.chapter.ChapterUtil
import eu.kanade.tachiyomi.util.chapter.ChapterUtil.Companion.preferredChapterName
import eu.kanade.tachiyomi.util.isLocal
import eu.kanade.tachiyomi.util.system.dpToPx
import eu.kanade.tachiyomi.util.system.getResourceColor
import eu.kanade.tachiyomi.util.system.isInNightMode
import ryko.i18n.MR
import ryko.util.lang.getString
import android.R as AR

class ChapterHolder(
    view: View,
    private val adapter: MangaDetailsAdapter,
) : BaseChapterHolder(view, adapter) {

    private val binding = ChaptersItemBinding.bind(view)
    private var localSource = false

    init {
        binding.markReadButton.setOnClickListener {
            adapter.controller.markChapterReadFromButton(flexibleAdapterPosition)
        }
        binding.readChapterButton.setOnClickListener {
            adapter.controller.openChapterFromButton(flexibleAdapterPosition, it)
        }
        binding.downloadButton.downloadButton.setOnLongClickListener {
            adapter.delegate.startDownloadRange(flexibleAdapterPosition)
            true
        }
    }

    fun bind(item: ChapterItem, manga: Manga) {
        val chapter = item.chapter
        val showCatalogueActions = adapter.controller.shouldShowEmbeddedChapterActions()
        binding.chapterActions.isVisible = showCatalogueActions
        binding.markReadButton.setImageResource(
            if (item.read) R.drawable.ic_check_circle_24dp else R.drawable.ic_check_box_outline_blank_24dp,
        )
        binding.markReadButton.contentDescription = if (item.read) "Mark chapter as unread" else "Mark chapter as read"
        val isLocked = item.isLocked
        applyChapterForeground()
        itemView.transitionName = "details chapter ${chapter.id ?: 0L} transition"
        binding.chapterTitle.text =
            chapter.preferredChapterName(itemView.context, manga, adapter.preferences)

        binding.downloadButton.downloadButton.isVisible = !manga.isLocal() && !isLocked
        localSource = manga.isLocal()

        ChapterUtil.setTextViewForChapter(binding.chapterTitle, item, hideStatus = isLocked)

        val statuses = mutableListOf<String>()

        ChapterUtil.relativeDate(chapter)?.let { statuses.add(it) }

        val showPagesLeft = !chapter.read && chapter.last_page_read > 0 && !isLocked

        if (showPagesLeft) {
            statuses.add(
                itemView.context.getString(
                    MR.strings.page_x_of_y,
                    chapter.last_page_read + 1,
                    chapter.pages_left + chapter.last_page_read,
                ),
            )
        }

        if (chapter.scanlator?.isNotBlank() == true) {
            statuses.add(chapter.scanlator!!)
        }

        if (binding.frontView.translationX == 0f) {
            binding.read.setImageResource(
                if (item.read) R.drawable.ic_eye_off_24dp else R.drawable.ic_eye_24dp,
            )
            binding.bookmark.setImageResource(
                if (item.bookmark) R.drawable.ic_bookmark_off_24dp else R.drawable.ic_bookmark_24dp,
            )
        }
        ChapterUtil.setTextViewForChapter(
            binding.chapterScanlator,
            item,
            showBookmark = false,
            hideStatus = isLocked,
            isDetails = true,
        )
        binding.chapterScanlator.text = statuses.joinToString(" • ")

        val status = when {
            adapter.isSelected(flexibleAdapterPosition) -> Download.State.CHECKED
            else -> item.status
        }

        notifyStatus(status, item.isLocked, item.progress)
        resetFrontView()
        if (flexibleAdapterPosition == 1) {
            if (!adapter.hasShownSwipeTut.get()) showSlideAnimation()
        }
    }

    /**
     * Applies a themed row foreground. The shared chapter surface and its
     * separators are rendered by ChapterGroupDecoration.
     */
    private fun applyChapterForeground() {
        val selectedColor = itemView.context.getResourceColor(R.attr.colorPrimaryContainer)
        val states = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_selected), GradientDrawable().apply {
                setColor(selectedColor)
            })
            addState(intArrayOf(android.R.attr.state_activated), GradientDrawable().apply {
                setColor(selectedColor)
            })
            addState(intArrayOf(), GradientDrawable().apply {
                setColor(android.graphics.Color.TRANSPARENT)
            })
        }
        binding.frontView.isSelected = itemView.isSelected
        binding.frontView.isActivated = itemView.isActivated
        binding.frontView.background = RippleDrawable(
            ColorStateList.valueOf(itemView.context.getResourceColor(R.attr.colorControlHighlight)),
            states,
            GradientDrawable().apply { setColor(android.graphics.Color.WHITE) },
        )
    }

    private fun showSlideAnimation() {
        val slide = 100f.dpToPx
        val animatorSet = AnimatorSet()
        val anim1 = slideAnimation(0f, slide)
        anim1.startDelay = 1000
        anim1.doOnStart { binding.startView.isVisible = true }
        val anim2 = slideAnimation(slide, -slide)
        anim2.duration = 600
        anim2.startDelay = 500
        anim2.addUpdateListener {
            if (binding.startView.isVisible && binding.frontView.translationX <= 0) {
                binding.startView.isVisible = false
                binding.endView.isVisible = true
            }
        }
        val anim3 = slideAnimation(-slide, 0f)
        anim3.startDelay = 750
        animatorSet.playSequentially(anim1, anim2, anim3)
        animatorSet.doOnEnd { adapter.hasShownSwipeTut.set(true) }
        animatorSet.start()
    }

    private fun slideAnimation(from: Float, to: Float): ObjectAnimator {
        return ObjectAnimator.ofFloat(binding.frontView, View.TRANSLATION_X, from, to)
            .setDuration(300)
    }

    override fun getFrontView(): View {
        return binding.frontView
    }

    override fun getRearEndView(): View {
        return binding.endView
    }

    override fun getRearStartView(): View {
        return binding.startView
    }

    private fun resetFrontView() {
        if (binding.frontView.translationX != 0f) {
            itemView.post {
                androidx.transition.TransitionManager.endTransitions(adapter.recyclerView)
                adapter.notifyItemChanged(flexibleAdapterPosition)
            }
        }
    }

    private fun rykoAccentColor(): Int {
        val context = itemView.context
        val isDark = context.isInNightMode()
        val palette = when (adapter.preferences.rykoAccent().get()) {
            "PINK" -> if (isDark) 0xFFFFB1C8.toInt() else 0xFFB00050.toInt()
            "BLUE" -> if (isDark) 0xFFADC6FF.toInt() else 0xFF005AC1.toInt()
            "GREEN" -> if (isDark) 0xFF80D99A.toInt() else 0xFF006D3A.toInt()
            "PURPLE" -> if (isDark) 0xFFD0BCFF.toInt() else 0xFF6750A4.toInt()
            "ORANGE" -> if (isDark) 0xFFFFB95F.toInt() else 0xFF8B5000.toInt()
            "TEAL" -> if (isDark) 0xFF80D5C9.toInt() else 0xFF006A60.toInt()
            "RED" -> if (isDark) 0xFFFFB4AB.toInt() else 0xFFBA1A1A.toInt()
            "INDIGO" -> if (isDark) 0xFFC4C0FF.toInt() else 0xFF4F46A5.toInt()
            "AMBER" -> if (isDark) 0xFFE9C349.toInt() else 0xFF765B00.toInt()
            "CYAN" -> if (isDark) 0xFF4FD8EB.toInt() else 0xFF006874.toInt()
            else -> if (isDark) 0xFFB1D18A.toInt() else 0xFF4C662B.toInt()
        }
        return if (adapter.preferences.rykoDynamicColors().get()) {
            context.getResourceColor(R.attr.colorPrimary)
        } else {
            palette
        }
    }

    fun notifyStatus(status: Download.State, locked: Boolean, progress: Int, animated: Boolean = false) = with(binding.downloadButton.downloadButton) {
        rykoAccentColor()?.let {
            binding.startView.backgroundTintList = ColorStateList.valueOf(it)
            binding.bookmark.imageTintList = ColorStateList.valueOf(
                context.getResourceColor(AR.attr.textColorPrimaryInverse),
            )
            TextViewCompat.setCompoundDrawableTintList(
                binding.chapterTitle,
                ColorStateList.valueOf(it),
            )
            accentColor = it
        }
        if (locked) {
            isVisible = false
            return
        }
        isVisible = !localSource
        setDownloadStatus(status, progress, animated)
    }
}
