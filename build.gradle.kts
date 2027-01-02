import java.time.LocalDate
import java.util.Properties

plugins {
    alias(libs.plugins.multiplatform).apply(false)
    alias(libs.plugins.kotlin.jvm).apply(false)
    alias(libs.plugins.compose.compiler).apply(false)
    alias(libs.plugins.compose).apply(false)
    alias(libs.plugins.android.application).apply(false)
    alias(libs.plugins.android.kmp.library).apply(false)
    alias(libs.plugins.kotlinx.serialization).apply(false)
    alias(libs.plugins.buildConfig).apply(false)
    alias(libs.plugins.aboutlibraries) apply false
    alias(libs.plugins.ksp).apply(false)
}

val prop by extra(Properties().apply {
    val propertiesFile = file("kitshn.properties")
    if (propertiesFile.exists()) {
        val fileContent = providers.fileContents(layout.projectDirectory.file("kitshn.properties")).asText.orNull
        if (fileContent != null) {
            load(fileContent.byteInputStream())
        }
    }
})

val date by extra(LocalDate.now().toString())

val kitshnVersionName by extra("2.3.0")
val kitshnVersionCode by extra(20300)

val kitshnAlternateVersionName by extra("2.3.0")
val kitshnAlternateBuildVersionName by extra(kitshnAlternateVersionName.split(".").run {
    this[0] + "." + this[1] + "." + kitshnVersionCode
})

val kitshnAndroidPackageName by extra("de.kitshn.android")
val kitshnDesktopPackageName by extra("kitshn")

val kitshnIsBeta by extra(false)

tasks.register("printKitshnVersionName") {
    val printedVersion = kitshnVersionName
    doLast { println(printedVersion) }
}
