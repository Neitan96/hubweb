package br.com.hubweb

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Guarda segredos (token da lista, chave de assinatura) cifrados com uma chave do Android Keystore, que não sai do aparelho.
 * O texto guardado começa com [PREFIXO]. Sem Keystore (testes, aparelho com defeito), o valor fica como veio: nunca perde o segredo.
 * A chave sobrevive às atualizações do app (mesma assinatura); some ao desinstalar ou limpar os dados, e então o segredo
 * guardado não abre mais: o app o pede de novo (lista, MDM ou build da empresa).
 */
object Cofre {
    const val PREFIXO = "ks1:"
    private const val ALIAS = "hubweb-segredos"
    private const val PROVEDOR = "AndroidKeyStore"

    private fun chave(): SecretKey? = runCatching {
        val ks = KeyStore.getInstance(PROVEDOR).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVEDOR).run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256).build(),
            )
            generateKey()
        }
    }.getOrNull()

    /** O valor já está cifrado? */
    fun cifrado(v: String) = v.startsWith(PREFIXO)

    /** Cifra [texto]; null se o Keystore não está disponível (quem chama guarda o texto como está). */
    fun cifrar(texto: String): String? = runCatching {
        val k = chave() ?: return null
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, k) }
        PREFIXO + Base64.encodeToString(c.iv + c.doFinal(texto.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }.getOrNull()

    /** Abre um valor guardado: texto comum volta igual; cifrado volta aberto, ou "" se a chave não existe mais. */
    fun abrir(guardado: String): String {
        if (!cifrado(guardado)) return guardado
        return runCatching {
            val k = chave() ?: return ""
            val bytes = Base64.decode(guardado.removePrefix(PREFIXO), Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, bytes.copyOfRange(0, 12))) }
            String(c.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
        }.getOrDefault("")
    }
}
