<#
.SYNOPSIS
    LumTrace 断网降级走查脚本（成员 C / W4 验收交付物）

.DESCRIPTION
    对运行中的服务执行「断网降级」一键切换走查，覆盖说明书 4.6 要求的四大链路：
      1. 用户登录    —— 离线不影响本地鉴权链路
      2. 功能一 分诊 —— 规则命中仍返回 RULE；未命中 NONE 兜底，不报 500
      3. 功能四 用药 —— 知识库命中仍返回 KB；未命中返回 NONE + 离线话术
      4. AI 冒烟     —— 离线时明确返回 success=false，不发起外部请求
    最后恢复在线并复核状态，结果追加写入 markdown 走查记录。

.PARAMETER BaseUrl
    服务地址，默认 http://localhost:8080

.PARAMETER OutFile
    走查记录文件，默认 docs/断网降级走查记录.md（相对当前工作目录）

.EXAMPLE
    powershell -NoProfile -ExecutionPolicy Bypass -File scripts/offline-drill.ps1
#>
param(
    [string]$BaseUrl = "http://localhost:8080",
    [string]$Username = "patient01",
    [string]$Password = "123456",
    [string]$OutFile = "docs/断网降级走查记录.md"
)

$ErrorActionPreference = "Stop"
# 控制台统一 UTF-8，避免中文在 GBK 代码页下乱码
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
Add-Type -AssemblyName System.Net.Http

$token = ""
$script:results = New-Object System.Collections.Generic.List[object]

