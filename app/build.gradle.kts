import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
    id("org.jlleitschuh.gradle.ktlint")
    id("androidx.baselineprofile")
}

android {
    namespace = "com.lumora.player"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.lumora.player"
        minSdk = 24
        targetSdk = 36
        versionCode = 18
        versionName = "1.12.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Prefer Codemagic's uploaded Code Signing Identity. Keep the legacy
    // environment-variable names as a fallback for local/manual builds.
    val ks = System.getenv("CM_KEYSTORE_PATH") ?: System.getenv("KEYSTORE_FILE")
    val storePass = System.getenv("CM_KEYSTORE_PASSWORD") ?: System.getenv("KEYSTORE_PASSWORD")
    val alias = System.getenv("CM_KEY_ALIAS") ?: System.getenv("KEY_ALIAS")
    val keyPass =
        System.getenv("CM_KEY_PASSWORD")
            ?: System.getenv("KEY_PASSWORD")
            ?: storePass

    if (ks != null && file(ks).exists()) {
        signingConfigs {
            create("lumora") {
                storeFile = file(ks)
                storeType = "pkcs12"
                storePassword = storePass
                keyAlias = alias
                keyPassword = keyPass
            }
        }
    }

    buildTypes {
        release {
            // R8 shrinks the code and resources; keep rules live in proguard-rules.pro.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            val release = signingConfigs.findByName("lumora")
            if (release != null) {
                signingConfig = release
            } else {
                // No keystore (local build): sign with the debug key so the APK still installs, and say so.
                logger.warn("WARNING: no release keystore found, signing the release build with the DEBUG key.")
                signingConfig = signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.fromTarget("17")
    }
}

val kotlinCoroutinesVersion = "1.11.0"
val roomVersion = "2.8.5"
val hiltVersion = "2.58"
val detektCliClasspath = configurations.create("detektCli")

dependencies {
    add(detektCliClasspath.name, "dev.detekt:detekt-cli:2.0.0-alpha.6")

    testImplementation("junit:junit:4.13.2")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    debugImplementation("com.squareup.leakcanary:leakcanary-android:2.14")
    // android.jar's org.json is a stub in unit tests; use the real one.
    testImplementation("org.json:json:20240303")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")

    val bom = platform("androidx.compose:compose-bom:2026.06.00")
    implementation(bom)
    testImplementation(bom)
    androidTestImplementation(bom)
    debugImplementation(bom)
    implementation("androidx.core:core-ktx:1.18.0")
    implementation("androidx.core:core-splashscreen:1.2.0")
    compileOnly("androidx.annotation:annotation-experimental:1.4.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.material3:material3-window-size-class:1.4.0")
    implementation("androidx.compose.material3.adaptive:adaptive:1.2.0")
    implementation("androidx.compose.material3.adaptive:adaptive-layout:1.2.0")
    implementation("androidx.compose.material3.adaptive:adaptive-navigation:1.2.0")
    implementation("androidx.compose.material3:material3-adaptive-navigation-suite:1.4.0")
    implementation("androidx.tv:tv-material:1.1.0")
    implementation("androidx.tv:tv-foundation:1.0.0")
    implementation("androidx.navigation:navigation-compose:2.9.7")

    val media3Version = "1.11.1"
    implementation("androidx.media3:media3-exoplayer:$media3Version")
    implementation("androidx.media3:media3-exoplayer-hls:$media3Version")
    implementation("androidx.media3:media3-exoplayer-dash:$media3Version")
    implementation("androidx.media3:media3-exoplayer-rtsp:$media3Version")
    implementation("androidx.media3:media3-exoplayer-smoothstreaming:$media3Version")
    implementation("androidx.media3:media3-ui:$media3Version")
    implementation("androidx.media3:media3-session:$media3Version")
    implementation("androidx.media3:media3-datasource-okhttp:$media3Version")

    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    implementation("androidx.room:room-paging:$roomVersion")
    ksp("androidx.room:room-compiler:$roomVersion")
    implementation("androidx.paging:paging-runtime:3.5.3")
    implementation("androidx.paging:paging-compose:3.5.3")
    implementation("androidx.datastore:datastore-preferences:1.3.0")

    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-collections-immutable:0.5.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:$kotlinCoroutinesVersion")
    implementation("com.squareup.okhttp3:okhttp:4.12.1")
    implementation("io.coil-kt.coil3:coil-compose:3.5.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.5.0")

    implementation("com.google.dagger:hilt-android:$hiltVersion")
    ksp("com.google.dagger:hilt-compiler:$hiltVersion")
    // Hilt 2.58's processor needs the Kotlin 2.4 metadata reader when compiling
    // sources produced by Kotlin 2.4.21.
    ksp("org.jetbrains.kotlin:kotlin-metadata-jvm:2.4.0")
    implementation("androidx.hilt:hilt-navigation-compose:1.3.0")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    baselineProfile(project(":baselineprofile"))
    implementation("com.jakewharton.timber:timber:5.0.1")

    implementation("com.journeyapps:zxing-android-embedded:4.3.0")

    testImplementation("app.cash.turbine:turbine:1.2.1")
    testImplementation("io.mockk:mockk:1.14.12")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:$kotlinCoroutinesVersion")
    testImplementation("org.robolectric:robolectric:4.18.1")
}

tasks.register<JavaExec>("detekt") {
    group = "verification"
    description = "Runs the Kotlin 2.4-compatible Detekt CLI without Gradle plugin coupling."
    classpath = detektCliClasspath
    mainClass.set("dev.detekt.cli.Main")
    args(
        "--input",
        "$projectDir/src/main/java:$projectDir/src/test/java",
        "--config",
        rootProject.file("config/detekt/detekt.yml").absolutePath,
        "--baseline",
        rootProject.file("config/detekt/baseline.xml").absolutePath,
    )
}

ktlint {
    android.set(true)
    version.set("1.8.0")
    baseline.set(file("$rootDir/config/ktlint/baseline.xml"))
}

tasks.named("check") {
    dependsOn("detekt", "ktlintCheck")
}
