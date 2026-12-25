package br.com.hubweb

import org.json.JSONObject

/**
 * Quantas vezes cada sistema foi aberto, para `atalhos.ordem: "uso"`: por colaborador identificado ou, sem ele, do aparelho. Só
 * conta enquanto a lista usa essa ordem. O código do colaborador não é guardado, só o hash dele.
 */
class UsoAtalhos(private val prefs: Prefs) {
    private fun ler() = runCatching { JSONObject(prefs.usoAtalhos.ifEmpty { "{}" }) }.getOrDefault(JSONObject())
    private fun quem(codigo: String?) = if (codigo == null) "aparelho" else sha256Hex("atalhos|$codigo").take(16)

    fun abriu(sistema: String, codigo: String?) {
        val o = ler()
        val k = quem(codigo)
        val c = o.optJSONObject(k) ?: JSONObject()
        c.put(sistema, (c.optInt(sistema) + 1).coerceAtMost(1_000_000))
        // O mais recente vai para o fim: ao passar do limite, saem os que não aparecem há mais tempo.
        o.remove(k)
        while (o.length() >= MAXIMO) o.remove(o.keys().next())
        o.put(k, c)
        prefs.usoAtalhos = o.toString()
    }

    fun de(codigo: String?): Map<String, Int> {
        val c = ler().optJSONObject(quem(codigo)) ?: return emptyMap()
        return c.keys().asSequence().associateWith { c.optInt(it) }
    }

    private companion object { const val MAXIMO = 200 }
}
