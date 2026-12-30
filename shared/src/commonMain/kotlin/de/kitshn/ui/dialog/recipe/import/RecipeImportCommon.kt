package de.kitshn.ui.dialog.recipe.import

import androidx.compose.ui.unit.min
import androidx.compose.foundation.layout.BoxWithConstraints
import kitshn.shared.generated.resources.recipe_import_upload_image
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.Composable
import kitshn.shared.generated.resources.action_continue
import androidx.compose.material3.Button
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextField
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import de.kitshn.api.tandoor.TandoorRequestState
import de.kitshn.api.tandoor.TandoorRequestStateState
import de.kitshn.api.tandoor.UserMessageException
import de.kitshn.api.tandoor.model.recipe.TandoorRecipe
import de.kitshn.api.tandoor.model.recipe.TandoorRecipeFromSource
import de.kitshn.ui.component.settings.SettingsListItemPosition
import de.kitshn.ui.component.settings.SettingsSwitchListItem
import de.kitshn.ui.dialog.ChoosePhotoBottomSheet
import de.kitshn.ui.theme.Typography
import kitshn.shared.generated.resources.Res
import kitshn.shared.generated.resources.common_name
import kitshn.shared.generated.resources.common_selected
import kitshn.shared.generated.resources.common_steps
import kitshn.shared.generated.resources.common_tags
import kitshn.shared.generated.resources.common_title_image
import kitshn.shared.generated.resources.error_recipe_name_required
import kitshn.shared.generated.resources.recipe_import_auto_sort_ingredients
import kitshn.shared.generated.resources.recipe_import_auto_sort_ingredients_description
import kitshn.shared.generated.resources.recipe_import_divide_steps
import kitshn.shared.generated.resources.recipe_import_divide_steps_description
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

// ensure recipe gets imported only once (issue #29)
val IMPORT_URI_BLACKLIST = mutableListOf<String>()

/** Which image becomes the recipe's cover image. */
sealed interface RecipeImportImageChoice {
    /** found by Tandoor, passed to it as a link */
    data class Url(val url: String) : RecipeImportImageChoice

    /** the image of the imported post (social media), downloaded by kitshn */
    data object Post : RecipeImportImageChoice

    /** an image the user picked */
    data object Own : RecipeImportImageChoice
}

class RecipeImportCommonStateData {

    var url by mutableStateOf("")
    var recipeFromSource by mutableStateOf<TandoorRecipeFromSource?>(null)

    val availableImageUrls = mutableStateListOf<String>()

    /** see [RecipeImportImageChoice.Post], set with [updatePostImage] */
    var postImage by mutableStateOf<ByteArray?>(null)
        private set

    /** see [RecipeImportImageChoice.Own], set with [addOwnImage] */
    var ownImage by mutableStateOf<ByteArray?>(null)
        private set

    var selectedImage by mutableStateOf<RecipeImportImageChoice?>(null)
        private set

    /** the user tapped an image, automatic choices don't override that anymore */
    private var imageChosenByUser = false

    val selectedKeywords = mutableStateListOf<String>()

    var splitSteps by mutableStateOf(true)
    var autoSortIngredients by mutableStateOf(true)

    fun populate() {
        availableImageUrls.clear()
        recipeFromSource!!.recipe!!.imageUrl.ifBlank { null }?.let {
            availableImageUrls.add(it)
        }
        availableImageUrls.addAll(recipeFromSource!!.images)

        if(!imageChosenByUser) selectedImage = defaultImage()

        selectedKeywords.clear()
        selectedKeywords.addAll(recipeFromSource!!.recipe!!.keywords.map { it.name ?: "" })
    }

    fun selectImage(choice: RecipeImportImageChoice) {
        imageChosenByUser = true
        selectedImage = choice
    }

    /** the post's image usually fits best, it's preselected unless the user chose another one */
    fun updatePostImage(image: ByteArray?) {
        postImage = image
        if(!imageChosenByUser) selectedImage = defaultImage()
    }

    fun addOwnImage(image: ByteArray) {
        ownImage = image
        selectImage(RecipeImportImageChoice.Own)
    }

