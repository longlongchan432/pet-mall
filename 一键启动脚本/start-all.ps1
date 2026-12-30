<#
  宠旅驿站（pet-mall）一键启动
  ------------------------------------------------------------------
  双击「一键启动.bat」，或在本目录执行： .\start-all.ps1

  参数：
    -NoBrowser   启动完不自动打开商城页面
    -Reload      AI 服务开 --reload（改 .py 自动生效，进程会多一个）

  说明：
    · 已经占着端口的服务会跳过，不会重复启动（IDE 里已经在跑也认）
    · 每个服务的输出写到 logs\<服务>.out.log / .err.log
    · 停止：双击「一键停止.bat」或 .\stop-all.ps1
#>
[CmdletBinding()]
param(
    [switch]$NoBrowser,
    [switch]$Reload
)

$ErrorActionPreference = 'Stop'

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$Root      = Split-Path -Parent $ScriptDir
$LogDir    = Join-Path $ScriptDir 'logs'
$RunDir    = Join-Path $ScriptDir '.run'

foreach ($d in @($LogDir, $RunDir)) {
    if (-not (Test-Path $d)) { New-Item -ItemType Directory -Path $d -Force | Out-Null }
}

# 本机固定路径；不存在就退回 PATH 上的命令
$Mvn    = if (Test-Path 'D:\Dev\apache-maven-3.9.4\bin\mvn.cmd') { 'D:\Dev\apache-maven-3.9.4\bin\mvn.cmd' } else { 'mvn.cmd' }
$Npm    = if (Test-Path 'D:\Dev\nodejs\npm.cmd')          { 'D:\Dev\nodejs\npm.cmd' }           else { 'npm.cmd' }
$Python = if (Test-Path 'D:\Dev\miniconda3\python.exe')   { 'D:\Dev\miniconda3\python.exe' }    else { 'python.exe' }

function Test-Port {
    param([int]$Port)
    $client = New-Object Net.Sockets.TcpClient
    try {
        $iar = $client.BeginConnect('127.0.0.1', $Port, $null, $null)
        if (-not $iar.AsyncWaitHandle.WaitOne(300)) { return $false }
        $client.EndConnect($iar)
        return $true
    } catch {
        return $false
    } finally {
        $client.Close()
    }
}

function Get-PortPid {
    param([int]$Port)
    $conn = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($conn) { return $conn.OwningProcess }
    return $null
}

