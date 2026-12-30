package de.kitshn.socialimport

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** Synthetic page data, shaped like what the platforms embed (checked against live pages in December 2026). */
internal object SocialMediaFixtures {

    const val RECIPE_COMMENT = "RECIPE:\nIngredients:\n- 500 g brussels sprouts\n- 200 g smoked tofu\n\nSteps:\n1. Roast the sprouts.\n2. Fry the tofu."

    data class Comment(
        val username: String,
        val text: String,
        val createdAt: Long,
        val parentId: String? = null
    )

    /** Instagram logged-out post page: `xig_polaris_media`, wrapped in Relay's prefetch cache */
    fun instagramDataScript(
        shortcode: String = "POST123",
        author: String = "chef",
        caption: String = "Crunchy brussels sprouts! Recipe in the comments 👇 #vegan",
        comments: List<Comment> = emptyList()
    ): String {
        val media = buildJsonObject {
            put("__typename", "XIGPolarisImageMedia")
            put("pk", "1")
            put("code", shortcode)
            putJsonObject("user") {
                put("pk", "2")
                put("username", author)
                // the author's other posts are in the same data
                putJsonObject("polaris_ordered_timeline_connection") {
                    putJsonArray("edges") {
                        addJsonObject {
                            put("node", instagramMedia("OTHER1", author, "Another post"))
                        }
                    }
                }
            }
            putJsonObject("caption") {
                put("pk", "3")
                put("text", caption)
                put("created_at", 100)
            }
            putJsonObject("image_versions2") {
                putJsonArray("candidates") {
                    addJsonObject { put("url", "https://cdn.example/full.jpg"); put("width", 1080) }
                    addJsonObject { put("url", "https://cdn.example/small.jpg"); put("width", 320) }
                }
            }
            put("display_uri", "https://cdn.example/display.jpg")
        }

        val polarisMedia = buildJsonObject {
            put("__typename", "XIGPolarisImageMedia")
            put("pk", "1")
            put("code", shortcode)
            put("if_not_gated_logged_out", media)
            putJsonObject("comments_connection") {
                putJsonArray("edges") {
                    comments.forEachIndexed { index, comment ->
                        addJsonObject {
                            putJsonObject("node") {
                                put("pk", "c$index")
                                put("created_at", comment.createdAt)
                                putJsonObject("user") { put("username", comment.username); put("pk", "u$index") }
                                put("text", comment.text)
                                put("parent_comment_id", comment.parentId)
                                put("__typename", "XIGComment")
                            }
                            put("cursor", null as String?)
                        }
                    }
                }
            }
        }

        return relayWrapper(buildJsonObject { put("xig_polaris_media", polarisMedia) })
    }

    /** Instagram signed-in post page: the caption object carries the author too */
    fun instagramSignedInDataScript(shortcode: String, author: String, caption: String): String =
        relayWrapper(buildJsonObject {
            putJsonObject("xdt_api__v1__media__shortcode__web_info") {
                putJsonArray("items") {
                    addJsonObject {
                        put("pk", "1")
                        put("code", shortcode)
                        putJsonObject("user") { put("username", author) }
                        putJsonObject("caption") {
                            put("text", caption)
                            put("created_at", 1)
                            putJsonObject("user") { put("username", author) }
                        }
                    }
                }
            }
        })

    fun instagramMedia(shortcode: String, author: String, caption: String) = buildJsonObject {
        put("pk", shortcode.hashCode().toString())
        put("code", shortcode)
        putJsonObject("user") { put("username", author) }
        putJsonObject("caption") { put("text", caption) }
    }

    private fun relayWrapper(data: JsonObject): String = buildJsonObject {
        put("require", buildJsonArray {
            add(buildJsonArray {
                add("ScheduledServerJS"); add("handle"); add(null as String?)
                add(buildJsonArray {
                    addJsonObject {
                        putJsonObject("__bbox") {
                            put("require", buildJsonArray {
                                add(buildJsonArray {
                                    add("RelayPrefetchedStreamCache"); add("next"); add(buildJsonArray { })
                                    add(buildJsonArray {
                                        add("adp_PolarisLoggedOutDesktopWWW")
                                        addJsonObject {
                                            putJsonObject("__bbox") {
                                                put("complete", true)
                                                putJsonObject("result") { put("data", data) }
                                            }
                                        }
                                    })
                                })
                            })
                        }
                    }
                })
            })
        })
    }.toString()

    /** TikTok `__UNIVERSAL_DATA_FOR_REHYDRATION__` */
    fun tiktokDataScript(
        desc: String? = "Pasta alla vodka\n\n500 g penne\n140 g tomato paste\n1 cup cream",
        author: String = "pastachef",
        statusCode: Int = 0,
        photoPost: Boolean = false
    ): String = buildJsonObject {
        putJsonObject("__DEFAULT_SCOPE__") {
            putJsonObject("webapp.app-context") { put("language", "en") }
            putJsonObject("webapp.video-detail") {
                put("statusCode", statusCode)
                if(desc != null) putJsonObject("itemInfo") {
                    putJsonObject("itemStruct") {
                        put("id", "7536427632695479559")
                        put("desc", desc)
                        putJsonObject("author") { put("uniqueId", author) }
                        putJsonObject("video") {
                            put("cover", "https://tiktokcdn.example/cover.jpg")
                            put("originCover", "https://tiktokcdn.example/origin.jpg")
                        }
                        if(photoPost) putJsonObject("imagePost") {
                            putJsonArray("images") {
                                addJsonObject {
                                    putJsonObject("imageURL") {
                                        putJsonArray("urlList") { add("https://tiktokcdn.example/photo1.jpg") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }.toString()

    fun youtubeVideoDetails(title: String, description: String) = buildJsonObject {
        put("videoId", "abc")
        put("title", title)
        put("shortDescription", description)
        put("author", "Pasta Channel")
        putJsonObject("thumbnail") {
            putJsonArray("thumbnails") {
                addJsonObject { put("url", "https://i.ytimg.example/small.jpg") }
                addJsonObject { put("url", "https://i.ytimg.example/large.jpg") }
            }
        }
    }.toString()
}
