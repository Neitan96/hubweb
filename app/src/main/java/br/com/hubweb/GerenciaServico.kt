package br.com.hubweb

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.util.Date
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.security.auth.x500.X500Principal
import org.json.JSONObject

/** Liga e desliga a gerência conforme a lista, as Configurações e o prazo. Usar na thread principal. */
class GerenciaServico(private val ctx: Context, private val prefs: Prefs, private val repo: ConfigRepo, ponte: PonteGerencia) {
    private var servidor: ServidorHttp? = null
    private var anuncio: Anuncio? = null
    private var ligadaCom: String? = null
    /** Lida pelos atendentes do servidor. */
    @Volatile private var emUso: GerenciaConfig? = null
    private val auditoria = AuditoriaGerencia(File(ctx.filesDir, "gerencia-auditoria.log"))
    private val api = GerenciaApi({ emUso?.takeIf { noPrazo(it) } }, ponte, SESSOES, auditoria)
    @Volatile private var pelaLista: GerenciaConfig? = null
    private val externa = GerenciaExterna(
        { prefs.chaveServidor }, { ponte.estado().put("versaoApp", ponte.versao()) },
        { p, quem, perfil -> pelaLista?.let { api.externo(p, it, quem, perfil) } ?: RespostaHttp.erro(503, "A gerência pelo servidor está desligada.") },
    )

    /** O atendimento pelo servidor do chat, se a lista o liga (`gerencia.servidor`). Não depende da gerência na rede. */
    fun externa(): GerenciaExterna? {
        val cfg = config()?.takeIf { it.servidor != null }
        pelaLista = cfg
        externa.perfil = cfg?.servidor ?: Perfil.LEITURA
        return externa.takeIf { cfg != null }
    }

    var erro by mutableStateOf<String?>(null); private set
    var ligada by mutableStateOf(false); private set
    /** Texto do aviso na tela enquanto há alguém conectado; null = ninguém (ou a lista desligou o aviso). */
    var aviso by mutableStateOf<String?>(null); private set

    private var localTexto = ""
    private var localLido: GerenciaConfig? = null

    /** O bloco que vale: o da lista ou, se ela não traz nenhum, o definido nas Configurações. */
    fun config(): GerenciaConfig? {
        if (prefs.removido) return null
        if (repo.gerenciaNaLista) return repo.gerencia
        val t = prefs.gerenciaLocal
        if (t != localTexto) {
            localTexto = t
            localLido = runCatching { GerenciaConfig.parse(JSONObject(t)) }.getOrNull()
        }
        return localLido
    }

    /** Conferido a cada pedido: com o app em segundo plano, o tick para e não desligaria na hora. */
    private fun noPrazo(c: GerenciaConfig) = c.ligarPorMinutos == 0 || prefs.gerenciaAte > System.currentTimeMillis()

    /** Aplica o que mudou; chamar ao abrir, quando a lista muda e a cada tick. */
    fun verificar() {
        val cfg = config()
        externa()
        val deve = cfg != null && cfg.local && noPrazo(cfg)
        if (!deve) { if (ligadaCom != null) parar() } else if (cfg!!.texto != ligadaCom) { parar(); ligar(cfg) }
        aviso = SESSOES.ativos().takeIf { (ligada || cfg?.servidor != null) && cfg?.avisarNaTela == true && it.isNotEmpty() }?.let { "Administração conectada: ${it.joinToString(", ")}" }
    }

    /** As regras de `telaApagada`, se a lista a liga e há por onde o painel alcançar o aparelho; null = não vale. */
    fun telaApagada(): RegrasTelaApagada? = config()?.takeIf { it.localizar.telaApagada && (it.local && noPrazo(it) || it.servidor != null && repo.conversa?.url != null) }?.localizar?.regrasApagada

    private fun ligar(cfg: GerenciaConfig) {
        ligadaCom = cfg.texto // mesmo se falhar: não insiste a cada tick
        emUso = cfg
        try {
            val s = ServidorHttp("gerencia", fabrica = if (cfg.https) CertificadoLocal::socket else ({ java.net.ServerSocket() }), aceita = cfg::aceita, soRedePrivada = cfg.ips == null, responder = api::responder)
            s.iniciar(cfg.porta)
            servidor = s
            ligada = true
            erro = null
            if (cfg.anunciarNaRede) anuncio = Anuncio(ctx).also { it.iniciar(DeviceInfo.nomeApp(ctx) ?: DeviceInfo.name(ctx), cfg) }
            AppLog.historico("gerência → ligada na porta ${cfg.porta}" + if (cfg.https) " (https)" else "")
        } catch (e: Exception) {
            erro = "A gerência não ligou na porta ${cfg.porta}: ${e.message ?: e.javaClass.simpleName}"
            AppLog.historico("gerência → $erro")
        }
    }

