package br.com.hubweb

import java.io.File

/**
 * Qual versão do Gecko baixado o app usa, quando a lista pede uma mais nova que a da build (`atualizacao.gecko.versao`). Tudo
 * fica em arquivos na pasta do Gecko: quem decide é o começo do processo, antes de existir qualquer outra parte do app.
 *
 * - `versao`: a que está em uso (sem o arquivo, a da build);
 * - `proxima`: já baixada, entra quando o processo recomeçar, porque o motor carregado não troca de biblioteca;
 * - `confirmada`: a que já abriu um sistema; até lá, a da build continua guardada;
 * - `falhas` e `recusada`: a que falhou [MAXIMO_FALHAS] vezes ao abrir não é mais usada.
 */
class GeckoVersoes(private val raiz: File, private val daBuild: String) {
    fun pasta(v: String) = File(raiz, v)
    fun completa(v: String) = File(pasta(v), "pronto").isFile

    private fun ler(nome: String) = runCatching { File(raiz, nome).readText().trim() }.getOrNull()?.ifEmpty { null }
    private fun gravar(nome: String, valor: String?) {
        if (valor == null) { File(raiz, nome).delete(); return }
        raiz.mkdirs()
        // Troca de uma vez: um arquivo pela metade deixaria o app sem saber qual usar.
        val tmp = File(raiz, "$nome.tmp").apply { writeText(valor) }
        if (!tmp.renameTo(File(raiz, nome))) { File(raiz, nome).writeText(valor); tmp.delete() }
    }

    val ativa: String get() = ler("versao")?.takeIf { aceita(it, daBuild) && completa(it) } ?: daBuild
    var proxima: String?
        get() = ler("proxima")?.takeIf { aceita(it, daBuild) && completa(it) }
        set(v) = gravar("proxima", v)
    val recusada: String? get() = ler("recusada")

    /** Passa a usar [v]; só com o motor parado. */
    fun usar(v: String) {
        gravar("versao", v.takeIf { it != daBuild })
        gravar("proxima", null)
        gravar("falhas", null)
    }

    /**
     * No começo do processo principal. [naoTerminouEm]: quando foi a última abertura do motor que não chegou ao fim (null =
     * terminou bem). Cada abertura conta uma vez só. Devolve a versão abandonada agora, se for o caso.
     */
    fun comecar(naoTerminouEm: Long?): String? {
        val atual = ativa
        if (atual != daBuild && naoTerminouEm != null) {
            val (n, em) = ler("falhas")?.split(' ')?.let { (it[0].toIntOrNull() ?: 0) to it.getOrNull(1)?.toLongOrNull() } ?: (0 to null)
            if (em != naoTerminouEm) {
                if (n + 1 >= MAXIMO_FALHAS) {
                    gravar("recusada", atual)
                    usar(daBuild)
                    return atual
                }
                gravar("falhas", "${n + 1} $naoTerminouEm")
            }
        }
        proxima?.let { usar(it) }
        return null
    }

    /** O motor abriu um sistema: a versão em uso está boa. */
    fun abriu() {
        val v = ativa
        if (v == daBuild || ler("confirmada") == v && ler("falhas") == null) return
        gravar("confirmada", v)
        gravar("falhas", null)
    }

    /** O que pode ser apagado: versões que não estão em uso nem esperando, e downloads interrompidos. */
    fun sobras(): List<File> {
        val v = ativa
        val ficam = setOfNotNull(v, proxima, daBuild.takeIf { ler("confirmada") != v }, "versao", "proxima", "confirmada", "falhas", "recusada")
        return raiz.listFiles()?.filter { it.name !in ficam }.orEmpty()
    }

    /** A versão que este aparelho deve ter: a da [lista], se ele está na etapa e ela serve; senão, a da build. */
    fun alvo(lista: String?, incluido: Boolean): String =
        lista?.takeIf { incluido && aceita(it, daBuild) && it != recusada } ?: daBuild

    companion object {
        const val MAXIMO_FALHAS = 2
        private val FORMATO = Regex("(\\d{1,4}\\.\\d{1,3})\\.(\\d{14})")

        /**
         * O código do GeckoView vai no APK e precisa combinar com o motor: só serve a mesma versão principal, igual ou mais nova
         * que a da build (uma mais antiga traria de volta falhas já corrigidas).
         */
        fun aceita(v: String, daBuild: String): Boolean {
            val a = FORMATO.matchEntire(v)?.groupValues ?: return false
            val b = FORMATO.matchEntire(daBuild)?.groupValues ?: return v == daBuild
            return a[1] == b[1] && a[2] >= b[2]
        }
    }
}
