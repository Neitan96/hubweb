// Medição do tempo de abertura do app (Macrobenchmark). Só existe com -Pmedicao; roda num aparelho ou emulador:
//   gradlew -Pmedicao :medicao:connectedMedicaoAndroidTest
// Mede uma cópia separada (br.com.hubweb.medicao.app): o HubWeb instalado e os dados dele não são tocados.
// No emulador, acrescente -Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=EMULATOR
plugins { id("com.android.test") }

android {
    namespace = "br.com.hubweb.medicao"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        minSdk = 26
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes {
        create("medicao") {
            isDebuggable = true
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    targetProjectPath = ":app"
    experimentalProperties["android.experimental.self-instrumenting"] = true
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

androidComponents { beforeVariants { it.enable = it.buildType == "medicao" } }

dependencies {
    implementation("androidx.test.ext:junit:1.2.1")
    implementation("androidx.test.uiautomator:uiautomator:2.3.0")
    implementation("androidx.benchmark:benchmark-macro-junit4:1.5.0")
}
