package eu.kanade.tachiyomi.core.storage

import android.content.Context
import ryko.i18n.MR
import ryko.util.lang.getString
import java.io.File

class AndroidStorageFolderProvider(
    private val context: Context,
) : FolderProvider {

    // App-specific external storage works without broad storage permissions on modern Android.
    // Users can select a shared folder through the one-time Storage Access Framework picker.
    override fun directory(): File {
        val parent = context.getExternalFilesDir(null) ?: context.filesDir
        return File(parent, context.getString(MR.strings.app_normalized_name)).apply {
            if (!exists()) mkdirs()
        }
    }

    override fun path(): String = directory().toURI().toString()
}
