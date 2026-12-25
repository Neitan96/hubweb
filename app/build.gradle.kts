import java.security.MessageDigest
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
// Todas as builds sabem usar o motor GeckoView (Firefox), para aparelhos com WebView antigo demais.
// Com -PsemGecko o app sai sem suporte a ele, nem baixado (a pasta semgecko tem um substituto vazio).
val gecko = !project.hasProperty("semGecko")

// O APK padrão sai sem os arquivos do Gecko (~100 MB a menos), e o app os baixa e remove quando pedirem
// (GeckoPacote.kt), direto do repositório da Mozilla. Com -Pcompleto eles vão dentro do APK. O SHA-256 é do pacote inteiro: mudou a versão, mudam os dois.
val completo = gecko && project.hasProperty("completo")
val geckoSeparado = gecko && !completo
// Só para testar no emulador do computador: -PgeckoAbi=x86_64 embute o Gecko dessa arquitetura. Os aparelhos usam arm64.
val geckoAbi = (project.findProperty("geckoAbi") as String?) ?: "arm64-v8a"
require(completo || geckoAbi == "arm64-v8a") { "-PgeckoAbi só vale com -Pcompleto: o pacote baixado pelo app é o arm64" }
val geckoVersao = "162.0.20261218144139"
val geckoSha256 = "969c696efa406e6319cbb0c14e6a9987239cdf7ca149d18590b85bcd43d1d4e9"
val geckoBytes = 198_484_284L // bibliotecas + omni.ja, já extraídos
// Com -Pprova o app se instala ao lado do HubWeb normal, com outro nome, e não se atualiza sozinho.
val prova = project.hasProperty("prova")

val pacoteGecko by configurations.creating { isTransitive = false }
val conferirGecko = tasks.register("conferirGecko") {
    val arquivos: FileCollection = pacoteGecko
    val esperado = geckoSha256
    inputs.files(arquivos)
    doLast {
        val b = MessageDigest.getInstance("SHA-256").digest(arquivos.singleFile.readBytes())
        val feito = b.joinToString("") { "%02x".format(it) }
        require(feito == esperado) { "geckoSha256 não é o da versão usada: $feito" }
    }
}
if (geckoSeparado) tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(conferirGecko) }

