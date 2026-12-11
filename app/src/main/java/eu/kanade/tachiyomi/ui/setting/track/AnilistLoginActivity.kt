package eu.kanade.tachiyomi.ui.setting.track

import android.net.Uri
import androidx.lifecycle.lifecycleScope
import eu.kanade.tachiyomi.util.system.launchIO

class AnilistLoginActivity : BaseOAuthLoginActivity() {

    override fun handleResult(data: Uri?) {
        // Support both the existing Ryko reader callback and the callback used by
        // the uploaded AniList/social app. AniList returns the access token in
        // the URI fragment for implicit OAuth.
        val fragmentParameters = data?.fragment.orEmpty()
            .split("&")
            .mapNotNull { parameter ->
                val separator = parameter.indexOf('=')
                if (separator <= 0) {
                    null
                } else {
                    val key = parameter.substring(0, separator)
                    val value = Uri.decode(parameter.substring(separator + 1))
                    key to value
                }
            }
            .toMap()

        val accessToken = fragmentParameters["access_token"]
            ?.takeIf { it.isNotBlank() }
            ?: data?.getQueryParameter("access_token")?.takeIf { it.isNotBlank() }

        if (accessToken == null) {
            // Do not log out an already connected account if the browser is
            // cancelled or AniList returns an OAuth error.
            returnToSettings()
            return
        }

        lifecycleScope.launchIO {
            trackManager.aniList.login(accessToken)
            returnToSettings()
        }
    }
}
