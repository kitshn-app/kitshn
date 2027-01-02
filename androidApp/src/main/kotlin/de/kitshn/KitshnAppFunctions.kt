package de.kitshn

import androidx.annotation.RequiresApi
import androidx.appfunctions.AppFunctionDeclaration
import androidx.appfunctions.AppFunctionAppUnknownException
import androidx.appfunctions.AppFunctionElementNotFoundException
import androidx.appfunctions.AppFunctionInvalidArgumentException
import androidx.appfunctions.AppFunctionSerializable
import androidx.appfunctions.AppFunctionService
import androidx.appfunctions.AppFunctionServiceEntryPoint
import de.kitshn.api.tandoor.TandoorClient
import de.kitshn.api.tandoor.route.TandoorRecipeQueryParameters
import de.kitshn.repo.ShoppingRepo
import de.kitshn.session.TandoorSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * Result containing a list of recipes matching the search criteria.
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class RecipeSearchResult(
    /** The list of recipes matching the query and time constraints. */
    val recipes: List<RecipeSummary>,
    /** The total count of matching recipes found. */
    val totalCount: Int,
)

/**
 * Summary details of an individual recipe.
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class RecipeSummary(
    /** The unique identifier of the recipe. */
    val id: String,
    /** The title of the recipe. */
    val name: String,
    /** A short summary description of the recipe, if available. */
    val description: String?,
    /** The working and preparation time in minutes required for the recipe. */
    val prepTimeMinutes: Int,
    /** The passive waiting or cooking time in minutes required for the recipe. */
    val waitingTimeMinutes: Int,
    /** The number of servings this recipe yields. */
    val servings: Int,
    /** The user rating of the recipe from 1 to 5, if rated. */
    val rating: Double?,
    /** The list of tag/keyword names associated with the recipe. */
    val tags: List<String>,
    /** The ISO date string when this recipe was last cooked, if available. */
    val lastCooked: String?,
)

/**
 * Detailed information about a specific recipe, including its ingredients.
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class RecipeDetails(
    /** The unique identifier of the recipe. */
    val id: String,
    /** The title of the recipe. */
    val name: String,
    /** A short summary description of the recipe, if available. */
    val description: String?,
    /** The working and preparation time in minutes required for the recipe. */
    val prepTimeMinutes: Int,
    /** The passive waiting or cooking time in minutes required for the recipe. */
    val waitingTimeMinutes: Int,
    /** The number of servings this recipe yields. */
    val servings: Int,
    /** The user rating of the recipe from 1 to 5, if rated. */
    val rating: Double?,
    /** The list of tag/keyword names associated with the recipe. */
    val tags: List<String>,
    /** The formatted list of ingredients required for the recipe. */
    val ingredients: List<String>,
    /** The number of preparation steps in the recipe. */
    val stepsCount: Int,
    /** The original source URL of the recipe, if imported from the web. */
    val sourceUrl: String?,
)

/**
 * Result confirming the addition of recipe ingredients to the shopping list.
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class AddIngredientsResult(
    /** The unique identifier of the recipe whose ingredients were added. */
    val recipeId: String,
    /** The title of the recipe whose ingredients were added. */
    val recipeName: String,
    /** The count of ingredient items added to the shopping list. */
    val itemsAddedCount: Int,
    /** The names of the individual ingredients added to the shopping list. */
    val addedIngredientNames: List<String>,
)

/**
 * Result confirming a scheduled meal plan entry.
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class ScheduleMealResult(
    /** The unique identifier of the created meal plan entry. */
    val mealPlanId: String,
    /** The unique identifier of the scheduled recipe. */
    val recipeId: String,
    /** The title of the scheduled recipe. */
    val recipeName: String,
    /** The target scheduled date in ISO 8601 format (YYYY-MM-DD). */
    val scheduledDate: String,
    /** The name of the meal type (e.g. Breakfast, Lunch, Dinner). */
    val mealType: String,
    /** A user-readable confirmation message of the scheduled meal. */
    val message: String,
)

