package br.com.hubweb

import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import org.json.JSONArray
import org.json.JSONObject

/** Código rotativo (RFC 6238, HMAC-SHA1, 6 dígitos), o que os aplicativos autenticadores geram. */
object Totp {
    private const val ALFABETO = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    /** A chave em Base32 (espaços, hífens e minúsculas valem) em bytes; null se não for Base32 ou for curta demais (menos de 80 bits). */
    fun chave(base32: String): ByteArray? {
        val t = base32.uppercase().filter { it != ' ' && it != '-' }.trimEnd('=')
        if (t.length < 16 || t.any { it !in ALFABETO }) return null
        val saida = ByteArrayOutputStream()
        var bits = 0
        var valor = 0
        for (c in t) {
            valor = (valor shl 5) or ALFABETO.indexOf(c)
            bits += 5
            if (bits >= 8) {
                bits -= 8
                saida.write((valor shr bits) and 0xff)
                valor = valor and ((1 shl bits) - 1)
            }
        }
        return saida.toByteArray()
    }

    /** Chave nova de 160 bits, em Base32. */
    fun gerarChave(aleatorio: java.util.Random = java.security.SecureRandom()): String =
        (1..32).map { ALFABETO[aleatorio.nextInt(32)] }.joinToString("")

    fun codigo(chave: ByteArray, passo: Long): String {
        val mac = Mac.getInstance("HmacSHA1").apply { init(SecretKeySpec(chave, "HmacSHA1")) }
        val h = mac.doFinal(ByteArray(8) { (passo shr (56 - 8 * it)).toByte() })
        val o = h.last().toInt() and 0x0f
        val n = ((h[o].toInt() and 0x7f) shl 24) or ((h[o + 1].toInt() and 0xff) shl 16) or
            ((h[o + 2].toInt() and 0xff) shl 8) or (h[o + 3].toInt() and 0xff)
        return (n % 1_000_000).toString().padStart(6, '0')
    }

    fun endereco(emissor: String, nome: String, segredo: String, periodo: Int): String {
        fun e(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
        return "otpauth://totp/${e(emissor)}:${e(nome)}?secret=${segredo.uppercase().filter { it in ALFABETO }}" +
            "&issuer=${e(emissor)}&algorithm=SHA1&digits=6&period=$periodo"
    }
}

/** Uma chave de `totp.chaves`: um administrador (ou grupo), que pode ser revogado sem mexer nos outros. */
class ChaveTotp(val nome: String, val segredo: String)

/** Bloco `seguranca.telaConfiguracoes.totp`: a senha rotativa das Configurações (e, com [painel], a do painel de gerência). */
class TotpConfig(
    /** true = pede o código junto com a senha fixa; false = vale a senha ou o código. */
    val junto: Boolean,
    val periodo: Int,
    /** Quantos códigos anteriores ao atual ainda valem. O próximo sempre vale (relógio um pouco adiantado). */
    val tolerancia: Int,
    val chaves: List<ChaveTotp>,
    /** Hash dos códigos de uso único, para quando o celular se perde ou o relógio está errado. */
    val reserva: List<String>,
    val painel: Boolean,
    val emissor: String,
    /** O bloco como veio: fica guardado no aparelho, para uma lista incompleta não destravar as Configurações. */
    val json: String,
) {
    sealed class Resposta {
        class Codigo(val nome: String, val uso: String) : Resposta()
        class Reserva(val hash: String) : Resposta()
        object Repetido : Resposta()
        object Recusado : Resposta()
    }

    /** Confere o [digitado]. [usados] são os códigos que já abriram ([Resposta.Codigo.uso]) e [gastos] os de reserva já usados. */
    fun conferir(digitado: String, agora: Long, usados: Collection<String>, gastos: Collection<String>): Resposta {
        val limpo = digitado.trim()
        val cod = limpo.filter { it != ' ' }
        var repetido = false
        if (cod.length == 6 && cod.all(Char::isDigit)) {
            val passo = agora / 1000 / periodo
            for (c in chaves) {
                val chave = Totp.chave(c.segredo) ?: continue
                for (p in passo + 1 downTo passo - tolerancia) {
                    if (!java.security.MessageDigest.isEqual(Totp.codigo(chave, p).toByteArray(), cod.toByteArray())) continue
                    val uso = "${sha256Hex(c.segredo).take(12)}#$p"
                    if (uso in usados) repetido = true else return Resposta.Codigo(c.nome, uso)
                }
            }
        }
        if (limpo.length >= 6) reserva.firstOrNull { it !in gastos && Senhas.confere(limpo, it) }?.let { return Resposta.Reserva(it) }
        return if (repetido) Resposta.Repetido else Resposta.Recusado
    }

    companion object {
        fun parse(o: JSONObject?): TotpConfig? {
            if (o == null || !o.optBoolean("ativo", true)) return null
            fun str(k: String) = if (o.isNull(k)) null else o.optString(k).trim().takeIf { it.isNotEmpty() }
            val chaves = o.optJSONArray("chaves").objetos().mapIndexedNotNull { i, c ->
                val s = c.optString("segredo").trim()
                if (Totp.chave(s) == null) null else ChaveTotp(c.optString("nome").trim().take(60).ifEmpty { "Administrador ${i + 1}" }, s)
            }
            if (chaves.isEmpty()) return null
            val reserva = o.optJSONArray("codigosReservaSha256")
                ?.let { a -> (0 until a.length()).mapNotNull { Senhas.normalizar(a.optString(it)) } }.orEmpty().take(20)
            return TotpConfig(
                junto = str("modo")?.lowercase() == "junto",
                periodo = o.optInt("periodoSegundos", 30).coerceIn(15, 3600),
                tolerancia = o.optInt("tolerancia", 1).coerceIn(0, 10),
                chaves = chaves, reserva = reserva,
                painel = !o.isNull("painel") && o.optBoolean("painel", false),
                emissor = str("emissor")?.take(40) ?: "HubWeb",
                json = o.toString(),
            )
        }

        fun deTexto(json: String): TotpConfig? = json.takeIf { it.isNotEmpty() }?.let { runCatching { parse(JSONObject(it)) }.getOrNull() }
    }
}

/** Os objetos de uma lista JSON (o que não for objeto fica de fora). */
fun JSONArray?.objetos(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
