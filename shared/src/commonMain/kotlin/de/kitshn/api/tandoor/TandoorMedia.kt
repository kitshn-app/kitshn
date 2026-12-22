package de.kitshn.api.tandoor

import androidx.compose.runtime.Composable
import coil3.PlatformContext
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest

class TandoorMedia(
    val client: TandoorClient
) {

    @Composable
    fun createImageBuilder(endpoint: String): ImageRequest.Builder {
        return createImageBuilder(LocalPlatformContext.current, endpoint)
    }

    fun createImageBuilder(context: PlatformContext, endpoint: String): ImageRequest.Builder {
        val url = if(endpoint.startsWith("/")) "${client.credentials.instanceUrl}$endpoint" else endpoint
        return getImageBuilderByContext(context).data(url)
    }

    // auth headers for instance images are added by the shared http client (installTandoor)
    fun getImageBuilderByContext(context: PlatformContext): ImageRequest.Builder {
        return ImageRequest.Builder(context)
    }

    @Composable
    fun getImageBuilder(): ImageRequest.Builder {
        return getImageBuilderByContext(LocalPlatformContext.current)
    }

}