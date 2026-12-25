package br.com.hubweb

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import java.io.File
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max

// ===================================================================================================================
// Configuração: bloco "seguranca" da lista
// ===================================================================================================================

/** Uma rede Wi-Fi permitida: o nome ([ssid], aceita `*`) e, opcionalmente, o(s) endereço(s) do roteador ([bssid], aceita `*`). */
class RedePermitida(val ssid: String, val bssid: List<String>) {
    fun ssidConfere(atual: String) = globExato(ssid).matches(atual)
    fun bssidConfere(atual: String) = bssid.any { globExato(it).matches(atual.lowercase()) }

    private companion object {
        fun globExato(g: String) = Regex(g.split('*').joinToString(".*") { Regex.escape(it) })
    }
}

enum class Avaliacao { OK, VIOLA, ILEGIVEL }

/** Onde o aparelho pode usar os sistemas do HubWeb (a telemetria, os eventos e as notificações continuam em qualquer rede). */
class RedesConfig(
    val permitidas: List<RedePermitida>,
    /** "bloquear" (esconde os sistemas) ou "avisar" (só manda o evento). */
    val acao: String,
    /** Só age depois de ficar fora da regra por este tempo (evita bloquear numa oscilação do sinal). */
    val tolerarSegundos: Int,
    val dadosMoveis: Boolean,
    val ethernet: Boolean,
    /** Sem nenhuma rede: "permitir" (padrão) ou "bloquear". */
    val semRede: String,
    /** Nome da rede ilegível (sem permissão de localização): "permitir", "bloquear" ou null = vale a escolha das Configurações. */
    val semLeitura: String?,
) {
    fun avaliar(r: RedeAtual): Avaliacao = when (r) {
        is RedeAtual.Wifi -> {
            val ssid = r.ssid
            if (ssid == null) Avaliacao.ILEGIVEL
            else {
                val candidatas = permitidas.filter { it.ssidConfere(ssid) }
                when {
                    candidatas.isEmpty() -> Avaliacao.VIOLA
                    candidatas.any { it.bssid.isEmpty() } -> Avaliacao.OK
                    r.bssid == null -> Avaliacao.ILEGIVEL
                    candidatas.any { it.bssidConfere(r.bssid) } -> Avaliacao.OK
                    else -> Avaliacao.VIOLA
                }
            }
        }
        RedeAtual.Movel -> if (dadosMoveis) Avaliacao.OK else Avaliacao.VIOLA
        RedeAtual.Cabo -> if (ethernet) Avaliacao.OK else Avaliacao.VIOLA
        RedeAtual.Nenhuma -> if (semRede == "bloquear") Avaliacao.VIOLA else Avaliacao.OK
        RedeAtual.Outra -> Avaliacao.OK
    }
}

class LocalPermitido(val nome: String, val latitude: Double, val longitude: Double, val raioMetros: Int)

/** Área em que o aparelho pode usar os sistemas: um ou mais círculos. */
class CercaConfig(
    val locais: List<LocalPermitido>,
    val acao: String,
    val tolerarSegundos: Int,
    /** Sem localização (permissão, GPS desligado, posição velha): "permitir", "bloquear" ou null = vale a escolha das Configurações. */
    val semLocalizacao: String?,
    /** Posição mais velha que isto (min) não vale. */
    val idadeMaximaMinutos: Int,
) {
    /** Está dentro de algum círculo? A imprecisão da posição conta a favor do aparelho (dúvida = dentro). */
    fun dentro(lat: Double, lon: Double, precisaoM: Float): Boolean = locais.any {
        val d = FloatArray(1)
        Location.distanceBetween(lat, lon, it.latitude, it.longitude, d)
        max(0f, d[0] - precisaoM.coerceAtLeast(0f)) <= it.raioMetros
    }
}

class AdulteradoConfig(val acao: String, val verificar: Set<String>, val assinaturaSha256: String?) {
    companion object {
        val TIPOS = setOf("root", "emulador", "depuracaoUsb", "opcoesDesenvolvedor", "proxy", "vpn", "assinatura")
        val PADRAO = setOf("root", "emulador", "depuracaoUsb", "assinatura")
    }
}

