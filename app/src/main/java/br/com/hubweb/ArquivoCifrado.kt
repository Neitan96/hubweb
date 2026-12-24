package br.com.hubweb

import java.io.File
import java.io.IOException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Textos com segredos (o JSON da lista e as versões anteriores) cifrados em arquivo. Cada gravação sorteia uma chave
 * AES-256, que vai no começo do arquivo, cifrada pelo [Cofre]: o Keystore é lento e só abre a chave, não o texto todo.
 * Sem Keystore, ou se ele não devolver o que guardou, o texto fica como veio. Arquivo em texto comum continua sendo lido.
 */
object ArquivoCifrado {
    private val MARCA = "HWC1\n".toByteArray()

    @Synchronized
    fun gravar(destino: File, texto: String, selar: (String) -> String? = Cofre::cifrar, abrir: (String) -> String = Cofre::abrir) {
        val claro = texto.toByteArray(Charsets.UTF_8)
        val tmp = File(destino.parentFile, destino.name + ".tmp")
        tmp.writeBytes(cifrar(claro, selar, abrir) ?: claro)
        if (!tmp.renameTo(destino)) {
            destino.delete()
            if (!tmp.renameTo(destino)) throw IOException("não foi possível gravar ${destino.name}")
        }
    }

    /** Lança se o arquivo não existe ou se a chave dele não abre mais. */
    @Synchronized
    fun ler(arquivo: File, abrir: (String) -> String = Cofre::abrir): String {
        val b = arquivo.readBytes()
        if (!cifrado(b)) return String(b, Charsets.UTF_8)
        try {
            val fim = b.indexOfFirst(MARCA.size) { it == '\n'.code.toByte() }
            val chave = hex(abrir(String(b, MARCA.size, fim - MARCA.size, Charsets.ISO_8859_1)))
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(chave, "AES"), GCMParameterSpec(128, b, fim + 1, 12))
            return String(c.doFinal(b, fim + 13, b.size - fim - 13), Charsets.UTF_8)
        } catch (e: Exception) {
            throw IOException("${arquivo.name} não abre mais com a chave deste aparelho", e)
        }
    }

    /** Cifra um arquivo que ainda está em texto comum, sem mudar a data dele. */
    @Synchronized
    fun proteger(arquivo: File, selar: (String) -> String? = Cofre::cifrar, abrir: (String) -> String = Cofre::abrir) {
        if (!arquivo.isFile) return
        val b = arquivo.readBytes()
        if (cifrado(b)) return
        val data = arquivo.lastModified()
        gravar(arquivo, String(b, Charsets.UTF_8), selar, abrir)
        arquivo.setLastModified(data)
    }

    private fun cifrar(claro: ByteArray, selar: (String) -> String?, abrir: (String) -> String): ByteArray? = runCatching {
        val chave = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val texto = chave.joinToString("") { "%02x".format(it) }
        val selada = selar(texto) ?: return null
        if (abrir(selada) != texto) return null // Keystore com defeito: melhor em texto do que perdido
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(chave, "AES")) }
        MARCA + selada.toByteArray(Charsets.ISO_8859_1) + '\n'.code.toByte() + c.iv + c.doFinal(claro)
    }.getOrNull()

    private fun cifrado(b: ByteArray) = b.size > MARCA.size && MARCA.indices.all { b[it] == MARCA[it] }

    private inline fun ByteArray.indexOfFirst(inicio: Int, acha: (Byte) -> Boolean): Int {
        for (i in inicio until size) if (acha(this[i])) return i
        throw IOException("arquivo cortado")
    }

    private fun hex(s: String): ByteArray {
        require(s.length == 64)
        return ByteArray(32) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }
}
