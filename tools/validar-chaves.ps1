# Valida os JSON de exemplo contra as chaves que o app realmente lê.
#
# O que faz:
#   1. confere que os exemplos são JSON válido;
#   2. para cada bloco (raiz, item de apps, usuario, usuario.sucesso, aparencia...) compara as chaves que o app lê
#      (ChavesConhecidas.kt, a mesma que o app usa para avisar sobre chaves desconhecidas) com as que o exemplo traz:
#        - FALTA NO EXEMPLO: o app lê, o exemplo não mostra;
#        - SOBRA NO EXEMPLO: o exemplo traz, o app não lê (chave com erro de digitação ou esquecida);
#   3. confere que toda chave está descrita em docs/9. chaves.md.
#
# Uso (na pasta kiosk):  powershell -ExecutionPolicy Bypass -File tools\validar-chaves.ps1
# Ao mudar o que o app lê, atualize ChavesConhecidas.kt.

$ErrorActionPreference = 'Stop'
Set-Location (Split-Path $PSScriptRoot -Parent)

# Chaves que o app lê, por bloco: a lista é a do próprio app (ChavesConhecidas.kt), entre BLOCOS-INICIO e BLOCOS-FIM.
$fonte = [System.IO.File]::ReadAllText((Join-Path (Get-Location) 'app/src/main/java/br/com/hubweb/ChavesConhecidas.kt'))
$trecho = [regex]::Match($fonte, '(?s)// BLOCOS-INICIO(.*?)// BLOCOS-FIM').Groups[1].Value
$esperado = @{}
foreach ($m in [regex]::Matches($trecho, '"([^"]+)" to "([^"]*)"')) { $esperado[$m.Groups[1].Value] = @($m.Groups[2].Value -split ' ' | Where-Object { $_ }) }
if ($esperado.Count -eq 0) { "RESULTADO: não achei os blocos em ChavesConhecidas.kt."; exit 1 }
# Chaves que o exemplo traz mas o app não lê DE PROPÓSITO.
# "variaveis" tem nomes livres, escolhidos por quem escreve a lista.
$informativas = @{ 'dicas.raiz' = @('versao'); 'variaveis' = @('filial') }

$presentes = @{}   # bloco -> HashSet de chaves vistas (sem _doc)
$semDoc    = New-Object System.Collections.Generic.List[string]

function Visita($o, [string]$bloco) {
  if ($null -eq $o -or $o -isnot [System.Management.Automation.PSCustomObject]) { return }
  if (-not $presentes.ContainsKey($bloco)) { $presentes[$bloco] = New-Object 'System.Collections.Generic.HashSet[string]' }
  $nomes = $o.PSObject.Properties.Name
  foreach ($n in $nomes) {
    if ($n -like '*_doc' -or $n -eq '_doc') { continue }
    [void]$presentes[$bloco].Add($n)
    $filho = $o.$n
    switch ("$bloco|$n") {
      'raiz|configuracao' { Visita $filho 'configuracao' }
      'raiz|servidor'     { Visita $filho 'servidor' }
      'raiz|conversa'     { Visita $filho 'conversa'; Visita $filho.redeLocal 'conversa.redeLocal'; Visita $filho.servidor 'conversa.servidor' }
      'raiz|aparelho'     { Visita $filho 'aparelho'; Visita $filho.desativacao 'desativacao'; Visita $filho.remocao 'remocao' }
      'raiz|seguranca'    { Visita $filho 'seguranca'; Visita $filho.telaConfiguracoes 'seguranca.telaConfiguracoes'; Visita $filho.pinSistemas 'seguranca.pinSistemas'; Visita $filho.redes 'seguranca.redes'; foreach ($i in @($filho.redes.permitidas)) { Visita $i 'redes.permitidas[]' }; Visita $filho.cerca 'seguranca.cerca'; foreach ($i in @($filho.cerca.locais)) { Visita $i 'cerca.locais[]' }; Visita $filho.integridade 'seguranca.integridade' }
      'raiz|sistemas'     { Visita $filho 'sistemas'; Visita $filho.atualizacaoAuto 'atualizacaoAuto'; Visita $filho.abrirAoEntrar 'abrirAoEntrar'; foreach ($i in @($filho.abertos)) { Visita $i 'sistemasAbertos[]' } }
      'raiz|aparencia'    { Visita $filho 'aparencia'; Visita $filho.dicas 'dicas'; Visita $filho.calculadora 'calculadora'; Visita $filho.paginas 'aparencia.paginas' }
      'raiz|autenticacao' { Visita $filho 'autenticacao'; foreach ($i in @($filho.codigos)) { Visita $i 'codigos[]' } }
      'raiz|notificacoes' { Visita $filho 'notificacoes' }
      'raiz|atualizacao'  { Visita $filho 'atualizacao'; Visita $filho.sistemas 'atualizacao.sistemas'; Visita $filho.dicas 'atualizacao.dicas'; Visita $filho.app 'atualizacao.app'; if ($filho.app.rollout) { Visita $filho.app.rollout 'rollout' } }
      'raiz|automacao'    { Visita $filho 'automacao'; foreach ($i in @($filho.comandos)) { Visita $i 'comandos[]' }; foreach ($i in @($filho.rotinas)) { Visita $i 'rotinas[]' } }
      'raiz|monitoramento' { Visita $filho 'monitoramento'; Visita $filho.telemetria 'telemetria'; Visita $filho.eventos 'eventos'; Visita $filho.uso 'registroUso'; Visita $filho.alertas 'monitoramento.alertas' }
      'apps[]|uso'        { Visita $filho 'registroUso' }
      'apps[]|atualizacaoAuto' { Visita $filho 'atualizacaoAuto' }
      'raiz|apps'         { foreach ($i in @($filho)) { Visita $i 'apps[]' } }
      'rotinas[]|horarios' { foreach ($i in @($filho)) { Visita $i 'horarios' } }
      'raiz|telemetria'   { Visita $filho 'telemetria' }
      'raiz|eventos'      { Visita $filho 'eventos' }
      'raiz|calculadora'  { Visita $filho 'calculadora' }
      'calculadora|posicao' { Visita $filho 'posicao' }
      'apps[]|horarios'   { foreach ($i in @($filho)) { Visita $i 'horarios' } }
      'apps[]|barra'      { Visita $filho 'barra' }
      'apps[]|flutuantePosicao' { Visita $filho 'posicao' }
      'apps[]|usuario'    { foreach ($u in @($filho)) { Visita $u 'usuario'; if ($u.sucesso) { Visita $u.sucesso 'usuario.sucesso' }; if ($u.logout) { Visita $u.logout 'usuario.logout' } } }
      'apps[]|capturas'   { foreach ($u in @($filho)) { Visita $u 'usuario'; if ($u.sucesso) { Visita $u.sucesso 'usuario.sucesso' }; if ($u.logout) { Visita $u.logout 'usuario.logout' } } }
      'apps[]|requer'     { foreach ($i in @($filho)) { Visita $i 'requer[]' } }
      'raiz|variaveis'    { Visita $filho 'variaveis' }
      'dicas.raiz|configuracoes' { Visita $filho 'dicas.config' }
      'dicas.raiz|dicas'  { foreach ($i in @($filho)) { Visita $i 'dicas.item' } }
    }
    # toda chave deve ter a sua _doc em algum lugar do arquivo (a doc fica na primeira ocorrência)
  }
}

