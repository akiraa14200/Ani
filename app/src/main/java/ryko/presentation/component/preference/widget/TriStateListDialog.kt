package ryko.presentation.component.preference.widget

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.DisabledByDefault
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ryko.i18n.MR
import dev.icerock.moko.resources.compose.stringResource

private enum class State {
    CHECKED, INVERSED, UNCHECKED
}

@Composable
fun <T> TriStateListDialog(
    title: String,
    message: String? = null,
    items: List<T>,
    initialChecked: List<T>,
    initialInversed: List<T>,
    itemLabel: @Composable (T) -> String,
    onDismissRequest: () -> Unit,
    onValueChanged: (newIncluded: List<T>, newExcluded: List<T>) -> Unit,
) {
    val selected = remember {
        items.map {
            when (it) {
                in initialChecked -> State.CHECKED
                in initialInversed -> State.INVERSED
                else -> State.UNCHECKED
            }
        }.toMutableStateList()
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            if (message != null) {
                Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                "Tap a category to cycle: included, excluded, or unrestricted.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Box {
                val listState = rememberLazyListState()
                LazyColumn(state = listState, modifier = Modifier.heightIn(max = 420.dp)) {
                    itemsIndexed(items = items) { index, item ->
                        val state = selected[index]
                        Row(
                            modifier = Modifier
                                .clip(MaterialTheme.shapes.large)
                                .clickable {
                                    selected[index] = when (state) {
                                        State.UNCHECKED -> State.CHECKED
                                        State.CHECKED -> State.INVERSED
                                        State.INVERSED -> State.UNCHECKED
                                    }
                                }
                                .defaultMinSize(minHeight = 56.dp)
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                modifier = Modifier.padding(end = 16.dp),
                                imageVector = when (state) {
                                    State.UNCHECKED -> Icons.Rounded.CheckBoxOutlineBlank
                                    State.CHECKED -> Icons.Rounded.CheckBox
                                    State.INVERSED -> Icons.Rounded.DisabledByDefault
                                },
                                tint = if (state == State.UNCHECKED) LocalContentColor.current else MaterialTheme.colorScheme.primary,
                                contentDescription = when (state) {
                                    State.UNCHECKED -> stringResource(MR.strings.not_selected)
                                    State.CHECKED -> stringResource(MR.strings.selected)
                                    State.INVERSED -> stringResource(MR.strings.disabled)
                                },
                            )
                            Text(itemLabel(item), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismissRequest) { Text("Cancel") }
                FilledTonalButton(
                    onClick = {
                        val included = items.mapIndexedNotNull { index, item ->
                            if (selected[index] == State.CHECKED) item else null
                        }
                        val excluded = items.mapIndexedNotNull { index, item ->
                            if (selected[index] == State.INVERSED) item else null
                        }
                        onValueChanged(included, excluded)
                    },
                ) { Text("Apply") }
            }
        }
    }
}
