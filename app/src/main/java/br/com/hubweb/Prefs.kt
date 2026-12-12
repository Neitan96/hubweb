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
    }

    /** URL da lista: a do MDM (configuração gerenciada), quando houver; senão a das Configurações (digitada, ou trocada pela lista). */
    var configUrl: String
        get() = managedUrl.ifEmpty { sp.getString("configUrl", "") ?: "" }
        set(v) {
            sp.edit().putString("configUrl", v.trim()).apply()
            if (v.isNotBlank()) removido = false
        }

    var token: String
        get() = managedToken.ifEmpty { sp.getString("token", "") ?: "" }
        set(v) = sp.edit().putString("token", v.trim()).apply()

    /**
     * Chave secreta da assinatura da lista. Com ela, só vale a lista cujo cabeçalho `X-HubWeb-Assinatura` traz o
     * HMAC-SHA256 (hex) do corpo; lista sem assinatura ou adulterada é recusada. Vazia = não confere.
     */
    var chaveLista: String
        get() = sp.getString("chaveLista", "") ?: ""
        set(v) = sp.edit().putString("chaveLista", v.trim()).apply()

    /** Quantas buscas seguidas da lista trouxeram `remover` (o app só se reseta na segunda). */
    var removerVistas: Int
        get() = sp.getInt("removerVistas", 0)
        set(v) = sp.edit().putInt("removerVistas", v).apply()

    /** Ids dos comandos remotos já executados (um por linha, os mais recentes no fim). */
    var comandosFeitos: String
        get() = sp.getString("comandosFeitos", "") ?: ""
        set(v) = sp.edit().putString("comandosFeitos", v).apply()

    /** O que o MDM definiu (ManagedConfig); vazio = não definido. Quando há valor, ele manda e a tela o trava. */
    var managedUrl: String
        get() = sp.getString("managedUrl", "") ?: ""
        set(v) = sp.edit().putString("managedUrl", v).apply()

    var managedToken: String
        get() = sp.getString("managedToken", "") ?: ""
        set(v) = sp.edit().putString("managedToken", v).apply()

    val urlGerenciada: Boolean get() = managedUrl.isNotEmpty()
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

    /** Último crash do app (JSON), guardado até ser enviado na abertura seguinte. */
    var crashJson: String
        get() = sp.getString("crashJson", "") ?: ""
        set(v) = sp.edit().putString("crashJson", v).commit().let { }

    /** Usuários identificados por sistema (JSON); vale até o aparelho reiniciar, como os cookies. */
    /** O modo de teclado que o usuário escolheu em cada sistema (botão da barra). */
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

    val hasPassword: Boolean get() = passSha256.isNotEmpty()

    /** Retorna null se a senha confere; senão a mensagem de erro. Erros demais bloqueiam por um tempo (padrão 5 em 5 min). */
    fun verifyPassword(pw: String): String? {
        if (!hasPassword) return null
        val now = Relogio.agora() // hora do servidor: mudar a data do aparelho não livra do bloqueio
        val lock = sp.getLong("lockUntil", 0)
        val max = senhaMaxTentativas
        val bloqueio = senhaBloqueioMin
        if (now < lock) return "Muitas tentativas. Aguarde ${(lock - now) / 60_000 + 1} min."
        if (MessageDigest.isEqual(sha256Hex(pw).toByteArray(), passSha256.toByteArray())) {
            sp.edit().putInt("failCount", 0).apply()
            return null
        }
        val fails = sp.getInt("failCount", 0) + 1
        if (fails >= max) {
            sp.edit().putInt("failCount", 0).putLong("lockUntil", now + bloqueio * 60_000L).apply()
            AppLog.alerta("configuracoes_bloqueadas", "$max senhas erradas: bloqueado por $bloqueio min")
            return "Senha incorreta. Bloqueado por $bloqueio min."
        }
        sp.edit().putInt("failCount", fails).apply()
        AppLog.alerta("senha_incorreta", "tentativa $fails/$max nas Configurações")
        return "Senha incorreta ($fails/$max)."
    }
}