    fun parar() {
        servidor?.parar()
        servidor = null
        anuncio?.parar()
        anuncio = null
        emUso = null
        ligadaCom = null
        aviso = null
        if (ligada) AppLog.historico("gerência → desligada")
        ligada = false
        erro = null
    }

    /** Liga pelo prazo do bloco (`ligarPorMinutos`). */
    fun ligarAgora() {
        prefs.gerenciaAte = System.currentTimeMillis() + (config()?.ligarPorMinutos ?: 0) * 60_000L
        verificar()
    }

    fun desligarAgora() {
        prefs.gerenciaAte = 0
        SESSOES.encerrarTodas()
        verificar()
    }

    fun endereco(): String? = config()?.let { c -> DeviceInfo.ipv4()?.let { "${if (c.https) "https" else "http"}://$it:${c.porta}" } }

    private companion object {
        /** Sobrevive a recriar a tela: quem está no painel não precisa entrar de novo. */
        val SESSOES = SessoesGerencia()
    }
}

/** Anuncia o aparelho na rede (mDNS, serviço `_hubweb._tcp`), com o nome e a versão. */
private class Anuncio(ctx: Context) {
    private val nsd = ctx.getSystemService(NsdManager::class.java)
    private var ouvinte: NsdManager.RegistrationListener? = null

    fun iniciar(nome: String, cfg: GerenciaConfig) {
        val info = NsdServiceInfo().apply {
            serviceName = "HubWeb $nome".take(60)
            serviceType = "_hubweb._tcp."
            port = cfg.porta
            setAttribute("versao", BuildConfig.VERSION_NAME)
            setAttribute("https", if (cfg.https) "1" else "0")
        }
        val o = object : NsdManager.RegistrationListener {
            override fun onRegistrationFailed(i: NsdServiceInfo?, e: Int) = AppLog.historico("gerência → não foi possível anunciar na rede ($e)")
            override fun onUnregistrationFailed(i: NsdServiceInfo?, e: Int) {}
            override fun onServiceRegistered(i: NsdServiceInfo?) {}
            override fun onServiceUnregistered(i: NsdServiceInfo?) {}
        }
        runCatching { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, o); ouvinte = o }
    }

    fun parar() {
        ouvinte?.let { o -> runCatching { nsd.unregisterService(o) } }
        ouvinte = null
    }
}

/** Certificado próprio do aparelho para a gerência por HTTPS. A chave nasce no Keystore e não sai dele. */
object CertificadoLocal {
    private const val APELIDO = "hubweb-gerencia"

    private fun cofre(): KeyStore {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!ks.containsAlias(APELIDO)) {
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
                initialize(
                    KeyGenParameterSpec.Builder(APELIDO, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                        .setAlgorithmParameterSpec(java.security.spec.ECGenParameterSpec("secp256r1"))
                        .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512)
                        .setCertificateSubject(X500Principal("CN=HubWeb"))
                        .setCertificateSerialNumber(BigInteger(64, java.security.SecureRandom()))
                        .setCertificateNotBefore(Date(1_577_836_800_000L)) // 2020: o relógio do coletor pode estar errado
                        .setCertificateNotAfter(Date(2_208_988_800_000L)) // 2040
                        .build(),
                )
            }.generateKeyPair()
        }
        return ks
    }

    fun contexto(): SSLContext {
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(cofre(), null) }
        return SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, null, null) }
    }

    /** Só TLS 1.2 e 1.3: os Androids antigos ainda ligariam as versões quebradas. */
    fun socket(): java.net.ServerSocket = (contexto().serverSocketFactory.createServerSocket() as javax.net.ssl.SSLServerSocket).apply {
        enabledProtocols = supportedProtocols.filter { it == "TLSv1.2" || it == "TLSv1.3" }.toTypedArray()
    }

    /** SHA-256 do certificado, para conferir com o que o navegador mostra; null se não der. */
    fun impressao(): String? = runCatching {
        java.security.MessageDigest.getInstance("SHA-256").digest(cofre().getCertificate(APELIDO).encoded).joinToString(":") { "%02X".format(it) }
    }.getOrNull()
}