/** Limite de erros do PIN por sistema (`pinSha256`): depois de [tentativasMaximas] erros seguidos, todos os PINs ficam bloqueados por [bloqueioMinutos]. */
class PinConfig(val tentativasMaximas: Int = 5, val bloqueioMinutos: Int = 5)

/** Proteção das Configurações do app. */
class ProtecaoConfig(
    val tentativasMaximas: Int,
    val bloqueioMinutos: Int,
    /** Fecha as Configurações sozinho depois deste tempo sem toque (0 = não fecha). */
    val trancarAposMinutos: Int,
    /** true = sem senha na lista, as Configurações não abrem. */
    val exigirSenha: Boolean,
    /** SHA-256 do código que, lido no hub pelo leitor, abre as Configurações sem senha; null = não há. */
    val codigoSha256: String? = null,
    /** Senha rotativa (código do autenticador); null = a lista não define. */
    val totp: TotpConfig? = null,
    /** Botão de ler a senha com a câmera, no pop-up que a pede. */
    val botaoCamera: Boolean = true,
)

class SegurancaConfig(
    val redes: RedesConfig?,
    val cerca: CercaConfig?,
    val adulterado: AdulteradoConfig?,
    val configuracoes: ProtecaoConfig?,
    /** Diferença (min) entre o relógio do aparelho e o do servidor a partir da qual sai o alerta; 0 = sem alerta. */
    val alertarDesvioMinutos: Int,
    val bloquearCapturaTela: Boolean,
    val pin: PinConfig = PinConfig(),
    /** Gerar um APK com a configuração deste aparelho (Configurações e painel). */
    val gerarApk: RegraApk = RegraApk.PERMITIR,
    /** Quando esvaziar a área de transferência; null = nunca. */
    val limparAreaTransferencia: LimparAreaConfig? = null,
) {
    companion object {
        private fun JSONObject.str(k: String): String? = if (isNull(k)) null else optString(k).trim().takeIf { it.isNotEmpty() }
        private fun JSONObject.bool(k: String, def: Boolean) = if (isNull(k)) def else optBoolean(k, def)
        private fun acao(v: String?) = if (v?.lowercase() == "avisar") "avisar" else "bloquear"
        private fun permitirOuBloquear(v: String?) = when (v?.lowercase()) { "permitir" -> "permitir"; "bloquear" -> "bloquear"; else -> null }

        private fun lista(v: Any?): List<String> = when (v) {
            is JSONArray -> (0 until v.length()).map { v.optString(it).trim() }.filter { it.isNotEmpty() }
            is String -> listOf(v.trim()).filter { it.isNotEmpty() }
            else -> emptyList()
        }

        fun parse(o: JSONObject?): SegurancaConfig? {
            if (o == null) return null
            val redes = o.optJSONObject("redes")?.let { r ->
                val arr = r.optJSONArray("permitidas")
                val perm = (0 until (arr?.length() ?: 0)).mapNotNull { i ->
                    when (val e = arr!!.opt(i)) {
                        is String -> e.trim().takeIf { it.isNotEmpty() }?.let { RedePermitida(it, emptyList()) }
                        is JSONObject -> e.str("ssid")?.let { RedePermitida(it, lista(e.opt("bssid")).map { b -> b.lowercase() }) }
                        else -> null
                    }
                }
                // Sem nenhuma rede na lista o bloco fica inativo (senão um erro de digitação travaria a frota toda).
                if (perm.isEmpty()) null
                else RedesConfig(
                    perm, acao(r.str("acao")), r.optInt("tolerarSegundos", 30).coerceIn(0, 3_600),
                    r.bool("dadosMoveis", false), r.bool("ethernet", true),
                    if (r.str("semRede")?.lowercase() == "bloquear") "bloquear" else "permitir",
                    permitirOuBloquear(r.str("semLeitura")),
                )
            }
            val cerca = o.optJSONObject("cerca")?.let { c ->
                val arr = c.optJSONArray("locais")
                val locais = (0 until (arr?.length() ?: 0)).mapNotNull { i ->
                    val l = arr!!.optJSONObject(i) ?: return@mapNotNull null
                    val lat = l.optDouble("latitude", Double.NaN)
                    val lon = l.optDouble("longitude", Double.NaN)
                    if (lat.isNaN() || lon.isNaN() || lat !in -90.0..90.0 || lon !in -180.0..180.0) return@mapNotNull null
                    LocalPermitido(l.str("nome") ?: "local ${i + 1}", lat, lon, l.optInt("raioMetros", 200).coerceIn(10, 200_000))
                }
                if (locais.isEmpty()) null
                else CercaConfig(
                    locais, acao(c.str("acao")), c.optInt("tolerarSegundos", 60).coerceIn(0, 3_600),
                    permitirOuBloquear(c.str("semLocalizacao")), c.optInt("idadeMaximaMinutos", 15).coerceIn(1, 1_440),
                )
            }
            val adulterado = o.optJSONObject("adulterado")?.let { a ->
                val v = lista(a.opt("verificar")).filter { it in AdulteradoConfig.TIPOS }.toSet()
                val hash = a.str("assinaturaSha256")?.lowercase()?.replace(":", "")?.takeIf { Regex("[0-9a-f]{64}").matches(it) }
                AdulteradoConfig(acao(a.str("acao") ?: "avisar"), if (a.has("verificar")) v else AdulteradoConfig.PADRAO, hash)
            }
            val protecao = o.optJSONObject("configuracoes")?.let { c ->
                ProtecaoConfig(
                    c.optInt("tentativasMaximas", 5).coerceIn(1, 50), c.optInt("bloqueioMinutos", 5).coerceIn(1, 1_440),
                    c.optInt("trancarAposMinutos", 0).coerceIn(0, 1_440), c.bool("exigirSenha", false),
                    Senhas.normalizar(c.str("codigoSha256")),
                    TotpConfig.parse(c.optJSONObject("totp")),
                    c.bool("botaoCamera", true),
                )
            }
            val relogio = o.optJSONObject("relogio")?.optInt("alertarDesvioMinutos", 5)?.coerceIn(0, 1_440) ?: 5
            val pin = o.optJSONObject("pin")?.let { p ->
                PinConfig(p.optInt("tentativasMaximas", 5).coerceIn(1, 50), p.optInt("bloqueioMinutos", 5).coerceIn(1, 1_440))
            } ?: PinConfig()
            return SegurancaConfig(redes, cerca, adulterado, protecao, relogio, o.bool("bloquearCapturaTela", false), pin, RegraApk.de(o.opt("gerarApk")), LimparAreaConfig.parse(o.opt("limparAreaTransferencia")))
        }
    }
}