/**
 * AppFunction service entry point exposing kitshn recipe management,
 * shopping lists, and meal planning capabilities to on-device AI agents and system orchestrators.
 */
@RequiresApi(36)
@AppFunctionServiceEntryPoint(
    serviceName = "KitshnAppFunctionService",
    appFunctionXmlFileName = "kitshn_app_function_service",
)
abstract class KitshnAppFunctions : AppFunctionService(), KoinComponent {

    private val session: TandoorSession by inject()
    private val shoppingRepo: ShoppingRepo by inject()

    private suspend fun getClient(): TandoorClient {
        val currentClient = session.client
        if (currentClient != null) return currentClient

        val credentials = session.loadPersistedCredentials()
            ?: throw AppFunctionAppUnknownException("User is not logged into any Tandoor server instance.")

        try {
            session.hydrate(credentials)
        } catch (e: Exception) {
            throw AppFunctionAppUnknownException("Failed to initialize Tandoor session: ${e.message}")
        }
        return session.client
            ?: throw AppFunctionAppUnknownException("Unable to initialize connection to Tandoor server.")
    }

    private suspend fun resolveKeywordIds(client: TandoorClient, names: List<String>): List<Int> {
        if (names.isEmpty()) return emptyList()
        return names.mapNotNull { name ->
            val trimmed = name.trim()
            trimmed.toIntOrNull() ?: run {
                val res = client.keyword.list(query = trimmed, pageSize = 10)
                res.results.firstOrNull { it.label.equals(trimmed, ignoreCase = true) }?.id
                    ?: res.results.firstOrNull()?.id
            }
        }.distinct()
    }

    private suspend fun resolveFoodIds(client: TandoorClient, names: List<String>): List<Int> {
        if (names.isEmpty()) return emptyList()
        return names.mapNotNull { name ->
            val trimmed = name.trim()
            trimmed.toIntOrNull() ?: run {
                val res = client.food.list(query = trimmed, pageSize = 10)
                res.results.firstOrNull { it.name.equals(trimmed, ignoreCase = true) }?.id
                    ?: res.results.firstOrNull()?.id
            }
        }.distinct()
    }

    private suspend fun resolveBookIds(client: TandoorClient, names: List<String>): List<Int> {
        if (names.isEmpty()) return emptyList()
        val allBooks = client.recipeBook.listAll().results
        return names.mapNotNull { name ->
            val trimmed = name.trim()
            trimmed.toIntOrNull() ?: allBooks.firstOrNull {
                it.name.equals(trimmed, ignoreCase = true)
            }?.id ?: allBooks.firstOrNull {
                it.name.contains(trimmed, ignoreCase = true)
            }?.id
        }.distinct()
    }

