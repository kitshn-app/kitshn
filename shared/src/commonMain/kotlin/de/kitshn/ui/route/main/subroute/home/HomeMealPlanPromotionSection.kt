@file:OptIn(ExperimentalTime::class)

package de.kitshn.ui.route.main.subroute.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.kitshn.api.tandoor.TandoorClient
import de.kitshn.api.tandoor.model.TandoorMealPlan
import de.kitshn.api.tandoor.model.recipe.TandoorRecipeOverview
import de.kitshn.api.tandoor.rememberTandoorRequestState
import de.kitshn.ui.TandoorRequestErrorHandler
import de.kitshn.ui.component.model.mealplan.HorizontalMealPlanCard
import de.kitshn.ui.modifier.loadingPlaceHolder
import de.kitshn.ui.state.ErrorLoadingSuccessState
import de.kitshn.ui.state.foreverRememberMutableStateList
import de.kitshn.ui.theme.Typography
import de.kitshn.util.parseIsoTime
import kitshn.shared.generated.resources.Res
import kitshn.shared.generated.resources.home_meal_plan_promotion_today_title
import kitshn.shared.generated.resources.home_meal_plan_promotion_tomorrow_title
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

enum class MealPlanPromotionSectionDay(
    val plus: Int,
    val title: StringResource
) {
    TODAY(0, Res.string.home_meal_plan_promotion_today_title),
    TOMORROW(1, Res.string.home_meal_plan_promotion_tomorrow_title)
}

@Composable
fun RouteMainSubrouteHomeMealPlanPromotionSection(
    client: TandoorClient,
    day: MealPlanPromotionSectionDay = MealPlanPromotionSectionDay.TODAY,
    loadingState: ErrorLoadingSuccessState = ErrorLoadingSuccessState.SUCCESS,
    titlePadding: PaddingValues = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp),
    contentPadding: PaddingValues = PaddingValues(16.dp),
    select: (recipeOverview: TandoorRecipeOverview, servings: Double) -> Unit
) {
    val mealPlans =
        foreverRememberMutableStateList<TandoorMealPlan>(key = "RouteMainSubrouteHome/mealPlanPromotion/${day.plus}")

    val mainFetchRequest = rememberTandoorRequestState()
    LaunchedEffect(day) {
        mainFetchRequest.wrapRequest {
            client.mealPlan.list(
                from = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
                    .minus(1, DateTimeUnit.DAY),
                to = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
                    .plus(day.plus + 1, DateTimeUnit.DAY)
            ).results.let {
                val promotionDay =
                    Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
                        .plus(day.plus, DateTimeUnit.DAY)

                val filteredMealPlans = it.filter { mealPlan ->
                    // filter recipes of the promotionDay
                    val fromDate = mealPlan.from_date.parseIsoTime()
                    promotionDay.year == fromDate.year && promotionDay.dayOfYear == fromDate.dayOfYear
                }.filter { mealPlan ->
                    // filter already cooked recipes
                    if (mealPlan.recipe?.id == null) return@wrapRequest
                    val recipe = client.recipe.retrieve(mealPlan.recipe.id)

                    recipe.last_cooked.run {
                        if(this == null) {
                            true
                        } else {
                            val lastCooked = recipe.last_cooked!!.parseIsoTime()
                            !(promotionDay.year == lastCooked.year && promotionDay.dayOfYear == lastCooked.dayOfYear)
                        }
                    }
                }.sortedBy { mp ->
                    mp.meal_type.order
                }

                mealPlans.clear()
                mealPlans.addAll(filteredMealPlans)
            }
        }
    }

    if(mealPlans.size == 0 && loadingState != ErrorLoadingSuccessState.LOADING) return

    Column {
        Text(
            modifier = Modifier
                .padding(titlePadding)
                .loadingPlaceHolder(loadingState),
            text = stringResource(day.title),
            style = Typography().titleLarge
        )

        Card(
            Modifier
                .padding(contentPadding)
                .loadingPlaceHolder(loadingState)
        ) {
            Column(
                modifier = Modifier.padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if(loadingState == ErrorLoadingSuccessState.LOADING) {
                    HorizontalMealPlanCard(loadingState = loadingState)
                } else {
                    mealPlans.forEach { mealplan ->
                        if(mealplan.recipe == null) return@forEach

                        HorizontalMealPlanCard(mealPlan = mealplan) {
                            select(mealplan.recipe, mealplan.servings)
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }

    TandoorRequestErrorHandler(state = mainFetchRequest)
}