// ===================================================================================================================
// Hora do servidor
// ===================================================================================================================

/**
 * A hora que vale para as programações (horários dos sistemas, prazos, janelas das notificações) é a do servidor: o app
 * aprende a diferença para o relógio do aparelho a cada resposta do servidor (cabeçalho `Date`) e a soma ao relógio. Servidor
 * 10 min à frente do aparelho = o app sempre considera 10 min à frente. Dentro de uma mesma execução, a hora segue o relógio
 * que não pode ser mexido ([SystemClock.elapsedRealtime]); mudar a data do aparelho depois de sincronizar não adianta.
 */
object Relogio {
    private var prefs: Prefs? = null
    @Volatile private var diferenca = 0L
    @Volatile private var ancoraServidor = 0L
    @Volatile private var ancoraDecorrido = 0L

    fun iniciar(p: Prefs) { prefs = p; diferenca = p.relogioDiferenca }

    /** Quando (relógio do aparelho, ms) foi a última sincronização com o servidor; 0 = nunca. */
    val sincronizadoEm: Long get() = prefs?.relogioSincEm ?: 0L

    /** Já sincronizou com o servidor nesta execução? */
    val sincronizado: Boolean get() = ancoraDecorrido != 0L

    fun agora(): Long =
        if (ancoraDecorrido != 0L) ancoraServidor + (SystemClock.elapsedRealtime() - ancoraDecorrido)
        else System.currentTimeMillis() + diferenca

    /** Servidor menos aparelho, em ms (positivo = o servidor está à frente). */
    val desvioMs: Long get() = agora() - System.currentTimeMillis()

    /**
     * Resposta do servidor: [servidorMs] é o `Date` dele (só tem precisão de 1 s), [t0] e [t1] o relógio do aparelho ao enviar e
     * ao receber (metade da ida e volta entra na conta).
     */
    fun atualizar(servidorMs: Long, t0: Long, t1: Long) {
        if (servidorMs <= 0L || t1 < t0) return
        val estimado = servidorMs + 500 + (t1 - t0) / 2
        ancoraServidor = estimado
        ancoraDecorrido = SystemClock.elapsedRealtime()
        diferenca = estimado - t1
        prefs?.relogioDiferenca = diferenca
        prefs?.relogioSincEm = System.currentTimeMillis()
    }

