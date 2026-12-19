import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// URL do backend de reconhecimento: vem de local.properties (não versionado)
// ou da propriedade Gradle -PcardexRecognitionBaseUrl=... (CI). Nunca coloque
// chaves de API aqui: o app só conhece a URL do SEU backend.
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val recognitionBaseUrl: String =
    (findProperty("cardexRecognitionBaseUrl") as String?)
        ?: localProps.getProperty("cardex.recognitionBaseUrl")
        ?: ""
// Token opcional exigido pelo backend (CARDEX_APP_TOKEN no Vercel). Não é segredo
// forte — fica dentro do APK — só dificulta uso casual do endpoint por terceiros.
val recognitionClientToken: String =
    (findProperty("cardexRecognitionClientToken") as String?)
        ?: localProps.getProperty("cardex.recognitionClientToken")
        ?: ""

android {
    namespace = "br.cardex.app"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "br.cardex.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0-mvp"

        buildConfigField("String", "RECOGNITION_BASE_URL", "\"$recognitionBaseUrl\"")
        buildConfigField("String", "RECOGNITION_CLIENT_TOKEN", "\"$recognitionClientToken\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            buildConfigField("boolean", "DEV_TOOLS", "true")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            buildConfigField("boolean", "DEV_TOOLS", "false")
            // Para testar no celular sem configurar keystore, assina com a chave de debug.
            // Troque por uma signingConfig própria antes de publicar.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    // APKs por arquitetura (as libs nativas do ML Kit são grandes).
    // Para celulares modernos, instale o app-arm64-v8a-*.apk.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = true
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

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
        // Cada classe de teste em uma JVM nova: isola DataStore/Room nos testes Robolectric.
        unitTests.all { it.forkEvery = 1 }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.exifinterface)
    implementation(libs.coil.compose)

    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)

    implementation(libs.mlkit.face.detection)
    implementation(libs.mlkit.text.recognition)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
