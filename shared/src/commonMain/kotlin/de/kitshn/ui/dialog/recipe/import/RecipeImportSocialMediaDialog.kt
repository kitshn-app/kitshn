package de.kitshn.ui.dialog.recipe.import

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Flare
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Receipt
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import com.eygraber.compose.placeholder.PlaceholderHighlight
import com.eygraber.compose.placeholder.placeholder
import com.eygraber.compose.placeholder.shimmer
import com.multiplatform.webview.web.LoadingState
import com.multiplatform.webview.web.WebView
import com.multiplatform.webview.web.rememberWebViewNavigator
import com.multiplatform.webview.web.rememberWebViewState
import de.kitshn.KitshnViewModel
import de.kitshn.Platforms
import de.kitshn.api.tandoor.TandoorApiException
import de.kitshn.api.tandoor.TandoorRequestStateState
import de.kitshn.api.tandoor.model.recipe.TandoorRecipe
import de.kitshn.platformDetails
import de.kitshn.socialimport.captureSocialMediaPageSnapshot
import de.kitshn.ui.component.icons.IconWithState
import de.kitshn.ui.component.loading.AnimatedContainedLoadingIndicator
import de.kitshn.ui.dialog.AdaptiveFullscreenDialog
import de.kitshn.ui.dialog.select.SelectAIProviderDialog
import de.kitshn.ui.dialog.select.rememberSelectAIProviderDialogState
import de.kitshn.ui.handleTandoorRequestState
import de.kitshn.ui.message.dialogContent
import de.kitshn.viewmodel.SocialMediaImportError
import de.kitshn.viewmodel.SocialMediaImportEvent
import de.kitshn.viewmodel.SocialMediaImportHint
import de.kitshn.viewmodel.SocialMediaImportStep
import de.kitshn.viewmodel.SocialMediaImportViewModel
import kitshn.shared.generated.resources.Res
import kitshn.shared.generated.resources.action_abort
import kitshn.shared.generated.resources.action_import
import kitshn.shared.generated.resources.common_ai_provider
import kitshn.shared.generated.resources.common_recipe_url
import kitshn.shared.generated.resources.error_social_media_no_ai_provider
import kitshn.shared.generated.resources.message_tandoor_timeout
import kitshn.shared.generated.resources.message_tandoor_unreachable
import kitshn.shared.generated.resources.recipe_creation_type_import_social_media_disclaimer
import kitshn.shared.generated.resources.recipe_creation_type_import_social_media_label
import kitshn.shared.generated.resources.social_media_import_create_recipe
import kitshn.shared.generated.resources.social_media_import_edit_prompt
import kitshn.shared.generated.resources.social_media_import_hint_author_comment
import kitshn.shared.generated.resources.social_media_import_hint_little_text
import kitshn.shared.generated.resources.social_media_import_hint_no_recipe_found
import kitshn.shared.generated.resources.social_media_import_hint_only_preview
import kitshn.shared.generated.resources.social_media_import_needs_interaction
import kitshn.shared.generated.resources.social_media_import_reading
import kitshn.shared.generated.resources.social_media_import_prompt_description
import kitshn.shared.generated.resources.social_media_import_prompt_label
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun rememberRecipeImportSocialMediaDialogState(
    viewModel: SocialMediaImportViewModel = koinViewModel()
): RecipeImportSocialMediaDialogState {
    return remember(viewModel) {
        RecipeImportSocialMediaDialogState(viewModel)
    }
}

