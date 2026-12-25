package br.com.hubweb.medicao

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Do toque no ícone até o hub aparecer: com o app fechado (fria) e com o processo já vivo (morna). */
@RunWith(AndroidJUnit4::class)
class AberturaBenchmark {
    @get:Rule val regra = MacrobenchmarkRule()

    @Test fun fria() = medir(StartupMode.COLD)
    @Test fun morna() = medir(StartupMode.WARM)

    private fun medir(modo: StartupMode) = regra.measureRepeated(
        packageName = "br.com.hubweb.medicao.app",
        metrics = listOf(StartupTimingMetric()),
        // Como fica logo depois de instalar, sem perfil: é a comparação que não varia entre rodadas.
        compilationMode = CompilationMode.None(),
        startupMode = modo,
        iterations = 10,
        setupBlock = { pressHome() },
        measureBlock = MacrobenchmarkScope::startActivityAndWait,
    )
}