    fun resumo(): String {
        val s = desvioMs / 1000
        val txt = when {
            abs(s) < 2 -> "igual ao do servidor"
            s > 0 -> "${formatar(s)} atrás do servidor"
            else -> "${formatar(-s)} à frente do servidor"
        }
        return "Hora: o relógio do aparelho está $txt" + if (sincronizado) "." else " (valor da última sincronização)."
    }

    private fun formatar(seg: Long) = if (seg < 120) "$seg s" else "${seg / 60} min"
}

// ===================================================================================================================
// Rede atual e integridade do aparelho
// ===================================================================================================================

sealed class RedeAtual {
    class Wifi(val ssid: String?, val bssid: String?) : RedeAtual()
    object Movel : RedeAtual()
    object Cabo : RedeAtual()
    object Nenhuma : RedeAtual()
    object Outra : RedeAtual()
}

object RedeInfo {
    @Suppress("DEPRECATION")
    fun atual(ctx: Context): RedeAtual {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return RedeAtual.Outra
        val ativa = cm.activeNetwork ?: return RedeAtual.Nenhuma
        val todas = mutableListOf(cm.getNetworkCapabilities(ativa))
        // Com VPN, a rede ativa é a da VPN: olha também as demais para achar o Wi-Fi por baixo.
        if (todas[0]?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) {
            runCatching { cm.allNetworks.forEach { todas += cm.getNetworkCapabilities(it) } }
        }
        val caps = todas.filterNotNull()
        return when {
            caps.any { it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) } -> lerWifi(ctx)
            caps.any { it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) } -> RedeAtual.Cabo
            caps.any { it.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) } -> RedeAtual.Movel
            else -> RedeAtual.Outra
        }
    }

    /** O nome e o endereço do roteador só vêm com a permissão de localização (e a localização ligada); sem isso, null. */
    @Suppress("DEPRECATION")
    private fun lerWifi(ctx: Context): RedeAtual {
        val permitido = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val info = runCatching { (ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).connectionInfo }.getOrNull()
        val ssid = if (permitido) info?.ssid?.removeSurrounding("\"")?.takeIf { it.isNotBlank() && it != "<unknown ssid>" && it != "0x" } else null
        val bssid = if (permitido) info?.bssid?.lowercase()?.takeIf { it != "02:00:00:00:00:00" && it.contains(':') } else null
        return RedeAtual.Wifi(ssid, bssid)
    }

    fun texto(r: RedeAtual) = when (r) {
        is RedeAtual.Wifi -> "Wi-Fi " + (r.ssid?.let { "\"$it\"" } ?: "(nome ilegível: falta a permissão de localização ou ela está desligada)") + (r.bssid?.let { " · $it" } ?: "")
        RedeAtual.Movel -> "dados móveis"
        RedeAtual.Cabo -> "cabo (Ethernet)"
        RedeAtual.Nenhuma -> "sem rede"
        RedeAtual.Outra -> "outra rede"
    }
}

/** Sinais de aparelho adulterado ou fora do padrão. */
object Integridade {
    private val CAMINHOS_SU = listOf(
        "/system/bin/su", "/system/xbin/su", "/sbin/su", "/system/su", "/system/bin/.ext/.su", "/data/local/xbin/su",
        "/data/local/bin/su", "/data/local/su", "/su/bin/su", "/system/app/Superuser.apk", "/system/app/SuperSU.apk",
    )

