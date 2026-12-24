package br.com.hubweb

import java.security.MessageDigest
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Confere senha, PIN e código de leitor contra o valor que a lista traz (`senhaSha256`, `pinSha256`, `codigoSha256`).
 * Dois formatos valem: SHA-256 em hexadecimal (64 caracteres, o de sempre) e PBKDF2-HMAC-SHA256 com sal,
 * `pbkdf2$<iterações>$<sal em hex>$<hash em hex>`, que resiste muito mais a quem consegue o hash.
 */
object Senhas {
    private val SHA = Regex("[0-9a-f]{64}")
    private val PBKDF2 = Regex("pbkdf2[$](\\d{4,7})[$]([0-9a-f]{16,128})[$]([0-9a-f]{64})")
    const val ITERACOES_PADRAO = 120_000

    /** O valor da lista em minúsculas, se estiver em um dos dois formatos; senão null. */
    fun normalizar(v: String?): String? = v?.trim()?.lowercase()?.takeIf { SHA.matches(it) || PBKDF2.matches(it) }

    /** O [texto] digitado confere com o [esperado] (SHA-256 ou PBKDF2)? */
    fun confere(texto: String, esperado: String?): Boolean {
        if (esperado.isNullOrEmpty()) return false
        val m = PBKDF2.matchEntire(esperado)
            ?: return MessageDigest.isEqual(sha256Hex(texto).toByteArray(), esperado.toByteArray())
        val iter = m.groupValues[1].toInt()
        val sal = hex(m.groupValues[2])
        return MessageDigest.isEqual(derivar(texto, sal, iter), hex(m.groupValues[3]))
    }

    /** Gera o valor no formato PBKDF2 (para testes e para conferir o que o seu servidor deve gerar). */
    fun gerar(texto: String, sal: ByteArray, iteracoes: Int = ITERACOES_PADRAO): String {
        val s = sal.joinToString("") { "%02x".format(it) }
        val h = derivar(texto, sal, iteracoes).joinToString("") { "%02x".format(it) }
        return "pbkdf2" + "$" + iteracoes + "$" + s + "$" + h
    }

    /** Hash de uma senha nova, com sal aleatório. */
    fun nova(texto: String) = gerar(texto, ByteArray(16).also { java.security.SecureRandom().nextBytes(it) })

    /**
     * O Android recusa derivar uma senha vazia ("Could not generate secret key"). O HMAC completa a chave com zeros, então
     * um caractere nulo dá exatamente o mesmo resultado que o texto vazio.
     */
    internal fun paraDerivar(texto: String) = texto.ifEmpty { "\u0000" }

    private fun derivar(texto: String, sal: ByteArray, iteracoes: Int): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(paraDerivar(texto).toCharArray(), sal, iteracoes, 256)).encoded

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
