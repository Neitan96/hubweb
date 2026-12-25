package br.com.hubweb

/**
 * Tudo o que o app põe no começo de cada documento e quadro do WebView, num script só (bloqueio de copiar, registro de uso,
 * detecção de usuário, acessibilidade, impressão e medição). Uma parte que falhe não impede as outras. No Gecko, o mesmo papel é
 * dos arquivos pagina.js e isolado.js da extensão.
 */
object ScriptsInicio {
    /** [medir]: manda uma vez por documento, à ponte `HubWebTempo`, quanto o pacote levou para rodar. */
    fun montar(partes: List<String>, medir: Boolean): String = buildString {
        append("(function(){")
        if (medir) append("var t0=window.performance?performance.now():-1;")
        partes.forEach { append("try{").append(it.trim()).append("\n;}catch(e){}") }
        if (medir) append("if(t0>=0&&!window.__hwInicio){window.__hwInicio=1;try{HubWebTempo.inicio(performance.now()-t0);}catch(e){}}")
        append("})();")
    }

    /**
     * A detecção de usuário (res/raw/hubweb_user.js) com os blocos [capturas] (JSON): o código entra uma vez e roda para cada um.
     * A ponte do app (HubWebUser) pode chegar um instante depois do início do documento: espera até 3 s por ela.
     */
    fun usuario(js: String, capturas: List<String>): String {
        val funcao = js.trimEnd().removeSuffix("(__CFG__);")
        require(funcao.length < js.trimEnd().length) { "hubweb_user.js mudou: ajuste ScriptsInicio" }
        return "var u=$funcao;var cs=[${capturas.joinToString(",")}],n=0;" +
            "(function t(){if(window.HubWebUser)cs.forEach(function(c){try{u(c);}catch(e){}});else if(++n<60)setTimeout(t,50);})();"
    }

    /** O bloqueio de copiar e colar (res/raw/hubweb_copiar.js) com a [regra] do item; null = bloqueia tudo. */
    fun copiar(js: String, regra: RegraCopia?): String = 
        js.trimEnd().also { require(it.endsWith("(__REGRA__)")) { "hubweb_copiar.js mudou: ajuste ScriptsInicio" } }
            .removeSuffix("(__REGRA__)") + "(${regra?.paraScript() ?: "null"})"
}
