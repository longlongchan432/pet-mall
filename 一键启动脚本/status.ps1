<#
  宠旅驿站（pet-mall）运行状态
  ------------------------------------------------------------------
  在本目录执行： .\status.ps1
  只读检查，不会启动或停止任何东西。
#>
[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path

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

Write-Host ''
Write-Host '  宠旅驿站 · 运行状态' -ForegroundColor Cyan
Write-Host '  ==================================================' -ForegroundColor DarkGray
Write-Host ''
Write-Host ('  {0,-10} {1,-6} {2,-8} {3}' -f '服务', '端口', '状态', 'PID / 备注') -ForegroundColor DarkGray
Write-Host '  --------------------------------------------------' -ForegroundColor DarkGray

$services = @(
    @{ Name = 'MySQL';    Port = 3306 },
    @{ Name = '后端 API'; Port = 8080 },
    @{ Name = 'AI 导购';  Port = 8082 },
    @{ Name = '商城前端'; Port = 8081 },
    @{ Name = '后台管理'; Port = 8083 },
    @{ Name = '商家中心'; Port = 8084 }
)

foreach ($s in $services) {
    if (Test-Port $s.Port) {
        $procId = Get-PortPid $s.Port
        $procName = ''
        if ($procId) {
            $p = Get-Process -Id $procId -ErrorAction SilentlyContinue
            if ($p) { $procName = $p.ProcessName }
        }
        Write-Host ('  {0,-10} {1,-6} {2,-8} {3}' -f $s.Name, $s.Port, '运行中', ("{0} {1}" -f $procId, $procName)) -ForegroundColor Green
    } else {
        Write-Host ('  {0,-10} {1,-6} {2,-8} {3}' -f $s.Name, $s.Port, '未启动', '-') -ForegroundColor Red
    }
}

Write-Host ''
if (Test-Port 8082) {
    try {
        $h = Invoke-RestMethod -Uri 'http://127.0.0.1:8082/health' -TimeoutSec 3
        Write-Host ("  AI 模型：{0}" -f $h.model) -ForegroundColor DarkGray
    } catch {
        Write-Host '  AI 端口在监听，但 /health 没响应，看 logs\ai.err.log' -ForegroundColor Yellow
    }
}
if (Test-Port 8080) {
    try {
        $null = Invoke-RestMethod -Uri 'http://127.0.0.1:8080/api/product/public/list?page=1&size=1' -TimeoutSec 3
        Write-Host '  后端接口：/api/product/public/list 正常' -ForegroundColor DarkGray
    } catch {
        Write-Host '  后端端口在监听，但接口没响应（可能还在启动），看 logs\backend.out.log' -ForegroundColor Yellow
    }
}

Write-Host ("  日志目录：{0}" -f (Join-Path $ScriptDir 'logs')) -ForegroundColor DarkGray
Write-Host ''
