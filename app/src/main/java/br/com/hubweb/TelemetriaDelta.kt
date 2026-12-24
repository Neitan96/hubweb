package br.com.hubweb

import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import org.json.JSONObject

/**
 * `telemetria.modo: "delta"`: depois de um envio completo, os seguintes levam só o que mudou desde o último que o servidor
 * confirmou, no formato JSON Merge Patch (RFC 7386: `null` apaga a chave). O servidor aplica o pedaço sobre o que guardou do
 * envio `base`. Vai completo de novo no primeiro envio, a cada [TelemetriaConfig.completoMinutos], depois de qualquer
 * falha (não se sabe se o servidor recebeu) e quando ele responde `"pedirCompleta": true`.
 * Usar na thread principal.
 */
class TelemetriaDelta {
    /** O que vai no envio: o `modo`, o número deste envio, o do envio em que ele se apoia (null = completo) e o conteúdo. */
    class Envio(val modo: String, val id: String, val base: String?, val payload: JSONObject, internal val inteiro: JSONObject)

    private var base: JSONObject? = null
    private var baseId = ""
    private var completoEm = 0L
    private var pendente = false

    fun montar(payload: JSONObject, completoMinutos: Int, agora: Long, completo: Boolean = false): Envio {
        val inteiro = semNulos(payload)
        val id = java.util.UUID.randomUUID().toString()
        val b = base
        val apoia = b != null && !completo && !pendente && agora - completoEm in 0 until completoMinutos * 60_000L
        pendente = true
        return if (apoia) Envio(DELTA, id, baseId, diferenca(b!!, inteiro, 0), inteiro) else Envio(COMPLETO, id, null, payload, inteiro)
    }

    /** O fim do envio [e]: só o que o servidor confirmou serve de base para o próximo. */
    fun terminou(e: Envio, ok: Boolean, agora: Long) {
        if (!ok) { esquecer(); return }
        pendente = false
        if (e.modo == COMPLETO) completoEm = agora
        base = e.inteiro
        baseId = e.id
    }

    /** O próximo vai completo. */
    fun esquecer() { base = null; pendente = false }

    companion object {
        const val COMPLETO = "completo"
        const val DELTA = "delta"

        /** Só valem para o período do envio: vão sempre inteiros, mesmo repetidos. */
        private val DO_PERIODO = setOf("uso", "lentidao")

        /** O servidor perdeu a base (reiniciou, por exemplo) e pede um envio completo. */
        fun pediuCompleta(resposta: String) = runCatching { JSONObject(resposta).optBoolean("pedirCompleta", false) }.getOrDefault(false)

        /** O Merge Patch que leva [antes] a [depois]; os dois sem nulos. */
        internal fun diferenca(antes: JSONObject, depois: JSONObject, nivel: Int): JSONObject {
            val r = JSONObject()
            for (k in depois.keys()) {
                val a = antes.opt(k)
                val d = depois.get(k)
                val inteiro = nivel == 0 && k in DO_PERIODO
                if (a is JSONObject && d is JSONObject) {
                    val dentro = diferenca(a, d, nivel + 1)
                    if (inteiro) for (x in d.keys()) dentro.put(x, d.get(x))
                    if (dentro.length() > 0) r.put(k, dentro)
                } else if (inteiro || a?.toString() != d.toString() || a.javaClass != d.javaClass) {
                    r.put(k, d)
                }
            }
            for (k in antes.keys()) if (!depois.has(k)) r.put(k, JSONObject.NULL)
            return r
        }

        /** No Merge Patch, chave com `null` e chave ausente são a mesma coisa. */
        internal fun semNulos(o: JSONObject): JSONObject {
            val c = JSONObject(o.toString())
            fun limpar(x: JSONObject) {
                for (k in x.keys().asSequence().toList()) if (x.isNull(k)) x.remove(k) else (x.get(k) as? JSONObject)?.let(::limpar)
            }
            limpar(c)
            return c
        }

        fun gzip(b: ByteArray): ByteArray = ByteArrayOutputStream(b.size / 3 + 64).also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()
    }
}
