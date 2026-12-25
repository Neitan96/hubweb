# Varredura de segredos: procura no que vai para o git (e, com -Tudo, em todos os arquivos versionados) os valores
# de empresa.properties e keystore.properties (URL, token, sufixo, host, senhas, apelido da chave) e de after_hub.json.
#
# Mostra SÓ contagens, nunca os valores nem os trechos achados. Sai com código 1 se achar algo.
# Use antes de todo commit e de toda publicação.
#
# Uso (na pasta kiosk):
#   powershell -NoProfile -ExecutionPolicy Bypass -File tools\varredura-segredos.ps1          # o que está no índice (git add) e no que ainda não foi adicionado
#   powershell -NoProfile -ExecutionPolicy Bypass -File tools\varredura-segredos.ps1 -Tudo    # também todos os arquivos versionados e as mensagens de commit

param([switch]$Tudo)

$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
Set-Location (Split-Path $PSScriptRoot -Parent)

# --- 1. Os valores secretos (só na memória) ---
$valores = New-Object System.Collections.Generic.HashSet[string]
$rotulo = @{} # valor -> nome da chave de onde veio (só o NOME da chave é mostrado, nunca o valor)
$fontes = New-Object System.Collections.Generic.List[string]
foreach ($arq in @('empresa.properties', 'keystore.properties') + @(Get-ChildItem -Recurse -File -Filter 'after_hub.json' -ErrorAction SilentlyContinue | Where-Object { $_.FullName -notmatch '[\\/]build[\\/]' } | ForEach-Object { $_.FullName })) {
    if (-not (Test-Path $arq)) { continue }
    $fontes.Add((Split-Path $arq -Leaf))
    foreach ($linha in [System.IO.File]::ReadAllLines((Resolve-Path $arq), [System.Text.Encoding]::UTF8)) {
        $l = $linha.Trim()
        if ($l -eq '' -or $l.StartsWith('#')) { continue }
        $cand = New-Object System.Collections.Generic.List[string]
        $nomeChave = if ($l -match '^([^=]+)=') { $Matches[1].Trim() } else { 'json' }
        # nome do arquivo da chave e apelido dela não são segredo (aparecem no build.gradle.kts e no fluxo de publicação)
        if ($nomeChave -in @('storeFile', 'keyAlias')) { continue }
        if ($arq -like '*.properties' -and $l -match '^[^=]+=(.*)$') { $cand.Add($Matches[1].Trim()) }
        else {
            foreach ($m in [regex]::Matches($l, '"([^"]{6,})"\s*(,|$)')) { $cand.Add($m.Groups[1].Value) }
            foreach ($m in [regex]::Matches($l, 'https?://[^"\s,]+')) { $cand.Add($m.Value) }
        }
        foreach ($c in $cand) {
            if ($c.Length -lt 4) { continue }
            if ($c -in @('true', 'false', 'null')) { continue }
            [void]$valores.Add($c); if (-not $rotulo.ContainsKey($c)) { $rotulo[$c] = "$(Split-Path $arq -Leaf):$nomeChave" }
            # também o host de uma URL, que pode aparecer sozinho
            if ($c -match '^https?://([^/:?#]+)') { [void]$valores.Add($Matches[1]); if (-not $rotulo.ContainsKey($Matches[1])) { $rotulo[$Matches[1]] = "$(Split-Path $arq -Leaf):$nomeChave (host)" } }
        }
    }
}
if ($valores.Count -eq 0) {
    "AVISO: nenhum valor para procurar (empresa.properties, keystore.properties e after_hub.json ausentes ou vazios). A varredura não prova nada."
    exit 2
}

# --- 2. O texto a conferir ---
$ErrorActionPreference = 'Continue' # avisos do git (fim de linha) vão para o erro e não podem parar a varredura
function Texto($args2) { (& git @args2 2>$null) -join "`n" }
$partes = @{
    'índice (git diff --cached)'     = Texto @('diff', '--cached', '--no-color')
    'alterações não adicionadas'     = Texto @('diff', '--no-color')
}
# arquivos novos ainda não adicionados (fora do .gitignore)
$novos = (& git ls-files --others --exclude-standard 2>$null)
$txtNovos = New-Object System.Text.StringBuilder
foreach ($n in $novos) {
    if (Test-Path $n -PathType Leaf) { try { [void]$txtNovos.AppendLine([System.IO.File]::ReadAllText((Resolve-Path $n))) } catch { } }
}
$partes['arquivos novos (não ignorados)'] = $txtNovos.ToString()
if ($Tudo) {
    $todos = New-Object System.Text.StringBuilder
    foreach ($f in (& git ls-files 2>$null)) {
        if ($f -match '\.(png|jpg|jpeg|gif|webp|jar|apk|jks|keystore|so|ttf|woff2?|zip|bin)$') { continue }
        if (Test-Path $f -PathType Leaf) { try { [void]$todos.AppendLine([System.IO.File]::ReadAllText((Resolve-Path $f))) } catch { } }
    }
    $partes['todos os arquivos versionados'] = $todos.ToString()
    $partes['mensagens de commit'] = Texto @('log', '--format=%an %ae %B')
}

# --- 3. Conferir (contagem por parte; nada do valor é mostrado) ---
$total = 0
"Valores procurados: $($valores.Count) (de: $($fontes -join ', '))"
foreach ($nome in ($partes.Keys | Sort-Object)) {
    $t = $partes[$nome]
    $achados = 0; $quais = @()
    if ($t) { foreach ($v in $valores) { if ($t.IndexOf($v, [System.StringComparison]::OrdinalIgnoreCase) -ge 0) { $achados++; $quais += $rotulo[$v] } } }
    "  $nome : $achados achado(s)" + $(if ($achados) { "  (chaves: $((($quais | Sort-Object -Unique) -join ', ')))" } else { '' })
    $total += $achados
}
if ($total -eq 0) { "RESULTADO: 0 achados."; exit 0 }
"RESULTADO: $total achado(s). NÃO faça commit nem publique; descubra onde está (o script não mostra o valor de propósito)."
exit 1
