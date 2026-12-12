package ryko.presentation.settings.screen

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.FragmentActivity
import androidx.biometric.BiometricPrompt
import dev.icerock.moko.resources.StringResource
import eu.kanade.tachiyomi.core.security.SecurityPreferences
import eu.kanade.tachiyomi.core.storage.preference.collectAsState
import androidx.compose.runtime.getValue
import eu.kanade.tachiyomi.data.preference.PreferenceValues
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.ui.security.SecureActivityDelegate
import eu.kanade.tachiyomi.util.system.AuthenticatorUtil
import eu.kanade.tachiyomi.util.system.AuthenticatorUtil.isAuthenticationSupported
import eu.kanade.tachiyomi.util.system.AuthenticatorUtil.startAuthentication
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentMap
import kotlinx.collections.immutable.toPersistentList
import ryko.i18n.MR
import ryko.presentation.component.preference.Preference
import ryko.presentation.settings.ComposableSettings
import ryko.util.lang.getString
import uy.kohesive.injekt.injectLazy

object SettingsSecurityScreen : ComposableSettings() {
    private fun readResolve(): Any = SettingsSecurityScreen

    @Composable
    override fun getTitleRes(): StringResource = MR.strings.security

    @Composable
    override fun getPreferences(): List<Preference> {
        val context = LocalContext.current
        val activity = context as? FragmentActivity
        val securityPreferences: SecurityPreferences by injectLazy()
        val preferences: PreferencesHelper by injectLazy()
        val authenticationSupported = context.isAuthenticationSupported()
        val biometricsEnabled by securityPreferences.useBiometrics().collectAsState()

        val appLockItems = buildList {
            if (authenticationSupported) {
                add(
                    Preference.PreferenceItem.SwitchPreference(
                        pref = securityPreferences.useBiometrics(),
                        title = context.getString(MR.strings.lock_with_biometrics),
                        subtitle = "Require device authentication before opening Ryko",
                        onValueChanged = { enabled ->
                            if (activity == null) {
                                true
                            } else {
                                activity.startAuthentication(
                                    title = context.getString(MR.strings.lock_with_biometrics),
                                    confirmationRequired = false,
                                    callback = object : AuthenticatorUtil.AuthenticationCallback() {
                                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                                            super.onAuthenticationSucceeded(result)
                                            securityPreferences.useBiometrics().set(enabled)
                                        }

                                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                                            super.onAuthenticationError(errorCode, errString)
                                            activity.toast(errString.toString())
                                        }
                                    },
                                )
                                false
                            }
                        },
                    ),
                )
                if (biometricsEnabled) {
                    add(
                        Preference.PreferenceItem.ListPreference(
                            pref = preferences.lockAfter(),
                            title = context.getString(MR.strings.lock_when_idle),
                            subtitle = "Choose when Ryko should lock after inactivity",
                            entries = listOf(0, 2, 5, 10, 20, 30, 60, 90, 120, -1)
                                .associateWith { minutes ->
                                    when (minutes) {
                                        0 -> context.getString(MR.strings.always)
                                        -1 -> context.getString(MR.strings.never)
                                        else -> context.getString(MR.plurals.after_minutes, minutes, minutes)
                                    }
                                }
                                .toPersistentMap(),
                        ),
                    )
                }
            }
        }

        val privacyItems = persistentListOf(
            Preference.PreferenceItem.SwitchPreference(
                pref = preferences.hideNotificationContent(),
                title = context.getString(MR.strings.hide_notification_content),
                subtitle = "Hide private details in Ryko notifications",
            ),
        )

        val screenProtectionItems = persistentListOf(
            Preference.PreferenceItem.ListPreference(
                pref = preferences.secureScreen(),
                title = context.getString(MR.strings.secure_screen),
                subtitle = "Control when screenshots and screen recording are blocked",
                entries = PreferenceValues.SecureScreenMode.entries
                    .associateWith { context.getString(it.titleResId) }
                    .toPersistentMap(),
                onValueChanged = { mode ->
                    preferences.secureScreen().set(mode)
                    SecureActivityDelegate.setSecure(activity)
                    false
                },
            ),
            Preference.PreferenceItem.InfoPreference(
                title = context.getString(MR.strings.secure_screen_summary),
            ),
        )

        return buildList {
            if (appLockItems.isNotEmpty()) {
                add(
                    Preference.PreferenceGroup(
                        title = "App lock",
                        preferenceItems = appLockItems.toPersistentList(),
                    ),
                )
            }
            add(
                Preference.PreferenceGroup(
                    title = "Privacy",
                    preferenceItems = privacyItems,
                ),
            )
            add(
                Preference.PreferenceGroup(
                    title = "Screen protection",
                    preferenceItems = screenProtectionItems,
                ),
            )
        }.toPersistentList()
    }
}
