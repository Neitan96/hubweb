# Testa a atualização de uma versão antiga do HubWeb para uma nova, num emulador: instala a antiga, abre, atualiza por cima,
# abre de novo e confere a versão, a data da primeira instalação (os dados ficaram) e se o app caiu.
# Uso: powershell -File tools\testar-atualizacao.ps1 -Antigo "HubWeb 1.0.36.apk" -Novo "HubWeb 1.1.0.apk"
# O app não pode estar instalado antes: o script para, em vez de apagar os dados de alguém. No fim ele deixa a versão nova
# instalada, para conferir a tela à mão; -Remover tira.
param(
    [Parameter(Mandatory)][string]$Antigo,
    [Parameter(Mandatory)][string]$Novo,
    [string]$Serial = "emulator-5554",
    [string]$Pacote = "br.com.hubweb",
    [int]$EsperaSegundos = 15,
    # Entre as duas versões, para configurar o app à mão (lista, nome, login) e ver se continua lá depois.
    [switch]$Pausar,
    [switch]$AparelhoReal,
    [switch]$Remover
)
$ErrorActionPreference = "Stop"
$adb = Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe"
if (-not (Test-Path $adb)) { throw "Não achei o adb em $adb" }
foreach ($f in $Antigo, $Novo) { if (-not (Test-Path -LiteralPath $f)) { throw "Não achei o arquivo $f" } }
if ($Serial -notlike "emulator-*" -and -not $AparelhoReal) { throw "$Serial não é um emulador. Para usar um aparelho de verdade, acrescente -AparelhoReal." }

function Invoke-Adb { $r = & $adb -s $Serial @args; if ($LASTEXITCODE -ne 0) { throw "adb $($args -join ' ') falhou: $r" }; $r }
function Get-Dado([string]$nome) {
    $l = Invoke-Adb shell dumpsys package $Pacote | Select-String "$nome=(.+)" | Select-Object -First 1
    if ($l) { $l.Matches[0].Groups[1].Value.Trim() } else { "" }
}
function Start-Hub([string]$etapa) {
    Invoke-Adb logcat -c | Out-Null
    Invoke-Adb shell am start -W -n "$Pacote/br.com.hubweb.MainActivity" | Out-Null
    Start-Sleep -Seconds $EsperaSegundos
    $queda = Invoke-Adb logcat -d -s AndroidRuntime:E | Select-String "Process: $Pacote"
    # Sem o processo, o pidof sai com erro: aqui isso é resposta, não falha do adb.
    $vivo = & $adb -s $Serial shell pidof $Pacote
    if ($queda -or -not $vivo) { throw "$etapa`: o app caiu ao abrir. Veja: adb -s $Serial logcat -d -s AndroidRuntime:E" }
    Write-Host "ok   $etapa`: abriu na versão $(Get-Dado versionName)"
}

if ((Invoke-Adb shell pm list packages $Pacote) -contains "package:$Pacote") { throw "O $Pacote já está instalado em $Serial. Remova antes, se os dados dele não importam." }
Invoke-Adb install $Antigo | Out-Null
$antes = Get-Dado versionCode
$desde = Get-Dado firstInstallTime
Start-Hub "versão antiga"
if ($Pausar) { Read-Host "Configure o app no aparelho e tecle Enter para atualizar" | Out-Null }
Invoke-Adb install -r $Novo | Out-Null
$depois = Get-Dado versionCode
if ([int]($depois -split ' ')[0] -le [int]($antes -split ' ')[0]) { throw "A versão não subiu: $antes -> $depois" }
if ((Get-Dado firstInstallTime) -ne $desde) { throw "O Android reinstalou em vez de atualizar: os dados foram apagados" }
Start-Hub "versão nova"
if ($Remover) { Invoke-Adb uninstall $Pacote | Out-Null; Write-Host "Removido." }
Write-Host "tudo certo"
