package br.com.hubweb

import org.json.JSONObject

/** Um item de `monitoramento.webhooks`: um endereço que o aparelho avisa quando algo acontece. */
data class WebhookConfig(val url: String, val token: String?, val quando: Set<String>) {
    fun quer(evento: String, categoria: String?) = "*" in quando || evento.lowercase() in quando || (categoria != null && categoria.lowercase() in quando)

    companion object {
        fun parse(v: org.json.JSONArray?): List<WebhookConfig> = v.objetos().mapNotNull { o ->
            val url = o.optString("url").trim().takeIf { it.startsWith("https://", true) } ?: return@mapNotNull null
            val quando = o.optJSONArray("quando")?.let { a -> (0 until a.length()).map { a.optString(it).trim().lowercase() }.filter { it.isNotEmpty() }.toSet() }.orEmpty()
            if (quando.isEmpty()) null else WebhookConfig(url, if (o.isNull("token")) null else o.optString("token").trim().ifEmpty { null }, quando)
        }.take(10)
    }
}

/** Manda o aviso a cada webhook que o quer. A mesma falha não se repete em menos de 10 minutos; sem rede, entra na fila dos eventos. */
object Webhooks {
    var config: () -> List<WebhookConfig> = { emptyList() }
    var enviar: ((WebhookConfig, JSONObject) -> Unit)? = null
    private val ultimos = HashMap<String, Long>()
    private const val REPETE_MS = 10 * 60_000L

    @Synchronized
    fun avisar(evento: String, categoria: String?, dados: JSONObject, agora: Long = System.currentTimeMillis()) {
        val alvos = config().filter { it.quer(evento, categoria) }
        if (alvos.isEmpty()) return
        if (evento == "erro") {
            val chave = "$categoria|${dados.optString("sistema")}"
            if (agora - (ultimos[chave] ?: 0L) in 0 until REPETE_MS) return
            if (ultimos.size > 200) ultimos.clear()
            ultimos[chave] = agora
        }
        val corpo = JSONObject().put("evento", evento).put("categoria", categoria ?: JSONObject.NULL).put("dados", dados)
        alvos.forEach { enviar?.invoke(it, corpo) }
    }
}
