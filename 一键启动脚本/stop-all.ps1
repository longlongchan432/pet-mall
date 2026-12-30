<#
  宠旅驿站（pet-mall）一键停止
  ------------------------------------------------------------------
  双击「一键停止.bat」，或在本目录执行： .\stop-all.ps1

  参数：
    -IncludeMySQL   连 MySQL 服务一起停（默认不动数据库）

  说明：
    · 按端口找进程并连子进程一起杀（npm.cmd → node、mvn → java 都能带走）
    · 只认 8080/8081/8082/8083/8084 这几个端口，不会误杀别的程序
#>
[CmdletBinding()]
param(
    [switch]$IncludeMySQL
)

$ErrorActionPreference = 'Stop'

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$RunDir    = Join-Path $ScriptDir '.run'

function Get-PortPid {
    param([int]$Port)
    $conn = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($conn) { return $conn.OwningProcess }
    return $null
}

function Stop-Tree {
    param([int]$ProcessId)
    & taskkill.exe /PID $ProcessId /T /F 2>&1 | Out-Null
}

Write-Host ''
Write-Host '  宠旅驿站 · 一键停止' -ForegroundColor Cyan
Write-Host '  ==================================================' -ForegroundColor DarkGray
Write-Host ''

$services = @(
    @{ Name = '商城前端'; Port = 8081; Key = 'web' },
    @{ Name = '后台管理'; Port = 8083; Key = 'admin' },
    @{ Name = '商家中心'; Port = 8084; Key = 'merchant' },
    @{ Name = '后端 API'; Port = 8080; Key = 'backend' },
    @{ Name = 'AI 导购'; Port = 8082; Key = 'ai' }
)

$killed = 0
foreach ($s in $services) {
    $procId = Get-PortPid $s.Port
    if ($procId) {
        Write-Host ("  {0} :{1} 正在停止（PID {2}）…" -f $s.Name, $s.Port, $procId) -ForegroundColor Yellow
        Stop-Tree $procId
        $killed++
    } else {
        # 端口没监听，但 pid 文件可能还留着（启动失败 / 已退出）
        $pidFile = Join-Path $RunDir ("{0}.pid" -f $s.Key)
        if (Test-Path $pidFile) {
            $oldId = (Get-Content $pidFile -ErrorAction SilentlyContinue | Select-Object -First 1)
            if ($oldId -and (Get-Process -Id $oldId -ErrorAction SilentlyContinue)) {
                Write-Host ("  {0} 残留进程 PID {1}，一并结束" -f $s.Name, $oldId) -ForegroundColor Yellow
                Stop-Tree $oldId
                $killed++
            }
        } else {
            Write-Host ("  {0} :{1} 本来就没在跑" -f $s.Name, $s.Port) -ForegroundColor DarkGray
        }
    }
}

# 清理 pid 文件
if (Test-Path $RunDir) {
    Get-ChildItem $RunDir -Filter '*.pid' -ErrorAction SilentlyContinue | Remove-Item -Force -ErrorAction SilentlyContinue
}

if ($IncludeMySQL) {
    $svc = Get-Service | Where-Object { $_.Name -match 'mysql' } | Select-Object -First 1
    if ($svc -and $svc.Status -eq 'Running') {
        try {
            Stop-Service $svc.Name
            Write-Host ("  MySQL 服务 {0} 已停止" -f $svc.Name) -ForegroundColor Yellow
        } catch {
            Write-Host '  停止 MySQL 失败：需要管理员权限' -ForegroundColor Red
        }
    }
}

Start-Sleep -Milliseconds 800
Write-Host ''
$left = @($services | Where-Object { Get-PortPid $_.Port })
if ($left.Count -eq 0) {
    Write-Host '  已全部停止' -ForegroundColor Green
} else {
    Write-Host ("  还有端口没释放：{0}" -f (($left | ForEach-Object { $_.Port }) -join ', ')) -ForegroundColor Red
}
Write-Host ''
