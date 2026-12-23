# 개발 PC에서 Mac mini의 Ollama를 쓰기 위한 SSH 터널 (Windows PowerShell 5.1)
# 사용: powershell -ExecutionPolicy RemoteSigned -File tools\ollama\Connect-Ollama.ps1
#       -Check를 붙이면 접속하지 않고 준비 상태만 확인한다.
# PuTTY 창을 닫으면 터널과 VPN 연결을 정리한다. DB 접속 자동판과 동시에 쓰지 않는다.
param(
    [string]$Peer = 'mpx-server',   # NetBird에 등록된 Mac mini 이름
    [switch]$Check
)
$ErrorActionPreference = 'Stop'
$port = 11434
$netbird = "$env:ProgramFiles\NetBird\netbird.exe"
$putty = "$env:ProgramFiles\PuTTY\putty.exe"

function Get-VpnStatus { & $netbird status --json | Out-String | ConvertFrom-Json }

foreach ($exe in $netbird, $putty) {
    if (-not (Test-Path -LiteralPath $exe)) { throw "프로그램이 없습니다: $exe" }
}
if (Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue) {
    throw "이 PC의 $port 포트를 이미 다른 프로그램이 쓰고 있습니다."
}
$status = (Get-VpnStatus).daemonStatus
if ($status -eq 'Connected') { throw 'NetBird가 이미 연결되어 있습니다. DB 접속 등 기존 작업을 먼저 끝내세요.' }
if ($status -in 'NeedsLogin', 'LoginFailed') { throw 'NetBird 로그인이 필요합니다. NetBird 앱에서 로그인한 뒤 연결을 끊고 다시 실행하세요.' }
Write-Host "준비 확인 완료 (NetBird: $status)"
if ($Check) { return }

$gui = $null
try {
    # DB 접속 자동판과 같은 옵션: 이 PC의 DNS와 경로를 바꾸지 않는다
    & $netbird up --disable-dns --disable-client-routes --disable-server-routes --disable-auto-connect `
        --allow-server-ssh=false --allow-server-vnc=false --no-browser
    if ($LASTEXITCODE -ne 0) { throw 'NetBird 연결에 실패했습니다.' }

    $address = $null
    for ($i = 0; $i -lt 15 -and -not $address; $i++) {
        $found = @((Get-VpnStatus).peers.details | Where-Object { $_ -and ($_.fqdn -split '\.')[0] -eq $Peer })
        if ($found.Count -eq 1) { $address = ([string]$found[0].netbirdIp -split '/')[0] }
        if (-not $address) { Start-Sleep -Seconds 2 }
    }
    if (-not $address) { throw "NetBird에서 $Peer 장치를 찾지 못했습니다." }

    # 처음 보는 서버에는 접속하지 않는다
    $keys = Get-Item 'HKCU:\Software\SimonTatham\PuTTY\SshHostKeys' -ErrorAction SilentlyContinue
    if (-not $keys -or -not ($keys.Property -like "*@22:$address")) {
        throw 'Mac mini의 서버 키가 PuTTY에 등록되어 있지 않습니다. 서버를 먼저 확인하세요.'
    }

    Write-Host 'PuTTY 창에 Mac 사용자 이름과 비밀번호를 입력하세요. 서버 키 경고가 뜨면 취소하세요.'
    $gui = Start-Process -FilePath $putty -PassThru -ArgumentList @(
        '-ssh', '-2', '-P', '22', '-noagent', '-a', '-x', '-N',
        '-L', "127.0.0.1:${port}:127.0.0.1:${port}", $address)

    $version = $null
    $deadline = (Get-Date).AddMinutes(3)
    while (-not $version -and -not $gui.HasExited -and (Get-Date) -lt $deadline) {
        Start-Sleep -Seconds 2
        try { $version = (Invoke-RestMethod "http://127.0.0.1:$port/api/version" -TimeoutSec 5).version } catch { }
    }
    if (-not $version) { throw 'Ollama가 응답하지 않습니다. 로그인 실패, Ollama 중지, SSH 포워딩 제한 중 하나일 수 있습니다.' }

    Write-Host "연결 성공: Ollama $version (http://127.0.0.1:$port)" -ForegroundColor Green
    Write-Host '끝내려면 PuTTY 창을 닫으세요. 이 창은 먼저 닫지 마세요.'
    $gui.WaitForExit()
}
finally {
    if ($gui -and -not $gui.HasExited) { $gui.Kill() }
    & $netbird down
    Write-Host 'VPN 연결 해제를 요청했습니다.'
}
