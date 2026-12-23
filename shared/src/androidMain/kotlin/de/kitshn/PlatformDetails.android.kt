package de.kitshn

import co.touchlab.kermit.Logger
import co.touchlab.kermit.Severity
import kitshn.shared.BuildConfig

private fun androidPlatformDetails(buildType: String, debug: Boolean) = PlatformDetails(
    platform = Platforms.ANDROID,
    packageName = BuildConfig.PACKAGE_ANDROID_NAME,
    packageVersion = BuildConfig.PACKAGE_VERSION_NAME,
    packageExtendedVersion = "${BuildConfig.PACKAGE_VERSION_NAME} (${BuildConfig.PACKAGE_VERSION_CODE})",
    buildType = buildType,
    debug = debug
)

// The KMP library has no build types, so this defaults to release until the app shell reports its own.
private var currentPlatformDetails = androidPlatformDetails(buildType = "release", debug = false)

actual val platformDetails: PlatformDetails
    get() = currentPlatformDetails

/**
 * Called by the Android app shell on startup with its own `BuildConfig.BUILD_TYPE` and `BuildConfig.DEBUG`.
 * Also sets the log level, matching desktop: Debug in debug builds, Info otherwise.
 */
fun initAndroidPlatformDetails(buildType: String, debug: Boolean) {
    currentPlatformDetails = androidPlatformDetails(buildType, debug)
    Logger.setMinSeverity(if(debug) Severity.Debug else Severity.Info)
}
