<#
.SYNOPSIS
    LumTrace 性能测试脚本（成员 C / W4 测试交付物）

.DESCRIPTION
    对运行中的 LumTrace-Diagnosis 服务做混合场景并发压测，
    输出总请求数、成功率、QPS、平均/P50/P90/P95/P99 延迟，按场景分解。
    纯 PowerShell 5.1 实现（Runspace 并发 + HttpClient），无需第三方模块。

    默认场景与权重（贴近演示时的真实流量）：
      30%  GET  /api/health               健康检查
      50%  POST /api/diagnosis/submit     分诊提交（规则命中"咽痛伴吞咽困难"）
      10%  GET  /api/drug-food/query      用药禁忌查询（"头孢"命中知识库）
      10%  GET  /api/symptom/list         症状字典列表

.PARAMETER BaseUrl
    服务地址，默认 http://localhost:8080（context-path /api 已内置在场景里）

.PARAMETER Concurrency
    并发线程（Runspace）数，默认 10

.PARAMETER DurationSeconds
    压测时长（秒），默认 30；预热请求不计入统计

.PARAMETER OutFile
    可选：把结果追加写入指定 markdown 文件（如 docs/性能测试结果.md）

.EXAMPLE
    powershell -NoProfile -ExecutionPolicy Bypass -File scripts/perf.ps1 -Concurrency 10 -DurationSeconds 30

.EXAMPLE
    powershell -NoProfile -ExecutionPolicy Bypass -File scripts/perf.ps1 -Concurrency 20 -DurationSeconds 60 -OutFile "docs/性能测试结果.md"
#>
param(
    [string]$BaseUrl = "http://localhost:8080",
    [int]$Concurrency = 10,
    [int]$DurationSeconds = 30,
    [string]$Username = "patient01",
    [string]$Password = "123456",
    [string]$OutFile = ""
)

$ErrorActionPreference = "Stop"
# 控制台统一 UTF-8，避免中文在 GBK 代码页下乱码
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
Add-Type -AssemblyName System.Net.Http

# ---------- 1. 前置检查与登录 ----------
Write-Host "[perf] 目标服务: $BaseUrl" -ForegroundColor Cyan

function Invoke-SimpleHttp {
    param([string]$Method, [string]$Url, [string]$JsonBody = "", [string]$Token = "")
    $client = New-Object System.Net.Http.HttpClient
    $client.Timeout = [TimeSpan]::FromSeconds(10)
    try {
        $req = New-Object System.Net.Http.HttpRequestMessage(([System.Net.Http.HttpMethod]::$Method), $Url)
        if ($Token) {
            $req.Headers.Authorization = New-Object System.Net.Http.Headers.AuthenticationHeaderValue("Bearer", $Token)
        }
        if ($JsonBody) {
            $req.Content = New-Object System.Net.Http.StringContent($JsonBody, [System.Text.Encoding]::UTF8, "application/json")
        }
        $resp = $client.SendAsync($req).GetAwaiter().GetResult()
        $body = $resp.Content.ReadAsStringAsync().GetAwaiter().GetResult()
        return @{ Status = [int]$resp.StatusCode; Body = $body }
    } finally {
        $client.Dispose()
    }
}

$health = Invoke-SimpleHttp -Method "Get" -Url "$BaseUrl/api/health"
if ($health.Status -ne 200) {
    Write-Host "[perf] 服务未就绪（/api/health 返回 $($health.Status)），请先启动服务" -ForegroundColor Red
    exit 1
}
Write-Host "[perf] 健康检查通过" -ForegroundColor Green

$loginBody = "{`"username`":`"$Username`",`"password`":`"$Password`"}"
$login = Invoke-SimpleHttp -Method "Post" -Url "$BaseUrl/api/user/login" -JsonBody $loginBody
if ($login.Status -ne 200 -or $login.Body -notmatch '"token":"([^"]+)"') {
    Write-Host "[perf] 登录失败: $($login.Body)" -ForegroundColor Red
    exit 1
}
$token = $Matches[1]
Write-Host "[perf] 登录成功: $Username" -ForegroundColor Green

# ---------- 2. 预热（不计入统计） ----------
Write-Host "[perf] 预热中（10 次分诊 + 5 次健康检查）..." -ForegroundColor DarkGray
1..10 | ForEach-Object {
    Invoke-SimpleHttp -Method "Post" -Url "$BaseUrl/api/diagnosis/submit" `
        -JsonBody '{"selfDescription":"咽痛伴吞咽困难预热"}' -Token $token | Out-Null
}
1..5 | ForEach-Object { Invoke-SimpleHttp -Method "Get" -Url "$BaseUrl/api/health" | Out-Null }

