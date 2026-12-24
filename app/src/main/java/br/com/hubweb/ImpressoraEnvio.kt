package br.com.hubweb

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.core.content.ContextCompat
import java.io.IOException
import java.net.InetSocketAddress
import java.util.UUID
import kotlin.concurrent.thread

/** Leva os bytes à impressora: TCP (porta 9100, em geral) ou Bluetooth clássico (porta serial). Não chamar na thread principal. */
object ImpressoraEnvio {
    private val SERIAL = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

    /** O Android 12 em diante pede esta permissão para falar com um aparelho pareado. */
    fun faltaPermissao(ctx: Context) = Build.VERSION.SDK_INT >= 31 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED

    /** Só a conexão é tentada de novo: depois que os dados começam a sair, repetir imprimiria duas vezes. */
    fun enviar(ctx: Context, p: ImpressoraConfig, dados: ByteArray) {
        var erro: Exception? = null
        for (n in 0 until p.tentativas) {
            if (n > 0) Thread.sleep(1_500)
            val ligacao = try { if (p.bluetooth) bluetooth(ctx, p, n) else rede(ctx, p, n) } catch (e: SemConserto) { throw e } catch (e: Exception) { erro = e; continue }
            // O Bluetooth não tem prazo de escrita: a impressora sem papel ou desligada no meio seguraria a fila para sempre.
            val prazo = thread(name = "hubweb-impressao-prazo", isDaemon = true) {
                try { Thread.sleep(PRAZO_MS + dados.size / 5L); runCatching { ligacao.fechar() } } catch (_: InterruptedException) {}
            }
            try { ligacao.mandar(dados) } catch (e: IOException) { throw IOException("a impressora ${p.nome} parou de responder no meio (pode ter saído incompleto)", e) } finally { prazo.interrupt(); runCatching { ligacao.fechar() } }
            return
        }
        AppLog.historico("impressão → ${p.nome}: ${erro?.javaClass?.simpleName} ${erro?.message.orEmpty().take(120)}")
        throw IOException("a impressora ${p.nome} não respondeu: veja se está ligada e ${if (p.bluetooth) "por perto" else "na rede"}")
    }

    private const val PRAZO_MS = 60_000L

    private class SemConserto(motivo: String) : IOException(motivo)

    private interface Ligacao { fun mandar(b: ByteArray); fun fechar() }

    private fun rede(ctx: Context, p: ImpressoraConfig, vez: Int): Ligacao {
        // Um Wi-Fi sem internet deixa de ser a rede ativa, mas é nele que a impressora está: tenta pelos dois caminhos.
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        val wifi = if (vez % 2 == 1) cm.allNetworks.firstOrNull { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true } else null
        val s = wifi?.socketFactory?.createSocket() ?: java.net.Socket()
        try {
            val ip = if (wifi != null) wifi.getByName(p.endereco) else java.net.InetAddress.getByName(p.endereco)
            s.connect(InetSocketAddress(ip, p.porta), p.esperaSegundos * 1000)
        } catch (e: Exception) { s.close(); throw e }
        return object : Ligacao {
            override fun mandar(b: ByteArray) {
                s.getOutputStream().apply { write(b); flush() }
                s.shutdownOutput()
                // Espera a impressora fechar: encerrar antes faz algumas perderem o fim do trabalho.
                s.soTimeout = 3_000
                runCatching { val lixo = ByteArray(256); while (s.getInputStream().read(lixo) >= 0) Unit }
            }
            override fun fechar() = s.close()
        }
    }

    @SuppressLint("MissingPermission") // faltaPermissao() confere antes
    private fun bluetooth(ctx: Context, p: ImpressoraConfig, vez: Int): Ligacao {
        val ad = ctx.getSystemService(BluetoothManager::class.java)?.adapter ?: throw SemConserto("o aparelho não tem Bluetooth")
        if (faltaPermissao(ctx)) throw SemConserto("falta a permissão de dispositivos por perto (Bluetooth)")
        if (!ad.isEnabled) throw SemConserto("o Bluetooth está desligado")
        val d = ad.bondedDevices.orEmpty().firstOrNull { it.address.equals(p.endereco, true) || it.name.equals(p.endereco, true) }
            ?: throw SemConserto("a impressora ${p.nome} não está pareada: pareie nas configurações do Android")
        // Algumas impressoras simples recusam a conexão autenticada.
        val s = if (vez % 2 == 0) d.createRfcommSocketToServiceRecord(SERIAL) else d.createInsecureRfcommSocketToServiceRecord(SERIAL)
        val prazo = thread(name = "hubweb-impressao-bt", isDaemon = true) { try { Thread.sleep(p.esperaSegundos * 1000L); runCatching { s.close() } } catch (_: InterruptedException) {} }
        try { s.connect() } catch (e: Exception) { runCatching { s.close() }; throw e } finally { prazo.interrupt() }
        return object : Ligacao {
            override fun mandar(b: ByteArray) {
                val o = s.outputStream
                for (i in b.indices step 1_024) o.write(b, i, minOf(1_024, b.size - i))
                o.flush()
                // Fechar logo descarta o que ainda está no ar.
                Thread.sleep((500L + b.size / 20).coerceAtMost(10_000))
            }
            override fun fechar() = s.close()
        }
    }
}
