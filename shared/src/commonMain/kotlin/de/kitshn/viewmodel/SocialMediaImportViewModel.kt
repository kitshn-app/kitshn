package de.kitshn.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.kitshn.api.tandoor.TandoorApiException
import de.kitshn.api.tandoor.TandoorRequestState
import de.kitshn.api.tandoor.TandoorRequestStateState
import de.kitshn.api.tandoor.UserMessageException
import de.kitshn.api.tandoor.model.recipe.TandoorRecipe
import de.kitshn.api.tandoor.route.TandoorAIProvider
import de.kitshn.repo.RecipeImportRepo
import de.kitshn.socialimport.SocialMediaExtraction
import de.kitshn.socialimport.SocialMediaExtractor
import de.kitshn.socialimport.SocialMediaImportText
import de.kitshn.socialimport.SocialMediaPageSnapshot
import de.kitshn.socialimport.SocialMediaPlatform
import de.kitshn.socialimport.SocialMediaPost
import de.kitshn.ui.dialog.recipe.import.RecipeImportCommonStateData
import de.kitshn.util.extractUrl
import kitshn.shared.generated.resources.Res
import kitshn.shared.generated.resources.error_social_media_ai_failed
import kitshn.shared.generated.resources.error_social_media_invalid_url
import kitshn.shared.generated.resources.error_social_media_no_ai_provider
import kitshn.shared.generated.resources.error_social_media_post_unavailable
import kitshn.shared.generated.resources.error_social_media_prompt_empty
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource

sealed interface SocialMediaImportStep {
    /** entering the link */
    data object Input : SocialMediaImportStep

    /**
     * The post is loading in the WebView; the UI calls [SocialMediaImportViewModel.readPage].
     * @param needsInteraction the page asks for a login / cookie consent, or couldn't be read in
     * time — the WebView is shown so the user can act
     */
    data class Reading(val url: String, val needsInteraction: Boolean = false) : SocialMediaImportStep

    /** the text for the AI is shown to be checked and edited, always before the AI runs */
    data object Review : SocialMediaImportStep

    data object Generating : SocialMediaImportStep

    /** the AI's recipe, ready to import */
    data object Preview : SocialMediaImportStep
}

/** Shown inside the dialog — it covers the app-wide message host. */
sealed interface SocialMediaImportError {
    data class Message(val text: StringResource) : SocialMediaImportError
    data class Api(val error: TandoorApiException) : SocialMediaImportError

    /** message from Tandoor's AI import or a [UserMessageException] */
    data class Text(val text: String) : SocialMediaImportError
}

enum class SocialMediaImportHint {
    /** the author's comments (where "recipe in the comments" posts keep it) were added to the text */
    AUTHOR_COMMENT_ADDED,

    /** only the page's preview (`<meta>` tags) could be read, it's often shortened */
    ONLY_PREVIEW,

    /** the post has hardly any text */
    LITTLE_TEXT,

    /** the AI's recipe had no ingredients — the recipe probably isn't in the text */
    NO_RECIPE_FOUND
}

sealed interface SocialMediaImportEvent {
    /** Tandoor already has a recipe for this text */
    data class OpenRecipe(val id: Int) : SocialMediaImportEvent

    /** the post links to a recipe website, Tandoor's URL import handles that better */
    data class ImportWebsite(val url: String) : SocialMediaImportEvent

    data class Imported(val recipe: TandoorRecipe) : SocialMediaImportEvent
}

/**
 * Importing a recipe from a social media post: the UI loads the post in a WebView and hands
 * page snapshots to [readPage]; the post's text (caption plus the author's comments) is always
 * shown for editing and then turned into a recipe by Tandoor's AI import.
 */
