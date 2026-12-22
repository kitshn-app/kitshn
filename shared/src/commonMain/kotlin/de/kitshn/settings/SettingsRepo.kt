@file:OptIn(ExperimentalTime::class)

package de.kitshn.settings

import com.russhwolf.settings.ExperimentalSettingsApi
import com.russhwolf.settings.ObservableSettings
import com.russhwolf.settings.Settings
import com.russhwolf.settings.coroutines.getBooleanFlow
import com.russhwolf.settings.coroutines.getIntOrNullFlow
import com.russhwolf.settings.coroutines.getLongFlow
import com.russhwolf.settings.coroutines.getStringFlow
import com.russhwolf.settings.coroutines.getStringOrNullFlow
import com.russhwolf.settings.observable.makeObservable
import de.kitshn.api.tandoor.TandoorCredentials
import de.kitshn.api.tandoor.TandoorTimeoutSettings
import de.kitshn.api.tandoor.model.shopping.TandoorShoppingList
import de.kitshn.api.tandoor.model.shopping.TandoorSupermarket
import de.kitshn.repo.FavoritesRecipeBookIdStore
import de.kitshn.util.json
import de.kitshn.util.maybeDecodeFromString
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

const val KEY_SETTINGS_APPEARANCE_SYSTEM_THEME = "appearance_system_theme"
const val KEY_SETTINGS_APPEARANCE_DARK_THEME = "appearance_dark_theme"
const val KEY_SETTINGS_APPEARANCE_COLOR_SCHEME = "appearance_color_scheme"
const val KEY_SETTINGS_APPEARANCE_CUSTOM_COLOR_SCHEME_SEED = "appearance_custom_color_scheme_seed"
const val KEY_SETTINGS_APPEARANCE_ENLARGE_SHOPPING_MODE = "appearance_enlarge_shopping_mode"
const val KEY_SETTINGS_APPEARANCE_HIDE_ACTIVITY = "appearance_hide_activity"

const val KEY_SETTINGS_BEHAVIOR_USE_SHARE_WRAPPER = "behavior_use_share_wrapper"
const val KEY_SETTINGS_BEHAVIOR_USE_SHARE_WRAPPER_HINT_SHOWN =
    "behavior_use_share_wrapper_hint_shown_str"
const val KEY_SETTINGS_BEHAVIOR_HIDE_INGREDIENT_ALLOCATION_ACTION_CHIPS =
    "behavior_hide_ingredient_allocation_action_chips"
const val KEY_SETTINGS_BEHAVIOR_ENABLE_MEAL_PLAN_PROMOTION =
    "behavior_enable_meal_plan_promotion"
const val KEY_SETTINGS_BEHAVIOR_PROMOTE_TOMORROWS_MEAL_PLAN =
    "behavior_promote_tomorrows_meal_plan"
const val KEY_SETTINGS_BEHAVIOR_ENABLE_DYNAMIC_HOME_SCREEN =
    "behavior_enable_dynamic_home_screen"
const val KEY_SETTINGS_BEHAVIOR_ENABLE_COMPACT_HOME_SCREEN =
    "behavior_enable_compact_home_screen"
const val KEY_SETTINGS_BEHAVIOR_HOME_SCREEN_SORTING =
    "behavior_home_screen_sorting"
const val KEY_SETTINGS_BEHAVIOR_INGREDIENTS_SHOW_FRACTIONAL_VALUES =
    "behavior_ingredients_show_fractional_values"
const val KEY_SETTINGS_BEHAVIOR_PROPERTIES_SHOW_FRACTIONAL_VALUES =
    "behavior_properties_show_fractional_values"
const val KEY_SETTINGS_BEHAVIOR_KEEP_SCREEN_ON_IN_RECIPE_DETAILS =
    "behavior_keep_screen_on_in_recipe_details"
const val KEY_SETTINGS_BEHAVIOR_HIDE_FUNDING_BANNER_UNTIL =
    "behavior_hide_funding_banner_until"

const val KEY_SETTINGS_BEHAVIOR_SHOPPING_ITEM_DOUBLE_CLICK_CHECK =
    "behavior_shopping_item_double_click_check"

const val KEY_SETTINGS_SHOPPING_GROUP_BY = "shopping_group_by"
const val KEY_SETTINGS_SHOPPING_SUPERMARKET = "shopping_supermarket"
const val KEY_SETTINGS_SHOPPING_LISTS = "shopping_lists"

