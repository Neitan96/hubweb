import java.util.Properties

// Assinatura de release: lida de keystore.properties (fora do controle de versão).
val ksProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

// Build da empresa (-Pempresa): lê empresa.properties (fora do controle de versão) com configUrl, token e sufixo do nome
// do APK. O app grava URL e token nas Configurações na primeira abertura (e a autoatualização continua ligada: o APK
// público atualiza por cima e os dados ficam). Sem -Pempresa, o build é o público, sem URL nem token.
val empresa = project.hasProperty("empresa")
val empProps = Properties().apply {
    val f = rootProject.file("empresa.properties")
    if (empresa) {
        require(f.exists()) { "Falta empresa.properties (veja empresa.properties.example)" }
        f.inputStream().use { load(it) }
    }
}
// O motor GeckoView (Firefox) vai em todas as builds (~50 MB a mais), para aparelhos com WebView antigo demais.
// Com -PsemGecko o app sai sem ele, menor (a pasta semgecko tem um substituto vazio).
val gecko = !project.hasProperty("semGecko")

// Extensão interna do Gecko (detecção de usuário nos sistemas abertos no Gecko): o main.js é o mesmo hubweb_user.js do
// WebView, embrulhado para rodar na página e falar com o relay.js (que fala com o app). Gerado a cada build.
val geckoExtDir = layout.buildDirectory.dir("generated/gecko-ext/assets/hubweb-ext")
val gerarExtGecko by tasks.registering {
    val origem = layout.projectDirectory.file("src/main/res/raw/hubweb_user.js")
    inputs.file(origem)
    outputs.dir(geckoExtDir)
    doLast {
        val dir = geckoExtDir.get().asFile.apply { mkdirs() }
        var js = origem.asFile.readText(Charsets.UTF_8)
        val ponte = "var B = { report: function (u, f, h, i, n) { window.postMessage({ __hw: 1, t: 'report', user: u, " +
            "fonte: f, idx: i, novo: n }, '*'); }, cookie: function () { return ''; } };"
        js = js.replace(Regex("""var B = window\.HubWebUser;\s*if \(!B\) return;"""), ponte)
        js = js.replace(Regex("""\}\)\(__CFG__\);"""), "});")
        require(!js.contains("window.HubWebUser") && js.contains("});")) { "hubweb_user.js mudou: ajuste gerarExtGecko" }
        val glue = "(function () {\n  var run = " + js.trimEnd() + "\n  var iniciados = {};\n" +
            "  window.addEventListener('message', function (e) {\n" +
            "    var d = e.data;\n" +
            "    if (e.source !== window || !d || d.__hw !== 1 || d.t !== 'cfg') return;\n" +
            "    (d.cfgs || []).forEach(function (c) {\n" +
            "      if (iniciados[c.__idx]) return;\n" +
            "      iniciados[c.__idx] = true;\n" +
            "      try { run(c); } catch (x) {}\n" +
            "    });\n" +
            "  });\n})();\n"
        File(dir, "main.js").writeText(glue, Charsets.UTF_8)
    }
}
if (gecko) {
    tasks.matching { (it.name.startsWith("merge") && it.name.endsWith("Assets")) || it.name.contains("Lint", ignoreCase = true) }
        .configureEach { dependsOn(gerarExtGecko) }
}
fun String.paraBuildConfig() = "\"" + replace("\\", "\\\\").replace("\"", "\\\"") + "\""

// Documentação exibida no app (Configurações → Documentação): copia o README, docs/ e os exemplos do projeto
// para os assets, para o app mostrar sempre o mesmo texto do repositório.
val copyDocs by tasks.registering(Copy::class) {
    from(
        rootProject.file("README.md"), rootProject.file("exemplo-apps.json"),
        rootProject.file("exemplo-minimo.json"), rootProject.file("exemplo-dicas.json"),
        rootProject.file("exemplo-apps-comentado.json"), rootProject.file("exemplo-dicas-comentado.json"),
    )
    from(rootProject.file("docs")) { into("docs") }
    into(layout.projectDirectory.dir("src/main/assets"))
}
// Os assets só são montados depois da cópia.
tasks.matching { it.name.startsWith("merge") && it.name.endsWith("Assets") }.configureEach { dependsOn(copyDocs) }
// O lint (inclusive o do release) também lê a pasta de assets.
tasks.matching { it.name.contains("Lint", ignoreCase = true) }.configureEach { dependsOn(copyDocs) }

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "br.com.hubweb"
    compileSdk = 36

    defaultConfig {
        applicationId = "br.com.hubweb"
        minSdk = 24
        targetSdk = 36
        versionCode = 32
        versionName = "1.0.31"
        // Variante desta build; o app compara com `atualizacao.app.gecko` da lista.
        buildConfigField("boolean", "GECKO", gecko.toString())
        buildConfigField("String", "EMPRESA_URL", (empProps.getProperty("configUrl") ?: "").trim().paraBuildConfig())
        buildConfigField("String", "EMPRESA_TOKEN", (empProps.getProperty("token") ?: "").trim().paraBuildConfig())
        buildConfigField("String", "EMPRESA_CHAVE", (empProps.getProperty("chave") ?: "").trim().paraBuildConfig())
    }

    // Nome do arquivo: "HubWeb <versão>.apk" (release); nos demais tipos acrescenta o nome do tipo.
    applicationVariants.all {
        val variant = this
        outputs.all {
            (this as com.android.build.gradle.internal.api.BaseVariantOutputImpl).outputFileName =
                listOfNotNull(
                    "HubWeb ${variant.versionName}",
                    empProps.getProperty("sufixo")?.trim()?.takeIf { empresa && it.isNotEmpty() },
                    "semgecko".takeIf { !gecko },
                    variant.buildType.name.takeIf { it != "release" },
                ).joinToString(" ") + ".apk"
        }
    }

    signingConfigs {
        create("release") {
            if (ksProps.isNotEmpty()) {
                storeFile = rootProject.file(ksProps.getProperty("storeFile"))
                storePassword = ksProps.getProperty("storePassword")
                keyAlias = ksProps.getProperty("keyAlias")
                keyPassword = ksProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // Sem R8: não consigo testar a versão ofuscada em aparelho aqui; o APK fica maior, porém previsível.
            isMinifyEnabled = false
            if (ksProps.isNotEmpty()) signingConfig = signingConfigs.getByName("release")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    sourceSets.getByName("main").java.srcDir(if (gecko) "src/gecko/java" else "src/semgecko/java")
    if (gecko) sourceSets.getByName("main").assets.srcDirs("src/gecko/assets", layout.buildDirectory.dir("generated/gecko-ext/assets").get().asFile)
    if (gecko) packaging { jniLibs { useLegacyPackaging = true } }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui")
    // Leitor de códigos de barras e QR pela câmera (ZXing, Apache 2.0; funciona offline)
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    // Script no início de cada documento, inclusive iframes (detecção de usuário em sistemas embutidos)
    implementation("androidx.webkit:webkit:1.12.1")
    // Busca da lista com o app fechado (SegundoPlano.kt)
    implementation("androidx.work:work-runtime:2.9.1")
    // WebSocket do chat no modo servidor (ConversaServidor.kt; Apache 2.0)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Motor Firefox (some com -PsemGecko). Só arm64-v8a por enquanto (os coletores e celulares atuais); mantém o APK menor.
    // Testes automatizados (app/src/test): lógica pura e leitura da lista
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.13")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    if (gecko) implementation("org.mozilla.geckoview:geckoview-arm64-v8a:139.0.20250609112858")
}