class RecipeImportSocialMediaDialogState(
    internal val viewModel: SocialMediaImportViewModel,
    val shown: MutableState<Boolean> = mutableStateOf(false)
) {
    /** @param autoFetch read the post right away (shared links) */
    fun open(url: String = "", autoFetch: Boolean = false) {
        viewModel.open(url, autoFetch)
        shown.value = true
    }

    fun dismiss() {
        viewModel.close()
        shown.value = false
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RecipeImportSocialMediaDialog(
    vm: KitshnViewModel,
    state: RecipeImportSocialMediaDialogState,
    onViewRecipe: (recipe: TandoorRecipe) -> Unit = { },
    /** the post links to a recipe website (Pinterest), import that with the URL import */
    onImportWebsite: (url: String) -> Unit = { }
) {
    // only for SelectAIProviderDialog, which still takes the client (legacy)
    val client = vm.tandoorClient ?: return

    if(!state.shown.value) return

    val viewModel = state.viewModel
    val hapticFeedback = LocalHapticFeedback.current

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when(event) {
                is SocialMediaImportEvent.OpenRecipe -> {
                    state.dismiss()
                    vm.viewRecipe(event.id)
                }

                is SocialMediaImportEvent.ImportWebsite -> {
                    state.dismiss()
                    onImportWebsite(event.url)
                }

                is SocialMediaImportEvent.Imported -> {
                    state.dismiss()
                    onViewRecipe(event.recipe)
                }
            }
        }
    }

    LaunchedEffect(viewModel.generateRequest.state) {
        if(viewModel.generateRequest.state == TandoorRequestStateState.SUCCESS ||
            viewModel.generateRequest.state == TandoorRequestStateState.ERROR
        ) hapticFeedback.handleTandoorRequestState(viewModel.generateRequest)
    }

    LaunchedEffect(viewModel.importRequest.state) {
        if(viewModel.importRequest.state == TandoorRequestStateState.ERROR)
            hapticFeedback.handleTandoorRequestState(viewModel.importRequest)
    }

    val selectAIProviderDialogState = rememberSelectAIProviderDialogState()
    val step = viewModel.step

    AdaptiveFullscreenDialog(
        onDismiss = { state.dismiss() },
        title = { Text(text = stringResource(Res.string.recipe_creation_type_import_social_media_label)) },
        topAppBarActions = {
            if(step == SocialMediaImportStep.Preview) FilledIconButton(
                onClick = { viewModel.importRecipe() }
            ) {
                IconWithState(
                    progressIndicatorTint = LocalContentColor.current,
                    imageVector = Icons.Rounded.Add,
                    contentDescription = stringResource(Res.string.action_import),
                    state = viewModel.importRequest.state.toIconWithState()
                )
            }
        },
        bottomBar = {
            if(step == SocialMediaImportStep.Input || step == SocialMediaImportStep.Review) AIProviderBar(
                name = viewModel.aiProvider?.name,
                isError = (viewModel.error as? SocialMediaImportError.Message)?.text ==
                        Res.string.error_social_media_no_ai_provider,
                onClick = { selectAIProviderDialogState.open(viewModel.aiProvider) }
            )
        },
        maxWidth = 600.dp
    ) { nsc, _, _ ->
        when(step) {
            SocialMediaImportStep.Input -> InputStep(viewModel, nsc)
            is SocialMediaImportStep.Reading -> ReadingStep(viewModel, step)
            SocialMediaImportStep.Review -> ReviewStep(viewModel)
            SocialMediaImportStep.Generating -> Box(
                Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                AnimatedContainedLoadingIndicator(visible = true)
            }

            SocialMediaImportStep.Preview -> PreviewStep(viewModel, nsc)
        }
    }

    SelectAIProviderDialog(
        client = client,
        state = selectAIProviderDialogState
    ) {
        if(it == null) return@SelectAIProviderDialog
        viewModel.selectAiProvider(it)
        hapticFeedback.performHapticFeedback(HapticFeedbackType.Confirm)
    }
}

