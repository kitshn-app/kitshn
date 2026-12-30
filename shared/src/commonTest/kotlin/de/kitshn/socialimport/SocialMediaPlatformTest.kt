package de.kitshn.socialimport

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SocialMediaPlatformTest {

    @Test
    fun detectsPlatformsIncludingSubdomainsAndShortLinks() {
        mapOf(
            "https://www.instagram.com/p/DgHzRfylVHg/?igsh=abc" to SocialMediaPlatform.INSTAGRAM,
            "https://instagram.com/reel/abc/" to SocialMediaPlatform.INSTAGRAM,
            "https://instagr.am/p/abc" to SocialMediaPlatform.INSTAGRAM,
            "https://www.tiktok.com/@chef/video/123" to SocialMediaPlatform.TIKTOK,
            "https://vm.tiktok.com/ZMabc/" to SocialMediaPlatform.TIKTOK,
            "https://vt.tiktok.com/ZSabc/" to SocialMediaPlatform.TIKTOK,
            "https://m.tiktok.com/v/123.html" to SocialMediaPlatform.TIKTOK,
            "https://www.youtube.com/shorts/abc" to SocialMediaPlatform.YOUTUBE,
            "https://m.youtube.com/watch?v=abc" to SocialMediaPlatform.YOUTUBE,
            "https://youtu.be/abc" to SocialMediaPlatform.YOUTUBE,
            "https://www.facebook.com/reel/123" to SocialMediaPlatform.FACEBOOK,
            "https://fb.watch/abc/" to SocialMediaPlatform.FACEBOOK,
            "https://www.threads.net/@chef/post/abc" to SocialMediaPlatform.THREADS,
            "https://www.pinterest.com/pin/123/" to SocialMediaPlatform.PINTEREST,
            "https://de.pinterest.com/pin/123/" to SocialMediaPlatform.PINTEREST,
            "https://www.pinterest.co.uk/pin/123/" to SocialMediaPlatform.PINTEREST,
            "https://pin.it/abc" to SocialMediaPlatform.PINTEREST,
            "HTTPS://WWW.INSTAGRAM.COM/p/abc" to SocialMediaPlatform.INSTAGRAM
        ).forEach { (url, platform) ->
            assertEquals(platform, SocialMediaPlatform.detect(url), url)
        }
    }

    @Test
    fun otherUrlsAreNotSocialMedia() {
        listOf(
            "https://www.chefkoch.de/rezepte/123",
            // look-alikes
            "https://notinstagram.com/p/abc",
            "https://instagram.com.evil.example/p/abc",
            "https://mypinterestrecipes.com/pasta",
            "https://pinterest.recipes.example/pasta",
            // not a URL
            "instagram.com/p/abc",
            "",
            "https://"
        ).forEach { url ->
            assertNull(SocialMediaPlatform.detect(url), url)
        }
    }
}