const val KEY_SETTINGS_ONBOARDING_COMPLETED = "onboarding_completed"
const val KEY_SETTINGS_TANDOOR_CREDENTIALS = "tandoor_credentials"
const val KEY_SETTINGS_TANDOOR_TIMEOUT_SETTINGS = "tandoor_timeout_settings"

const val KEY_SETTINGS_IOS_TIMER_SHORTCUT_INSTALLED = "ios_timer_shortcut_installed"

const val KEY_SETTINGS_LATEST_VERSION_CHECK = "latest_version_check"

const val KEY_SETTINGS_LATEST_BETA_VERSION_CHECK = "latest_beta_version_check"

const val KEY_SETTINGS_FIRST_RUN_TIME = "first_run_time"
const val KEY_SETTINGS_FAVORITES_RECIPE_BOOK = "favorites_recipe_book"

@Serializable
private data class RememberedFavoritesRecipeBook(val instanceUrl: String, val id: Int)

@OptIn(ExperimentalSettingsApi::class)
/** App settings (multiplatform-settings) plus the encrypted credential store. */
class SettingsRepo : FavoritesRecipeBookIdStore {

    val settings: Settings = Settings()
    private val obs: ObservableSettings = settings.makeObservable()
    private val secureStore = SecureCredentialStore()

    // favorites recipe book, remembered per instance so it doesn't have to be searched every time
    override fun getFavoritesRecipeBookId(instanceUrl: String): Int? =
        settings.getStringOrNull(KEY_SETTINGS_FAVORITES_RECIPE_BOOK)
            ?.let { json.maybeDecodeFromString<RememberedFavoritesRecipeBook>(it) }
            ?.takeIf { it.instanceUrl == instanceUrl }
            ?.id

    override fun setFavoritesRecipeBookId(instanceUrl: String, id: Int) = settings.putString(
        KEY_SETTINGS_FAVORITES_RECIPE_BOOK,
        json.encodeToString(RememberedFavoritesRecipeBook(instanceUrl, id))
    )

    // first run time (since unix epoch in seconds)
    val getFirstRunTime: Flow<Long> =
        obs.getLongFlow(KEY_SETTINGS_FIRST_RUN_TIME, -1L)

    fun setFirstRunTime() =
        obs.putLong(KEY_SETTINGS_FIRST_RUN_TIME, Clock.System.now().epochSeconds)

    // latest version check
    val getLatestVersionCheck: Flow<String> =
        obs.getStringFlow(KEY_SETTINGS_LATEST_VERSION_CHECK, "")

    fun setLatestVersionCheck(version: String) =
        obs.putString(KEY_SETTINGS_LATEST_VERSION_CHECK, version)

    // latest beta version check
    val getLatestBetaVersionCheck: Flow<String> =
        obs.getStringFlow(KEY_SETTINGS_LATEST_BETA_VERSION_CHECK, "")

    fun setLatestBetaVersionCheck(version: String) =
        obs.putString(KEY_SETTINGS_LATEST_BETA_VERSION_CHECK, version)

    // onboarding
    val getOnboardingCompleted: Flow<Boolean> =
        obs.getBooleanFlow(KEY_SETTINGS_ONBOARDING_COMPLETED, false)

    fun setOnboardingCompleted(done: Boolean) =
        obs.putBoolean(KEY_SETTINGS_ONBOARDING_COMPLETED, done)

    // credentials — stored in platform-specific encrypted storage
    val getTandoorCredentials: Flow<TandoorCredentials?> = secureStore.getCredentials()

    fun saveTandoorCredentials(credentials: TandoorCredentials?) =
        secureStore.saveCredentials(credentials?.copy(password = ""))

    /**
     * One-time migration from old plaintext SharedPreferences to encrypted storage.
     * Safe to call multiple times — no-ops if old key is absent.
     */
    fun migrateCredentialsIfNeeded() {
        val oldJson = settings.getStringOrNull(KEY_SETTINGS_TANDOOR_CREDENTIALS) ?: return
        val oldCredentials = json.maybeDecodeFromString<TandoorCredentials>(oldJson) ?: return
        secureStore.saveCredentials(oldCredentials.copy(password = ""))
        settings.remove(KEY_SETTINGS_TANDOOR_CREDENTIALS)
    }

    // timeouts
    val getTandoorTimeoutSettings: Flow<TandoorTimeoutSettings> = obs.getStringFlow(
        KEY_SETTINGS_TANDOOR_TIMEOUT_SETTINGS, "{}"
    ).map { json.maybeDecodeFromString<TandoorTimeoutSettings>(it) ?: TandoorTimeoutSettings() }

