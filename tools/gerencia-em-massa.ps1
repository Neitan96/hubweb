<#
Envia uma configuração, um comando ou um APK a vários aparelhos pela gerência na rede, em paralelo, e grava um relatório CSV.

  .\tools\gerencia-em-massa.ps1 -Aparelhos 192.168.0.21,192.168.0.22 -Comando '{"tipo":"recarregarLista"}'
  .\tools\gerencia-em-massa.ps1 -Aparelhos .\ips.txt -Configuracao .\lista.json
  .\tools\gerencia-em-massa.ps1 -Aparelhos .\ips.txt -Apk .\HubWeb.apk
  .\tools\gerencia-em-massa.ps1 -Aparelhos .\ips.txt -Estado

O token da API vem da variável HUBWEB_TOKEN ou é pedido na hora (não aparece no histórico do terminal).
ips.txt: um endereço por linha (aceita ip:porta; linhas com # são ignoradas).
Vai por HTTPS. O certificado é do próprio aparelho, então passe -AceitarCertificado (só em rede confiável).
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)][string[]]$Aparelhos,
    [string]$Comando, [string]$Configuracao, [string]$Apk, [switch]$Estado,
    [int]$Porta = 8780, [int]$Paralelos = 10,
    # Só para aparelhos com "https": false: a senha e os dados vão abertos na rede.
    [switch]$Http,
    # Com o certificado do próprio aparelho não há como conferir quem responde: use só em rede confiável.
    [switch]$AceitarCertificado,
    [string]$Relatorio = "gerencia-relatorio.csv"
)
$ErrorActionPreference = 'Stop'
$pedidos = @([bool]$Comando, [bool]$Configuracao, [bool]$Apk, [bool]$Estado) | Where-Object { $_ }
if (@($pedidos).Count -ne 1) { throw 'Escolha um: -Comando, -Configuracao, -Apk ou -Estado.' }

$ips = @(foreach ($a in $Aparelhos) { if (Test-Path -LiteralPath $a -PathType Leaf) { Get-Content -LiteralPath $a } else { $a } }) |
    ForEach-Object { $_.Trim() } | Where-Object { $_ -and -not $_.StartsWith('#') } | Select-Object -Unique
if (-not $ips) { throw 'Nenhum aparelho informado.' }

$token = $env:HUBWEB_TOKEN
if (-not $token) {
    $seguro = Read-Host 'Token da API' -AsSecureString
    $token = (New-Object System.Net.NetworkCredential('', $seguro)).Password
}

$metodo = 'POST'; $arquivo = $null; $corpo = $null
if ($Estado) { $rota = 'estado'; $metodo = 'GET' }
elseif ($Apk) { $rota = 'app'; $metodo = 'PUT'; $arquivo = (Resolve-Path -LiteralPath $Apk).Path }
elseif ($Configuracao) {
    $texto = [IO.File]::ReadAllText((Resolve-Path -LiteralPath $Configuracao).Path)
    $null = $texto | ConvertFrom-Json # para antes de enviar se o JSON estiver quebrado
    $rota = 'configuracao/aplicar'; $corpo = @{ texto = $texto } | ConvertTo-Json -Compress
}
else {
    $c = $Comando | ConvertFrom-Json
    # O mesmo id em todos: repetir o envio não executa duas vezes no mesmo aparelho.
    if (-not $c.id) { $c | Add-Member -NotePropertyName id -NotePropertyValue ('massa-' + [guid]::NewGuid()) }
    $rota = 'comandos'; $corpo = $c | ConvertTo-Json -Compress -Depth 10
}

