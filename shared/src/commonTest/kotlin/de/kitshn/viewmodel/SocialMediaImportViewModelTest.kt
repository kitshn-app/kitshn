package de.kitshn.viewmodel

import de.kitshn.api.tandoor.TandoorApiException
import de.kitshn.api.tandoor.model.recipe.TandoorRecipeFromSource
import de.kitshn.api.tandoor.route.TandoorAIProvider
import de.kitshn.repo.RecipeImportRepo
import de.kitshn.socialimport.SocialMediaFixtures
import de.kitshn.socialimport.SocialMediaFixtures.Comment
import de.kitshn.socialimport.SocialMediaFixtures.RECIPE_COMMENT
import de.kitshn.socialimport.SocialMediaPageSnapshot
import de.kitshn.ui.dialog.recipe.import.RecipeImportImageChoice
import de.kitshn.util.json
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kitshn.shared.generated.resources.Res
import kitshn.shared.generated.resources.error_social_media_invalid_url
import kitshn.shared.generated.resources.error_social_media_no_ai_provider
import kitshn.shared.generated.resources.error_social_media_post_unavailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val PROVIDER = TandoorAIProvider(id = 7, name = "GPT", description = "")

private class FakeRecipeImportRepo(
    var provider: TandoorAIProvider? = PROVIDER,
    var response: () -> TandoorRecipeFromSource = { recipeResponse() }
) : RecipeImportRepo {
    val aiTexts = mutableListOf<String>()
    val downloadedImages = mutableListOf<String>()

    override suspend fun defaultAiProvider() = provider

    override suspend fun importWithAi(text: String, aiProviderId: Int): TandoorRecipeFromSource {
        aiTexts += text
        return response()
    }

    override suspend fun downloadImage(url: String): ByteArray {
        downloadedImages += url
        return byteArrayOf(1, 2, 3)
    }
}

private fun recipeResponse(
    error: Boolean = false,
    msg: String = "",
    recipeId: Int? = null,
    withRecipe: Boolean = true,
    recipeJson: String = RECIPE_JSON
) =
    json.decodeFromString<TandoorRecipeFromSource>(
        """
        {
          "recipe": ${if(withRecipe) recipeJson else "null"},
          "recipe_id": $recipeId,
          "images": [],
          "error": $error,
          "msg": "$msg",
          "duplicates": []
        }
        """.trimIndent()
    )

private const val EMPTY_RECIPE_JSON = """
{"steps":[{"instruction":"Enjoy!","ingredients":[]}],"internal":true,"source_url":"","name":"Brussels sprouts",
 "description":"","servings":2,"servings_text":"","working_time":0,"waiting_time":0,"image_url":"","keywords":[]}
"""

private const val RECIPE_JSON = """
{"steps":[{"instruction":"Roast","ingredients":[{"amount":500,"food":{"name":"brussels sprouts"},"unit":{"name":"g"},"note":"","original_text":"500 g brussels sprouts"}]}],"internal":true,"source_url":"","name":"Brussels sprouts",
 "description":"","servings":2,"servings_text":"","working_time":10,"waiting_time":20,"image_url":"","keywords":[]}
"""

