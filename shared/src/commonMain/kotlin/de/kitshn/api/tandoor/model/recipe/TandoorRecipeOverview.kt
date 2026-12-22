package de.kitshn.api.tandoor.model.recipe

import androidx.compose.runtime.Composable
import coil3.request.ImageRequest
import coil3.request.crossfade
import de.kitshn.api.tandoor.TandoorClient
import de.kitshn.api.tandoor.model.TandoorKeywordOverview
import de.kitshn.util.json
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

/**
 * Author of a recipe. Only [display_name] is guaranteed: recipes opened through a
 * public share link (no account) only expose the display name since Tandoor 2.7.
 */
@Serializable
data class TandoorRecipeCreatedBy(
    val id: Int? = null,
    val username: String? = null,
    val display_name: String = ""
)

@Serializable
class TandoorRecipeOverview(
    val id: Int,
    // lower than 128 characters
    val name: String,
    // lower than 512 characters
    val description: String? = null,
    // url to an image
    val image: String? = null,
    val keywords: List<TandoorKeywordOverview>,
    val working_time: Int,
    val waiting_time: Int,
    val created_by: TandoorRecipeCreatedBy? = null,
    val created_at: String,
    val updated_at: String,
    val internal: Boolean,
    val servings: Int,
    // lower or equal than 32 characters
    val servings_text: String,
    val rating: Double? = null,
    val last_cooked: String? = null,
    val new: Boolean? = false,
    val recent: String? = null
) {

    @Transient
    var client: TandoorClient? = null

    @Composable
    fun loadThumbnail(): ImageRequest? {
        return if(image == null || client == null) {
            null
        } else {
            return client!!.media.createImageBuilder(image)
                .crossfade(true)
                .build()
        }
    }

    companion object {
        fun parse(client: TandoorClient, data: JsonObject): TandoorRecipeOverview {
            val obj = json.decodeFromJsonElement<TandoorRecipeOverview>(data)
            obj.client = client
            return obj
        }
    }

}