class SocialMediaImportViewModel(
    private val repo: RecipeImportRepo
) : ViewModel() {

    var step by mutableStateOf<SocialMediaImportStep>(SocialMediaImportStep.Input)
        private set

    var url by mutableStateOf("")
        private set

    /** what the AI import gets, editable in [SocialMediaImportStep.Review] */
    var text by mutableStateOf("")

    var hint by mutableStateOf<SocialMediaImportHint?>(null)
        private set

    var error by mutableStateOf<SocialMediaImportError?>(null)
        private set

    var aiProvider by mutableStateOf<TandoorAIProvider?>(null)
        private set

    var data = RecipeImportCommonStateData()
        private set

    /** state of the AI request, for [de.kitshn.ui.dialog.recipe.import.RecipeImportCommon] */
    val generateRequest = TandoorRequestState(reportErrors = false)
    val importRequest = TandoorRequestState(reportErrors = false)

    private val _events = Channel<SocialMediaImportEvent>(Channel.BUFFERED)
    val events: Flow<SocialMediaImportEvent> = _events.receiveAsFlow()

    /** everything belonging to the current dialog session, cancelled by [open] and [close] */
    private var session = SupervisorJob(viewModelScope.coroutineContext[Job])
    private val sessionScope get() = CoroutineScope(viewModelScope.coroutineContext + session)

    private var imageJob: Job? = null

    fun open(url: String = "", autoFetch: Boolean = false) {
        close()

        this.url = url
        text = ""
        // the default may have changed (or the instance, after signing in again)
        aiProvider = null
        hint = null
        error = null
        step = SocialMediaImportStep.Input
        data = RecipeImportCommonStateData()
        generateRequest.reset()
        importRequest.reset()

        // events of a previous session would act on this one
        while(_events.tryReceive().isSuccess) Unit

        sessionScope.launch {
            if(!ensureAiProvider(reportMissing = autoFetch)) return@launch
            if(autoFetch) start()
        }
    }

    fun close() {
        session.cancel()
        session = SupervisorJob(viewModelScope.coroutineContext[Job])
        imageJob = null
    }

    fun onUrlChange(value: String) {
        url = value
        error = null
    }

    fun selectAiProvider(provider: TandoorAIProvider) {
        aiProvider = provider
        if(error == NO_AI_PROVIDER) error = null
    }

    /** loads the post at [url] */
    fun start() {
        val target = url.trim().let { it.extractUrl() ?: it.extractUrl("\n") ?: it }
        if(SocialMediaPlatform.hostOf(target) == null) {
            error = SocialMediaImportError.Message(Res.string.error_social_media_invalid_url)
            return
        }

        url = target
        error = null

        sessionScope.launch {
            if(!ensureAiProvider(reportMissing = true)) return@launch
            step = SocialMediaImportStep.Reading(target)
        }
    }

    /**
     * Reads the post while [step] is [SocialMediaImportStep.Reading]. [capture] returns a snapshot of
     * the loaded page, or `null` while it's still loading.
     */
    suspend fun readPage(capture: suspend () -> SocialMediaPageSnapshot?) {
        var waitedMs = 0L
        var askedForInteraction = false
        /** meta-tag-only result, used if the platform's own data doesn't show up */
        var fallback: SocialMediaPost? = null

        while(true) {
            val limit = if(askedForInteraction) INTERACTION_TIMEOUT_MS else READ_TIMEOUT_MS
            if(waitedMs >= limit) {
                if(fallback != null) return onPostRead(fallback)
                if(askedForInteraction) return failReading(Res.string.error_social_media_post_unavailable)

                // maybe a login or cookie dialog on the page itself — let the user have a look
                askedForInteraction = true
                waitedMs = 0L
                setNeedsInteraction()
            }

            when(val result = capture()?.let(SocialMediaExtractor::extract) ?: SocialMediaExtraction.Pending) {
                is SocialMediaExtraction.Found -> {
                    if(result.post.structured || waitedMs >= ACCEPT_FALLBACK_AFTER_MS)
                        return onPostRead(result.post)

                    fallback = result.post
                }

                SocialMediaExtraction.NeedsInteraction -> if(!askedForInteraction) {
                    askedForInteraction = true
                    waitedMs = 0L
                    setNeedsInteraction()
                }

                SocialMediaExtraction.Unavailable ->
                    return failReading(Res.string.error_social_media_post_unavailable)

                SocialMediaExtraction.Pending -> Unit
            }

            delay(POLL_INTERVAL_MS)
            waitedMs += POLL_INTERVAL_MS
        }
    }

    fun cancelReading() {
        step = SocialMediaImportStep.Input
    }

    /** turns [text] into a recipe with Tandoor's AI import */
    fun generate() {
        if(text.isBlank()) {
            error = SocialMediaImportError.Message(Res.string.error_social_media_prompt_empty)
            step = SocialMediaImportStep.Review
            return
        }

        sessionScope.launch {
            if(!ensureAiProvider(reportMissing = true)) {
                step = SocialMediaImportStep.Review
                return@launch
            }

            error = null
            step = SocialMediaImportStep.Generating

            val response = generateRequest.wrapRequest {
                repo.importWithAi(text = text, aiProviderId = aiProvider!!.id)
            }

            when {
                response == null -> {
                    error = generateRequest.error.toImportError()
                    step = SocialMediaImportStep.Review
                }

                response.recipe == null && response.recipeId != null -> {
                    _events.send(SocialMediaImportEvent.OpenRecipe(response.recipeId))
                }

                response.error || response.recipe == null -> {
                    error = response.msg?.ifBlank { null }?.let { SocialMediaImportError.Text(it) }
                        ?: SocialMediaImportError.Message(Res.string.error_social_media_ai_failed)
                    step = SocialMediaImportStep.Review
                }

                SocialMediaImportText.isEmptyRecipe(response) -> {
                    hint = SocialMediaImportHint.NO_RECIPE_FOUND
                    step = SocialMediaImportStep.Review
                }

                else -> {
                    response.recipe.sourceUrl = url
                    data.recipeFromSource = response
                    data.populate()
                    step = SocialMediaImportStep.Preview
                }
            }
        }
    }

    /** back from the preview to the text */
    fun editText() {
        // the AI's recipe stays until a new one replaces it: the preview is still composed while
        // the step changes and reads it (clearing it here crashed the keyword list)
        error = null
        step = SocialMediaImportStep.Review
    }

    fun importRecipe() {
        if(importRequest.state == TandoorRequestStateState.LOADING) return

        sessionScope.launch {
            error = null

            // the post image should end up in the recipe
            imageJob?.join()

            importRequest.wrapRequest {
                data.import(
                    onViewRecipe = { _events.trySend(SocialMediaImportEvent.Imported(it)) },
                    onDismiss = { }
                )
            }

            importRequest.error?.let { error = it.toImportError() }
        }
    }

    private suspend fun onPostRead(post: SocialMediaPost) {
        post.linkedRecipeUrl?.let {
            _events.send(SocialMediaImportEvent.ImportWebsite(it))
            return
        }

        post.imageUrl?.let { imageUrl ->
            val target = data
            imageJob = sessionScope.launch { target.updatePostImage(repo.downloadImage(imageUrl)) }
        }

        text = SocialMediaImportText.build(post)
        hint = when {
            SocialMediaImportText.hasLittleText(post) -> SocialMediaImportHint.LITTLE_TEXT
            !post.structured -> SocialMediaImportHint.ONLY_PREVIEW
            post.authorComments.isNotEmpty() -> SocialMediaImportHint.AUTHOR_COMMENT_ADDED
            else -> null
        }

        // the user checks the text before an AI request is spent on it
        step = SocialMediaImportStep.Review
    }

    private fun setNeedsInteraction() {
        (step as? SocialMediaImportStep.Reading)?.let { step = it.copy(needsInteraction = true) }
    }

    private fun failReading(message: StringResource) {
        error = SocialMediaImportError.Message(message)
        step = SocialMediaImportStep.Input
    }

    /**
     * Loads the space's default AI provider unless one is selected.
     * @param reportMissing show an error if there is none (not when the dialog was just opened)
     */
    private suspend fun ensureAiProvider(reportMissing: Boolean): Boolean {
        if(aiProvider != null) return true

        val provider = try {
            repo.defaultAiProvider()
        } catch(e: TandoorApiException) {
            if(reportMissing) error = SocialMediaImportError.Api(e)
            return false
        }

        if(provider == null) {
            if(reportMissing) error = NO_AI_PROVIDER
            return false
        }

        aiProvider = provider
        return true
    }

    private fun Exception?.toImportError(): SocialMediaImportError = when(this) {
        is TandoorApiException -> SocialMediaImportError.Api(this)
        else -> SocialMediaImportError.Text(this?.message.orEmpty())
    }

    override fun onCleared() {
        close()
    }

    companion object {
        internal const val POLL_INTERVAL_MS = 1_000L

        /** time for a page to show its post data */
        internal const val READ_TIMEOUT_MS = 20_000L

        /** time for the user to sign in / accept cookies in the WebView */
        internal const val INTERACTION_TIMEOUT_MS = 5 * 60_000L

        /** meta tags are there before the platform's own data, give that a moment to show up */
        internal const val ACCEPT_FALLBACK_AFTER_MS = 4_000L

        private val NO_AI_PROVIDER = SocialMediaImportError.Message(Res.string.error_social_media_no_ai_provider)
    }
}