    private fun defaultImage(): RecipeImportImageChoice? = when {
        postImage != null -> RecipeImportImageChoice.Post
        else -> availableImageUrls.firstOrNull()?.let { RecipeImportImageChoice.Url(it) }
    }

    suspend fun import(
        onViewRecipe: (recipe: TandoorRecipe) -> Unit,
        onDismiss: () -> Unit
    ) {
        if(recipeFromSource!!.recipe!!.name.isBlank()) {
            throw UserMessageException(getString(Res.string.error_recipe_name_required))
        }

        if(url.isNotBlank()) {
            // ensure recipe gets imported only once (issue #29)
            if(IMPORT_URI_BLACKLIST.contains(url)) return
            IMPORT_URI_BLACKLIST.add(url)
        }

        val choice = selectedImage
        val imageUrl = (choice as? RecipeImportImageChoice.Url)?.url ?: ""

        val recipe = recipeFromSource!!.create(
            imageUrl = imageUrl,
            keywords = selectedKeywords,
            splitSteps = splitSteps,
            autoSortIngredients = autoSortIngredients
        )

        val imageFile = when(choice) {
            RecipeImportImageChoice.Post -> postImage
            RecipeImportImageChoice.Own -> ownImage
            else -> null
        }

        if(imageFile != null) {
            recipe.uploadImage(imageFile)
        } else {
            recipe.setImageUrl(imageUrl)
        }

        onDismiss()
        onViewRecipe(recipe)
    }

}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
fun LazyListScope.RecipeImportCommon(
    fetchRequestState: TandoorRequestState,
    data: RecipeImportCommonStateData,

    containerSize: Dp,
    displayDivider: Boolean = true
) {
    if(fetchRequestState.state == TandoorRequestStateState.SUCCESS && data.recipeFromSource != null) {
        item {
            if(displayDivider) HorizontalDivider(
                Modifier.padding(start = 16.dp, end = 16.dp)
            )
        }

        item {
            SectionHeading(stringResource(Res.string.common_name))
        }

        item {
            var recipeName by remember(data.recipeFromSource) {
                mutableStateOf(data.recipeFromSource!!.recipe!!.name)
            }

            TextField(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp),
                value = recipeName,
                onValueChange = {
                    recipeName = it
                    data.recipeFromSource!!.recipe!!.name = it
                },
                singleLine = true,
                isError = recipeName.isBlank()
            )
        }

        item {
            SectionHeading(stringResource(Res.string.common_title_image))
        }

        item {
            var showChoosePhotoDialog by remember { mutableStateOf(false) }

            // portrait tiles of equal size, scrolls sideways when there are more than fit;
            // narrow enough that two always fit, so an image and the upload tile are never cut off
            BoxWithConstraints {
            val tileWidth = min(containerSize * 0.75f, (maxWidth - 32.dp - 8.dp) / 2)

            LazyRow(
                modifier = Modifier.padding(top = 8.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                data.postImage?.let { image ->
                    item(key = "post") {
                        ImportImageTile(
                            model = image,
                            selected = data.selectedImage == RecipeImportImageChoice.Post,
                            width = tileWidth,
                            height = containerSize,
                            onClick = { data.selectImage(RecipeImportImageChoice.Post) }
                        )
                    }
                }

                items(data.availableImageUrls, key = { "url-$it" }) { url ->
                    ImportImageTile(
                        model = url,
                        selected = data.selectedImage == RecipeImportImageChoice.Url(url),
                        width = tileWidth,
                        height = containerSize,
                        onClick = { data.selectImage(RecipeImportImageChoice.Url(url)) }
                    )
                }

                data.ownImage?.let { image ->
                    item(key = "own") {
                        ImportImageTile(
                            model = image,
                            selected = data.selectedImage == RecipeImportImageChoice.Own,
                            width = tileWidth,
                            height = containerSize,
                            onClick = { data.selectImage(RecipeImportImageChoice.Own) }
                        )
                    }
                }

                item(key = "upload") {
                    ImportUploadTile(
                        width = tileWidth,
                        height = containerSize,
                        onClick = { showChoosePhotoDialog = true }
                    )
                }
            }
            }

            ChoosePhotoBottomSheet(
                shown = showChoosePhotoDialog,
                onSelect = { data.addOwnImage(it) },
                onDismiss = {
                    showChoosePhotoDialog = false
                }
            )
        }

        item {
            SectionHeading(stringResource(Res.string.common_tags))
        }

        item {
            LazyColumn(
                Modifier
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp)
                    .clip(MaterialTheme.shapes.extraLarge)
                    .height(containerSize)
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainer)
            ) {
                // evaluated lazily, the recipe may be gone by then
                val keywords = data.recipeFromSource?.recipe?.keywords ?: return@LazyColumn

                items(keywords.size) {
                    val keyword = keywords[it]
                    val checked = data.selectedKeywords.contains(keyword.name)

                    fun toggle() {
                        if(checked) {
                            data.selectedKeywords.remove(keyword.name)
                        } else {
                            data.selectedKeywords.add(keyword.name ?: "")
                        }
                    }

                    ListItem(
                        modifier = Modifier
                            .clickable { toggle() },
                        colors = ListItemDefaults.colors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer
                        ),
                        leadingContent = {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { toggle() }
                            )
                        },
                        headlineContent = {
                            Text(keyword.label ?: "")
                        }
                    )
                }
            }
        }

        item {
            SectionHeading(stringResource(Res.string.common_steps))
        }

        item {
            SettingsSwitchListItem(
                modifier = Modifier.padding(top = 16.dp, start = 16.dp, end = 16.dp),
                position = SettingsListItemPosition.TOP,
                label = { Text(text = stringResource(Res.string.recipe_import_divide_steps)) },
                description = { Text(text = stringResource(Res.string.recipe_import_divide_steps_description)) },
                icon = Icons.Rounded.Compress,
                contentDescription = stringResource(Res.string.recipe_import_divide_steps),
                checked = data.splitSteps
            ) {
                data.splitSteps = it
            }
        }

        item {
            Spacer(Modifier.height(ListItemDefaults.SegmentedGap))
        }

        item {
            SettingsSwitchListItem(
                modifier = Modifier.padding(bottom = 16.dp, start = 16.dp, end = 16.dp),
                position = SettingsListItemPosition.BOTTOM,
                label = { Text(text = stringResource(Res.string.recipe_import_auto_sort_ingredients)) },
                description = { Text(text = stringResource(Res.string.recipe_import_auto_sort_ingredients_description)) },
                icon = Icons.AutoMirrored.Rounded.Sort,
                contentDescription = stringResource(Res.string.recipe_import_auto_sort_ingredients),
                checked = data.autoSortIngredients
            ) {
                data.autoSortIngredients = it
            }
        }
    }
}

/** Below the input of an import dialog (URL, social media): starts loading. Text only, like the app's other "Continue" buttons. */
@Composable
fun RecipeImportContinueButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Button(
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        onClick = onClick
    ) {
        Text(stringResource(Res.string.action_continue))
    }
}

@Composable
private fun SectionHeading(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
        style = Typography().titleLarge
    )
}

@Composable
private fun ImportImageTile(
    model: Any,
    selected: Boolean,
    width: Dp,
    height: Dp,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(width, height)
            .clip(MaterialTheme.shapes.extraLarge)
            // visible while loading or if the image can't be loaded
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick)
    ) {
        AsyncImage(
            modifier = Modifier.fillMaxSize(),
            model = model,
            contentDescription = null,
            contentScale = ContentScale.Crop
        )

        if(selected) Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.3f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = stringResource(Res.string.common_selected),
                tint = Color.White
            )
        }
    }
}

/** always the last tile, so it's clear that an own image can be used */
@Composable
private fun ImportUploadTile(
    width: Dp,
    height: Dp,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(width, height)
            .clip(MaterialTheme.shapes.extraLarge)
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.AddPhotoAlternate,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer
            )
            Text(
                text = stringResource(Res.string.recipe_import_upload_image),
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center
            )
        }
    }
}
