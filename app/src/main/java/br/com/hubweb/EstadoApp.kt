package br.com.hubweb

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject

/** Retrato do app para a telemetria e a gerência. Chamar na thread principal. Nunca inclui tokens nem senhas. */
class EstadoApp(
    private val ctx: Context, private val prefs: Prefs, private val repo: ConfigRepo, private val tips: TipsRepo, private val pool: WebPool,
    private val acesso: AcessoConfiguracoes, private val guarda: Guarda, private val updater: AppUpdater, private val uso: RegistroUso,
    private val notif: Notificacoes, private val auth: Autenticacao, private val comandos: Comandos, private val rotinasEstado: RotinasEstado,
    private val tela: () -> String, private val sistemaAberto: () -> String?, private val ultimoToque: () -> Long, private val capturaBloqueada: () -> Boolean,
) {
    fun json(): JSONObject {
        val nulo = JSONObject.NULL
        fun iso(ms: Long) = if (ms > 0) DeviceStats.iso(ms) else nulo
        return JSONObject().apply {
            put("app", JSONObject().apply {
                put("tela", tela())
                put("sistemaAberto", sistemaAberto() ?: nulo)
                put("naMemoria", pool.resumo())
                // Há quanto tempo o app está rodando (processo) e há quanto não recebe toque nem tecla.
                put("abertoHaSegundos", (SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()) / 1000)
                put("ultimoToqueHaSegundos", (SystemClock.elapsedRealtime() - ultimoToque()) / 1000)
            })
            put("lista", JSONObject().apply {
                put("aplicadaEm", iso(repo.lastUpdate))
                put("erro", repo.error ?: nulo)
                put("versao", repo.versaoLista ?: nulo)
                put("desativado", repo.motivoBloqueio ?: nulo)
                put("sistemas", repo.items.size)
                put("assinada", prefs.chaveLista.isNotEmpty())
            })
            // Políticas de segurança em vigor: o que bloqueia agora, a rede, o desvio do relógio e os sinais de adulteração.
            put("politicas", JSONObject().apply {
                put("bloqueio", repo.motivoBloqueio ?: nulo)
                put("rede", guarda.redeTexto.ifEmpty { null } ?: nulo)
                put("cerca", guarda.cercaTexto.ifEmpty { null } ?: nulo)
                put("adulterado", JSONArray(guarda.achados))
                put("desvioRelogioSegundos", Relogio.desvioMs / 1000)
                put("versaoMinimaAtendida", !repo.versaoAbaixoDoMinimo)
                put("mensagem", repo.mensagemBloqueio.ifEmpty { null } ?: nulo)
                put("capturaBloqueada", capturaBloqueada())
                put("redeAtual", redeAtualJson())
                put("redesPermitidas", repo.seguranca?.redes?.permitidas?.size ?: nulo)
            })
            // Hora do servidor: quando foi a última sincronização e a diferença para o relógio do aparelho.
            put("relogio", JSONObject().apply {
                put("sincronizadoNestaExecucao", Relogio.sincronizado)
                put("ultimaSincronizacaoEm", iso(Relogio.sincronizadoEm))
                put("desvioSegundos", Relogio.desvioMs / 1000)
            })
            // Proteção das Configurações: senhas erradas seguidas e bloqueio em vigor.
            put("configuracoes", JSONObject().apply {
                val ate = prefs.senhaBloqueadaAte
                put("senhaDefinida", acesso.pede)
                put("tentativasErradas", prefs.senhaErros)
                put("tentativasMaximas", prefs.senhaMaxTentativas)
                put("bloqueada", ate > Relogio.agora())
                put("bloqueadaAte", if (ate > Relogio.agora()) iso(ate) else nulo)
            })
            // Regras de atualização em vigor (o que a lista mandou) e a situação deste aparelho.
            put("atualizacao", JSONObject().apply {
                val at = repo.atualizacao
                fun regra(r: RegraAtualizacao) = JSONObject()
                    .put("ativo", r.ativo).put("somenteConfiguracoes", r.somenteConfiguracoes)
                    .put("intervaloMinimoSegundos", r.intervaloSegundos)
                put("lista", regra(at.lista).put("botaoNoHub", at.lista.botaoNoHub ?: !at.lista.somenteConfiguracoes)
                    .put("segundoPlanoHoras", at.lista.segundoPlanoEfetivo).put("repetirMinutos", at.lista.repetirEfetivo))
                put("dicas", regra(at.dicas))
                put("app", regra(at.app)
                    .put("versaoMinima", at.app.versaoMinima ?: nulo).put("versaoMaxima", at.app.versaoMaxima ?: nulo)
                    .put("rolloutPercentual", at.app.rollout?.percentual ?: nulo)
                    .put("noRollout", updater.liberado).put("urgente", updater.urgente)
                    .put("gecko", at.app.gecko ?: nulo).put("geckoInstalado", updater.geckoInstalado))
                put("gecko", GeckoPacote.estadoJson(ctx))
            })
            // Busca da lista com o app fechado (WorkManager): a última vez e o resultado.
            put("segundoPlano", JSONObject().apply {
                put("horas", repo.atualizacao.lista.segundoPlanoEfetivo)
                put("ultimaEm", iso(prefs.segundoPlanoEm))
                put("resultado", prefs.segundoPlanoResultado.ifEmpty { null } ?: nulo)
            })
            put("registroUso", uso.estadoJson())
            put("notificacoes", notif.estadoJson())
            put("autenticacao", auth.estadoJson())
            put("comandos", JSONObject().apply {
                val feitos = prefs.comandosFeitos.lines().filter { it.isNotBlank() }
                put("pendentes", repo.comandos.count { it.id !in feitos && comandos.meu(it) })
                put("ultimo", runCatching { JSONObject(prefs.comandoUltimo) }.getOrNull() ?: nulo)
                put("rotinas", JSONObject().apply {
                    val minhas = comandos.rotinas().filter { comandos.meu(it.comando) }
                    put("total", minhas.size)
                    put("ativas", minhas.count { it.ativo })
                    put("ultima", runCatching { JSONObject(prefs.rotinaUltima) }.getOrNull() ?: nulo)
                    val agora = Relogio.agora()
                    val prox = minhas.mapNotNull { r ->
                        val e = rotinasEstado.estado(r.id, agora)
                        Agenda.proxima(r, agora, e.ultima, e.vista)?.let { r.id to it }
                    }.minByOrNull { it.second }
                    put("proxima", prox?.let { JSONObject().put("id", it.first).put("em", DeviceStats.iso(it.second)) } ?: nulo)
                })
            })
            put("permissoes", permissoesJson())
            put("dicas", JSONObject().apply {
                put("aplicadaEm", iso(tips.lastUpdate))
                put("erro", tips.error ?: nulo)
            })
        }
    }

    /** Rede atual para a telemetria: tipo e, no Wi-Fi, nome e BSSID (só aparecem com a permissão de localização). */
    private fun redeAtualJson(): Any {
        val nulo = JSONObject.NULL
        return when (val r = guarda.redeAtual) {
            null -> nulo
            is RedeAtual.Wifi -> JSONObject().put("tipo", "wifi").put("ssid", r.ssid ?: nulo).put("bssid", r.bssid ?: nulo)
            RedeAtual.Movel -> JSONObject().put("tipo", "movel")
            RedeAtual.Cabo -> JSONObject().put("tipo", "ethernet")
            RedeAtual.Nenhuma -> JSONObject().put("tipo", "nenhuma")
            RedeAtual.Outra -> JSONObject().put("tipo", "outra")
        }
    }

    /** Permissões e ajustes do Android que mudam o que o app consegue fazer (localização, câmera, bateria...). */
    private fun permissoesJson(): JSONObject {
        fun tem(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
        return JSONObject().apply {
            put("localizacao", tem(Manifest.permission.ACCESS_FINE_LOCATION))
            put("localizacaoLigada", runCatching { androidx.core.location.LocationManagerCompat.isLocationEnabled(ctx.getSystemService(android.location.LocationManager::class.java)) }.getOrNull() ?: JSONObject.NULL)
            put("camera", tem(Manifest.permission.CAMERA))
            put("armazenamento", if (android.os.Build.VERSION.SDK_INT < 29) tem(Manifest.permission.WRITE_EXTERNAL_STORAGE) else JSONObject.NULL)
            put("ignoraOtimizacaoBateria", runCatching { ctx.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName) }.getOrNull() ?: JSONObject.NULL)
        }
    }
}