# ---------- 3. 并发压测 ----------
$deadline = (Get-Date).AddSeconds($DurationSeconds)
$workerScript = {
    param([string]$BaseUrl, [string]$Token, [datetime]$Deadline, [int]$WorkerId)

    Add-Type -AssemblyName System.Net.Http
    $handler = New-Object System.Net.Http.HttpClientHandler
    $handler.MaxConnectionsPerServer = 100
    $client = New-Object System.Net.Http.HttpClient($handler)
    $client.Timeout = [TimeSpan]::FromSeconds(10)
    $rand = New-Object System.Random ($WorkerId * 7919 + 13)
    $list = New-Object System.Collections.Generic.List[object]

    function Send-Request($scenario, $method, $url, $json) {
        $sw = [System.Diagnostics.Stopwatch]::StartNew()
        $status = 0
        $ok = $false
        try {
            $req = New-Object System.Net.Http.HttpRequestMessage(([System.Net.Http.HttpMethod]::$method), $url)
            $req.Headers.Authorization = New-Object System.Net.Http.Headers.AuthenticationHeaderValue("Bearer", $Token)
            if ($json) {
                $req.Content = New-Object System.Net.Http.StringContent($json, [System.Text.Encoding]::UTF8, "application/json")
            }
            $resp = $client.SendAsync($req).GetAwaiter().GetResult()
            $body = $resp.Content.ReadAsStringAsync().GetAwaiter().GetResult()
            $status = [int]$resp.StatusCode
            $ok = ($status -eq 200 -and $body -match '"code":200')
            $resp.Dispose()
            $req.Dispose()
        } catch {
            $status = 0
            $ok = $false
        }
        $sw.Stop()
        [void]$list.Add([pscustomobject]@{
            Scenario = $scenario
            Status   = $status
            Ok       = $ok
            Ms       = [math]::Round($sw.Elapsed.TotalMilliseconds, 2)
        })
    }

    $triageJson = '{"selfDescription":"咽痛伴吞咽困难三天了"}'
    $drugUrl = "$BaseUrl/api/drug-food/query?name=" + [System.Uri]::EscapeDataString("头孢")

    while ((Get-Date) -lt $Deadline) {
        $roll = $rand.Next(100)
        if ($roll -lt 30) {
            Send-Request "健康检查" "Get" "$BaseUrl/api/health" $null
        } elseif ($roll -lt 80) {
            Send-Request "分诊提交" "Post" "$BaseUrl/api/diagnosis/submit" $triageJson
        } elseif ($roll -lt 90) {
            Send-Request "用药禁忌查询" "Get" $drugUrl $null
        } else {
            Send-Request "症状列表" "Get" "$BaseUrl/api/symptom/list" $null
        }
    }

    $client.Dispose()
    return $list.ToArray()
}

Write-Host "[perf] 开始压测: 并发=$Concurrency, 时长=${DurationSeconds}s" -ForegroundColor Cyan
$pool = [RunspaceFactory]::CreateRunspacePool(1, $Concurrency)
$pool.Open()
$jobs = @()
$wallClock = [System.Diagnostics.Stopwatch]::StartNew()

for ($i = 0; $i -lt $Concurrency; $i++) {
    $ps = [PowerShell]::Create()
    $ps.RunspacePool = $pool
    $workerText = $workerScript.ToString()
    $null = $ps.AddScript($workerText).AddArgument($BaseUrl).AddArgument($token).AddArgument($deadline).AddArgument($i)
    $jobs += @{ PS = $ps; Handle = $ps.BeginInvoke() }
}

$all = New-Object System.Collections.Generic.List[object]
foreach ($job in $jobs) {
    $job.PS.EndInvoke($job.Handle) | ForEach-Object { [void]$all.Add($_) }
    $job.PS.Dispose()
}
$wallClock.Stop()
$pool.Close()
$pool.Dispose()