function Invoke-Api {
    param([string]$Method, [string]$Path, [string]$JsonBody = "")
    $client = New-Object System.Net.Http.HttpClient
    $client.Timeout = [TimeSpan]::FromSeconds(15)
    try {
        $req = New-Object System.Net.Http.HttpRequestMessage(([System.Net.Http.HttpMethod]::$Method), "$BaseUrl$Path")
        if ($token) {
            $req.Headers.Authorization = New-Object System.Net.Http.Headers.AuthenticationHeaderValue("Bearer", $token)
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

function Check {
    param([string]$Id, [string]$Name, [scriptblock]$Probe)
    $ok = $false
    $detail = ""
    try {
        $r = & $Probe
        $ok = [bool]$r.Ok
        $detail = [string]$r.Detail
    } catch {
        $ok = $false
        $detail = "异常: " + $_.Exception.Message
    }
    $tag = if ($ok) { "PASS" } else { "FAIL" }
    $color = if ($ok) { "Green" } else { "Red" }
    Write-Host ("[{0}] {1} {2}  {3}" -f $tag, $Id, $Name, $detail) -ForegroundColor $color
    [void]$script:results.Add([pscustomobject]@{ Id = $Id; Name = $Name; Ok = $ok; Detail = $detail })
}

Write-Host "[offline-drill] 目标服务: $BaseUrl" -ForegroundColor Cyan

# ---------- 基线：登录 ----------
$login = Invoke-Api -Method "Post" -Path "/api/user/login" -JsonBody "{`"username`":`"$Username`",`"password`":`"$Password`"}"
if ($login.Body -match '"token":"([^"]+)"') { $token = $Matches[1] }

Check "OFF-01" "用户登录（本地鉴权链路）" {
    if ($token) { @{ Ok = $true; Detail = "token 已签发" } }
    else { @{ Ok = $false; Detail = $login.Body } }
}

# ---------- 一键切离线 ----------
$off = Invoke-Api -Method "Post" -Path "/api/ai/offline?on=true"
Check "OFF-02" "一键切换离线模式" {
    $ok = ($off.Status -eq 200 -and $off.Body -match '"offlineMode":true')
    @{ Ok = $ok; Detail = if ($ok) { "offlineMode=true" } else { $off.Body } }
}

Check "OFF-03" "状态自检：LLM 不可用、规则引擎在位" {
    $st = Invoke-Api -Method "Get" -Path "/api/ai/status"
    $ok = ($st.Body -match '"llmAvailable":false' -and $st.Body -match '"engine":"RULE"')
    $ruleOk = $st.Body -match '"deptRules":(\d+)' -and [int]$Matches[1] -ge 60
    @{ Ok = ($ok -and $ruleOk); Detail = if ($ok) { "llmAvailable=false, engine=RULE, 规则库≥60 条" } else { $st.Body } }
}

# ---------- 功能一：分诊 ----------
Check "OFF-04" "分诊-规则命中（离线仍出科室，含红旗）" {
    $r = Invoke-Api -Method "Post" -Path "/api/diagnosis/submit" -JsonBody '{"selfDescription":"咽痛伴吞咽困难两天了"}'
    $ok = ($r.Status -eq 200 -and $r.Body -match '"deptName":"耳鼻喉科"' -and $r.Body -match '"engine":"RULE"' -and $r.Body -match '"offlineMode":true' -and $r.Body -match '"redFlag":true')
    @{ Ok = $ok; Detail = if ($ok) { "耳鼻喉科 / RULE / redFlag=true / offlineMode=true" } else { $r.Body } }
}

Check "OFF-05" "分诊-未命中（NONE 兜底引导导诊，不 500）" {
    $r = Invoke-Api -Method "Post" -Path "/api/diagnosis/submit" -JsonBody '{"selfDescription":"最近总是丢三落四"}'
    $ok = ($r.Status -eq 200 -and $r.Body -match '"engine":"NONE"' -and $r.Body -match '"deptName":null' `
            -and $r.Body -match '"suggestion":"[^"]*导诊' -and $r.Body -match '"recordId":\d+')
    @{ Ok = $ok; Detail = if ($ok) { "engine=NONE，建议含「导诊」，已落库" } else { $r.Body } }
}

# ---------- 功能四：用药禁忌 ----------
Check "OFF-06" "用药-知识库命中（离线仍返回 KB）" {
    $r = Invoke-Api -Method "Get" -Path ("/api/drug-food/query?name=" + [System.Uri]::EscapeDataString("头孢"))
    $ok = ($r.Status -eq 200 -and $r.Body -match '"source":"KB"' -and $r.Body -match '"offlineMode":true')
    @{ Ok = $ok; Detail = if ($ok) { "头孢 → 头孢类抗生素 / KB" } else { $r.Body } }
}

Check "OFF-07" "用药-未命中（NONE 兜底 + 离线话术，不调大模型）" {
    $r = Invoke-Api -Method "Get" -Path ("/api/drug-food/query?name=" + [System.Uri]::EscapeDataString("维生素Z"))
    $ok = ($r.Status -eq 200 -and $r.Body -match '"source":"NONE"' -and $r.Body -match '"tip":"[^"]*药师')
    @{ Ok = $ok; Detail = if ($ok) { "source=NONE，提示咨询药师" } else { $r.Body } }
}

# ---------- AI 冒烟：离线必须拒绝外呼 ----------
Check "OFF-08" "AI 冒烟-离线时拒绝外部请求" {
    $r = Invoke-Api -Method "Get" -Path "/api/ai/smoke?text=hello"
    $ok = ($r.Status -eq 200 -and $r.Body -match '"success":false' -and $r.Body -match '"error":"[^"]*离线')
    @{ Ok = $ok; Detail = if ($ok) { "success=false，error 提示离线" } else { $r.Body } }
}

# ---------- 恢复在线 ----------
$on = Invoke-Api -Method "Post" -Path "/api/ai/offline?on=false"
Check "OFF-09" "恢复在线模式" {
    $ok = ($on.Status -eq 200 -and $on.Body -match '"offlineMode":false')
    @{ Ok = $ok; Detail = if ($ok) { "offlineMode=false" } else { $on.Body } }
}

Check "OFF-10" "在线分诊回归（状态回传正确）" {
    $r = Invoke-Api -Method "Post" -Path "/api/diagnosis/submit" -JsonBody '{"selfDescription":"腹泻两天了"}'
    $ok = ($r.Status -eq 200 -and $r.Body -match '"deptName":"消化内科"' -and $r.Body -match '"offlineMode":false')
    @{ Ok = $ok; Detail = if ($ok) { "消化内科 / offlineMode=false" } else { $r.Body } }
}

# ---------- 汇总与落盘 ----------
$pass = @($script:results | Where-Object { $_.Ok }).Count
$total = $script:results.Count
Write-Host ""
Write-Host ("==== 断网降级走查: {0}/{1} 通过 ====" -f $pass, $total) -ForegroundColor $(if ($pass -eq $total) { "Green" } else { "Red" })

$lines = New-Object System.Collections.Generic.List[string]
$lines.Add("")
$lines.Add("### 走查记录 " + (Get-Date -Format "yyyy-MM-dd HH:mm:ss"))
$lines.Add("")
$lines.Add("| 编号 | 检查项 | 结果 | 证据 |")
$lines.Add("|---|---|---|---|")
foreach ($r in $script:results) {
    $tag = if ($r.Ok) { "PASS" } else { "FAIL" }
    $lines.Add("| $($r.Id) | $($r.Name) | $tag | $($r.Detail) |")
}
$lines.Add("")
$lines.Add("汇总：$pass / $total 通过" + $(if ($pass -eq $total) { "，断网降级链路可用。" } else { "，存在失败项需排查。" }))
Add-Content -Path $OutFile -Value $lines -Encoding UTF8
Write-Host "[offline-drill] 走查记录已追加写入: $OutFile" -ForegroundColor Green

if ($pass -ne $total) { exit 1 }