@Composable
private fun InputStep(
    viewModel: SocialMediaImportViewModel,
    nsc: NestedScrollConnection
) {
    val focusRequester = remember { FocusRequester() }

    // used as a workaround because keyboardController.hide doesn't work on iOS
    // https://github.com/aimok04/kitshn/issues/312
    var disableTextField by remember { mutableStateOf(false) }
    LaunchedEffect(disableTextField) {
        delay(1000)
        disableTextField = false
    }

    fun start() {
        disableTextField = true
        viewModel.start()
    }

    LazyColumn(Modifier.nestedScroll(nsc)) {
        item {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                TextField(
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                    value = viewModel.url,
                    label = { Text(text = stringResource(Res.string.common_recipe_url)) },
                    enabled = !disableTextField,
                    leadingIcon = {
                        Icon(Icons.Rounded.Receipt, stringResource(Res.string.common_recipe_url))
                    },
                    singleLine = true,
                    keyboardActions = KeyboardActions(onGo = { start() }),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    isError = viewModel.error != null,
                    supportingText = {
                        Text(stringResource(Res.string.recipe_creation_type_import_social_media_disclaimer))
                    },
                    onValueChange = { viewModel.onUrlChange(it) }
                )

                RecipeImportContinueButton(
                    modifier = Modifier.padding(top = 8.dp),
                    onClick = { start() }
                )
            }
        }

        errorItem(viewModel.error)
    }

    LaunchedEffect(Unit) {
        if(viewModel.url.isNotBlank()) return@LaunchedEffect
        delay(500)
        try {
            focusRequester.requestFocus()
        } catch(e: IllegalStateException) {
            // not attached (anymore)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ReadingStep(
    viewModel: SocialMediaImportViewModel,
    step: SocialMediaImportStep.Reading
) {
    val navigator = rememberWebViewNavigator()
    val webViewState = rememberWebViewState(url = step.url).apply {
        val userAgentBuilder = StringBuilder()
            .append("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36")

        // the snapshot script returns a string instead of an object for WKWebView
        if(platformDetails.platform == Platforms.IOS) {
            userAgentBuilder.append(" ")
            userAgentBuilder.append("kitshnWebKit")
        }

        webSettings.customUserAgentString = userAgentBuilder.toString()
        webSettings.supportZoom = false
        webSettings.androidWebSettings.domStorageEnabled = true
    }

    // keyed on the URL only: the step is copied when the page needs interaction, reading goes on
    LaunchedEffect(step.url) {
        viewModel.readPage {
            if(webViewState.loadingState == LoadingState.Finished) navigator.captureSocialMediaPageSnapshot() else null
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if(!step.needsInteraction) LoadingIndicator(Modifier.size(32.dp))

            Text(
                modifier = Modifier.weight(1f),
                text = stringResource(
                    if(step.needsInteraction) Res.string.social_media_import_needs_interaction
                    else Res.string.social_media_import_reading
                ),
                style = MaterialTheme.typography.bodyMedium
            )

            TextButton(onClick = { viewModel.cancelReading() }) {
                Text(stringResource(Res.string.action_abort))
            }
        }

        Box(Modifier.weight(1f)) {
            WebView(
                modifier = Modifier
                    .padding(16.dp)
                    .fillMaxSize()
                    .clip(RoundedCornerShape(16.dp)),
                state = webViewState,
                navigator = navigator
            )

            // tapping reveals the page, e.g. to answer a cookie notice
            var hideWebViewOverlay by remember { mutableStateOf(false) }
            if(!hideWebViewOverlay && !step.needsInteraction) Box(
                Modifier
                    .padding(16.dp)
                    .fillMaxSize()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { hideWebViewOverlay = true }
                    .placeholder(
                        visible = true,
                        color = MaterialTheme.colorScheme.background.copy(alpha = 0.6f),
                        highlight = PlaceholderHighlight.shimmer(
                            highlightColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.9f)
                        )
                    )
            )
        }
    }
}

@Composable
private fun ReviewStep(viewModel: SocialMediaImportViewModel) {
    // field + button fill the screen: the prompt scrolls inside the field, the button never
    // scrolls out of reach (the dialog keeps everything above the keyboard)
    Column(Modifier.fillMaxSize()) {
        viewModel.error?.let { ErrorCard(it) }
        viewModel.hint?.let { HintCard(it) }

        TextField(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 16.dp),
            value = viewModel.text,
            onValueChange = { viewModel.text = it },
            label = { Text(stringResource(Res.string.social_media_import_prompt_label)) },
            supportingText = { Text(stringResource(Res.string.social_media_import_prompt_description)) }
        )

        Button(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
            onClick = { viewModel.generate() }
        ) {
            Icon(
                Icons.Rounded.AutoAwesome,
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.IconSize)
            )
            Text(
                modifier = Modifier.padding(start = ButtonDefaults.IconSpacing),
                text = stringResource(Res.string.social_media_import_create_recipe)
            )
        }
    }
}