// Extensão interna do Gecko (detecção de usuário nos sistemas abertos no Gecko): o pagina.js leva o mesmo hubweb_user.js do
// WebView, embrulhado para rodar na página e falar com o relay.js (que fala com o app). Gerado a cada build.
val geckoExtDir = layout.buildDirectory.dir("generated/gecko-ext/assets/hubweb-ext")
val gerarExtGecko by tasks.registering {
    val origem = layout.projectDirectory.file("src/main/res/raw/hubweb_user.js")
    val tempo = layout.projectDirectory.file("src/main/res/raw/hubweb_tempo.js")
    val acess = layout.projectDirectory.file("src/main/res/raw/hubweb_acessibilidade.js")
    val imprimir = layout.projectDirectory.file("src/main/res/raw/hubweb_imprimir.js")
    val copiar = layout.projectDirectory.file("src/main/res/raw/hubweb_copiar.js")
    val relay = layout.projectDirectory.file("src/gecko/assets/hubweb-ext/relay.js")
    inputs.files(origem, tempo, acess, imprimir, copiar, relay)
    outputs.dir(geckoExtDir)
    doLast {
        val dir = geckoExtDir.get().asFile.apply { deleteRecursively(); mkdirs() }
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
        // Dois arquivos por documento, um para cada mundo. No da página vão a detecção e a impressão, que cria
        // window.HubWebImprimir quando o relay.js avisa que o sistema pode imprimir.
        File(dir, "pagina.js").writeText(
            glue + "(function () {\n  var ps = {}, n = 0;\n  window.addEventListener('message', function (e) {\n    var d = e.data;\n" +
                "    if (e.source !== window || !d || d.__hw !== 1) return;\n" +
                "    if (d.t === 'imprimiu') { var f = ps[d.n]; delete ps[d.n]; if (f) f(d.r); }\n    if (d.t === 'imp') criar(function (t) {\n" +
                "      return new Promise(function (ok) { ps[++n] = ok; window.postMessage({ __hw: 1, t: 'imprimir', n: n, pedido: t }, '*'); });\n    });\n  });\n" +
                "  var criar = " + imprimir.asFile.readText(Charsets.UTF_8).trimEnd() + ";\n})();\n", Charsets.UTF_8,
        )
        // O resto roda isolado da página, com o relay.js por último: é ele que chama os outros.
        val regra = copiar.asFile.readText(Charsets.UTF_8).trimEnd()
        require(regra.endsWith("})(__REGRA__)")) { "hubweb_copiar.js mudou: ajuste gerarExtGecko" }
        File(dir, "isolado.js").writeText(
            "var hubwebT0 = performance.now();\n" +
                "var hubwebTempo = " + tempo.asFile.readText(Charsets.UTF_8).trimEnd() + ";\n" +
                "function hubwebAcess() {\n" + acess.asFile.readText(Charsets.UTF_8).trimEnd() + ";\n}\n" +
                "function hubwebCopiar(regra) {\n" + regra.removeSuffix("(__REGRA__)") + "(regra);\n}\n" +
                relay.asFile.readText(Charsets.UTF_8),
            Charsets.UTF_8,
        )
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
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "br.com.hubweb"
    compileSdk { version = release(37) { minorApiLevel = 2 } } // o GeckoView 162 exige

    defaultConfig {
        applicationId = "br.com.hubweb"
        minSdk = 26 // o GeckoView exige Android 8
        targetSdk = 36
        versionCode = 41
        versionName = "1.1.3"
        // Variante desta build; o app compara com `atualizacao.app.gecko` da lista.
        buildConfigField("boolean", "GECKO", completo.toString())
        buildConfigField("boolean", "GECKO_SEPARADO", geckoSeparado.toString())
        buildConfigField("String", "GECKO_ABI", "\"$geckoAbi\"")
        buildConfigField("String", "GECKO_VERSAO", "\"$geckoVersao\"")
        buildConfigField("String", "GECKO_SHA256", "\"$geckoSha256\"")
        buildConfigField("long", "GECKO_BYTES", "${geckoBytes}L")
        buildConfigField("String", "GECKO_URL", "\"https://maven.mozilla.org/maven2/org/mozilla/geckoview/geckoview-arm64-v8a/$geckoVersao/geckoview-arm64-v8a-$geckoVersao.aar\"")
        buildConfigField("boolean", "PROVA", prova.toString())
        if (prova) applicationIdSuffix = ".prova"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        manifestPlaceholders["rotulo"] = if (prova) "HubWeb Prova" else "HubWeb"
        buildConfigField("String", "EMPRESA_URL", (empProps.getProperty("configUrl") ?: "").trim().paraBuildConfig())
        buildConfigField("String", "EMPRESA_TOKEN", (empProps.getProperty("token") ?: "").trim().paraBuildConfig())
        buildConfigField("String", "EMPRESA_CHAVE", (empProps.getProperty("chave") ?: "").trim().paraBuildConfig())
    }

    // Nome do arquivo: "HubWeb <versão>.apk" (release); nos demais tipos acrescenta o nome do tipo.
    androidComponents.onVariants { variante ->
        if (gecko) {
            variante.instrumentation.transformClassesWith(DesvioGecko::class.java, com.android.build.api.instrumentation.InstrumentationScope.ALL) {}
            variante.instrumentation.setAsmFramesComputationMode(com.android.build.api.instrumentation.FramesComputationMode.COPY_FRAMES)
        }
        variante.outputs.forEach {
            it.outputFileName.set(
                listOfNotNull(
                    "HubWeb ${defaultConfig.versionName}",
                    empProps.getProperty("sufixo")?.trim()?.takeIf { empresa && it.isNotEmpty() },
                    "semgecko".takeIf { !gecko },
                    "completo".takeIf { completo },
                    "prova".takeIf { prova },
                    variante.buildType?.takeIf { it != "release" },
                ).joinToString(" ") + ".apk",
            )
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
        // Cópia para medir o tempo de abertura (módulo :medicao): igual à release, mas instalada ao lado e assinada como debug.
        if (project.hasProperty("medicao")) create("medicao") {
            initWith(getByName("release"))
            applicationIdSuffix = ".medicao.app"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    sourceSets.getByName("main").kotlin.directories += if (gecko) "src/gecko/java" else "src/semgecko/java"
    if (gecko) sourceSets.getByName("main").assets.directories += listOf("src/gecko/assets", layout.buildDirectory.dir("generated/gecko-ext/assets").get().asFile.path)
    if (completo) packaging { jniLibs { useLegacyPackaging = true } }
    if (geckoSeparado) {
        packaging.jniLibs.excludes += listOf(
            "EGL_angle", "GLESv2_angle", "clearkey", "crashhelper", "crashtools", "freebl3", "gkcodecs", "lgpllibs",
            "mozavcodec", "mozavutil", "mozglue", "nss3", "plugin-container", "softokn3", "xul",
        ).map { "**/lib$it.so" }
        androidResources.ignoreAssetsPatterns += "!omni.ja"
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // O aviso vem das notificações de sites do GeckoView, que o app não usa: a permissão não é pedida.
    lint { disable += "NotificationPermission" }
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
    // Testes de tela, no emulador ou em um aparelho (app/src/androidTest)
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    androidTestImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.robolectric:robolectric:4.13")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    if (gecko) implementation("org.mozilla.geckoview:geckoview-$geckoAbi:$geckoVersao")
    pacoteGecko("org.mozilla.geckoview:geckoview-arm64-v8a:$geckoVersao@aar")
}
