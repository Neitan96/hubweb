package br.com.hubweb

/**
 * Linguagem de expressões das notificações condicionais: `bateria < 20 && !carregando`.
 *
 * - Variáveis: as da urlInicial, pelo nome (`bateria`) ou entre chaves (`{usuario:ERP}`, com argumento).
 * - Valores: números, textos entre aspas simples ou duplas, `true`/`false`.
 * - Operadores, do mais fraco ao mais forte: `||` (`ou`), `&&` (`e`), `!` (`nao`), `== != < <= > >= contem`, `+ -`, `* /`.
 *
 * Tudo é texto por dentro: com número dos dois lados a comparação é numérica; senão é de texto, sem diferenciar maiúsculas.
 * Valor que o app não sabe (vazio) faz `< <= > >=` e as contas não valerem.
 */
class Expressao private constructor(private val raiz: No) {
    private fun interface No {
        fun valor(v: (String, String?) -> String): String
    }

    /** A expressão vale com os valores atuais? [valor] recebe o nome oficial da variável e o argumento (ou null). */
    fun verdadeira(valor: (String, String?) -> String): Boolean = logico(raiz.valor(valor))

    companion object {
        private const val TAMANHO_MAXIMO = 1000

        /**
         * Lê [texto]. [variavel] devolve o nome oficial de uma variável, ou null se ela não existe.
         * Lança [IllegalArgumentException] com o motivo se a expressão não puder ser lida.
         */
        fun compilar(texto: String, variavel: (String) -> String?): Expressao {
            require(texto.isNotBlank()) { "expressão vazia" }
            require(texto.length <= TAMANHO_MAXIMO) { "expressão grande demais" }
            return Expressao(Leitor(separar(texto), variavel).tudo())
        }

        private val TOKEN = Regex("""\s*(\d+(?:\.\d+)?|'[^']*'|"[^"]*"|\{[^\{\}]*\}|[\p{L}_][\p{L}\p{N}_]*|\|\||&&|==|!=|<=|>=|[<>!=+\-*/()])""")
        private val NUMERO = Regex("""-?\d+(\.\d+)?""")

        private fun separar(texto: String): List<String> {
            val t = texto.trim()
            val out = ArrayList<String>()
            var i = 0
            while (i < t.length) {
                val m = TOKEN.find(t, i)?.takeIf { it.range.first == i }
                    ?: throw IllegalArgumentException("não entendi \"${t.substring(i).trim().take(20)}\"")
                out += m.groupValues[1]
                i = m.range.last + 1
            }
            return out
        }

        private fun numero(s: String): Double? = s.trim().takeIf { NUMERO.matches(it) }?.toDouble()

        private fun logico(s: String): Boolean = s.isNotEmpty() && !s.equals("false", true) && numero(s) != 0.0

        private fun formatar(d: Double): String = when {
            d.isNaN() || d.isInfinite() -> ""
            d == Math.rint(d) && Math.abs(d) < 1e15 -> d.toLong().toString()
            else -> d.toString()
        }

        private fun comparar(op: String, a: String, b: String): Boolean {
            if (op == "contem") return b.isNotEmpty() && a.contains(b, ignoreCase = true)
            val na = numero(a)
            val nb = numero(b)
            val c = if (na != null && nb != null) na.compareTo(nb) else a.compareTo(b, ignoreCase = true)
            return when (op) {
                "==", "=" -> c == 0
                "!=" -> c != 0
                else -> a.isNotEmpty() && b.isNotEmpty() && when (op) {
                    "<" -> c < 0
                    "<=" -> c <= 0
                    ">" -> c > 0
                    else -> c >= 0
                }
            }
        }

        private fun conta(op: String, a: String, b: String): String {
            val na = numero(a) ?: return ""
            val nb = numero(b) ?: return ""
            return formatar(
                when (op) {
                    "+" -> na + nb
                    "-" -> na - nb
                    "*" -> na * nb
                    else -> na / nb
                },
            )
        }

        private val COMPARACOES = setOf("==", "=", "!=", "<", "<=", ">", ">=", "contem")
    }

    private class Leitor(private val tokens: List<String>, private val variavel: (String) -> String?) {
        private var pos = 0
        private var profundidade = 0

        fun tudo(): No {
            val no = ou()
            require(pos == tokens.size) { "sobrou \"${tokens[pos]}\"" }
            return no
        }

        private fun atual() = tokens.getOrNull(pos)?.lowercase()

        private fun aceitar(vararg op: String): String? = atual()?.takeIf { it in op }?.also { pos++ }

        private fun ou(): No {
            var no = e()
            while (aceitar("||", "ou") != null) {
                val a = no
                val b = e()
                no = No { v -> (logico(a.valor(v)) || logico(b.valor(v))).toString() }
            }
            return no
        }

        private fun e(): No {
            var no = nao()
            while (aceitar("&&", "e") != null) {
                val a = no
                val b = nao()
                no = No { v -> (logico(a.valor(v)) && logico(b.valor(v))).toString() }
            }
            return no
        }

        private fun nao(): No {
            if (aceitar("!", "nao", "não") == null) return comparacao()
            val a = aninhado { nao() }
            return No { v -> (!logico(a.valor(v))).toString() }
        }

        private fun comparacao(): No {
            val a = soma()
            val op = atual()?.takeIf { it in COMPARACOES } ?: return a
            pos++
            val b = soma()
            return No { v -> comparar(op, a.valor(v), b.valor(v)).toString() }
        }

        private fun soma(): No {
            var no = produto()
            while (true) {
                val op = aceitar("+", "-") ?: return no
                val a = no
                val b = produto()
                no = No { v -> conta(op, a.valor(v), b.valor(v)) }
            }
        }

        private fun produto(): No {
            var no = unario()
            while (true) {
                val op = aceitar("*", "/") ?: return no
                val a = no
                val b = unario()
                no = No { v -> conta(op, a.valor(v), b.valor(v)) }
            }
        }

        private fun unario(): No {
            if (aceitar("-") == null) return primario()
            val a = aninhado { unario() }
            return No { v -> conta("-", "0", a.valor(v)) }
        }

        private fun primario(): No {
            val t = tokens.getOrNull(pos) ?: throw IllegalArgumentException("a expressão termina no meio")
            pos++
            return when {
                t == "(" -> {
                    val no = aninhado { ou() }
                    require(aceitar(")") != null) { "falta fechar parêntese" }
                    no
                }
                t.startsWith("'") || t.startsWith("\"") -> fixo(t.substring(1, t.length - 1))
                t.startsWith("{") -> {
                    val dentro = t.substring(1, t.length - 1)
                    nomeDe(dentro.substringBefore(':').trim(), if (':' in dentro) dentro.substringAfter(':').trim() else null)
                }
                t[0].isDigit() -> fixo(t)
                t.lowercase() in setOf("true", "verdadeiro") -> fixo("true")
                t.lowercase() in setOf("false", "falso") -> fixo("false")
                t[0].isLetter() || t[0] == '_' -> nomeDe(t, null)
                else -> throw IllegalArgumentException("não esperava \"$t\"")
            }
        }

        private fun fixo(s: String) = No { _ -> s }

        private fun nomeDe(nome: String, arg: String?): No {
            val oficial = requireNotNull(variavel(nome)) { "variável desconhecida \"$nome\"" }
            return No { v -> v(oficial, arg) }
        }

        private fun aninhado(f: () -> No): No {
            require(++profundidade <= 50) { "expressão aninhada demais" }
            return f().also { profundidade-- }
        }
    }
}
