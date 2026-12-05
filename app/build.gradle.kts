import java.net.URL

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ru.casinoclient"
    compileSdk = 35

    defaultConfig {
        applicationId = "ru.casinoclient"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.7.0")
}

val downloadTessData by tasks.registering {
    val tessDir = layout.projectDirectory.dir("src/main/assets/tessdata")
    outputs.dir(tessDir)
    doLast {
        val dir = tessDir.asFile
        dir.mkdirs()
        listOf("rus", "eng").forEach { lang ->
            val target = dir.resolve("$lang.traineddata")
            if (!target.exists() || target.length() < 100_000L) {
                URL("https://github.com/tesseract-ocr/tessdata_fast/raw/refs/heads/main/$lang.traineddata")
                    .openStream().use { input -> target.outputStream().use(input::copyTo) }
            }
        }
    }
}

tasks.named("preBuild").configure { dependsOn(downloadTessData) }