    fun setTandoorTimeoutSettings(settings: TandoorTimeoutSettings) =
        obs.putString(KEY_SETTINGS_TANDOOR_TIMEOUT_SETTINGS, json.encodeToString(settings))

    // iOS timer shortcut installed
    val getIosTimerShortcutInstalled: Flow<Boolean> =
        obs.getBooleanFlow(KEY_SETTINGS_IOS_TIMER_SHORTCUT_INSTALLED, false)

    fun setIosTimerShortcutInstalled(done: Boolean) =
        obs.putBoolean(KEY_SETTINGS_IOS_TIMER_SHORTCUT_INSTALLED, done)

    // design
    val getColorScheme: Flow<String?> =
        obs.getStringOrNullFlow(KEY_SETTINGS_APPEARANCE_COLOR_SCHEME)

    val getCustomColorSchemeSeed: Flow<Int?> =
        obs.getIntOrNullFlow(KEY_SETTINGS_APPEARANCE_CUSTOM_COLOR_SCHEME_SEED)

    val getEnableSystemTheme: Flow<Boolean> =
        obs.getBooleanFlow(KEY_SETTINGS_APPEARANCE_SYSTEM_THEME, true)

    val getEnableDarkTheme: Flow<Boolean> =
        obs.getBooleanFlow(KEY_SETTINGS_APPEARANCE_DARK_THEME, false)

    fun setColorScheme(name: String) =
        obs.putString(KEY_SETTINGS_APPEARANCE_COLOR_SCHEME, name)

    fun setCustomColorSchemeSeed(seedColor: Int) =
        obs.putInt(KEY_SETTINGS_APPEARANCE_CUSTOM_COLOR_SCHEME_SEED, seedColor)

    fun setEnableSystemTheme(enable: Boolean) =
        obs.putBoolean(KEY_SETTINGS_APPEARANCE_SYSTEM_THEME, enable)

    fun setEnableDarkTheme(enable: Boolean) =
        obs.putBoolean(KEY_SETTINGS_APPEARANCE_DARK_THEME, enable)

    val getEnlargeShoppingMode: Flow<Boolean> =
        obs.getBooleanFlow(KEY_SETTINGS_APPEARANCE_ENLARGE_SHOPPING_MODE, true)

    fun setEnlargeShoppingMode(enlarge: Boolean) =
        obs.putBoolean(KEY_SETTINGS_APPEARANCE_ENLARGE_SHOPPING_MODE, enlarge)

    val getHideActivity: Flow<Boolean> =
        obs.getBooleanFlow(KEY_SETTINGS_APPEARANCE_HIDE_ACTIVITY, false)

    fun setHideActivity(hide: Boolean) =
        obs.putBoolean(KEY_SETTINGS_APPEARANCE_HIDE_ACTIVITY, hide)

    // behavior
    val getUseShareWrapper: Flow<Boolean> =
        obs.getBooleanFlow(KEY_SETTINGS_BEHAVIOR_USE_SHARE_WRAPPER, true)

    fun setUseShareWrapper(use: Boolean) =
        obs.putBoolean(KEY_SETTINGS_BEHAVIOR_USE_SHARE_WRAPPER, use)

    val getUseShareWrapperHintShown: Flow<String> =
        obs.getStringFlow(KEY_SETTINGS_BEHAVIOR_USE_SHARE_WRAPPER_HINT_SHOWN, "")

    fun setUseShareWrapperHintShown(url: String) =
        obs.putString(KEY_SETTINGS_BEHAVIOR_USE_SHARE_WRAPPER_HINT_SHOWN, url)

    val getHideIngredientAllocationActionChips: Flow<Boolean> =
        obs.getBooleanFlow(KEY_SETTINGS_BEHAVIOR_HIDE_INGREDIENT_ALLOCATION_ACTION_CHIPS, false)

    fun setHideIngredientAllocationActionChips(hide: Boolean) =
        obs.putBoolean(KEY_SETTINGS_BEHAVIOR_HIDE_INGREDIENT_ALLOCATION_ACTION_CHIPS, hide)

    val getEnableMealPlanPromotion: Flow<Boolean> =
        obs.getBooleanFlow(KEY_SETTINGS_BEHAVIOR_ENABLE_MEAL_PLAN_PROMOTION, true)

    fun setEnableMealPlanPromotion(enable: Boolean) =
        obs.putBoolean(KEY_SETTINGS_BEHAVIOR_ENABLE_MEAL_PLAN_PROMOTION, enable)

    val getPromoteTomorrowsMealPlan: Flow<Boolean> =
        obs.getBooleanFlow(KEY_SETTINGS_BEHAVIOR_PROMOTE_TOMORROWS_MEAL_PLAN, false)

