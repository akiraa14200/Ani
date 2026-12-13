package eu.kanade.tachiyomi.ui.manga.chapter

import android.view.View
import com.google.android.material.dialog.MaterialAlertDialogBuilder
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
                val context = downloadButton.context
                val builder = MaterialAlertDialogBuilder(context)
                    .setTitle(chapter.chapter.name)

                when (chapterStatus) {
                    Download.State.QUEUE -> {
                        builder
                            .setPositiveButton(context.getString(MR.strings.start_downloading_now)) { _, _ ->
                                if (extraChapter != null) {
                                    (adapter.baseDelegate as? BaseChapterAdapter.GroupedDownloadInterface)
                                        ?.startDownloadNow(flexibleAdapterPosition, extraChapter)
                                } else {
                                    adapter.baseDelegate.startDownloadNow(flexibleAdapterPosition)
                                }
                            }
                            .setNegativeButton(context.getString(MR.strings.cancel)) { _, _ ->
                                if (extraChapter != null) {
                                    (adapter.baseDelegate as? BaseChapterAdapter.GroupedDownloadInterface)
                                        ?.downloadChapter(flexibleAdapterPosition, extraChapter)
                                } else {
                                    adapter.baseDelegate.downloadChapter(flexibleAdapterPosition)
                                }
                            }
                    }
                    Download.State.DOWNLOADED -> {
                        builder
                            .setPositiveButton(context.getString(MR.strings.remove_download)) { _, _ ->
                                if (extraChapter != null) {
                                    (adapter.baseDelegate as? BaseChapterAdapter.GroupedDownloadInterface)
                                        ?.downloadChapter(flexibleAdapterPosition, extraChapter)
                                } else {
                                    adapter.baseDelegate.downloadChapter(flexibleAdapterPosition)
                                }
                            }
                            .setNegativeButton(context.getString(MR.strings.cancel), null)
                    }
                    else -> {
                        builder
                            .setPositiveButton(context.getString(MR.strings.cancel)) { _, _ ->
                                if (extraChapter != null) {
                                    (adapter.baseDelegate as? BaseChapterAdapter.GroupedDownloadInterface)
                                        ?.downloadChapter(flexibleAdapterPosition, extraChapter)
                                } else {
                                    adapter.baseDelegate.downloadChapter(flexibleAdapterPosition)
                                }
                            }
                            .setNegativeButton(context.getString(MR.strings.cancel), null)
                    }
                }
                builder.show()
            }
        }
    }
}
