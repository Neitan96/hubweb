package br.com.hubweb

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

/** Quem pode abrir as Configurações: a senha fixa da lista, o código rotativo (`totp`) ou os dois. */
class AcessoConfiguracoes(
    private val prefs: Prefs,
    /** `codigoSha256` da lista: o código da etiqueta que abre as Configurações sem senha. */
    private val codigoEtiqueta: () -> String? = { null },
    private val botaoCamera: () -> Boolean = { false },
    /** Abre a câmera e devolve o código lido. */
    private val camera: ((String) -> Unit) -> Unit = {},
) {
    /** Leitor do pop-up de senha; null = sem botão (a lista desligou ou não há câmera). */
    val leitor: (((String) -> Unit) -> Unit)? get() = camera.takeIf { botaoCamera() }

    fun ehEtiqueta(lido: String): Boolean = codigoEtiqueta()?.let { Senhas.confere(lido.trim(), it) } == true

    val totp: TotpConfig? get() = TotpConfig.deTexto(prefs.totpJson)
    val pedeCodigo: Boolean get() = totp != null
    val pedeSenha: Boolean get() = prefs.hasPassword
    /** Modo `alternativa` com senha na lista: um campo só, que aceita a senha ou o código. */
    val umOuOutro: Boolean get() = pedeSenha && totp?.junto == false
    /** Há alguma coisa protegendo as Configurações? */
    val pede: Boolean get() = prefs.hasPassword || pedeCodigo
    /** A lista exige senha e ainda não trouxe nenhuma: as Configurações não abrem. */
    val trancado: Boolean get() = prefs.exigirSenha && !pede

    /** null = liberado; senão a mensagem de erro. Senha e código errados contam no mesmo limite de tentativas. */
    fun verificar(senha: String, codigo: String): String? {
        val t = totp
        if (!pede) return null
        var recusa = if (t == null) "Senha incorreta" else if (prefs.hasPassword) "Senha ou código incorreto" else "Código incorreto"
        return prefs.tentarAcesso({ recusa }) {
            val senhaOk = !pedeSenha || Senhas.confere(senha, prefs.passSha256)
            if (t == null) return@tentarAcesso senhaOk
            val alternativa = umOuOutro
            if (alternativa && senhaOk) return@tentarAcesso true // sem gastar código
            val r = t.conferir(codigo, Relogio.agora(), prefs.totpUsados, prefs.totpReservaUsados)
            if (r is TotpConfig.Resposta.Repetido) recusa = "Este código já foi usado: espere o próximo"
            if ((!senhaOk && !alternativa) || r is TotpConfig.Resposta.Repetido || r is TotpConfig.Resposta.Recusado) return@tentarAcesso false
            gastar(r)
            true
        }
    }

    /** Anota o código como usado (não vale de novo, nem aqui nem no painel). */
    fun gastar(r: TotpConfig.Resposta) {
        when (r) {
            is TotpConfig.Resposta.Codigo -> {
                prefs.totpUsados = prefs.totpUsados + r.uso
                AppLog.historico("acesso → código rotativo de ${r.nome}")
            }
            is TotpConfig.Resposta.Reserva -> {
                prefs.totpReservaUsados = prefs.totpReservaUsados + r.hash
                AppLog.alerta("codigo_reserva_usado", "um código de reserva abriu o acesso; restam ${(totp?.reserva?.count { it !in prefs.totpReservaUsados }) ?: 0}")
            }
            else -> {}
        }
    }
}

/** Os campos do pop-up depois de ler um código. [enviar] = já há tudo o que se pede: confere sem esperar o OK. */
data class CamposAcesso(val senha: String, val codigo: String, val enviar: Boolean) {
    companion object {
        /** A leitura preenche a senha; se só falta o código do autenticador (ou de reserva), preenche o código. */
        fun ler(lido: String, senha: String, codigo: String, comSenha: Boolean, comCodigo: Boolean): CamposAcesso {
            val noCodigo = comCodigo && (!comSenha || senha.isNotEmpty())
            val s = if (noCodigo) senha else lido.trim()
            val c = if (noCodigo) lido.trim().take(64) else codigo
            return CamposAcesso(s, c, (!comSenha || s.isNotEmpty()) && (!comCodigo || c.isNotEmpty()))
        }
    }
}

/**
 * Pede o que [acesso] exigir. Com código rotativo, mostra a hora usada na conta, para conferir com a do celular.
 * [etiqueta] = o código da etiqueta (`codigoSha256`), lido pela câmera, também libera.
 */
@Composable
fun AcessoDialog(acesso: AcessoConfiguracoes, titulo: String = "Configurações", etiqueta: Boolean = false, onOk: () -> Unit, onDismiss: () -> Unit) {
    var senha by remember { mutableStateOf("") }
    var codigo by remember { mutableStateOf("") }
    var erro by remember { mutableStateOf<String?>(null) }
    val comSenha = remember { acesso.pedeSenha }
    val umOuOutro = remember { acesso.umOuOutro }
    val comCodigo = remember { acesso.pedeCodigo && !umOuOutro }
    val conferir = {
        val r = acesso.verificar(senha, if (umOuOutro) senha else codigo)
        if (r == null) onOk() else { erro = r; senha = ""; codigo = "" }
    }
    val aoLer = { lido: String ->
        if (etiqueta && acesso.ehEtiqueta(lido)) {
            AppLog.historico("configurações → abertas pelo código lido com a câmera")
            onOk()
        } else {
            val n = CamposAcesso.ler(lido, senha, codigo, comSenha, comCodigo)
            senha = n.senha; codigo = n.codigo; erro = null
            if (n.enviar) conferir()
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        // Tocar fora não fecha: quem abriu pelo segredo (vários toques no título) costuma continuar tocando.
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text(titulo) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (comSenha) OutlinedTextField(
                    senha, { senha = it; erro = null }, label = { Text(if (umOuOutro) "Senha ou código do autenticador" else "Senha") }, isError = erro != null, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                if (comCodigo) {
                    OutlinedTextField(
                        codigo, { codigo = it.take(64); erro = null }, label = { Text("Código do autenticador") }, isError = erro != null, singleLine = true,
                        // Sem código de reserva basta o teclado de números.
                        keyboardOptions = KeyboardOptions(keyboardType = if (acesso.totp?.reserva.isNullOrEmpty()) KeyboardType.NumberPassword else KeyboardType.Password),
                    )
                }
                if (comCodigo || umOuOutro) HoraDoCodigo()
                acesso.leitor?.let { ler ->
                    OutlinedButton(onClick = { ler(aoLer) }, modifier = Modifier.fillMaxWidth()) {
                        Icon(painterResource(R.drawable.ic_qr_scan), null, Modifier.size(18.dp))
                        Spacer(Modifier.size(8.dp))
                        Text("Ler com a câmera")
                    }
                }
                erro?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(onClick = { conferir() }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
private fun HoraDoCodigo() {
    var agora by remember { mutableLongStateOf(Relogio.agora()) }
    LaunchedEffect(Unit) {
        while (true) { agora = Relogio.agora(); delay(1000) }
    }
    Text(
        "Hora usada no código: ${SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()).format(Date(agora))}. Se for recusado, compare com a do celular.",
        style = MaterialTheme.typography.bodySmall,
    )
}