    fun setPromoteTomorrowsMealPlan(promote: Boolean) =
        obs.putBoolean(KEY_SETTINGS_BEHAVIOR_PROMOTE_TOMORROWS_MEAL_PLAN, promote)

    val getEnableDynamicHomeScreen: Flow<Boolean> =
        obs.getBooleanFlow(KEY_SETTINGS_BEHAVIOR_ENABLE_DYNAMIC_HOME_SCREEN, true)

    fun setEnableDynamicHomeScreen(enable: Boolean) =
        obs.putBoolean(KEY_SETTINGS_BEHAVIOR_ENABLE_DYNAMIC_HOME_SCREEN, enable)

    val getEnableCompactHomeScreen: Flow<Boolean> =
        obs.getBooleanFlow(KEY_SETTINGS_BEHAVIOR_ENABLE_COMPACT_HOME_SCREEN, false)

    fun setEnableCompactHomeScreen(enable: Boolean) =
        obs.putBoolean(KEY_SETTINGS_BEHAVIOR_ENABLE_COMPACT_HOME_SCREEN, enable)

    val getHomeScreenSorting: Flow<String> =
        obs.getStringFlow(KEY_SETTINGS_BEHAVIOR_HOME_SCREEN_SORTING, "")

    fun setHomeScreenSorting(sorting: String) =
        obs.putString(KEY_SETTINGS_BEHAVIOR_HOME_SCREEN_SORTING, sorting)

    val getIngredientsShowFractionalValues: Flow<Boolean> =
        obs.getBooleanFlow(KEY_SETTINGS_BEHAVIOR_INGREDIENTS_SHOW_FRACTIONAL_VALUES, true)

    fun setIngredientsShowFractionalValues(show: Boolean) =
        obs.putBoolean(KEY_SETTINGS_BEHAVIOR_INGREDIENTS_SHOW_FRACTIONAL_VALUES, show)

    val getPropertiesShowFractionalValues: Flow<Boolean> =
        obs.getBooleanFlow(KEY_SETTINGS_BEHAVIOR_PROPERTIES_SHOW_FRACTIONAL_VALUES, true)

    fun setPropertiesShowFractionalValues(show: Boolean) =
        obs.putBoolean(KEY_SETTINGS_BEHAVIOR_PROPERTIES_SHOW_FRACTIONAL_VALUES, show)

    val getKeepScreenOnInRecipeDetails: Flow<Boolean> =
        obs.getBooleanFlow(KEY_SETTINGS_BEHAVIOR_KEEP_SCREEN_ON_IN_RECIPE_DETAILS, false)

    fun setKeepScreenOnInRecipeDetails(keepScreenOn: Boolean) =
        obs.putBoolean(KEY_SETTINGS_BEHAVIOR_KEEP_SCREEN_ON_IN_RECIPE_DETAILS, keepScreenOn)

    val getFundingBannerHideUntil: Flow<Long> =
        obs.getLongFlow(KEY_SETTINGS_BEHAVIOR_HIDE_FUNDING_BANNER_UNTIL, -1L)

    fun setFundingBannerHideUntil(epochSeconds: Long) =
        obs.putLong(KEY_SETTINGS_BEHAVIOR_HIDE_FUNDING_BANNER_UNTIL, epochSeconds)

    val getShoppingItemDoubleClickCheck: Flow<Boolean> =
        obs.getBooleanFlow(KEY_SETTINGS_BEHAVIOR_SHOPPING_ITEM_DOUBLE_CLICK_CHECK, true)

    fun setShoppingItemDoubleClickCheck(allow: Boolean) =
        obs.putBoolean(KEY_SETTINGS_BEHAVIOR_SHOPPING_ITEM_DOUBLE_CLICK_CHECK, allow)

    // shopping
    fun setShoppingGroupBy(groupBy: String) =
        obs.putString(KEY_SETTINGS_SHOPPING_GROUP_BY, groupBy)

    fun setShoppingSupermarket(supermarket: TandoorSupermarket?) =
        if(supermarket == null)
            obs.remove(KEY_SETTINGS_SHOPPING_SUPERMARKET)
        else
            obs.putString(KEY_SETTINGS_SHOPPING_SUPERMARKET, json.encodeToString(supermarket))

    fun setShoppingLists(shoppingLists: List<TandoorShoppingList>) =
        obs.putString(KEY_SETTINGS_SHOPPING_LISTS, json.encodeToString(shoppingLists))
}