function Start-App {
    param(
        [string]$Name,
        [string]$FilePath,
        [string[]]$Arguments,
        [string]$WorkDir
    )
    $out = Join-Path $LogDir "$Name.out.log"
    $err = Join-Path $LogDir "$Name.err.log"
    foreach ($f in @($out, $err)) {
        if (Test-Path $f) { Remove-Item $f -Force -ErrorAction SilentlyContinue }
    }
    $p = Start-Process -FilePath $FilePath -ArgumentList $Arguments -WorkingDirectory $WorkDir `
        -RedirectStandardOutput $out -RedirectStandardError $err -PassThru -WindowStyle Hidden
    Set-Content -Path (Join-Path $RunDir "$Name.pid") -Value $p.Id -Encoding ascii
    Write-Host ("      已拉起 {0}（PID {1}）" -f $Name, $p.Id) -ForegroundColor DarkGray
}

function Wait-Port {
    param([string]$Name, [int]$Port, [int]$TimeoutSec)
    $sw = [Diagnostics.Stopwatch]::StartNew()
    while ($sw.Elapsed.TotalSeconds -lt $TimeoutSec) {
        if (Test-Port $Port) {
            Write-Host ("      就绪 :{0}（{1:N0}s）" -f $Port, $sw.Elapsed.TotalSeconds) -ForegroundColor Green
            return $true
        }
        Start-Sleep -Milliseconds 800
    }
    Write-Host ("      {0} 秒内没起来，末尾日志：" -f $TimeoutSec) -ForegroundColor Red
    $log = Join-Path $LogDir "$Name.out.log"
    if (Test-Path $log) {
        Get-Content $log -Tail 15 | ForEach-Object { Write-Host "      | $_" -ForegroundColor DarkGray }
    }
    $elog = Join-Path $LogDir "$Name.err.log"
    if (Test-Path $elog) {
        Get-Content $elog -Tail 15 | ForEach-Object { Write-Host "      ! $_" -ForegroundColor DarkRed }
    }
    return $false
}

function Show-Skip {
    param([string]$Label, [int]$Port)
    $procId = Get-PortPid $Port
    Write-Host ("      {0} 已在运行 :{1}（PID {2}），跳过" -f $Label, $Port, $procId) -ForegroundColor Yellow
}

Write-Host ''
Write-Host '  宠旅驿站 · 一键启动' -ForegroundColor Cyan
Write-Host '  ==================================================' -ForegroundColor DarkGray
Write-Host ("  项目目录：{0}" -f $Root) -ForegroundColor DarkGray
Write-Host ''

# ── 1/6 MySQL ────────────────────────────────────────────────────────
Write-Host '[1/6] MySQL' -ForegroundColor White
if (Test-Port 3306) {
    Write-Host '      MySQL 已在运行 :3306' -ForegroundColor Green
} else {
    $svc = Get-Service | Where-Object { $_.Name -match 'mysql' } | Select-Object -First 1
    if ($svc) {
        Write-Host ("      服务 {0} 未监听，尝试启动…" -f $svc.Name) -ForegroundColor Yellow
        try {
            Start-Service $svc.Name
            Wait-Port 'mysql' 3306 30 | Out-Null
        } catch {
            Write-Host '      启动失败：需要管理员权限，请手动启动 MySQL 服务' -ForegroundColor Red
        }
    } else {
        Write-Host '      找不到 MySQL 服务，且 3306 没有监听，请手动启动数据库' -ForegroundColor Red
    }
}

# ── 2/6 后端 API ─────────────────────────────────────────────────────
Write-Host '[2/6] 后端 API :8080' -ForegroundColor White
if (Test-Port 8080) {
    Show-Skip '后端' 8080
} else {
    # 本地开发走 local 存储：没有那台 Ubuntu 文件服务器时 sftp 会启动失败
    $env:FILE_STORAGE_TYPE = 'local'
    $env:FILE_UPLOAD_PATH  = (Join-Path $Root 'petmall\upload') + '\'
    Start-App 'backend' $Mvn @('spring-boot:run') (Join-Path $Root 'backend')
    Wait-Port 'backend' 8080 180 | Out-Null
}

# ── 3/6 AI 导购 ──────────────────────────────────────────────────────
Write-Host '[3/6] AI 导购 :8082' -ForegroundColor White
if (Test-Port 8082) {
    Show-Skip 'AI' 8082
} else {
    $aiArgs = @('-m', 'uvicorn', 'main:app', '--host', '127.0.0.1', '--port', '8082')
    if ($Reload) { $aiArgs += '--reload' }
    Start-App 'ai' $Python $aiArgs (Join-Path $Root 'ai-service')
    Wait-Port 'ai' 8082 60 | Out-Null
}

# ── 4/6 商城前端 ─────────────────────────────────────────────────────
Write-Host '[4/6] 商城前端 :8081' -ForegroundColor White
if (Test-Port 8081) {
    Show-Skip '商城' 8081
} else {
    Start-App 'web' $Npm @('run', 'serve') (Join-Path $Root 'frontend')
}

# ── 5/6 后台管理（仅管理员）───────────────────────────────────────────
Write-Host '[5/6] 后台管理 :8083' -ForegroundColor White
if (Test-Port 8083) {
    Show-Skip '后台' 8083
} else {
    Start-App 'admin' $Npm @('run', 'serve') (Join-Path $Root 'admin')
}

# ── 6/6 商家中心（仅商家）───────────────────────────────────────────
Write-Host '[6/6] 商家中心 :8084' -ForegroundColor White
if (Test-Port 8084) {
    Show-Skip '商家' 8084
} else {
    Start-App 'merchant' $Npm @('run', 'serve') (Join-Path $Root 'merchant')
}

# 三个前端等最后一起等（vue-cli 首次编译要几十秒）
if (-not (Test-Port 8081)) { Wait-Port 'web' 8081 240 | Out-Null }
if (-not (Test-Port 8083)) { Wait-Port 'admin' 8083 240 | Out-Null }
if (-not (Test-Port 8084)) { Wait-Port 'merchant' 8084 240 | Out-Null }

Write-Host ''
Write-Host '  ==================================================' -ForegroundColor DarkGray
Write-Host '  启动结果' -ForegroundColor Cyan
$rows = @(
    @{ Name = '商城前端'; Port = 8081; Url = 'http://localhost:8081' },
    @{ Name = '后台管理'; Port = 8083; Url = 'http://localhost:8083' },
    @{ Name = '商家中心'; Port = 8084; Url = 'http://localhost:8084' },
    @{ Name = '后端 API'; Port = 8080; Url = 'http://localhost:8080/api' },
    @{ Name = 'AI 导购'; Port = 8082; Url = 'http://localhost:8082/health' },
    @{ Name = 'MySQL';    Port = 3306; Url = 'localhost:3306' }
)
foreach ($r in $rows) {
    if (Test-Port $r.Port) {
        Write-Host ("  [OK] {0,-8} {1}" -f $r.Name, $r.Url) -ForegroundColor Green
    } else {
        Write-Host ("  [--] {0,-8} 未启动" -f $r.Name) -ForegroundColor Red
    }
}
Write-Host ''
Write-Host ("  日志目录：{0}" -f $LogDir) -ForegroundColor DarkGray
Write-Host '  停止服务：双击「一键停止.bat」' -ForegroundColor DarkGray
Write-Host ''

if (-not $NoBrowser -and (Test-Port 8081)) {
    Start-Process 'http://localhost:8081'
}