    fun achados(ctx: Context, cfg: AdulteradoConfig): List<String> {
        val out = ArrayList<String>()
        for (t in cfg.verificar) {
            val achou = runCatching {
                when (t) {
                    "root" -> root()
                    "emulador" -> emulador()
                    "depuracaoUsb" -> Settings.Global.getInt(ctx.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1
                    "opcoesDesenvolvedor" -> Settings.Global.getInt(ctx.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
                    "proxy" -> proxy(ctx)
                    "vpn" -> vpn(ctx)
                    "assinatura" -> cfg.assinaturaSha256 != null && assinaturaSha256(ctx).let { it != null && cfg.assinaturaSha256 !in it }
                    else -> false
                }
            }.getOrDefault(false)
            if (achou) out += t
        }
        return out
    }

    private fun root() = Build.TAGS?.contains("test-keys") == true || CAMINHOS_SU.any { File(it).exists() }

    private fun emulador() = Build.FINGERPRINT.startsWith("generic") || Build.FINGERPRINT.contains("emulator", true) ||
        Build.HARDWARE.contains("goldfish", true) || Build.HARDWARE.contains("ranchu", true) ||
        Build.MODEL.contains("Emulator", true) || Build.MODEL.contains("Android SDK built for", true) ||
        Build.PRODUCT.contains("sdk_gphone", true) || Build.PRODUCT == "sdk" || Build.MANUFACTURER.contains("Genymotion", true)

    @Suppress("DEPRECATION")
    private fun proxy(ctx: Context): Boolean {
        if (!System.getProperty("http.proxyHost").isNullOrBlank()) return true
        return ctx.getSystemService(ConnectivityManager::class.java)?.defaultProxy?.host?.isNotBlank() == true
    }

    @Suppress("DEPRECATION")
    private fun vpn(ctx: Context): Boolean {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return false
        return cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
    }

    /** SHA-256 (hex) dos certificados que assinam este app. */
    @Suppress("DEPRECATION")
    fun assinaturaSha256(ctx: Context): List<String>? = runCatching {
        val pm = ctx.packageManager
        val assinaturas = if (Build.VERSION.SDK_INT >= 28) {
            pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.apkContentsSigners
        } else {
            pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNATURES).signatures
        }
        assinaturas?.map { s -> MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) } }
    }.getOrNull()
}

// ===================================================================================================================
// Localização para a cerca
// ===================================================================================================================

class CercaLocal(private val ctx: Context) {
    @Volatile private var ultima: Location? = null
    private var ativa = false
    private val lm = ctx.getSystemService(LocationManager::class.java)

    private val ouvinte = object : LocationListener {
        override fun onLocationChanged(location: Location) { ultima = location }
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    }

    fun temPermissao() =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun iniciar() {
        if (ativa || lm == null || !temPermissao()) return
        ativa = true
        for (p in listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)) {
            runCatching { if (lm.isProviderEnabled(p)) lm.requestLocationUpdates(p, 60_000L, 0f, ouvinte, Looper.getMainLooper()) }
        }
    }

    fun parar() {
        if (!ativa) return
        ativa = false
        runCatching { lm?.removeUpdates(ouvinte) }
    }

    /** A melhor posição conhecida e há quanto tempo (min); null sem permissão ou sem nenhuma posição. */
    @SuppressLint("MissingPermission")
    fun atual(): Pair<Location, Long>? {
        if (lm == null || !temPermissao()) return null
        val candidatas = ArrayList<Location>()
        ultima?.let { candidatas += it }
        for (p in listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.PASSIVE_PROVIDER)) {
            runCatching { lm.getLastKnownLocation(p)?.let { candidatas += it } }
        }
        val l = candidatas.maxByOrNull { it.elapsedRealtimeNanos } ?: return null
        return l to (SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 60_000_000_000L
    }
}

// ===================================================================================================================
// Guarda: confere tudo de tempos em tempos e bloqueia ou avisa
// ===================================================================================================================

class Guarda(private val ctx: Context, private val prefs: Prefs, private val repo: ConfigRepo) {
    private val cerca = CercaLocal(ctx)

    /** Texto da rede atual para as Configurações. */
    var redeTexto by mutableStateOf("")
        private set
    /** Texto do que a cerca vê, para as Configurações. */
    var cercaTexto by mutableStateOf("")
        private set

    /** Rede em que o aparelho está agora (null = ainda não conferiu). */
    var redeAtual: RedeAtual? = null
        private set
    /** Sinais de aparelho adulterado encontrados agora. */
    var achados by mutableStateOf<List<String>>(emptyList())
        private set

    private val desde = HashMap<String, Long>()
    private val alertado = HashMap<String, String>()
    private var integridadeEm = 0L
    private var integridade: List<String> = emptyList()

    fun parar() = cerca.parar()

