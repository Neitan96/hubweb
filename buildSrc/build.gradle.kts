plugins { java }

repositories {
    google()
    mavenCentral()
}

java { toolchain { languageVersion = JavaLanguageVersion.of(17) } }

// Os plugins da build ficam aqui (e não com versão no build.gradle.kts da raiz) porque o DesvioGecko usa a API do AGP.
dependencies {
    implementation("com.android.tools.build:gradle:9.5.3")
    implementation("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21")
    implementation("org.jetbrains.kotlin:compose-compiler-gradle-plugin:2.4.21")
    implementation("org.ow2.asm:asm:9.9")
}
