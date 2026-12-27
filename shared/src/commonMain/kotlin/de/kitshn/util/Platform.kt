package de.kitshn.util

import androidx.compose.runtime.Composable
import de.kitshn.KitshnViewModel
import de.kitshn.ui.dialog.LaunchTimerInfoBottomSheetState
import de.kitshn.ui.dialog.LaunchTimerRangeBottomSheetState

expect fun saveBreadcrumb(key: String, value: String)

@Composable
expect fun BackHandler(enabled: Boolean = true, handler: () -> Unit)

@Composable
expect fun KeepScreenOn()

@Composable
expect fun launchMarketPageHandler(): () -> Unit

@Composable
expect fun launchWebsiteHandler(): (url: String) -> Unit

@Composable
expect fun launchTimerHandler(
    vm: KitshnViewModel,
    infoBottomSheetState: LaunchTimerInfoBottomSheetState,
    rangeBottomSheetState: LaunchTimerRangeBottomSheetState
): (fromSeconds: Int, toSeconds: Int, name: String) -> Unit

expect val isLaunchTimerHandlerImplemented: Boolean

@Composable
expect fun shareContentHandler(): (title: String, text: String) -> Unit

@Composable
expect fun closeAppHandler(): () -> Unit

expect val Throwable.isTlsException: Boolean

/**
 * [RegexOption.COMMENTS] exists on every kitshn target (JVM, Android, Native)
 * but not in the common stdlib, so it is provided per platform.
 */
expect val RegexCommentsOption: RegexOption

/**
 * Unicode NFC normalization (e.g. `a` + combining diaeresis → `ä`), which every kitshn
 * target has but the common stdlib doesn't.
 */
expect fun String.normalizeNfc(): String