    /** Chamar de tempos em tempos (a cada 15 s, pelo launcher). */
    fun verificar() {
        val s = repo.seguranca
        val bloqueios = ArrayList<String>()
        fun regra(nome: String, evento: String, violando: Boolean, detalhe: String, acao: String, tolerar: Int, mensagem: String, chave: String = detalhe) {
            val agora = SystemClock.elapsedRealtime()
            if (violando) {
                val ini = desde.getOrPut(nome) { agora }
                if (agora - ini >= tolerar * 1000L) {
                    if (alertado[nome] != chave) { alertado[nome] = chave; AppLog.alerta(evento, detalhe) }
                    if (acao == "bloquear") bloqueios += mensagem
                }
            } else {
                desde.remove(nome)
                if (alertado.remove(nome) != null) AppLog.historico("segurança · $evento → normalizado")
            }
        }

        // Rede
        val rede = RedeInfo.atual(ctx)
        redeAtual = rede
        redeTexto = RedeInfo.texto(rede)
        s?.redes?.let { r ->
            val av = r.avaliar(rede)
            val ilegivelBloqueia = (r.semLeitura ?: if (prefs.redeIlegivelBloqueia) "bloquear" else "permitir") == "bloquear"
            val viola = av == Avaliacao.VIOLA || (av == Avaliacao.ILEGIVEL && ilegivelBloqueia)
            redeTexto += when (av) { Avaliacao.OK -> " · permitida"; Avaliacao.VIOLA -> " · NÃO permitida"; Avaliacao.ILEGIVEL -> if (ilegivelBloqueia) " · não deu para conferir (bloqueada)" else " · não deu para conferir (liberada)" }
            regra(
                "rede", "rede_nao_permitida", viola, RedeInfo.texto(rede), r.acao, r.tolerarSegundos,
                "Esta rede não é permitida para usar os sistemas do HubWeb. Conecte-se a uma rede autorizada.",
            )
        }
        if (s?.redes == null) { desde.remove("rede"); alertado.remove("rede") }

        // Cerca geográfica
        val c = s?.cerca
        if (c != null) {
            cerca.iniciar()
            val pos = cerca.atual()
            val semLoc = (c.semLocalizacao ?: if (prefs.semLocalizacaoBloqueia) "bloquear" else "permitir") == "bloquear"
            val valida = pos != null && pos.second <= c.idadeMaximaMinutos
            val fora = valida && !c.dentro(pos!!.first.latitude, pos.first.longitude, pos.first.accuracy)
            cercaTexto = when {
                !cerca.temPermissao() -> "Cerca: sem permissão de localização"
                !valida -> "Cerca: sem posição recente"
                fora -> "Cerca: FORA da área permitida"
                else -> "Cerca: dentro da área permitida"
            }
            regra(
                "cerca", "fora_da_area", fora || (!valida && semLoc),
                if (fora) "fora da área permitida" else "sem como conferir a localização", c.acao, c.tolerarSegundos,
                "Este aparelho está fora da área permitida para usar os sistemas do HubWeb.",
            )
        } else {
            cerca.parar(); cercaTexto = ""
            desde.remove("cerca"); alertado.remove("cerca")
        }

        // Aparelho adulterado (conferido a cada minuto)
        val a = s?.adulterado
        if (a != null) {
            val agora = SystemClock.elapsedRealtime()
            if (integridadeEm == 0L || agora - integridadeEm > 60_000L) { integridade = Integridade.achados(ctx, a); integridadeEm = agora }
            achados = integridade
            regra(
                "adulterado", "aparelho_adulterado", integridade.isNotEmpty(), integridade.joinToString(", "), a.acao, 0,
                "Este aparelho não está de acordo com as regras de segurança (${integridade.joinToString(", ")}). Procure o administrador.",
            )
        } else {
            achados = emptyList(); integridadeEm = 0L
            desde.remove("adulterado"); alertado.remove("adulterado")
        }

        // Relógio do aparelho x servidor (só alerta)
        val limite = s?.alertarDesvioMinutos ?: 5
        val desvio = Relogio.desvioMs
        regra(
            "relogio", "relogio_desajustado", limite > 0 && Relogio.sincronizado && abs(desvio) > limite * 60_000L,
            Relogio.resumo(), "avisar", 0, "", chave = if (desvio > 0) "atras" else "adiante",
        )

        repo.definirBloqueioSeguranca(bloqueios.firstOrNull())
    }
}
