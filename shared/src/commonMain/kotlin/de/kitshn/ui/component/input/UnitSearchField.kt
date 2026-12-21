package de.kitshn.ui.component.input

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuBoxScope
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.VisualTransformation
import de.kitshn.repo.UnitRepo
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import org.koin.compose.koinInject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BaseUnitSearchField(
    modifier: Modifier = Modifier,
    dropdownMenuModifier: Modifier = Modifier,
    value: String?,
    onValueChange: (String?) -> Unit,
    onSelect: () -> Unit,
    content: @Composable ExposedDropdownMenuBoxScope.(
        modifier: Modifier,
        value: String,
        onValueChange: (value: String) -> Unit
    ) -> Unit
) {
    val unitRepo = koinInject<UnitRepo>()

    var isExpanded by remember { mutableStateOf(false) }
    var searchText by rememberSaveable { mutableStateOf("") }
    var fromDropdown by remember { mutableStateOf(false) }
    var isFocused by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        unitRepo.sync()
    }

    // fromDropdown is a key so picking an entry that equals the typed text still clears the list (#432)
    val unitList by remember(searchText, fromDropdown) {
        if (searchText.isBlank() || fromDropdown) flowOf(emptyList())
        else unitRepo.search(searchText).map { it.take(DROPDOWN_RESULT_LIMIT) }
    }.collectAsState(emptyList())

    // results can arrive after focus moved on (e.g. once a sync finishes), don't reopen then
    LaunchedEffect(unitList) {
        if (unitList.isNotEmpty() && isFocused) isExpanded = true
    }

    ExposedDropdownMenuBox(
        modifier = dropdownMenuModifier,
        expanded = isExpanded,
        onExpandedChange = { isExpanded = it }
    ) {
        content(
            modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable, true)
                .onFocusChanged {
                    isFocused = it.isFocused
                    if (!it.isFocused) isExpanded = false
                },
            value ?: searchText
        ) {
            fromDropdown = false
            searchText = it
            onValueChange(it)
        }

        if (unitList.isNotEmpty()) ExposedDropdownMenu(
            modifier = Modifier.exposedDropdownSize(true),
            expanded = isExpanded,
            onDismissRequest = { isExpanded = false }
        ) {
            unitList.forEach {
                DropdownMenuItem(
                    text = { Text(it.name) },
                    onClick = {
                        fromDropdown = true
                        searchText = it.name
                        onValueChange(it.name)
                        isExpanded = false
                        onSelect()
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OutlinedUnitSearchField(
    value: String?,
    onValueChange: (String?) -> Unit,
    onSelect: () -> Unit,
    dropdownMenuModifier: Modifier,
    modifier: Modifier = Modifier,
    textStyle: TextStyle = LocalTextStyle.current,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    prefix: @Composable (() -> Unit)? = null,
    suffix: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    isError: Boolean = false,
    shape: Shape = OutlinedTextFieldDefaults.shape,
    colors: TextFieldColors = OutlinedTextFieldDefaults.colors()
) = BaseUnitSearchField(
    modifier = modifier,
    dropdownMenuModifier = dropdownMenuModifier,
    value = value,
    onValueChange = onValueChange,
    onSelect = onSelect
) { mdf, v, vc ->
    OutlinedTextField(
        value = v,
        modifier = mdf,
        enabled = true,
        readOnly = false,
        singleLine = true,
        textStyle = textStyle,
        label = label,
        placeholder = placeholder,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        prefix = prefix,
        suffix = suffix,
        supportingText = supportingText,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        isError = isError,
        shape = shape,
        colors = colors,
        onValueChange = vc
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnitSearchField(
    value: String?,
    onValueChange: (String?) -> Unit,
    onSelect: () -> Unit,
    dropdownMenuModifier: Modifier,
    modifier: Modifier = Modifier,
    textStyle: TextStyle = LocalTextStyle.current,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    prefix: @Composable (() -> Unit)? = null,
    suffix: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    isError: Boolean = false,
    shape: Shape = TextFieldDefaults.shape,
    colors: TextFieldColors = TextFieldDefaults.colors()
) = BaseUnitSearchField(
    modifier = modifier,
    dropdownMenuModifier = dropdownMenuModifier,
    value = value,
    onValueChange = onValueChange,
    onSelect = onSelect
) { mdf, v, vc ->
    TextField(
        value = v,
        modifier = mdf,
        enabled = true,
        readOnly = false,
        singleLine = true,
        textStyle = textStyle,
        label = label,
        placeholder = placeholder,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        prefix = prefix,
        suffix = suffix,
        supportingText = supportingText,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        isError = isError,
        shape = shape,
        colors = colors,
        onValueChange = vc
    )
}