@OptIn(ExperimentalCoroutinesApi::class)
class SocialMediaImportViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private val instagramUrl = "https://www.instagram.com/p/POST123/"

    private val recipeInCommentsPage = SocialMediaPageSnapshot(
        url = instagramUrl,
        dataScripts = listOf(
            SocialMediaFixtures.instagramDataScript(comments = listOf(Comment("chef", RECIPE_COMMENT, createdAt = 101)))
        )
    )

    @Test
    fun sharedLinkWithoutDefaultAiProviderShowsAnError() = runTest(dispatcher) {
        val vm = SocialMediaImportViewModel(FakeRecipeImportRepo(provider = null))

        vm.open(instagramUrl, autoFetch = true)
        advanceUntilIdle()

        // used to stay silently on the input step
        assertEquals(SocialMediaImportStep.Input, vm.step)
        assertEquals(SocialMediaImportError.Message(Res.string.error_social_media_no_ai_provider), vm.error)

        vm.selectAiProvider(PROVIDER)
        assertNull(vm.error)

        vm.start()
        advanceUntilIdle()
        assertEquals(SocialMediaImportStep.Reading(instagramUrl), vm.step)
    }

    @Test
    fun invalidUrlIsReported() = runTest(dispatcher) {
        val vm = SocialMediaImportViewModel(FakeRecipeImportRepo())
        vm.open("instagram post please")
        advanceUntilIdle()

        vm.start()

        assertEquals(SocialMediaImportError.Message(Res.string.error_social_media_invalid_url), vm.error)
        assertEquals(SocialMediaImportStep.Input, vm.step)
    }

    @Test
    fun urlIsTakenFromSharedText() = runTest(dispatcher) {
        val vm = SocialMediaImportViewModel(FakeRecipeImportRepo())
        vm.open("Look at this! $instagramUrl", autoFetch = true)
        advanceUntilIdle()

        assertEquals(SocialMediaImportStep.Reading(instagramUrl), vm.step)
    }

    @Test
    fun authorCommentIsShownForReviewThenGoesToTheAi() = runTest(dispatcher) {
        val repo = FakeRecipeImportRepo()
        val vm = SocialMediaImportViewModel(repo)
        vm.open(instagramUrl, autoFetch = true)
        advanceUntilIdle()

        vm.readPage { recipeInCommentsPage }
        advanceUntilIdle()

        // always stops for review, even for shared links
        assertEquals(SocialMediaImportStep.Review, vm.step)
        assertEquals(SocialMediaImportHint.AUTHOR_COMMENT_ADDED, vm.hint)
        assertTrue(vm.text.startsWith("Instagram post by @chef."))
        assertTrue(vm.text.contains("Comment by the author @chef:\n$RECIPE_COMMENT"))
        assertEquals(emptyList(), repo.aiTexts)

        vm.generate()
        advanceUntilIdle()

        assertEquals(SocialMediaImportStep.Preview, vm.step)
        assertEquals(vm.text, repo.aiTexts.single())
        assertEquals(instagramUrl, vm.data.recipeFromSource?.recipe?.sourceUrl)
        assertEquals(listOf("https://cdn.example/full.jpg"), repo.downloadedImages)
        assertTrue(vm.data.postImage!!.contentEquals(byteArrayOf(1, 2, 3)))
        assertEquals(RecipeImportImageChoice.Post, vm.data.selectedImage)
    }

    @Test
    fun editedTextGoesToTheAi() = runTest(dispatcher) {
        val repo = FakeRecipeImportRepo()
        val vm = SocialMediaImportViewModel(repo)
        vm.open(instagramUrl, autoFetch = true)
        advanceUntilIdle()

        vm.readPage {
            SocialMediaPageSnapshot(url = instagramUrl, dataScripts = listOf(SocialMediaFixtures.instagramDataScript()))
        }
        advanceUntilIdle()

        assertEquals(SocialMediaImportStep.Review, vm.step)
        assertNull(vm.hint)
        assertEquals(emptyList(), repo.aiTexts)

        // the user pastes the recipe and continues
        vm.text = vm.text + "\n\n" + RECIPE_COMMENT
        vm.generate()
        advanceUntilIdle()

        assertEquals(SocialMediaImportStep.Preview, vm.step)
        assertTrue(repo.aiTexts.single().endsWith(RECIPE_COMMENT))
    }

    @Test
    fun aiErrorKeepsTheTextForAnotherTry() = runTest(dispatcher) {
        val failure = TandoorApiException.Http(HttpStatusCode.InternalServerError, HttpMethod.Post, "/api/ai-import/")
        val repo = FakeRecipeImportRepo(response = { throw failure })
        val vm = SocialMediaImportViewModel(repo)
        vm.open(instagramUrl, autoFetch = true)
        advanceUntilIdle()

        vm.readPage { recipeInCommentsPage }
        advanceUntilIdle()
        vm.generate()
        advanceUntilIdle()

        // used to close the whole dialog
        assertEquals(SocialMediaImportStep.Review, vm.step)
        assertEquals(SocialMediaImportError.Api(failure), vm.error)
        assertTrue(vm.text.contains(RECIPE_COMMENT))
    }

    @Test
    fun aiMessageIsShown() = runTest(dispatcher) {
        val vm = SocialMediaImportViewModel(
            FakeRecipeImportRepo(response = { recipeResponse(error = true, msg = "Quota exceeded", withRecipe = false) })
        )
        vm.open(instagramUrl, autoFetch = true)
        advanceUntilIdle()

        vm.readPage { recipeInCommentsPage }
        advanceUntilIdle()
        vm.generate()
        advanceUntilIdle()

        assertEquals(SocialMediaImportStep.Review, vm.step)
        assertEquals(SocialMediaImportError.Text("Quota exceeded"), vm.error)
    }

    @Test
    fun existingRecipeIsOpened() = runTest(dispatcher) {
        val vm = SocialMediaImportViewModel(FakeRecipeImportRepo(response = { recipeResponse(recipeId = 42, withRecipe = false) }))
        vm.open(instagramUrl, autoFetch = true)
        advanceUntilIdle()

        vm.readPage { recipeInCommentsPage }
        advanceUntilIdle()
        vm.generate()
        advanceUntilIdle()

        assertEquals(SocialMediaImportEvent.OpenRecipe(42), vm.events.first())
    }

    @Test
    fun loginPageWaitsForTheUser() = runTest(dispatcher) {
        val vm = SocialMediaImportViewModel(FakeRecipeImportRepo())
        vm.open(instagramUrl, autoFetch = true)
        advanceUntilIdle()

        var signedIn = false
        var captures = 0
        vm.readPage {
            captures++
            if(captures == 2) assertEquals(SocialMediaImportStep.Reading(instagramUrl, needsInteraction = true), vm.step)
            // the user signs in after a while — longer than the normal read timeout
            if(captures == 60) signedIn = true
            if(signedIn) recipeInCommentsPage
            else SocialMediaPageSnapshot(url = "https://www.instagram.com/accounts/login/")
        }
        advanceUntilIdle()

        assertEquals(SocialMediaImportStep.Review, vm.step)
        assertEquals(SocialMediaImportHint.AUTHOR_COMMENT_ADDED, vm.hint)
    }

    @Test
    fun unreadablePageFailsAfterTheUserHadTheirChance() = runTest(dispatcher) {
        val vm = SocialMediaImportViewModel(FakeRecipeImportRepo())
        vm.open(instagramUrl, autoFetch = true)
        advanceUntilIdle()

        vm.readPage { null }

        assertEquals(SocialMediaImportStep.Input, vm.step)
        assertEquals(SocialMediaImportError.Message(Res.string.error_social_media_post_unavailable), vm.error)
    }

    @Test
    fun metaOnlyResultIsUsedWhenNothingBetterShowsUp() = runTest(dispatcher) {
        val repo = FakeRecipeImportRepo()
        val vm = SocialMediaImportViewModel(repo)
        vm.open("https://www.facebook.com/reel/1", autoFetch = true)
        advanceUntilIdle()

        vm.readPage {
            SocialMediaPageSnapshot(
                url = "https://www.facebook.com/reel/1",
                meta = mapOf("og:description" to "Pasta alla vodka: 500 g penne, 140 g tomato paste, 1 cup cream, vodka")
            )
        }
        advanceUntilIdle()

        assertEquals(SocialMediaImportStep.Review, vm.step)
        assertEquals(SocialMediaImportHint.ONLY_PREVIEW, vm.hint)
        assertTrue(vm.text.endsWith("Caption:\nPasta alla vodka: 500 g penne, 140 g tomato paste, 1 cup cream, vodka"))
    }

    @Test
    fun pinterestPinIsForwardedToTheUrlImport() = runTest(dispatcher) {
        val repo = FakeRecipeImportRepo()
        val vm = SocialMediaImportViewModel(repo)
        vm.open("https://pin.it/abc", autoFetch = true)
        advanceUntilIdle()

        vm.readPage {
            SocialMediaPageSnapshot(
                url = "https://www.pinterest.com/pin/1/",
                meta = mapOf("pinterestapp:source" to "https://recipes.example/pasta", "og:description" to "Pasta")
            )
        }

        assertEquals(SocialMediaImportEvent.ImportWebsite("https://recipes.example/pasta"), vm.events.first())
        assertEquals(emptyList(), repo.aiTexts)
    }

    @Test
    fun reopeningStartsFresh() = runTest(dispatcher) {
        val vm = SocialMediaImportViewModel(FakeRecipeImportRepo())
        vm.open(instagramUrl, autoFetch = true)
        advanceUntilIdle()
        vm.readPage { recipeInCommentsPage }
        advanceUntilIdle()
        vm.generate()
        advanceUntilIdle()
        assertIs<SocialMediaImportStep.Preview>(vm.step)

        vm.open()
        advanceUntilIdle()

        assertEquals(SocialMediaImportStep.Input, vm.step)
        assertEquals("", vm.text)
        assertNull(vm.hint)
        assertNull(vm.data.recipeFromSource)
    }

    @Test
    fun recipeWithoutIngredientsGoesBackToTheText() = runTest(dispatcher) {
        val vm = SocialMediaImportViewModel(FakeRecipeImportRepo(response = { recipeResponse(recipeJson = EMPTY_RECIPE_JSON) }))
        vm.open(instagramUrl, autoFetch = true)
        advanceUntilIdle()
        vm.readPage { recipeInCommentsPage }
        advanceUntilIdle()

        vm.generate()
        advanceUntilIdle()

        assertEquals(SocialMediaImportStep.Review, vm.step)
        assertEquals(SocialMediaImportHint.NO_RECIPE_FOUND, vm.hint)
        assertNull(vm.data.recipeFromSource)
    }

    @Test
    fun postWithHardlyAnyTextIsPointedOut() = runTest(dispatcher) {
        val vm = SocialMediaImportViewModel(FakeRecipeImportRepo())
        vm.open(instagramUrl, autoFetch = true)
        advanceUntilIdle()

        vm.readPage {
            SocialMediaPageSnapshot(
                url = instagramUrl,
                dataScripts = listOf(SocialMediaFixtures.instagramDataScript(caption = "Yum 😋 #pasta #dinner"))
            )
        }
        advanceUntilIdle()

        assertEquals(SocialMediaImportHint.LITTLE_TEXT, vm.hint)
    }

    @Test
    fun editingTheTextKeepsTheRecipeUntilItIsReplaced() = runTest(dispatcher) {
        val vm = SocialMediaImportViewModel(FakeRecipeImportRepo())
        vm.open(instagramUrl, autoFetch = true)
        advanceUntilIdle()
        vm.readPage { recipeInCommentsPage }
        advanceUntilIdle()
        vm.generate()
        advanceUntilIdle()
        val recipe = vm.data.recipeFromSource

        vm.editText()

        // the preview still reads it while the step changes (used to be cleared → crash)
        assertEquals(SocialMediaImportStep.Review, vm.step)
        assertEquals(recipe, vm.data.recipeFromSource)
        assertTrue(vm.text.contains(RECIPE_COMMENT))
    }
}