@Composable
private fun PreviewStep(
    viewModel: SocialMediaImportViewModel,
    nsc: NestedScrollConnection
) {
    BoxWithConstraints {
        val containerSize = ((maxHeight - 350.dp) / 2).coerceAtLeast(205.dp)

        LazyColumn(Modifier.nestedScroll(nsc)) {
            errorItem(viewModel.error)

            item {
                TextButton(
                    modifier = Modifier.padding(horizontal = 8.dp),
                    onClick = { viewModel.editText() }
                ) {
                    Icon(
                        Icons.Rounded.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(ButtonDefaults.IconSize)
                    )
                    Text(
                        modifier = Modifier.padding(start = ButtonDefaults.IconSpacing),
                        text = stringResource(Res.string.social_media_import_edit_prompt)
                    )
                }
            }

            RecipeImportCommon(
                fetchRequestState = viewModel.generateRequest,
                data = viewModel.data,
                containerSize = containerSize,
                displayDivider = false
            )
        }
    }
}

@Composable
private fun AIProviderBar(
    name: String?,
    isError: Boolean,
    onClick: () -> Unit
) {
    BottomAppBar(contentPadding = PaddingValues(8.dp)) {
        TextField(
            modifier = Modifier.fillMaxWidth(),
            readOnly = true,
            isError = isError,
            leadingIcon = {
                Icon(Icons.Rounded.Flare, stringResource(Res.string.common_ai_provider))
            },
            label = { Text(text = stringResource(Res.string.common_ai_provider)) },
            value = name ?: "",
            interactionSource = remember { MutableInteractionSource() }
                .also { interactionSource ->
                    LaunchedEffect(interactionSource) {
                        interactionSource.interactions.collect {
                            if(it !is FocusInteraction.Focus && it !is PressInteraction.Release) return@collect
                            onClick()
                        }
                    }
                },
            onValueChange = { }
        )
    }
}

private fun LazyListScope.errorItem(error: SocialMediaImportError?) {
    if(error == null) return
    item(key = "error") { ErrorCard(error) }
}

@Composable
private fun ErrorCard(error: SocialMediaImportError) {
    val (title, text) = error.titleAndText()
    MessageCard(
        icon = Icons.Rounded.ErrorOutline,
        title = title,
        text = text,
        containerColor = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer
    )
}

@Composable
private fun HintCard(hint: SocialMediaImportHint) {
    MessageCard(
        icon = Icons.Rounded.Info,
        title = null,
        text = stringResource(
            when(hint) {
                SocialMediaImportHint.AUTHOR_COMMENT_ADDED -> Res.string.social_media_import_hint_author_comment
                SocialMediaImportHint.ONLY_PREVIEW -> Res.string.social_media_import_hint_only_preview
                SocialMediaImportHint.LITTLE_TEXT -> Res.string.social_media_import_hint_little_text
                SocialMediaImportHint.NO_RECIPE_FOUND -> Res.string.social_media_import_hint_no_recipe_found
            }
        ),
        containerColor = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
    )
}

/** same wording as the app-wide message host, which this dialog covers */
@Composable
private fun SocialMediaImportError.titleAndText(): Pair<String?, String> = when(this) {
    is SocialMediaImportError.Message -> null to stringResource(text)
    is SocialMediaImportError.Text -> null to text
    is SocialMediaImportError.Api -> when((error as? TandoorApiException.Network)?.kind) {
        TandoorApiException.Network.Kind.TIMEOUT -> null to stringResource(Res.string.message_tandoor_timeout)
        TandoorApiException.Network.Kind.UNREACHABLE -> null to stringResource(Res.string.message_tandoor_unreachable)
        else -> {
            val content = error.dialogContent()
            stringResource(content.title) to listOfNotNull(
                stringResource(content.text),
                content.detail?.ifBlank { null }
            ).joinToString("\n\n")
        }
    }
}

@Composable
private fun MessageCard(
    icon: ImageVector,
    title: String?,
    text: String,
    containerColor: Color,
    contentColor: Color
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor, contentColor = contentColor)
    ) {
        Row(
            Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(icon, contentDescription = null)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if(title != null) Text(title, style = MaterialTheme.typography.titleSmall)
                Text(text, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
