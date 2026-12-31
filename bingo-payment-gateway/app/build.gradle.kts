import java.util.Properties
import java.net.URI

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("jacoco")
}

jacoco { toolVersion = "0.8.14" }

val devBackendUrl = providers.gradleProperty("gatewayDevBackendUrl")
    .orElse("http://10.0.2.2:8080").get()
val qaBackendUrl = providers.gradleProperty("gatewayQaBackendUrl")
    .orElse("").get()

fun isEmulatorOrigin(value: String): Boolean {
    val uri = URI(value)
    return uri.scheme == "http" && uri.host == "10.0.2.2" &&
        uri.port in 1..65535 && uri.userInfo == null &&
        uri.rawPath.isNullOrEmpty() && uri.rawQuery == null && uri.rawFragment == null
}

check(isEmulatorOrigin(devBackendUrl)) { "Gateway dev backend must be an Android emulator HTTP origin." }
check(qaBackendUrl.isEmpty() || qaBackendUrl == "http://10.0.2.2:8080" ||
    qaBackendUrl == "https://api.test.bingo.bakaroo.com") {
    "Gateway QA backend must be the approved local emulator or isolated test origin."
}

android {
    namespace = "com.bakaroo.bingogateway"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.bakaroo.bingogateway"
        // Match Bingo Player's Android 7.0 floor. Core library desugaring below
        // supplies java.time and other newer JDK APIs on API 24 and 25.
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    flavorDimensions += "environment"
    productFlavors {
        create("dev") {
            dimension = "environment"
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            buildConfigField("String", "ENVIRONMENT_ID", "\"dev\"")
            buildConfigField("String", "ENVIRONMENT_NAME", "\"Development\"")
            buildConfigField("String", "BACKEND_BASE_URL", "\"$devBackendUrl\"")
            buildConfigField("boolean", "ALLOW_CLEARTEXT_BACKEND", "true")
            manifestPlaceholders["gatewayAllowCleartext"] = "true"
        }
        create("qa") {
            dimension = "environment"
            applicationIdSuffix = ".qa"
            versionNameSuffix = "-qa"
            buildConfigField("String", "ENVIRONMENT_ID", "\"qa\"")
            buildConfigField("String", "ENVIRONMENT_NAME", "\"QA\"")
            buildConfigField("String", "BACKEND_BASE_URL", "\"$qaBackendUrl\"")
            buildConfigField("boolean", "ALLOW_CLEARTEXT_BACKEND", isEmulatorOrigin(qaBackendUrl).toString())
            manifestPlaceholders["gatewayAllowCleartext"] = isEmulatorOrigin(qaBackendUrl).toString()
        }
        create("prod") {
            dimension = "environment"
            buildConfigField("String", "ENVIRONMENT_ID", "\"prod\"")
            buildConfigField("String", "ENVIRONMENT_NAME", "\"Production\"")
            buildConfigField("String", "BACKEND_BASE_URL", "\"https://api.bingo.bakaroo.com\"")
            buildConfigField("boolean", "ALLOW_CLEARTEXT_BACKEND", "false")
        }
    }

    // Production gateway releases reuse the established Player release signing
    // configuration so both Android apps remain installable under their own IDs
    // while sharing the same authorized company signing identity.
    val playerSigningPropertiesFile = rootProject.file("../bingo-player/android/key.properties")
    val playerSigningProperties = Properties().apply {
        if (playerSigningPropertiesFile.isFile) {
            playerSigningPropertiesFile.inputStream().use { load(it) }
        }
    }
    val releaseStorePath = playerSigningProperties.getProperty("storeFile")
    val releaseStorePassword = playerSigningProperties.getProperty("storePassword")
    val releaseKeyAlias = playerSigningProperties.getProperty("keyAlias")
    val releaseKeyPassword = playerSigningProperties.getProperty("keyPassword")
    val releaseSigningAvailable = listOf(releaseStorePath, releaseStorePassword, releaseKeyAlias, releaseKeyPassword)
        .all { !it.isNullOrBlank() }

    signingConfigs {
        if (releaseSigningAvailable) {
            create("companyRelease") {
                storeFile = file(requireNotNull(releaseStorePath))
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    gradle.taskGraph.whenReady {
        check(qaBackendUrl.isNotEmpty() || allTasks.none { it.name.contains("Qa") }) {
            "QA builds require an explicit -PgatewayQaBackendUrl."
        }
        val packagesEmulatorRelease = allTasks.any { task ->
            (task.name.endsWith("DevRelease") ||
                (task.name.endsWith("QaRelease") && isEmulatorOrigin(qaBackendUrl))) &&
                (task.name.startsWith("package") || task.name.startsWith("bundle"))
        }
        check(!packagesEmulatorRelease) {
            "An emulator backend is debug-only and must not be packaged as a release APK"
        }
        val packagesProductionRelease = allTasks.any { task ->
            task.name.endsWith("ProdRelease") &&
                (task.name.startsWith("package") || task.name.startsWith("bundle"))
        }
        if (packagesProductionRelease) {
            check(releaseSigningAvailable && file(requireNotNull(releaseStorePath)).isFile) {
                "Production release requires the existing Player release signing configuration with an existing keystore"
            }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    buildTypes {
        debug { enableUnitTestCoverage = true }
        release {
            if (releaseSigningAvailable) {
                signingConfig = signingConfigs.getByName("companyRelease")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

tasks.register<JacocoReport>("jacocoDevDebugUnitTestReport") {
    dependsOn("testDevDebugUnitTest")
    reports {
        xml.required.set(true)
        html.required.set(true)
    }
    val kotlinClasses = fileTree(layout.buildDirectory.dir("intermediates/built_in_kotlinc/devDebug")) {
        include("**/classes/**")
    }
    val javaClasses = fileTree(layout.buildDirectory.dir("intermediates/javac/devDebug")) {
        include("**/classes/**")
    }
    classDirectories.setFrom(files(kotlinClasses, javaClasses))
    sourceDirectories.setFrom(files("src/main/java", "src/main/kotlin"))
    executionData.setFrom(fileTree(layout.buildDirectory) {
        include("outputs/unit_test_code_coverage/devDebugUnitTest/testDevDebugUnitTest.exec")
    })
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    // Keep Compose artifacts compatible with the stable API 36 toolchain.
    val composeBom = platform("androidx.compose:compose-bom:2026.06.01")
    implementation(composeBom)
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.core:core-ktx:1.18.0")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")
    implementation("com.squareup.okhttp3:okhttp:5.3.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
