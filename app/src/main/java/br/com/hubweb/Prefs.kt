package br.com.hubweb

import android.content.Context
import java.security.MessageDigest

fun sha256Hex(s: String): String =
    MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

/** HMAC-SHA256 em hexadecimal (assinatura da lista). */
fun hmacHex(chave: String, dados: ByteArray): String {
    val mac = javax.crypto.Mac.getInstance("HmacSHA256")
    mac.init(javax.crypto.spec.SecretKeySpec(chave.toByteArray(Charsets.UTF_8), "HmacSHA256"))
    return mac.doFinal(dados).joinToString("") { "%02x".format(it) }
}

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("hubweb", Context.MODE_PRIVATE)

    /** Espera chegar ao disco o que foi mudado com `apply()`. Chamar antes de encerrar o processo à força. */
    fun gravarJa() { sp.edit().commit() }

    init {
        // Build da empresa: na primeira abertura grava a URL e o token embutidos nas Configurações, como se tivessem sido
        // digitados. Assim eles continuam valendo quando o app for atualizado pelo GitHub (o APK público não os traz).
        // Vazio no build público. Só acontece uma vez: depois, o que está nas Configurações (ou veio da lista) é que vale.
        if ((BuildConfig.EMPRESA_URL.isNotEmpty() || BuildConfig.EMPRESA_TOKEN.isNotEmpty()) && !sp.getBoolean("empresaSemeada", false)) {
            val ed = sp.edit().putBoolean("empresaSemeada", true)
            if (sp.getString("configUrl", "").isNullOrEmpty()) ed.putString("configUrl", BuildConfig.EMPRESA_URL)
            if (sp.getString("token", "").isNullOrEmpty()) ed.putString("token", BuildConfig.EMPRESA_TOKEN)
            if (sp.getString("chaveLista", "").isNullOrEmpty()) ed.putString("chaveLista", BuildConfig.EMPRESA_CHAVE)
            ed.apply()
        }
        // Token e chave de assinatura guardados em texto (versões antigas, ou recém-semeados): passam para o Keystore.
        for (k in listOf("token", "chaveLista", "managedToken")) {
            val v = sp.getString(k, "").orEmpty()
            if (v.isNotEmpty() && !Cofre.cifrado(v)) Cofre.cifrar(v)?.let { sp.edit().putString(k, it).apply() }
        }
    }

    /** Lê um segredo guardado (cifrado ou, sem Keystore, em texto). */
    private fun segredo(chave: String): String {
        val guardado = sp.getString(chave, "").orEmpty()
        if (!Cofre.cifrado(guardado)) return guardado
        val c = abertos[chave]
        if (c != null && c.first == guardado) return c.second
        return Cofre.abrir(guardado).also { abertos[chave] = guardado to it }
    }

    /** Segredos já abertos (guardado -> aberto): o Keystore não é consultado a cada leitura. */
    private val abertos = java.util.concurrent.ConcurrentHashMap<String, Pair<String, String>>()

    /** Guarda um segredo cifrado; sem Keystore, em texto, para não perdê-lo. */
    private fun guardarSegredo(chave: String, valor: String) {
        val v = valor.trim()
        sp.edit().putString(chave, if (v.isEmpty()) "" else Cofre.cifrar(v) ?: v).apply()
    }

    /** URL da lista: a do MDM (configuração gerenciada), quando houver; senão a das Configurações (digitada, ou trocada pela lista). */
    var configUrl: String
        get() = managedUrl.ifEmpty { sp.getString("configUrl", "") ?: "" }
        set(v) {
            sp.edit().putString("configUrl", v.trim()).apply()
            if (v.isNotBlank()) removido = false
        }

    var token: String
        get() = managedToken.ifEmpty { segredo("token") }
        set(v) = guardarSegredo("token", v)

    /**
     * Chave secreta da assinatura da lista. Com ela, só vale a lista cujo cabeçalho `X-HubWeb-Assinatura` traz o
     * HMAC-SHA256 (hex) do corpo; lista sem assinatura ou adulterada é recusada. Vazia = não confere.
     */
    var chaveLista: String
        get() = segredo("chaveLista")
        set(v) = guardarSegredo("chaveLista", v)

    /** Quantas buscas seguidas da lista trouxeram `remover` (o app só se reseta na segunda). */
    var removerVistas: Int
        get() = sp.getInt("removerVistas", 0)
        set(v) = sp.edit().putInt("removerVistas", v).apply()

    /** Gerência ligada nas Configurações: o bloco `gerencia` deste aparelho; "" = nenhum. */
    var gerenciaLocal: String
        get() = segredo("gerenciaLocal")
        set(v) = guardarSegredo("gerenciaLocal", v)

    /** Identifica este aparelho no painel do servidor (`gerencia.servidor`); criada na primeira vez. */
    val chaveServidor: String
        get() = segredo("chaveServidor").ifEmpty {
            ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }.also { guardarSegredo("chaveServidor", it) }
        }

    /** Hash da configuração do APK que alguém recusou na primeira abertura ([ApkInicial]); outro APK pergunta de novo. */
    var apkRecusado: String
        get() = sp.getString("apkRecusado", "") ?: ""
        set(v) = sp.edit().putString("apkRecusado", v).apply()

    /** Até quando a gerência com `ligarPorMinutos` fica ligada. */
    var gerenciaAte: Long
        get() = sp.getLong("gerenciaAte", 0)
        set(v) = sp.edit().putLong("gerenciaAte", v).apply()

    /** Tokens da API criados pelo painel (só o hash) e os hashes dos revogados neste aparelho. */
    var gerenciaTokens: String
        get() = sp.getString("gerenciaTokens", "") ?: ""
        set(v) = sp.edit().putString("gerenciaTokens", v).apply()
    var gerenciaRevogados: Set<String>
        get() = sp.getStringSet("gerenciaRevogados", emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("gerenciaRevogados", HashSet(v)).apply()

    /** Comandos da gerência (últimos e agendados) e rotinas criadas por ela, em JSON. */
    var gerenciaComandos: String
        get() = segredo("gerenciaComandos")
        set(v) = guardarSegredo("gerenciaComandos", v)
    var gerenciaRotinas: String
        get() = segredo("gerenciaRotinas")
        set(v) = guardarSegredo("gerenciaRotinas", v)

    /** Mensagem da tela bloqueada pelo comando `bloquearTela` (continua depois de reiniciar o app); "" = livre. */
    var telaBloqueada: String
        get() = sp.getString("telaBloqueada", "") ?: ""
        set(v) = sp.edit().putString("telaBloqueada", v).apply()

    /** Ids dos comandos remotos já executados (um por linha, os mais recentes no fim). */
    var comandosFeitos: String
        get() = sp.getString("comandosFeitos", "") ?: ""
        set(v) = sp.edit().putString("comandosFeitos", v).apply()

    /** O que o MDM definiu (ManagedConfig); vazio = não definido. Quando há valor, ele manda e a tela o trava. */
    var managedUrl: String
        get() = sp.getString("managedUrl", "") ?: ""
        set(v) = sp.edit().putString("managedUrl", v).apply()

    var managedToken: String
        get() = segredo("managedToken")
        set(v) = guardarSegredo("managedToken", v)

    val urlGerenciada: Boolean get() = managedUrl.isNotEmpty()

    /** Fonte da configuração escolhida no aparelho: true = JSON próprio (modo Local). A URL do MDM manda: com ela, é sempre Servidor. */
    var fonteLocal: Boolean
        get() = sp.getBoolean("fonteLocal", false)
        set(v) = sp.edit().putBoolean("fonteLocal", v).apply()
    val modoLocal: Boolean get() = fonteLocal && !urlGerenciada

    /** O app já tem de onde ler a configuração (URL ou modo Local)? */
    val temFonte: Boolean get() = modoLocal || configUrl.isNotBlank()

    /** O bloco `totp` da última lista que trouxe um (é segredo: fica cifrado). */
    var totpJson: String
        get() = segredo("totpJson")
        set(v) = guardarSegredo("totpJson", v)

    /** O que os valores do colaborador gravaram nos navegadores dos sistemas (onde, nunca o valor), para apagar quando ele sair. */
    var injetados: String
        get() = sp.getString("injetados", "") ?: ""
        set(v) = sp.edit().putString("injetados", v).apply()

    /** Códigos de reserva do TOTP já gastos (hash) e os últimos códigos aceitos ("nome#passo"), que não valem de novo. */
    var totpReservaUsados: Set<String>
        get() = sp.getStringSet("totpReservaUsados", emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("totpReservaUsados", HashSet(v)).apply()
    var totpUsados: List<String>
        get() = (sp.getString("totpUsados", "") ?: "").split('\n').filter { it.isNotEmpty() }
        set(v) = sp.edit().putString("totpUsados", v.takeLast(30).joinToString("\n")).apply()

    val tokenGerenciado: Boolean get() = managedToken.isNotEmpty()

    /** Minutos sem toque/tecla até voltar ao launcher; 0 desativa. Vem da lista (ConfigRepo.aplicarLimites). */
    var timeoutMin: Int
        get() = sp.getInt("timeoutMin", 30)
        set(v) = sp.edit().putInt("timeoutMin", v).apply()

    /** Sistemas mantidos abertos, conforme a RAM e a lista (ConfigRepo.aplicarLimites). */
    var maxAlive: Int
        get() = sp.getInt("maxAlive", 2)
        set(v) = sp.edit().putInt("maxAlive", v).apply()

    /** Escolha feita no próprio app; só vale quando a lista não define `modoKiosk`. */
    var kioskLocal: Boolean
        get() = sp.getBoolean("kiosk", false)
        set(v) = sp.edit().putBoolean("kiosk", v).apply()

    /** `modoKiosk` da última lista recebida: 1 = ligado, 0 = desligado, -1 = a lista não define. */
    var kioskRemote: Int
        get() = sp.getInt("kioskRemote", -1)
        set(v) = sp.edit().putInt("kioskRemote", v).apply()

    /** Valor efetivo: a lista, quando define, manda; senão vale a configuração do app. */
    val kiosk: Boolean get() = if (kioskRemote >= 0) kioskRemote == 1 else kioskLocal

    /** O app reiniciou só para tirar o Gecko da memória: não o prepara de novo até alguém abrir um sistema. */
    var geckoDescarregado: Boolean
        get() = sp.getBoolean("geckoDescarregado", false)
        set(v) = sp.edit().putBoolean("geckoDescarregado", v).apply()

    /** Aberturas por sistema (veja [UsoAtalhos]). */
    var usoAtalhos: String
        get() = sp.getString("usoAtalhos", "").orEmpty()
        set(v) = sp.edit().putString("usoAtalhos", v).apply()

    /** Arquivos que os sistemas baixaram (veja [Downloads]). */
    var baixados: String
        get() = sp.getString("baixados", "").orEmpty()
        set(v) = sp.edit().putString("baixados", v).apply()

    var bootCount: Int
        get() = sp.getInt("bootCount", -2)
        set(v) = sp.edit().putInt("bootCount", v).apply()

    var bootTime: Long
        get() = sp.getLong("bootTime", 0)
        set(v) = sp.edit().putLong("bootTime", v).apply()

    /** Botão flutuante da calculadora: escolha do usuário (não exige senha). Desligado por padrão. */
    var calcButton: Boolean
        get() = sp.getBoolean("calcButton", false)
        set(v) = sp.edit().putBoolean("calcButton", v).apply()

    /** Botões flutuantes da lista (não obrigatórios) que o usuário ligou, por id do item. */
    /** Escolha do usuário para o ícone flutuante do chat (modo opcional); null = ainda não escolheu. */
    var chatFab: Boolean?
        get() = if (sp.contains("chatFab")) sp.getBoolean("chatFab", false) else null
        set(v) = sp.edit().apply { if (v == null) remove("chatFab") else putBoolean("chatFab", v) }.apply()

    /** Comando `resetarFlutuantes`: esquece o que o usuário escolheu nos botões flutuantes (ligados, posição e trava). */
    fun resetarFlutuantes() {
        val ed = sp.edit()
        listOf("calcButton", "calcInitialApplied", "chatFab", "fabsOn", "fabsSeen", "fabsLocked").forEach { ed.remove(it) }
        sp.all.keys.filter { it.startsWith("fab_") }.forEach { ed.remove(it) }
        ed.apply()
    }

    var fabsOn: Set<String>
        get() = sp.getStringSet("fabsOn", emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("fabsOn", HashSet(v)).apply()

    /** O usuário travou a posição dos botões flutuantes (não dá para arrastar; ficam onde estão). */
    var fabsLocked: Boolean
        get() = sp.getBoolean("fabsLocked", false)
        set(v) = sp.edit().putBoolean("fabsLocked", v).apply()

    /** Última posição (px) de um botão flutuante; null = ainda não movido. */
    fun fabPos(key: String): Pair<Float, Float>? {
        val p = sp.getString("fab_$key", null)?.split(",") ?: return null
        val x = p.getOrNull(0)?.toFloatOrNull() ?: return null
        val y = p.getOrNull(1)?.toFloatOrNull() ?: return null
        return x to y
    }

    fun setFabPos(key: String, x: Float, y: Float) = sp.edit().putString("fab_$key", "$x,$y").apply()

    /** URL da imagem de fundo que está salva em disco (filesDir/fundo.img). */
    var fundoUrl: String
        get() = sp.getString("fundoUrl", "") ?: ""
        set(v) = sp.edit().putString("fundoUrl", v).apply()

    /**
     * SHA-256 (hex) da senha de administração, vinda do JSON da lista. Fica salvo para valer offline.
     * Vazio = a lista ainda não trouxe senha (as configurações ficam abertas para o primeiro setup).
     */
    var passSha256: String
        get() = sp.getString("passSha256", "") ?: ""
        set(v) = sp.edit().putString("passSha256", v).apply()

    /** URL da logo do cabeçalho que está salva em disco (filesDir/logo.img). */
    var logoUrl: String
        get() = sp.getString("logoUrl", "") ?: ""
        set(v) = sp.edit().putString("logoUrl", v).apply()

    /** Escolha do usuário para a atualização automática de um sistema (minutos; 0 = desligada); null = vale o que a lista diz. */
    fun autoEscolha(id: String): Int? = sp.getInt("autoAtualizar|$id", -1).takeIf { it >= 0 }

    fun setAutoEscolha(id: String, minutos: Int) = sp.edit().putInt("autoAtualizar|$id", minutos.coerceAtLeast(0)).apply()

    /** Botões flutuantes da lista que já apareceram alguma vez (o estado inicial só vale na primeira vez). */
    var fabsSeen: Set<String>
        get() = sp.getStringSet("fabsSeen", emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("fabsSeen", HashSet(v)).apply()

    /** O `calculadoraInicial` da lista já foi aplicado (só vale na primeira vez que a lista o traz). */
    var calcInitialApplied: Boolean
        get() = sp.getBoolean("calcInitialApplied", false)
        set(v) = sp.edit().putBoolean("calcInitialApplied", v).apply()

    /**
     * Horário (relógio do aparelho, ms) da última tentativa de buscar a lista e as dicas. Fica salvo, então fechar e
     * abrir o app não zera o intervalo mínimo.
     */
    var listaTentativaEm: Long
        get() = sp.getLong("listaTentativaEm", 0)
        set(v) = sp.edit().putLong("listaTentativaEm", v).apply()

    var dicasTentativaEm: Long
        get() = sp.getLong("dicasTentativaEm", 0)
        set(v) = sp.edit().putLong("dicasTentativaEm", v).apply()

    /** Último endereço de dicas tentado e o último baixado com sucesso (endereço novo = baixa já). */
    var dicasUrlTentada: String
        get() = sp.getString("dicasUrlTentada", "") ?: ""
        set(v) = sp.edit().putString("dicasUrlTentada", v).apply()

    var dicasUrlBaixada: String
        get() = sp.getString("dicasUrlBaixada", "") ?: ""
        set(v) = sp.edit().putString("dicasUrlBaixada", v).apply()

    /** Última consulta (tentativa) ao GitHub por versão nova do app, a última que deu certo e a versão nova achada (JSON). */
    var appTentativaEm: Long
        get() = sp.getLong("appTentativaEm", 0)
        set(v) = sp.edit().putLong("appTentativaEm", v).apply()

    /** Alguém mandou instalar o Gecko neste aparelho (app padrão) e não o removeu depois. Grava na hora: remover pode reiniciar o app. */
    var geckoQuerido: Boolean
        get() = sp.getBoolean("geckoQuerido", false)
        set(v) = sp.edit().putBoolean("geckoQuerido", v).commit().let { }
    /** Última vez que o download do Gecko começou (ou foi recusado) sozinho. */
    var geckoTentativaEm: Long
        get() = sp.getLong("geckoTentativaEm", 0)
        set(v) = sp.edit().putLong("geckoTentativaEm", v).apply()
    /** Memória livre exigida para baixar o Gecko, definida nas Configurações (MB; 0 = vale a da lista). Vale mais que a lista. */
    var geckoEspacoMinimoMb: Int
        get() = sp.getInt("geckoEspacoMinimoMb", 0)
        set(v) = sp.edit().putInt("geckoEspacoMinimoMb", v).apply()

    /** Variante (com ou sem Gecko) pedida na última consulta; null = nunca consultou. */
    var appTentativaGecko: Boolean?
        get() = if (sp.contains("appTentativaGecko")) sp.getBoolean("appTentativaGecko", true) else null
        set(v) = sp.edit().apply { if (v == null) remove("appTentativaGecko") else putBoolean("appTentativaGecko", v) }.apply()

    var appVerificadoEm: Long
        get() = sp.getLong("appVerificadoEm", 0)
        set(v) = sp.edit().putLong("appVerificadoEm", v).apply()

    var appNovaJson: String
        get() = sp.getString("appNovaJson", "") ?: ""
        set(v) = sp.edit().putString("appNovaJson", v).apply()

    /** Última falha ao atualizar o app (JSON {versao, erro, em}); vai na telemetria até o app ser atualizado. */
    var appFalhaJson: String
        get() = sp.getString("appFalhaJson", "") ?: ""
        set(v) = sp.edit().putString("appFalhaJson", v).apply()
    /** Versão entregue ao instalador do Android (para dizer qual falhou). */
    var appInstalandoVersao: String
        get() = sp.getString("appInstalandoVersao", "") ?: ""
        set(v) = sp.edit().putString("appInstalandoVersao", v).apply()
    /** Quando a última telemetria foi recebida pelo servidor (relógio do aparelho, ms). */
    var telemetriaOkEm: Long
        get() = sp.getLong("telemetriaOkEm", 0)
        set(v) = sp.edit().putLong("telemetriaOkEm", v).apply()

    /** Último crash do app (JSON), guardado até ser enviado na abertura seguinte. */
    var crashJson: String
        get() = sp.getString("crashJson", "") ?: ""
        set(v) = sp.edit().putString("crashJson", v).commit().let { }

    /** Usuários identificados por sistema (JSON); vale até o aparelho reiniciar, como os cookies. */
    /** O modo de teclado que o usuário escolheu em cada sistema (botão da barra). */
    /** Escolhas do botão de acessibilidade, por sistema. */
    var acessibilidadeJson: String
        get() = sp.getString("acessibilidadeJson", "") ?: ""
        set(v) = sp.edit().putString("acessibilidadeJson", v).apply()

    var tecladoJson: String
        get() = sp.getString("tecladoJson", "") ?: ""
        set(v) = sp.edit().putString("tecladoJson", v).apply()

    var usersJson: String
        get() = sp.getString("usersJson", "") ?: ""
        set(v) = sp.edit().putString("usersJson", v).apply()

    /** Já pediu as permissões na primeira abertura (não repete a cada início; depois, só sob demanda). */
    var permsAsked: Boolean
        get() = sp.getBoolean("permsAsked", false)
        set(v) = sp.edit().putBoolean("permsAsked", v).apply()

    /** Nome do aparelho digitado nas Configurações; vazio = usa o do Android. A lista (`nomeDispositivo`) tem prioridade. */
    var nomeLocal: String
        get() = sp.getString("nomeLocal", "") ?: ""
        set(v) = sp.edit().putString("nomeLocal", v.trim().take(60)).apply()

    /** Diferença aprendida entre o relógio do servidor e o do aparelho (ms; servidor menos aparelho). Ver [Relogio]. */
    var relogioDiferenca: Long
        get() = sp.getLong("relogioDiferenca", 0)
        set(v) = sp.edit().putLong("relogioDiferenca", v).apply()

    /** Quando (relógio do aparelho, ms) o app sincronizou a hora com o servidor pela última vez; 0 = nunca. */
    var relogioSincEm: Long
        get() = sp.getLong("relogioSincEm", 0)
        set(v) = sp.edit().putLong("relogioSincEm", v).apply()

    /** Última busca da lista com o app fechado (WorkManager): quando (ms) e o resultado ("atualizada" ou "falhou: ..."). */
    var segundoPlanoEm: Long
        get() = sp.getLong("segundoPlanoEm", 0)
        set(v) = sp.edit().putLong("segundoPlanoEm", v).apply()
    var segundoPlanoResultado: String
        get() = sp.getString("segundoPlanoResultado", "") ?: ""
        set(v) = sp.edit().putString("segundoPlanoResultado", v).apply()

    /** Códigos recusados em seguida na identificação (`autenticacao`) e até quando ela está bloqueada (hora do servidor, ms). */
    var authFalhas: Int
        get() = sp.getInt("authFalhas", 0)
        set(v) = sp.edit().putInt("authFalhas", v).apply()
    var authBloqueadoAte: Long
        get() = sp.getLong("authBloqueadoAte", 0)
        set(v) = sp.edit().putLong("authBloqueadoAte", v).apply()

    /** Colaborador lembrado entre aberturas do app (JSON: codigo, nome, login, desde); vazio = ninguém. Só se `autenticacao.lembrar` (ou o item) pedir. */
    var colaboradorLembrado: String
        get() = sp.getString("colaboradorLembrado", "") ?: ""
        set(v) = sp.edit().putString("colaboradorLembrado", v).apply()

    /** Estado das rotinas programadas (JSON: id -> {vista, ultima}); vazio = nenhuma vista. */
    var rotinasEstado: String
        get() = sp.getString("rotinasEstado", "") ?: ""
        set(v) = sp.edit().putString("rotinasEstado", v).apply()

    /** Última rotina executada (JSON: id, tipo, em, agendadoPara, resultado); vazio = nenhuma. */
    var rotinaUltima: String
        get() = sp.getString("rotinaUltima", "") ?: ""
        set(v) = sp.edit().putString("rotinaUltima", v).apply()

    /** Último comando remoto executado (JSON: id, tipo, em, resultado); vazio = nenhum. */
    var comandoUltimo: String
        get() = sp.getString("comandoUltimo", "") ?: ""
        set(v) = sp.edit().putString("comandoUltimo", v).apply()

    /** Senhas erradas seguidas nas Configurações e até quando elas estão bloqueadas (hora do servidor, ms; 0 = livre). */
    val senhaErros: Int get() = sp.getInt("failCount", 0)
    val senhaBloqueadaAte: Long get() = sp.getLong("lockUntil", 0)

    /** Escolhas das Configurações para quando não dá para conferir a rede ou a localização: bloquear os sistemas? (padrão: não) */
    var redeIlegivelBloqueia: Boolean
        get() = sp.getBoolean("redeIlegivelBloqueia", false)
        set(v) = sp.edit().putBoolean("redeIlegivelBloqueia", v).apply()

    var semLocalizacaoBloqueia: Boolean
        get() = sp.getBoolean("semLocalizacaoBloqueia", false)
        set(v) = sp.edit().putBoolean("semLocalizacaoBloqueia", v).apply()

    /** Proteção das Configurações (`seguranca.configuracoes` da lista): tentativas de senha, bloqueio, senha obrigatória. */
    /** Até quando os encerramentos do app registrados pelo Android já foram vistos ([VigiaApp]); 0 = nunca. */
    var encerramentosVistosAte: Long
        get() = sp.getLong("encerramentosVistosAte", 0)
        set(v) = sp.edit().putLong("encerramentosVistosAte", v).apply()

    var senhaMaxTentativas: Int
        get() = sp.getInt("senhaMaxTentativas", 5)
        set(v) = sp.edit().putInt("senhaMaxTentativas", v).apply()

    var senhaBloqueioMin: Int
        get() = sp.getInt("senhaBloqueioMin", 5)
        set(v) = sp.edit().putInt("senhaBloqueioMin", v).apply()

    var exigirSenha: Boolean
        get() = sp.getBoolean("exigirSenha", false)
        set(v) = sp.edit().putBoolean("exigirSenha", v).apply()

    /** Ids das notificações já encerradas (as mais novas por último; guarda as 200 últimas), para não repetir o pop-up. */
    var notifVistos: List<String>
        get() = (sp.getString("notifVistos", "") ?: "").split('\n').filter { it.isNotEmpty() }
        set(v) = sp.edit().putString("notifVistos", v.takeLast(200).joinToString("\n")).apply()

    /** Últimos alertas recebidos (JSON), para continuarem valendo sem rede e depois de reabrir o app. */
    var notifAlertasJson: String
        get() = sp.getString("notifAlertasJson", "") ?: ""
        set(v) = sp.edit().putString("notifAlertasJson", v).apply()

    /** `nomeDispositivo` da última lista recebida; vazio = a lista não define. */
    var nomeLista: String
        get() = sp.getString("nomeLista", "") ?: ""
        set(v) = sp.edit().putString("nomeLista", v.trim().take(60)).apply()

    /** Última vez (relógio do aparelho, ms) em que a lista foi baixada com sucesso; base do `desativarSemListaHoras`. */
    /** Última vez que a resposta da telemetria confirmou que a lista daqui é a atual. */
    var listaConfirmadaEm: Long
        get() = sp.getLong("listaConfirmadaEm", 0)
        set(v) = sp.edit().putLong("listaConfirmadaEm", v).apply()

    /** O que a resposta da telemetria já avisou e o aparelho já buscou. */
    val respostaTelemetria = EstadoResposta({ sp.getString("respostaTelemetria", "") ?: "" }) { sp.edit().putString("respostaTelemetria", it).apply() }

    /** Ids dos comandos que vieram na resposta da telemetria e já rodaram (um por linha). */
    var telemetriaComandosFeitos: String
        get() = sp.getString("telemetriaComandosFeitos", "") ?: ""
        set(v) = sp.edit().putString("telemetriaComandosFeitos", v).apply()

    var listaOkEm: Long
        get() = sp.getLong("listaOkEm", 0)
        set(v) = sp.edit().putLong("listaOkEm", v).apply()

    /** O aparelho foi removido pela lista (`remover`): não abre as configurações sozinho; some ao informar uma URL de novo. */
    var removido: Boolean
        get() = sp.getBoolean("removido", false)
        set(v) = sp.edit().putBoolean("removido", v).apply()

    /**
     * Reset completo (`remover` da lista): apaga URL, token, senha, escolhas e tudo o que o app guardou. Ficam só o serial
     * do aparelho e a marca de que a URL da empresa já foi semeada (senão o build da empresa a gravaria de novo).
     */
    fun resetar() {
        val serial = sp.getString("serialApp", "").orEmpty()
        sp.edit().clear()
            .putBoolean("empresaSemeada", true)
            .putBoolean("removido", true)
            .putBoolean("permsAsked", true)
            .apply { if (serial.isNotEmpty()) putString("serialApp", serial) }
            .commit()
    }

    /** Comando `liberarConfiguracoes`: esquece os erros de senha e o bloqueio. */
    fun liberarAcesso() = sp.edit().putInt("failCount", 0).putLong("lockUntil", 0).apply()

    /** Brilho pedido pela gerência (0 a 100); -1 = o do Android. */
    var brilho: Int
        get() = sp.getInt("brilho", -1)
        set(v) = sp.edit().putInt("brilho", v).apply()

    /** Mensagem do comando `desativarSistemas`; vazio = em uso. */
    var sistemasDesativados: String
        get() = sp.getString("sistemasDesativados", "") ?: ""
        set(v) = sp.edit().putString("sistemasDesativados", v).apply()

    val hasPassword: Boolean get() = passSha256.isNotEmpty()

    /** Uma tentativa de abrir as Configurações: conta os erros e bloqueia quando passam do limite. null = liberado. */
    fun tentarAcesso(recusa: () -> String, confere: () -> Boolean): String? {
        val now = Relogio.agora() // hora do servidor: mudar a data do aparelho não livra do bloqueio
        val lock = sp.getLong("lockUntil", 0)
        val max = senhaMaxTentativas
        val bloqueio = senhaBloqueioMin
        if (now < lock) return "Muitas tentativas. Aguarde ${(lock - now) / 60_000 + 1} min."
        if (confere()) {
            sp.edit().putInt("failCount", 0).apply()
            return null
        }
        val fails = sp.getInt("failCount", 0) + 1
        if (fails >= max) {
            sp.edit().putInt("failCount", 0).putLong("lockUntil", now + bloqueio * 60_000L).apply()
            AppLog.alerta("configuracoes_bloqueadas", "$max senhas erradas: bloqueado por $bloqueio min")
            return "${recusa()}. Bloqueado por $bloqueio min."
        }
        sp.edit().putInt("failCount", fails).apply()
        AppLog.alerta("senha_incorreta", "tentativa $fails/$max nas Configurações")
        return "${recusa()} ($fails/$max)."
    }
}