# ---------- 4. 统计 ----------
function Get-LatencyStats {
    param([double[]]$Values)
    if ($Values.Count -eq 0) { return $null }
    $sorted = $Values | Sort-Object
    $n = $sorted.Count
    function P([double]$p) { $sorted[[math]::Min($n - 1, [math]::Floor($n * $p))] }
    [pscustomobject]@{
        Count = $n
        Avg   = [math]::Round(($sorted | Measure-Object -Average).Average, 1)
        P50   = [math]::Round((P 0.50), 1)
        P90   = [math]::Round((P 0.90), 1)
        P95   = [math]::Round((P 0.95), 1)
        P99   = [math]::Round((P 0.99), 1)
        Max   = [math]::Round($sorted[$n - 1], 1)
    }
}

$elapsed = $wallClock.Elapsed.TotalSeconds
$total = $all.Count
$okCount = @($all | Where-Object { $_.Ok }).Count
$failCount = $total - $okCount
$qps = if ($elapsed -gt 0) { [math]::Round($total / $elapsed, 1) } else { 0 }
$successRate = if ($total -gt 0) { [math]::Round($okCount * 100.0 / $total, 2) } else { 0 }

$overall = Get-LatencyStats -Values (($all | ForEach-Object { $_.Ms }) -as [double[]])

Write-Host ""
Write-Host "==== LumTrace 性能测试结果 ====" -ForegroundColor Yellow
Write-Host ("时间     : " + (Get-Date -Format "yyyy-MM-dd HH:mm:ss"))
Write-Host ("目标     : " + $BaseUrl)
Write-Host ("并发/时长: " + $Concurrency + " / " + [math]::Round($elapsed, 1) + "s")
Write-Host ("总请求   : " + $total + "   成功: " + $okCount + "   失败: " + $failCount + "   成功率: " + $successRate + "%")
Write-Host ("QPS      : " + $qps)
Write-Host ("延迟(ms) : Avg=" + $overall.Avg + "  P50=" + $overall.P50 + "  P90=" + $overall.P90 + "  P95=" + $overall.P95 + "  P99=" + $overall.P99 + "  Max=" + $overall.Max)
Write-Host ""
Write-Host "按场景分解:" -ForegroundColor Yellow

$scenarioRows = @()
foreach ($group in ($all | Group-Object Scenario | Sort-Object Name)) {
    $stats = Get-LatencyStats -Values (($group.Group | ForEach-Object { $_.Ms }) -as [double[]])
    $scenarioOk = @($group.Group | Where-Object { $_.Ok }).Count
    $scenarioRows += [pscustomobject]@{
        场景   = $group.Name
        请求数 = $group.Count
        成功率 = [math]::Round($scenarioOk * 100.0 / $group.Count, 2)
        Avg    = $stats.Avg
        P50    = $stats.P50
        P90    = $stats.P90
        P95    = $stats.P95
        P99    = $stats.P99
        Max    = $stats.Max
    }
}
$scenarioRows | Format-Table -AutoSize | Out-String -Width 200 | Write-Host

# ---------- 5. 可选：写入 markdown ----------
if ($OutFile) {
    $lines = New-Object System.Collections.Generic.List[string]
    $lines.Add("")
    $lines.Add("### 压测记录 " + (Get-Date -Format "yyyy-MM-dd HH:mm:ss"))
    $lines.Add("")
    $lines.Add("| 项 | 值 |")
    $lines.Add("|---|---|")
    $lines.Add("| 目标 | $BaseUrl |")
    $lines.Add("| 并发 / 有效时长 | $Concurrency / $([math]::Round($elapsed, 1))s |")
    $lines.Add("| 总请求 / 成功 / 失败 | $total / $okCount / $failCount |")
    $lines.Add("| 成功率 | $successRate% |")
    $lines.Add("| QPS | $qps |")
    $lines.Add("| 延迟 Avg / P50 / P90 / P95 / P99 / Max (ms) | $($overall.Avg) / $($overall.P50) / $($overall.P90) / $($overall.P95) / $($overall.P99) / $($overall.Max) |")
    $lines.Add("")
    $lines.Add("| 场景 | 请求数 | 成功率% | Avg | P50 | P90 | P95 | P99 | Max |")
    $lines.Add("|---|---|---|---|---|---|---|---|---|")
    foreach ($row in $scenarioRows) {
        $lines.Add("| $($row.场景) | $($row.请求数) | $($row.成功率) | $($row.Avg) | $($row.P50) | $($row.P90) | $($row.P95) | $($row.P99) | $($row.Max) |")
    }
    Add-Content -Path $OutFile -Value $lines -Encoding UTF8
    Write-Host "[perf] 结果已追加写入: $OutFile" -ForegroundColor Green
}