    /**
     * Searches saved recipes with detailed filtering by text query, tags, ingredients, recipe books,
     * preparation time, rating, servings, and sort order.
     *
     * Call this function when the user wants to find recipes or plan meals for a week, or before
     * calling "getRecipeDetails", "addIngredientsToShoppingList", or "scheduleMeal" to discover valid recipe IDs.
     *
     * Tip: If a specific query or filter combination returns 0 results, retry with an empty query ("")
     * and fewer filters to browse the user's available recipes.
     *
     * @param query Search text matching recipe title, ingredients, or descriptions. Leave empty to match all recipes.
     * @param maxPrepTimeMinutes Maximum working/preparation time in minutes. If 0 or negative, no limit is applied.
     * @param tags List of tag/keyword names (or numeric IDs) that recipes must match (e.g. ["vegetarian", "quick"]).
     * @param excludedTags List of tag/keyword names (or numeric IDs) to exclude from results.
     * @param ingredients List of ingredient/food names (or numeric IDs) that recipes must contain (e.g. ["chicken", "rice"]).
     * @param excludedIngredients List of ingredient/food names (or numeric IDs) that recipes must not contain.
     * @param books List of recipe book names (or numeric IDs) to filter by.
     * @param minRating Minimum user rating from 1 to 5. If 0 or negative, no minimum rating is applied.
     * @param minServings Minimum number of servings. If 0 or negative, no minimum is applied.
     * @param maxServings Maximum number of servings. If 0 or negative, no maximum is applied.
     * @param random If true, returns recipes in random order for meal-planning variety.
     * @param limit Maximum number of recipes to return (1 to 50, default 20). Use 20 or higher when browsing or planning meals.
     * @return A [RecipeSearchResult] containing matching recipes with tags, times, ratings, and last-cooked dates.
     * @throws AppFunctionInvalidArgumentException If any filter parameter is invalid.
     * @throws AppFunctionAppUnknownException If the user is not authenticated or a network error occurs.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun searchRecipes(
        query: String? = null,
        maxPrepTimeMinutes: Int = 0,
        tags: List<String> = emptyList(),
        excludedTags: List<String> = emptyList(),
        ingredients: List<String> = emptyList(),
        excludedIngredients: List<String> = emptyList(),
        books: List<String> = emptyList(),
        minRating: Int = 0,
        minServings: Int = 0,
        maxServings: Int = 0,
        random: Boolean = false,
        limit: Int = 20,
    ): RecipeSearchResult = withContext(Dispatchers.IO) {
        val client = getClient()

        val clampedLimit = limit.coerceIn(1, 50)
        val hasClientFilters = maxPrepTimeMinutes > 0 || minServings > 0 || maxServings > 0

        val (keywordIds, excludedKeywordIds, foodIds, excludedFoodIds, bookIds) = try {
            listOf(
                resolveKeywordIds(client, tags),
                resolveKeywordIds(client, excludedTags),
                resolveFoodIds(client, ingredients),
                resolveFoodIds(client, excludedIngredients),
                resolveBookIds(client, books),
            )
        } catch (e: Exception) {
            throw AppFunctionAppUnknownException("Failed to resolve search filters: ${e.message}")
        }

        if ((tags.isNotEmpty() && keywordIds.isEmpty()) ||
            (ingredients.isNotEmpty() && foodIds.isEmpty()) ||
            (books.isNotEmpty() && bookIds.isEmpty())
        ) {
            return@withContext RecipeSearchResult(recipes = emptyList(), totalCount = 0)
        }

        val response = try {
            client.recipe.list(
                parameters = TandoorRecipeQueryParameters(
                    query = query?.takeIf { it.isNotBlank() },
                    keywords = keywordIds.takeIf { it.isNotEmpty() },
                    keywordsAnd = keywordIds.isNotEmpty(),
                    keywordsAndNot = excludedKeywordIds.takeIf { it.isNotEmpty() },
                    foods = foodIds.takeIf { it.isNotEmpty() },
                    foodsAnd = foodIds.isNotEmpty(),
                    foodsAndNot = excludedFoodIds.takeIf { it.isNotEmpty() },
                    books = bookIds.takeIf { it.isNotEmpty() },
                    booksAnd = bookIds.isNotEmpty(),
                    ratingGte = minRating.takeIf { it > 0 },
                    random = random.takeIf { it },
                ),
                pageSize = if (hasClientFilters) 50 else clampedLimit,
            )
        } catch (e: Exception) {
            throw AppFunctionAppUnknownException("Failed to search recipes: ${e.message}")
        }

        var results = response.results
        if (maxPrepTimeMinutes > 0) {
            results = results.filter { it.working_time <= maxPrepTimeMinutes }
        }
        if (minServings > 0) {
            results = results.filter { it.servings >= minServings }
        }
        if (maxServings > 0) {
            results = results.filter { it.servings <= maxServings }
        }
        results = results.take(clampedLimit)

        val summaries = results.map { recipe ->
            RecipeSummary(
                id = recipe.id.toString(),
                name = recipe.name,
                description = recipe.description,
                prepTimeMinutes = recipe.working_time,
                waitingTimeMinutes = recipe.waiting_time,
                servings = recipe.servings,
                rating = recipe.rating,
                tags = recipe.keywords.map { it.label },
                lastCooked = recipe.last_cooked,
            )
        }

        RecipeSearchResult(
            recipes = summaries,
            totalCount = summaries.size,
        )
    }

    /**
     * Retrieves full details for a specific recipe, including its ingredients, tags, times, and step count.
     *
     * Required workflow: Call "searchRecipes" first to obtain a valid numeric recipeId if unknown.
     *
     * @param recipeId The unique identifier of the recipe to inspect.
     * @return A [RecipeDetails] object containing the recipe's metadata and ingredient list.
     * @throws AppFunctionInvalidArgumentException If the recipeId is empty or not a valid integer.
     * @throws AppFunctionElementNotFoundException If no recipe exists matching the provided recipeId.
     * @throws AppFunctionAppUnknownException If the user is not authenticated or a network error occurs.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun getRecipeDetails(
        recipeId: String,
    ): RecipeDetails = withContext(Dispatchers.IO) {
        val intRecipeId = recipeId.toIntOrNull()
            ?: throw AppFunctionInvalidArgumentException("Invalid recipeId '$recipeId'. Recipe ID must be a valid integer.")

        val client = getClient()

        val recipe = try {
            client.recipe.retrieve(intRecipeId)
        } catch (_: Exception) {
            throw AppFunctionElementNotFoundException("Recipe with ID $recipeId was not found.")
        }

        val ingredients = recipe.steps.flatMap { it.ingredients }.mapNotNull { ing ->
            val foodName = ing.food?.name
            val unitName = ing.unit?.name
            val amount = ing.amount.takeIf { it > 0.0 }
            when {
                foodName != null && amount != null && unitName != null -> "$amount $unitName $foodName"
                foodName != null && amount != null -> "$amount $foodName"
                foodName != null -> foodName
                else -> ing.note?.takeIf { it.isNotBlank() }
            }
        }

        RecipeDetails(
            id = recipe.id.toString(),
            name = recipe.name,
            description = recipe.description,
            prepTimeMinutes = recipe.working_time,
            waitingTimeMinutes = recipe.waiting_time,
            servings = recipe.servings,
            rating = recipe.rating,
            tags = recipe.keywords.map { it.name },
            ingredients = ingredients,
            stepsCount = recipe.steps.size,
            sourceUrl = recipe.source_url,
        )
    }

    /**
     * Appends all required ingredients from a specific recipe to the active shopping list.
     *
     * Required workflow: Call "searchRecipes" first to obtain a valid numeric recipeId if unknown.
     *
     * @param recipeId The unique identifier of the recipe whose ingredients should be added to the shopping list.
     * @return An [AddIngredientsResult] detailing the recipe and number of ingredients added.
     * @throws AppFunctionInvalidArgumentException If the recipeId is empty or invalid.
     * @throws AppFunctionElementNotFoundException If no recipe exists matching the provided recipeId.
     * @throws AppFunctionAppUnknownException If the user is not authenticated or a network error occurs.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun addIngredientsToShoppingList(
        recipeId: String,
    ): AddIngredientsResult = withContext(Dispatchers.IO) {
        val intRecipeId = recipeId.toIntOrNull()
            ?: throw AppFunctionInvalidArgumentException("Invalid recipeId '$recipeId'. Recipe ID must be a valid integer.")

        val client = getClient()

        val recipe = try {
            client.recipe.retrieve(intRecipeId)
        } catch (_: Exception) {
            throw AppFunctionElementNotFoundException("Recipe with ID $recipeId was not found.")
        }

        val ingredients = recipe.steps.flatMap { it.ingredients }
        if (ingredients.isNotEmpty()) {
            try {
                recipe.addToShopping(
                    entries = ingredients,
                    servings = recipe.servings.toDouble().coerceAtLeast(1.0),
                )
                shoppingRepo.sync()
            } catch (e: Exception) {
                throw AppFunctionAppUnknownException("Failed to add ingredients to shopping list: ${e.message}")
            }
        }

        val ingredientNames = ingredients.mapNotNull {
            it.food?.name ?: it.note?.takeIf { n -> n.isNotBlank() }
        }

        AddIngredientsResult(
            recipeId = recipe.id.toString(),
            recipeName = recipe.name,
            itemsAddedCount = ingredients.size,
            addedIngredientNames = ingredientNames,
        )
    }

    /**
     * Schedules a recipe to a specific date in the meal plan.
     *
     * Assigns the specified recipe to the user's meal planning schedule on the given date.
     * Required workflow: Call "searchRecipes" first to obtain a valid numeric recipeId if unknown.
     *
     * @param recipeId The unique identifier of the recipe to schedule.
     * @param dateIso The target date in ISO 8601 format (YYYY-MM-DD) on which the meal should be scheduled.
     * @param mealType Optional meal type name (e.g. "Breakfast", "Lunch", "Dinner"). Defaults to the first configured meal type if omitted or not matched.
     * @return A [ScheduleMealResult] confirming the scheduled meal plan entry details.
     * @throws AppFunctionInvalidArgumentException If the recipeId or date format is invalid.
     * @throws AppFunctionElementNotFoundException If the recipe with the provided recipeId cannot be found.
     * @throws AppFunctionAppUnknownException If the user is not authenticated or a network error occurs.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun scheduleMeal(
        recipeId: String,
        dateIso: String,
        mealType: String? = null,
    ): ScheduleMealResult = withContext(Dispatchers.IO) {
        val intRecipeId = recipeId.toIntOrNull()
            ?: throw AppFunctionInvalidArgumentException("Invalid recipeId '$recipeId'. Recipe ID must be a valid integer.")

        val date = try {
            LocalDate.parse(dateIso)
        } catch (_: Exception) {
            throw AppFunctionInvalidArgumentException("Invalid date format '$dateIso'. Expected format is YYYY-MM-DD.")
        }

        val client = getClient()

        val recipe = try {
            client.recipe.retrieve(intRecipeId)
        } catch (_: Exception) {
            throw AppFunctionElementNotFoundException("Recipe with ID $recipeId was not found.")
        }

        val resolvedMealType = try {
            val existingMealTypes = client.mealType.listAll().results
            val requested = mealType.orEmpty().trim()
            val matched = if (requested.isNotEmpty()) {
                existingMealTypes.firstOrNull { it.name.equals(requested, ignoreCase = true) }
                    ?: existingMealTypes.firstOrNull { it.name.contains(requested, ignoreCase = true) }
            } else {
                null
            }
            matched ?: existingMealTypes.firstOrNull() ?: client.mealType.create(
                name = requested.ifEmpty { "Dinner" },
                order = 1,
            )
        } catch (e: Exception) {
            throw AppFunctionAppUnknownException("Failed to determine meal type for meal plan: ${e.message}")
        }

        val mealPlan = try {
            client.mealPlan.create(
                title = recipe.name,
                recipe = recipe.toOverview(),
                servings = recipe.servings.toDouble().coerceAtLeast(1.0),
                from_date = date,
                meal_type = resolvedMealType,
            )
        } catch (e: Exception) {
            throw AppFunctionAppUnknownException("Failed to schedule meal plan entry: ${e.message}")
        }

        ScheduleMealResult(
            mealPlanId = mealPlan.id.toString(),
            recipeId = recipe.id.toString(),
            recipeName = recipe.name,
            scheduledDate = dateIso,
            mealType = resolvedMealType.name,
            message = "Successfully scheduled '${recipe.name}' for $dateIso (${resolvedMealType.name}).",
        )
    }
}