# Chaves descritas em docs/9. chaves.md (linhas "| `chave` | descrição |").
$descritas = New-Object 'System.Collections.Generic.HashSet[string]'
foreach ($m in [regex]::Matches([System.IO.File]::ReadAllText((Join-Path (Get-Location) 'docs/9. chaves.md')), '(?m)^\| `([^`]+)` \|')) { [void]$descritas.Add($m.Groups[1].Value) }

$falhas = 0
foreach ($arq in 'exemplo-apps.json', 'exemplo-dicas.json') {
  $raw = [System.IO.File]::ReadAllText((Join-Path (Get-Location) $arq))
  try { $obj = $raw | ConvertFrom-Json } catch { "[$arq] JSON INVÁLIDO: $($_.Exception.Message)"; $falhas++; continue }
  "[$arq] JSON válido ($($raw.Length) caracteres)"
  $presentes.Clear()
  Visita $obj $(if ($arq -eq 'exemplo-apps.json') { 'raiz' } else { 'dicas.raiz' })
  foreach ($bloco in ($presentes.Keys | Sort-Object)) {
    $lidas = @($esperado[$bloco]); $vistas = @($presentes[$bloco])
    $falta = @($lidas | Where-Object { $_ -notin $vistas })
    $sobra = @($vistas | Where-Object { $_ -notin $lidas -and $_ -notin @($informativas[$bloco]) })
    if ($falta) { "  [$bloco] FALTA NO EXEMPLO: " + ($falta -join ', '); $falhas += $falta.Count }
    if ($sobra) { "  [$bloco] SOBRA NO EXEMPLO (o app não lê): " + ($sobra -join ', '); $falhas += $sobra.Count }
    if (-not $falta -and -not $sobra) { "  [$bloco] ok ($($vistas.Count) chaves)" }
  }
  $todas = @($presentes.Values | ForEach-Object { $_ } | Sort-Object -Unique)
  $sem = @($todas | Where-Object { -not $descritas.Contains($_) })
  if ($sem) { "  FALTA em docs/9. chaves.md: " + ($sem -join ', '); $falhas += $sem.Count } else { "  todas as $($todas.Count) chaves estão em docs/9. chaves.md" }
}
try { [void]([System.IO.File]::ReadAllText((Join-Path (Get-Location) 'exemplo-minimo.json')) | ConvertFrom-Json); "[exemplo-minimo.json] JSON válido" }
catch { "[exemplo-minimo.json] JSON INVÁLIDO: $($_.Exception.Message)"; $falhas++ }
# As versões comentadas (com _doc) têm de ser iguais às limpas, tirando os _doc.
function SemDoc($o) {
  if ($o -is [System.Management.Automation.PSCustomObject]) {
    $r = [ordered]@{}
    foreach ($p in $o.PSObject.Properties) { if ($p.Name -ne '_doc' -and $p.Name -notlike '*_doc') { $r[$p.Name] = SemDoc $p.Value } }
    return [pscustomobject]$r
  }
  if ($o -is [System.Array]) { return ,@($o | ForEach-Object { SemDoc $_ }) }
  return $o
}
function Ler($arq) { [System.IO.File]::ReadAllText((Join-Path (Get-Location) $arq)) | ConvertFrom-Json }
foreach ($n in 'exemplo-apps', 'exemplo-dicas') {
  try {
    if ((SemDoc (Ler "$n-comentado.json") | ConvertTo-Json -Depth 30 -Compress) -ceq (Ler "$n.json" | ConvertTo-Json -Depth 30 -Compress)) { "[$n-comentado.json] igual ao $n.json" }
    else { "[$n-comentado.json] DIFERENTE de $n.json"; $falhas++ }
  } catch { "[$n-comentado.json] JSON INVÁLIDO: $($_.Exception.Message)"; $falhas++ }
}
""
if ($falhas -eq 0) { "RESULTADO: tudo certo." } else { "RESULTADO: $falhas problema(s) acima."; exit 1 }
