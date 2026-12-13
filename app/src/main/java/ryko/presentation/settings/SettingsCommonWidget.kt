package ryko.presentation.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.util.fastForEachIndexed
import eu.kanade.tachiyomi.core.storage.preference.collectAsState
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.util.compose.LocalBackPress
import eu.kanade.tachiyomi.util.compose.LocalDialogHostState
import eu.kanade.tachiyomi.util.compose.currentOrThrow
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import uy.kohesive.injekt.injectLazy
import ryko.presentation.AppBarType
import ryko.presentation.RykoScaffold
import ryko.presentation.component.Gap
import ryko.presentation.component.preference.Preference
import ryko.presentation.component.preference.PreferenceItem
import ryko.presentation.component.preference.widget.PreferenceGroupHeader
import ryko.presentation.core.JayAppBarScrollBehavior
import ryko.presentation.core.drawVerticalScrollbar
import ryko.presentation.core.enterAlwaysCollapsedAppBarScrollBehavior

@Composable
fun SettingsScaffold(
    title: String,
    appBarType: AppBarType,
    appBarActions: @Composable RowScope.() -> Unit = {},
    appBarScrollBehavior: JayAppBarScrollBehavior? = null,
    snackbarHost: @Composable () -> Unit = {},
    textFieldState: TextFieldState? = null,
    searchResult: @Composable (ColumnScope.() -> Unit)? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    val onBackPress = LocalBackPress.currentOrThrow
    val alertDialog = LocalDialogHostState.currentOrThrow
    RykoScaffold(
        onNavigationIconClicked = onBackPress,
        title = title,
        appBarType = appBarType,
        actions = appBarActions,
        scrollBehavior = appBarScrollBehavior,
        snackbarHost = snackbarHost,
        textFieldState = textFieldState,
        searchResult = searchResult,
    ) { innerPadding ->
        content(innerPadding)
        alertDialog.value?.invoke()
    }
}

@Composable
fun SettingsScaffold(
    title: String,
    appBarType: AppBarType? = null,
    appBarActions: @Composable RowScope.() -> Unit = {},
    itemsProvider: @Composable () -> List<Preference>,
    textFieldState: TextFieldState? = null,
    searchResult: @Composable (ColumnScope.() -> Unit)? = null,
) {
    val preferences: PreferencesHelper by injectLazy()
    val useLargeAppBar by preferences.useLargeToolbar().collectAsState()
    val listState = rememberLazyListState()
    SettingsScaffold(
        title = title,
        appBarType = appBarType ?: if (useLargeAppBar) AppBarType.LARGE else AppBarType.SMALL,
        appBarActions = appBarActions,
        appBarScrollBehavior = if (useLargeAppBar) enterAlwaysCollapsedAppBarScrollBehavior(listState) else null,
        textFieldState = textFieldState,
        searchResult = searchResult,
    ) { innerPadding ->
        PreferenceScreen(
            items = itemsProvider(),
            listState = listState,
            contentPadding = innerPadding,
        )
    }
}

@Composable
fun PreferenceScreen(
    items: List<Preference>,
    listState: LazyListState,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    val highlightKey = ComposableSettings.highlightKey
    if (highlightKey != null) {
        LaunchedEffect(Unit) {
            val i = items.findHighlightedIndex(highlightKey)
            if (i >= 0) {
                delay(0.5.seconds)
                listState.animateScrollToItem(i)
            }
            ComposableSettings.highlightKey = null
        }
    }
    LazyColumn(
        modifier = modifier.drawVerticalScrollbar(listState),
        contentPadding = PaddingValues(
            start = 16.dp,
            top = contentPadding.calculateTopPadding() + 12.dp,
            end = 16.dp,
            bottom = contentPadding.calculateBottomPadding() + 28.dp,
        ),
        state = listState,
    ) {
        items.fastForEachIndexed { index, preference ->
            when (preference) {
                is Preference.PreferenceGroup -> {
                    if (!preference.enabled) return@fastForEachIndexed
                    item {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            PreferenceGroupHeader(title = preference.title)
                            preference.preferenceItems.forEachIndexed { rowIndex, item ->
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = when {
                                        preference.preferenceItems.size == 1 -> RoundedCornerShape(18.dp)
                                        rowIndex == 0 -> RoundedCornerShape(
                                            topStart = 18.dp, topEnd = 18.dp,
                                            bottomEnd = 6.dp, bottomStart = 6.dp,
                                        )
                                        rowIndex == preference.preferenceItems.lastIndex -> RoundedCornerShape(
                                            topStart = 6.dp, topEnd = 6.dp,
                                            bottomEnd = 18.dp, bottomStart = 18.dp,
                                        )
                                        else -> RoundedCornerShape(6.dp)
                                    },
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                ) {
                                    PreferenceItem(item = item, highlightKey = highlightKey)
                                }
                                if (rowIndex != preference.preferenceItems.lastIndex) {
                                    Gap(padding = 3.dp)
                                }
                            }
                        }
                    }
                    item { if (index < items.lastIndex) Gap(padding = 18.dp) }
                }
                is Preference.PreferenceItem<*> -> item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ) {
                        PreferenceItem(item = preference, highlightKey = highlightKey)
                    }
                }
            }
        }
    }
}

private fun List<Preference>.findHighlightedIndex(highlightKey: String): Int {
    return flatMap {
        if (it is Preference.PreferenceGroup) {
            buildList<String?> {
                add(null)
                addAll(it.preferenceItems.map { groupItem -> groupItem.title })
                add(null)
            }
        } else {
            listOf(it.title)
        }
    }.indexOfFirst { it == highlightKey }
}