if (-not $Http) {
    [Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12
    if ($AceitarCertificado) {
        Add-Type 'public static class HubWebCert { public static void Aceitar() { System.Net.ServicePointManager.ServerCertificateValidationCallback = (a, b, c, d) => true; } }'
        [HubWebCert]::Aceitar()
    }
}
[Net.ServicePointManager]::DefaultConnectionLimit = 100
[Net.ServicePointManager]::Expect100Continue = $false

$tarefa = {
    param($ip, $porta, $esquema, $rota, $metodo, $token, $corpo, $arquivo)
    $destino = if ($ip -match ':\d+$') { $ip } else { "${ip}:$porta" }
    $ok = $false; $detalhe = ''
    try {
        $r = [Net.HttpWebRequest]::Create("${esquema}://$destino/api/v1/$rota")
        $r.Method = $metodo; $r.Proxy = $null; $r.KeepAlive = $false; $r.AllowAutoRedirect = $false
        $r.Timeout = if ($arquivo) { 600000 } else { 20000 }; $r.ReadWriteTimeout = $r.Timeout
        $r.Headers['Authorization'] = "Bearer $token"
        if ($arquivo) {
            $f = [IO.File]::OpenRead($arquivo)
            try { $r.ContentLength = $f.Length; $r.AllowWriteStreamBuffering = $false; $s = $r.GetRequestStream(); $f.CopyTo($s); $s.Close() } finally { $f.Close() }
        }
        elseif ($corpo) {
            $b = [Text.Encoding]::UTF8.GetBytes($corpo); $r.ContentType = 'application/json'; $r.ContentLength = $b.Length
            $s = $r.GetRequestStream(); $s.Write($b, 0, $b.Length); $s.Close()
        }
        $resp = $r.GetResponse(); $txt = (New-Object IO.StreamReader($resp.GetResponseStream(), [Text.Encoding]::UTF8)).ReadToEnd(); $resp.Close()
        $o = $txt | ConvertFrom-Json; $ok = $true
        if ($rota -eq 'estado') { $detalhe = "$($o.aparelho.nome) | app $($o.versaoApp) | bateria $($o.saude.bateriaPercentual)% | lista $($o.fonte.modo) $($o.fonte.aplicadaEm)" }
        elseif ($o.resultados) {
            $x = $o.resultados[0]; $detalhe = if ($x.resultado) { $x.resultado } else { $x.estado }
            $ok = $x.estado -eq 'agendado' -or $x.resultado -in 'ok', 'verificando', 'aguardando leitura'
        }
        else { $detalhe = 'ok' }
    }
    catch {
        $e = $_.Exception; while ($e.InnerException -and $e -isnot [Net.WebException]) { $e = $e.InnerException }
        $detalhe = $e.Message
        if ($e -is [Net.WebException] -and $e.Response) {
            try { $detalhe = ((New-Object IO.StreamReader($e.Response.GetResponseStream(), [Text.Encoding]::UTF8)).ReadToEnd() | ConvertFrom-Json).erro } catch { }
        }
    }
    [pscustomobject]@{ Aparelho = $ip; Certo = $ok; Detalhe = $detalhe; Hora = (Get-Date -Format 's') }
}

$pool = [runspacefactory]::CreateRunspacePool(1, [Math]::Max(1, [Math]::Min($Paralelos, 50))); $pool.Open()
$esquema = if ($Http) { 'http' } else { 'https' }
$emCurso = foreach ($ip in $ips) {
    $ps = [powershell]::Create(); $ps.RunspacePool = $pool
    foreach ($v in $tarefa, $ip, $Porta, $esquema, $rota, $metodo, $token, $corpo, $arquivo) { if ($v -is [scriptblock]) { $null = $ps.AddScript($v) } else { $null = $ps.AddArgument($v) } }
    [pscustomobject]@{ Ps = $ps; Fim = $ps.BeginInvoke() }
}
$resultado = foreach ($t in $emCurso) { $t.Ps.EndInvoke($t.Fim); $t.Ps.Dispose() }
$pool.Close()
$resultado | Format-Table -AutoSize -Wrap | Out-Host
$resultado | Export-Csv -LiteralPath $Relatorio -NoTypeInformation -Encoding UTF8 -Delimiter ';'
$falhas = @($resultado | Where-Object { -not $_.Certo }).Count
Write-Host "$(@($resultado).Count - $falhas) certo(s), $falhas com falha. Relatório: $Relatorio"
if ($falhas) { exit 1 }
