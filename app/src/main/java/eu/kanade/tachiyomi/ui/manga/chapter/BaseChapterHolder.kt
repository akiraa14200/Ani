package eu.kanade.tachiyomi.ui.manga.chapter

import android.view.View
import androidx.appcompat.widget.PopupMenu
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.ui.base.holder.BaseFlexibleViewHolder
import ryko.i18n.MR
import ryko.util.lang.getString

open class BaseChapterHolder(
    view: View,
    private val adapter: BaseChapterAdapter<*>,
) : BaseFlexibleViewHolder(view, adapter) {

    init {
        view.findViewById<View>(R.id.download_button)?.setOnClickListener { downloadOrRemoveMenu(it) }
    }

    internal fun downloadOrRemoveMenu(downloadButton: View, extraChapter: Chapter? = null, extraStatus: Download.State? = null) {
        val chapter = adapter.getItem(flexibleAdapterPosition) as? BaseChapterItem<*, *> ?: return

        val chapterStatus = extraStatus ?: chapter.status
        if (chapterStatus == Download.State.NOT_DOWNLOADED || chapterStatus == Download.State.ERROR) {
            if (extraChapter != null) {
                (adapter.baseDelegate as? BaseChapterAdapter.GroupedDownloadInterface)
                    ?.downloadChapter(flexibleAdapterPosition, extraChapter)
            } else {
                adapter.baseDelegate.downloadChapter(flexibleAdapterPosition)
            }
        } else {
            downloadButton.post {
                // Restore Yokai's download-state menu anchored to the download control.
                val popup = PopupMenu(downloadButton.context, downloadButton)
                popup.menuInflater.inflate(R.menu.chapter_download, popup.menu)
                popup.menu.findItem(R.id.action_start).isVisible = chapterStatus == Download.State.QUEUE
                if (chapterStatus != Download.State.DOWNLOADED) {
                    popup.menu.findItem(R.id.action_delete).title =
                        downloadButton.context.getString(MR.strings.cancel)
                }
                popup.setOnMenuItemClickListener { menuItem ->
                    when (menuItem.itemId) {
                        R.id.action_delete -> {
                            if (extraChapter != null) {
                                (adapter.baseDelegate as? BaseChapterAdapter.GroupedDownloadInterface)
                                    ?.downloadChapter(flexibleAdapterPosition, extraChapter)
                            } else {
                                adapter.baseDelegate.downloadChapter(flexibleAdapterPosition)
                            }
                        }
                        R.id.action_start -> {
                            if (extraChapter != null) {
                                (adapter.baseDelegate as? BaseChapterAdapter.GroupedDownloadInterface)
                                    ?.startDownloadNow(flexibleAdapterPosition, extraChapter)
                            } else {
                                adapter.baseDelegate.startDownloadNow(flexibleAdapterPosition)
                            }
                        }
                    }
                    true
                }
                popup.show()
            }
        }
    }
}
