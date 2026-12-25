package br.com.hubweb

import org.json.JSONArray
import org.json.JSONObject

/**
 * `permitirCopiarColar` como objeto: libera só uma parte. [campos] são seletores CSS; vazio = a página toda. Fora do que ela
 * libera, vale o bloqueio de `false`.
 */
data class RegraCopia(val copiar: Boolean, val colar: Boolean, val campos: List<String> = emptyList()) {
    /** O que o hubweb_copiar.js recebe. */
    fun paraScript(): JSONObject = JSONObject().put("copiar", copiar).put("colar", colar).put("campos", JSONArray(campos))

    /** Livre em qualquer lugar da página: dá para decidir sem saber o campo (menu do teclado do Android). */
    fun copiaLivre() = copiar && campos.isEmpty()
    fun colaLivre() = colar && campos.isEmpty()

    companion object {
        /** O valor da chave: tudo liberado? E, se não, a parte liberada (null = nada). */
        fun parse(v: Any?): Pair<Boolean, RegraCopia?> {
            val o = v as? JSONObject ?: return ((v as? Boolean) ?: (v as? String)?.trim().equals("true", true)) to null
            val campos = o.optJSONArray("campos")?.let { a -> (0 until a.length()).map { a.optString(it).trim().take(300) }.filter { it.isNotEmpty() }.distinct().take(50) }.orEmpty()
            // Só `campos`: libera os dois neles.
            val ambos = o.isNull("copiar") && o.isNull("colar") && campos.isNotEmpty()
            val copiar = ambos || (!o.isNull("copiar") && o.optBoolean("copiar", false))
            val colar = ambos || (!o.isNull("colar") && o.optBoolean("colar", false))
            return when {
                copiar && colar && campos.isEmpty() -> true to null
                copiar || colar -> false to RegraCopia(copiar, colar, campos)
                else -> false to null
            }
        }
    }
}
