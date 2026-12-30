package de.kitshn.socialimport

import de.kitshn.socialimport.SocialMediaFixtures.Comment
import de.kitshn.socialimport.SocialMediaFixtures.RECIPE_COMMENT
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SocialMediaExtractorTest {

    private fun found(snapshot: SocialMediaPageSnapshot): SocialMediaPost {
        val result = SocialMediaExtractor.extract(snapshot)
        assertIs<SocialMediaExtraction.Found>(result)
        return result.post
    }

    // -- Instagram

    @Test
    fun instagramReadsCaptionAndTheAuthorsRecipeComment() {
        val post = found(
            SocialMediaPageSnapshot(
                url = "https://www.instagram.com/p/POST123/",
                dataScripts = listOf(
                    SocialMediaFixtures.instagramDataScript(
                        comments = listOf(
                            Comment("fan", "Looks great, I love brussels sprouts since I was a kid!!", createdAt = 120),
                            Comment("chef", RECIPE_COMMENT, createdAt = 101),
                            // short comments are kept too, the user sees and edits the text
                            Comment("chef", "Oven: 200 °C, 20 min", createdAt = 130),
                            // a reply, not the recipe
                            Comment("chef", "Yes, you can use regular tofu too, it just isn't as smoky.", createdAt = 140, parentId = "c0")
                        )
                    )
                )
            )
        )

        assertEquals(SocialMediaPlatform.INSTAGRAM, post.platform)
        assertEquals("chef", post.author)
        assertEquals("Crunchy brussels sprouts! Recipe in the comments 👇 #vegan", post.caption)
        assertEquals(listOf(RECIPE_COMMENT, "Oven: 200 °C, 20 min"), post.authorComments)
        assertEquals("https://cdn.example/full.jpg", post.imageUrl)
        assertTrue(post.structured)
    }

    @Test
    fun instagramOrdersAuthorCommentsByTime() {
        val first = "First part of the recipe: 500 g brussels sprouts, 200 g smoked tofu, oil"
        val second = "Second part: roast at 200 °C for 20 minutes, then add the fried tofu cubes"

        val post = found(
            SocialMediaPageSnapshot(
                url = "https://www.instagram.com/reel/POST123/?igsh=abc",
                dataScripts = listOf(
                    SocialMediaFixtures.instagramDataScript(
                        comments = listOf(Comment("chef", second, createdAt = 300), Comment("chef", first, createdAt = 200))
                    )
                )
            )
        )

        assertEquals(listOf(first, second), post.authorComments)
    }

    @Test
    fun instagramPicksThePostOfTheUrlAmongOtherPosts() {
        val post = found(
            SocialMediaPageSnapshot(
                url = "https://www.instagram.com/chef/p/POST123/",
                dataScripts = listOf(
                    SocialMediaFixtures.instagramSignedInDataScript("SOMEOTHER", "someone", "Not this one"),
                    SocialMediaFixtures.instagramDataScript(caption = "The right post")
                )
            )
        )

        assertEquals("The right post", post.caption)
    }

    @Test
    fun instagramCaptionWithAuthorIsNotTakenForAComment() {
        val caption = "A long caption with the whole recipe that is written by the author themselves"
        val post = found(
            SocialMediaPageSnapshot(
                url = "https://www.instagram.com/p/POST123/",
                dataScripts = listOf(SocialMediaFixtures.instagramSignedInDataScript("POST123", "chef", caption))
            )
        )

        assertEquals(caption, post.caption)
        assertEquals(emptyList(), post.authorComments)
    }

    @Test
    fun instagramFallsBackToTheMetaDescription() {
        val post = found(
            SocialMediaPageSnapshot(
                url = "https://www.instagram.com/p/POST123/",
                meta = mapOf(
                    "description" to "123 likes, 8 comments - chef on November 24, 2026: \"Crunchy sprouts! Recipe in the comments\". ",
                    "og:image" to "https://cdn.example/crop.jpg"
                )
            )
        )

        assertEquals("Crunchy sprouts! Recipe in the comments", post.caption)
        assertEquals("https://cdn.example/crop.jpg", post.imageUrl)
        assertFalse(post.structured)
    }

    @Test
    fun instagramLoginRedirectNeedsInteraction() {
        val result = SocialMediaExtractor.extract(
            SocialMediaPageSnapshot(
                url = "https://www.instagram.com/accounts/login/?next=%2Fp%2FPOST123%2F",
                meta = mapOf("og:description" to "Create an account or log in to Instagram")
            )
        )

        assertEquals(SocialMediaExtraction.NeedsInteraction, result)
    }

    // -- TikTok

    @Test
    fun tiktokReadsTheFullDescription() {
        val post = found(
            SocialMediaPageSnapshot(
                url = "https://www.tiktok.com/@pastachef/video/7536427632695479559",
                meta = mapOf("og:description" to "Pasta alla vodka …"),
                dataScripts = listOf(SocialMediaFixtures.tiktokDataScript())
            )
        )

        assertEquals("Pasta alla vodka\n\n500 g penne\n140 g tomato paste\n1 cup cream", post.caption)
        assertEquals("pastachef", post.author)
        assertEquals("https://tiktokcdn.example/origin.jpg", post.imageUrl)
        assertTrue(post.structured)
    }

    @Test
    fun tiktokPhotoPostUsesTheFirstPhoto() {
        val post = found(
            SocialMediaPageSnapshot(
                url = "https://www.tiktok.com/@pastachef/photo/1",
                dataScripts = listOf(SocialMediaFixtures.tiktokDataScript(photoPost = true))
            )
        )

        assertEquals("https://tiktokcdn.example/photo1.jpg", post.imageUrl)
    }

    @Test
    fun tiktokDeletedVideoIsUnavailable() {
        val result = SocialMediaExtractor.extract(
            SocialMediaPageSnapshot(
                url = "https://www.tiktok.com/@pastachef/video/1",
                dataScripts = listOf(SocialMediaFixtures.tiktokDataScript(desc = null, statusCode = 10204))
            )
        )

        assertEquals(SocialMediaExtraction.Unavailable, result)
    }

    // -- YouTube

    @Test
    fun youtubeReadsTitleAndDescription() {
        val post = found(
            SocialMediaPageSnapshot(
                url = "https://www.youtube.com/shorts/abc",
                globals = mapOf(
                    "youtubeVideoDetails" to SocialMediaFixtures.youtubeVideoDetails(
                        "Spicy Tomato Pasta #shorts",
                        "Ingredients:\n200 g spaghetti\n3 garlic cloves"
                    )
                )
            )
        )

        assertEquals("Spicy Tomato Pasta #shorts\n\nIngredients:\n200 g spaghetti\n3 garlic cloves", post.caption)
        assertEquals("Pasta Channel", post.author)
        assertEquals("https://i.ytimg.example/large.jpg", post.imageUrl)
    }

    @Test
    fun consentPageNeedsInteraction() {
        val result = SocialMediaExtractor.extract(
            SocialMediaPageSnapshot(
                url = "https://consent.youtube.com/m?continue=https%3A%2F%2Fwww.youtube.com%2Fshorts%2Fabc",
                meta = mapOf("og:title" to "Before you continue to YouTube")
            )
        )

        assertEquals(SocialMediaExtraction.NeedsInteraction, result)
    }

    // -- Pinterest

    @Test
    fun pinterestPinLinksToTheRecipeWebsite() {
        val post = found(
            SocialMediaPageSnapshot(
                url = "https://de.pinterest.com/pin/177118197842899799/",
                meta = mapOf(
                    "og:description" to "This Pin was discovered by Jennifer. Discover (and save!) your own Pins on Pinterest.",
                    "pinterestapp:source" to "https://recipes.example/seafood-pasta/",
                    "og:image" to "https://i.pinimg.example/736x/pin.jpg"
                ),
                jsonLd = listOf("""{"@type":"SocialMediaPosting","headline":"20-Minute Seafood Pasta"}""")
            )
        )

        assertEquals("https://recipes.example/seafood-pasta/", post.linkedRecipeUrl)
        assertTrue(post.caption.startsWith("20-Minute Seafood Pasta"))
    }

    @Test
    fun pinterestPinLinkingToSocialMediaIsNotForwarded() {
        val post = found(
            SocialMediaPageSnapshot(
                url = "https://www.pinterest.com/pin/1/",
                meta = mapOf(
                    "og:description" to "Brussels sprouts with smoked tofu",
                    "pinterestapp:source" to "https://www.instagram.com/p/POST123/"
                )
            )
        )

        assertNull(post.linkedRecipeUrl)
    }

    @Test
    fun pinterestRedirectToAGeneralPageIsNotTakenForThePin() {
        // logged out, some pins redirect to /ideas/ (seen on live pages, December 2026)
        val result = SocialMediaExtractor.extract(
            SocialMediaPageSnapshot(
                url = "https://www.pinterest.com/ideas/",
                meta = mapOf(
                    "og:title" to "Explore the best of Pinterest",
                    "og:description" to "Discover recipes, home ideas, style inspiration and other ideas to try.",
                    "og:type" to "website"
                )
            )
        )

        assertEquals(SocialMediaExtraction.Unavailable, result)
    }

    @Test
    fun pinterestRedirectStillForwardsThePinsLink() {
        val post = found(
            SocialMediaPageSnapshot(
                url = "https://www.pinterest.com/ideas/",
                meta = mapOf(
                    "og:description" to "Discover recipes, home ideas, style inspiration and other ideas to try.",
                    "pinterestapp:source" to "https://recipes.example/20-chicken-dinners/"
                )
            )
        )

        assertEquals("https://recipes.example/20-chicken-dinners/", post.linkedRecipeUrl)
        assertEquals("", post.caption)
    }

    @Test
    fun pinterestShortLinkIsStillLoading() {
        val result = SocialMediaExtractor.extract(
            SocialMediaPageSnapshot(url = "https://pin.it/abc", meta = mapOf("og:description" to "Pinterest"))
        )

        assertEquals(SocialMediaExtraction.Pending, result)
    }

    // -- Facebook

    @Test
    fun facebookCountersAndPageNameAreRemoved() {
        // the title is the longest text, the descriptions are cut off
        val post = found(
            SocialMediaPageSnapshot(
                url = "https://www.facebook.com/reel/1",
                meta = mapOf(
                    "og:title" to "52K views · 68 reactions | Easy Lamb Shanks from @gulasgrub for Easter, slow cooked! | Tasty",
                    "og:description" to "Easy Lamb Shanks from @gulasgrub for Easter, slow…",
                    "twitter:title" to "52K views · 68 reactions | Easy Lamb Shanks from @gulasgrub for..."
                )
            )
        )

        assertEquals("Easy Lamb Shanks from @gulasgrub for Easter, slow cooked!", post.caption)
        assertFalse(post.structured)
    }

    @Test
    fun facebookCutOffTitleKeepsItsText() {
        val caption = "We're counting down our top recipes of 2026, and these Korean marinated eggs made the list! 🥚\n\nTry them for yourself to see why they were our 5th m"
        val post = found(
            SocialMediaPageSnapshot(
                url = "https://www.facebook.com/reel/2",
                meta = mapOf(
                    "og:title" to "639K views · 4.6K reactions | $caption",
                    "og:description" to "We're counting down our top recipes of 2026, and these Korean marinated eggs made the list! 🥚..."
                )
            )
        )

        assertEquals(caption, post.caption)
    }

    @Test
    fun facebookCountersAloneAreNoText() {
        val result = SocialMediaExtractor.extract(
            SocialMediaPageSnapshot(
                url = "https://www.facebook.com/tasty/videos/3",
                meta = mapOf("og:title" to "7.6K views · 103 reactions", "og:description" to "", "twitter:title" to "3 comments")
            )
        )

        assertEquals(SocialMediaExtraction.Pending, result)
    }

    @Test
    fun facebookCaptionWithNumbersIsKept() {
        assertEquals(
            "3 eggs and 200 g flour | that's all",
            SocialMediaExtractor.cleanFacebookMetaText("3 eggs and 200 g flour | that's all")
        )
        assertEquals("Pancakes", SocialMediaExtractor.cleanFacebookMetaText("1.2M views | Pancakes | Tasty"))
    }

    // -- other pages

    @Test
    fun recipeWebsiteIsForwardedToTheUrlImport() {
        val post = found(
            SocialMediaPageSnapshot(
                url = "https://recipes.example/pasta",
                jsonLd = listOf("""{"@context":"https://schema.org","@type":["Recipe","NewsArticle"],"name":"Pasta"}""")
            )
        )

        assertEquals("https://recipes.example/pasta", post.linkedRecipeUrl)
    }

    @Test
    fun otherPagesUseTheLongestMetaDescription() {
        val post = found(
            SocialMediaPageSnapshot(
                url = "https://www.threads.net/@chef/post/abc",
                meta = mapOf(
                    "og:title" to "chef on Threads",
                    "og:description" to "Brussels sprouts with smoked tofu: 500 g sprouts, 200 g tofu, roast 20 min"
                )
            )
        )

        assertEquals(SocialMediaPlatform.THREADS, post.platform)
        assertEquals("Brussels sprouts with smoked tofu: 500 g sprouts, 200 g tofu, roast 20 min", post.caption)
        assertFalse(post.structured)
    }

    @Test
    fun emptyOrBlankPageIsPending() {
        assertEquals(SocialMediaExtraction.Pending, SocialMediaExtractor.extract(SocialMediaPageSnapshot(url = "about:blank")))
        assertEquals(
            SocialMediaExtraction.Pending,
            SocialMediaExtractor.extract(SocialMediaPageSnapshot(url = "https://www.instagram.com/p/POST123/"))
        )
    }

    @Test
    fun brokenDataScriptsFallBackToMeta() {
        val post = found(
            SocialMediaPageSnapshot(
                url = "https://www.tiktok.com/@pastachef/video/1",
                meta = mapOf("og:description" to "Pasta alla vodka"),
                dataScripts = listOf("{not json")
            )
        )

        assertEquals("Pasta alla vodka", post.caption)
    }

    @Test
    fun instagramKeepsAtMostThreeAuthorComments() {
        val post = found(
            SocialMediaPageSnapshot(
                url = "https://www.instagram.com/p/POST123/",
                dataScripts = listOf(
                    SocialMediaFixtures.instagramDataScript(
                        comments = (1..5).map { Comment("chef", "Part $it", createdAt = 100L + it) }
                    )
                )
            )
        )

        assertEquals(listOf("Part 1", "Part 2", "Part 3"), post.authorComments)
    }
}
