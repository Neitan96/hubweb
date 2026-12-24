package br.com.hubweb

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONObject

/** Configurações > Suporte: a gerência na rede (painel e API). */
@Composable
fun CartaoGerencia(prefs: Prefs, repo: ConfigRepo, servico: GerenciaServico) {
    var versao by remember { mutableStateOf(0) }
    val cfg = remember(versao, repo.gerencia, repo.gerenciaNaLista) { servico.config() }
    var qr by remember { mutableStateOf(false) }
    Cartao("Gerência") {
        val endereco = servico.endereco()
        Estado(
            if (servico.erro != null) Nivel.ATENCAO else if (servico.ligada) Nivel.OK else Nivel.NEUTRO, "Painel e API",
            servico.erro ?: when {
                cfg == null || !cfg.local -> "Desligada"
                servico.ligada -> (endereco ?: "Sem rede") + if (cfg.ligarPorMinutos > 0) "\nAté ${SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(prefs.gerenciaAte))}" else ""
                else -> "Desligada: ligue por ${cfg.ligarPorMinutos} min quando precisar"
            },
        )
        if (servico.ligada) {
            if (cfg?.https == true) Nota("O navegador avisa que o certificado não é conhecido. Confira o SHA-256: ${remember { CertificadoLocal.impressao() } ?: "indisponível"}")
            else Nota("Sem HTTPS, a senha e os dados passam abertos na rede: use só em rede confiável.")
            if (endereco != null) Acao("Mostrar QR code") { qr = true }
        }
        if (cfg != null && cfg.local && cfg.ligarPorMinutos > 0) {
            if (servico.ligada) Acao("Desligar agora") { servico.desligarAgora(); versao++ }
            else Acao("Ligar por ${cfg.ligarPorMinutos} min") { servico.ligarAgora(); versao++ }
        }
        if (repo.motivoBloqueio == "painel") {
            Estado(Nivel.ATENCAO, "Sistemas", "Desativados pela gerência: ${repo.desativadoPeloPainel}")
            Acao("Reativar os sistemas") { repo.desativarPeloPainel(null) }
        }
        servico.externa()?.let { e ->
            val temServidor = repo.conversa?.url != null
            Estado(if (e.aprovado) Nivel.OK else Nivel.ATENCAO, "Pelo servidor", (if (temServidor) e.situacao else "Falta conversa.servidor na lista") + "\nPermite até: ${e.perfil.nome}")
        }
        servico.telaApagada()?.let {
            val estado = ServicoGerencia.estado
            Estado(if (estado == Vigilia.ATIVA) Nivel.OK else Nivel.NEUTRO, "Com a tela apagada", when (estado) {
                Vigilia.ATIVA -> "O painel alcança o aparelho"
                Vigilia.HORARIO -> "Fora do horário" + (ServicoGerencia.volta()?.let { v -> "\nVolta em ${v.substring(8, 10)}/${v.substring(5, 7)} às ${v.substring(11)}" } ?: "")
                Vigilia.BATERIA -> "Bateria abaixo de ${it.bateriaMinima}%"
                null -> "Não começou. Reabra o app"
            })
        }
        if (repo.gerenciaNaLista) Nota("Definida pela lista (bloco gerencia).") else GerenciaLocal(prefs, cfg != null) { servico.verificar(); versao++ }
    }
    if (qr && servico.endereco() != null) QrCodeDialog(servico.endereco()!!, servico.endereco()!!) { qr = false }
}

/** Sem o bloco na lista, dá para ligar por aqui com um administrador próprio. */
@Composable
private fun GerenciaLocal(prefs: Prefs, definida: Boolean, aoMudar: () -> Unit) {
    var usuario by rememberSaveable { mutableStateOf("") }
    var senha by remember { mutableStateOf("") }
    var temporaria by rememberSaveable { mutableStateOf(true) }
    var https by rememberSaveable { mutableStateOf(true) }
    var apagada by rememberSaveable { mutableStateOf(false) }
    var gravando by remember { mutableStateOf(false) }
    if (definida) {
        Acao("Apagar o acesso e desligar") { prefs.gerenciaLocal = ""; prefs.gerenciaAte = 0; aoMudar() }
        return
    }
    OutlinedTextField(usuario, { usuario = it.take(60) }, Modifier.fillMaxWidth(), label = { Text("Usuário do painel") }, singleLine = true)
    OutlinedTextField(
        senha, { senha = it.take(100) }, Modifier.fillMaxWidth(), label = { Text("Senha (8 caracteres ou mais)") }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
    )
    Chave("Ligar só por 30 minutos de cada vez", "Desligada, fica sempre no ar enquanto o app estiver aberto.", temporaria, true) { temporaria = it }
    Chave("Usar HTTPS", "Protege a senha e os dados na rede. O navegador avisa que não conhece o certificado do aparelho.", https, true) { https = it }
    Chave("Continuar com a tela apagada", "O painel ainda acha o aparelho com a tela apagada. Mostra uma notificação fixa (até o Android 12) e gasta mais bateria. Abaixo de ${RegrasTelaApagada.BATERIA_PADRAO}%, só no carregador.", apagada, true) { apagada = it }
    Acao(if (gravando) "Ligando…" else "Ligar a gerência", habilitada = !gravando && usuario.isNotBlank() && senha.length >= 8) {
        gravando = true
        val u = usuario.trim()
        val s = senha
        senha = ""
        thread(name = "hubweb-senha") { // o hash demora de propósito
            val bloco = JSONObject().put("usuarios", JSONArray().put(JSONObject().put("usuario", u).put("senhaSha256", Senhas.nova(s)).put("perfil", Perfil.ADMINISTRADOR.nome)))
            if (!https) bloco.put("https", false)
            if (apagada) bloco.put("localizar", JSONObject().put("telaApagada", true))
            if (temporaria) bloco.put("ligarPorMinutos", 30)
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                prefs.gerenciaLocal = bloco.toString()
                prefs.gerenciaAte = System.currentTimeMillis() + 30 * 60_000L
                gravando = false
                aoMudar()
            }
        }
    }
}
