import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.phill.sonytether"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.phill.sonytether"
        minSdk = 29
        targetSdk = 34
        versionCode = 61
        versionName = "0.29.0-beta"
    }

    // Um APK por processador: cada um leva só as bibliotecas nativas do ML Kit (rostos e pose)
    // do seu tipo. arm64-v8a: tablets e celulares atuais; armeabi-v7a: aparelhos ARM antigos de 32 bits.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = false
        }
    }

    // Bibliotecas nativas comprimidas dentro do APK (o Android extrai na instalação): download menor.
    packaging {
        jniLibs { useLegacyPackaging = true }
    }

    // A chave de assinatura fica FORA do repositório (quem tem a chave consegue publicar
    // "atualizações" do Revela). Vem de keystore.properties, no caminho de
    // REVELA_KEYSTORE_PROPERTIES ou em sony-tether/keystore.properties (ignorado pelo git).
    // Sem ela, o APK de release sai sem assinatura e não instala.
    val signing = (System.getenv("REVELA_KEYSTORE_PROPERTIES")?.let(::file) ?: rootProject.file("keystore.properties"))
        .takeIf { it.isFile }
        ?.let { f -> Properties().apply { f.inputStream().use { load(it) } } }
    signingConfigs {
        if (signing != null) create("release") {
            storeFile = file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (signing != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        buildConfig = true
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { test ->
                test.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2/")
                if (project.hasProperty("screenshots")) {
                    test.systemProperty("screenshots", file("../design").absolutePath)
                } else {
                    test.exclude("**/ScreenshotTest*") // baixa um Android inteiro: só quando pedido
                }
            }
        }
    }
    lint {
        // App de uso próprio: textos fixos em português, sem tradução.
        // AppCompatCustomView: o app não usa AppCompat (o aviso apareceu com o ML Kit, que traz a biblioteca).
        disable += setOf("SetTextI18n", "ObsoleteSdkInt", "AppCompatCustomView")
    }
}

dependencies {
    // Seleção automática: olhos fechados, com o detector de rostos que roda no tablet (sem internet).
    implementation("com.google.mlkit:face-detection:16.1.7")
    // Revela Auto: acha a pessoa no quadro da câmera do celular, no aparelho (sem internet).
    implementation("com.google.mlkit:pose-detection:18.0.0-beta5")
    // Número de peito nas fotos de corrida: leitor de texto do Google, no aparelho (sem internet).
    implementation("com.google.mlkit:text-recognition:16.0.1")
    testImplementation("junit:junit:4.13.2")
    // Cliente FTP de verdade para testar o servidor do app.
    testImplementation("commons-net:commons-net:3.11.1")
    // Só para as capturas de tela do design (ScreenshotTest, roda com -Pscreenshots).
    testImplementation("org.robolectric:robolectric:4.14.1")
}
