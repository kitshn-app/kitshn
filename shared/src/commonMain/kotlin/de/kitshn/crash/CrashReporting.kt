package de.kitshn.crash

import androidx.compose.runtime.Composable

@Composable
expect fun crashReportHandler(): ((error: Throwable?) -> Unit)?

/** Reports a handled error from non-UI code. No-op where crash reporting isn't set up. */
expect fun reportHandledException(error: Throwable)
