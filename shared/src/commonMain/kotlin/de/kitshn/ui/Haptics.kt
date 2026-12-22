package de.kitshn.ui

import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import de.kitshn.api.tandoor.TandoorRequestState
import de.kitshn.api.tandoor.TandoorRequestStateState
import kotlinx.coroutines.delay

fun HapticFeedback.handleTandoorRequestState(state: TandoorRequestState) {
    performHapticFeedback(
        when(state.state) {
            TandoorRequestStateState.SUCCESS -> HapticFeedbackType.Confirm
            TandoorRequestStateState.ERROR -> HapticFeedbackType.Reject
            else -> HapticFeedbackType.SegmentFrequentTick
        }
    )
}

@Composable
fun HapticFeedback.handlePagerState(state: PagerState) {
    var lastPage by remember { mutableStateOf(state.currentPage) }

    LaunchedEffect(state.currentPageOffsetFraction, state.currentPage) {
        if(lastPage != state.currentPage) {
            lastPage = state.currentPage
            performHapticFeedback(HapticFeedbackType.Confirm)
            delay(100)
        }
    }
}
