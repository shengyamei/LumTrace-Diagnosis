# LumTrace 全链路冒烟脚本（W2 联调 / 验收留证）
#
# 前置条件：
#   1) MySQL 已建库并导入：db/schema.sql + db/seed/*.sql（草稿数据）
#   2) 后端已启动：.\mvnw.cmd spring-boot:run
#   3) 示例账号 patient01 / 123456 可登录
#
# 用法：
#   .\scripts\smoke.ps1
#   .\scripts\smoke.ps1 -BaseUrl http://localhost:8080/api -Username patient01 -Password 123456
#   .\scripts\smoke.ps1 -SkipAi        # 跳过 /ai/smoke 的大模型调用（无 Key 时也可跑）
#
# 输出：每步 PASS / WARN / FAIL，末尾汇总；有 FAIL 时退出码为 1。

param(
    [string]$BaseUrl = "http://localhost:8080/api",
    [string]$Username = "patient01",
    [string]$Password = "123456",
    [switch]$SkipAi
)

$ErrorActionPreference = "Stop"
$ProgressPreference = "SilentlyContinue"
# 控制台统一 UTF-8，避免中文在 GBK 代码页下乱码
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
$results = New-Object System.Collections.Generic.List[object]

function Add-Result {
    param([string]$Status, [string]$Name, [string]$Detail)
    $color = switch ($Status) {
        "PASS" { "Green" }
        "WARN" { "Yellow" }
        "FAIL" { "Red" }
        default { "Gray" }
    }
    Write-Host ("[{0}] {1}  {2}" -f $Status, $Name, $Detail) -ForegroundColor $color
    $results.Add([pscustomobject]@{ Status = $Status; Name = $Name; Detail = $Detail })
}

function Invoke-LumTrace {
    param([string]$Method, [string]$Path, [string]$Token, $Body)
    $headers = @{}
    if ($Token) { $headers["Authorization"] = "Bearer $Token" }
    $req = @{
        Method          = $Method
        Uri             = "$BaseUrl$Path"
        Headers         = $headers
        TimeoutSec      = 30
        UseBasicParsing = $true
    }
    if ($null -ne $Body) {
        $json = $Body | ConvertTo-Json -Depth 6 -Compress
        $req["ContentType"] = "application/json; charset=utf-8"
        $req["Body"] = [System.Text.Encoding]::UTF8.GetBytes($json)
    }
    # PS 5.1 对无 charset 的 JSON 响应默认按 Latin-1 解码（中文乱码），这里取原始字节按 UTF-8 解码
    $resp = Invoke-WebRequest @req
    $text = [System.Text.Encoding]::UTF8.GetString($resp.RawContentStream.ToArray())
    return ($text | ConvertFrom-Json)
}

# 执行一步并断言：脚本块内 throw 即视为失败
function Step {
    param([string]$Name, [scriptblock]$Action)
    try {
        $data = & $Action
        Add-Result "PASS" $Name ""
        return $data
    } catch {
        Add-Result "FAIL" $Name $_.Exception.Message
        return $null
    }
}

function Assert-ApiOk {
    param($Resp, [string]$StepName)
    if ($null -eq $Resp) { throw "响应为空" }
    if ($Resp.code -ne 200) { throw ("code={0} message={1}" -f $Resp.code, $Resp.message) }
}

Write-Host ""
Write-Host "=== LumTrace 冒烟开始：$BaseUrl ===" -ForegroundColor Cyan

# 1. 健康检查（免登录）
$health = Step "健康检查 GET /health" {
    $r = Invoke-LumTrace -Method GET -Path "/health"
    Assert-ApiOk $r
    $r.data
}

# 2. 登录
$login = Step "登录 POST /user/login ($Username)" {
    $r = Invoke-LumTrace -Method POST -Path "/user/login" -Body @{ username = $Username; password = $Password }
    Assert-ApiOk $r
    if (-not $r.data.token) { throw "未返回 token" }
    $r.data
}

if (-not $login) {
    Add-Result "FAIL" "后续步骤" "登录失败，无法继续；请先确认 MySQL 已导入 schema.sql 与示例账号"
    $fail = ($results | Where-Object { $_.Status -eq "FAIL" }).Count
    Write-Host ""
    Write-Host ("汇总：PASS={0} FAIL={1}" -f (($results | Where-Object { $_.Status -eq "PASS" }).Count), $fail) -ForegroundColor Red
    exit 1
}
$token = $login.token
Write-Host ("      token 角色：{0}，userId={1}" -f $login.role, $login.userId) -ForegroundColor Gray

# 3. 当前用户
Step "当前用户 GET /user/me" {
    $r = Invoke-LumTrace -Method GET -Path "/user/me" -Token $token
    Assert-ApiOk $r
    if ($r.data.password) { throw "响应中出现了密码字段" }
    $r.data
} | Out-Null

# 4. 症状列表
$symptoms = Step "症状列表 GET /symptom/list" {
    $r = Invoke-LumTrace -Method GET -Path "/symptom/list"
    Assert-ApiOk $r
    if (-not $r.data -or $r.data.Count -eq 0) { throw "症状表为空，请先导入 schema.sql" }
    $r.data
}

# 5. 提交诊断（主链路：疾病结论 + 科室分诊）
$firstSymptomId = if ($symptoms) { $symptoms[0].id } else { 1 }
$diagnosis = Step "提交诊断 POST /diagnosis/submit" {
    $r = Invoke-LumTrace -Method POST -Path "/diagnosis/submit" -Token $token -Body @{
        symptomIds      = @($firstSymptomId)
        selfDescription = "咳嗽咳痰三天，晚上加重"
        age             = 30
        gender          = 1
    }
    Assert-ApiOk $r
    if (-not $r.data.recordId) { throw "未返回 recordId" }
    if (-not $r.data.disclaimer) { throw "未返回免责声明" }
    if ($r.data.redFlag) { throw "「咳嗽咳痰」非红旗主诉，不应返回急症标记" }
    $r.data
}
if ($diagnosis) {
    $dept = if ($diagnosis.deptName) { $diagnosis.deptName } else { "未命中（null）" }
    Write-Host ("      deptName={0}，tip={1}" -f $dept, $diagnosis.tip) -ForegroundColor Gray
}

# 6. 诊断历史
Step "诊断历史 GET /diagnosis/history" {
    $r = Invoke-LumTrace -Method GET -Path "/diagnosis/history" -Token $token
    Assert-ApiOk $r
    if (-not $r.data -or $r.data.Count -eq 0) { throw "历史为空，submit 可能未落库" }
    $r.data
} | Out-Null

# 7. 报告列表 + 按编号查询
$reports = Step "报告列表 GET /report/my" {
    $r = Invoke-LumTrace -Method GET -Path "/report/my" -Token $token
    Assert-ApiOk $r
    if (-not $r.data -or $r.data.Count -eq 0) { throw "报告为空，submit 未生成报告" }
    $r.data
}

if ($reports) {
    $reportNo = $reports[0].reportNo
    Step "报告详情 GET /report/no/{reportNo}" {
        $r = Invoke-LumTrace -Method GET -Path "/report/no/$reportNo" -Token $token
        Assert-ApiOk $r
        $r.data
    } | Out-Null
}

# 7.1 越权校验：注册第二个账号，患者A 读患者B 的记录应被拒
$userB = Step "注册第二个账号（越权校验用）" {
    $name = "smoke" + (Get-Date -Format "HHmmss")
    $reg = Invoke-LumTrace -Method POST -Path "/user/register" -Body @{ username = $name; password = "123456"; nickname = "冒烟账号" }
    Assert-ApiOk $reg
    $loginB = Invoke-LumTrace -Method POST -Path "/user/login" -Body @{ username = $name; password = "123456" }
    Assert-ApiOk $loginB
    $loginB.data
}

if ($userB) {
    $recordB = Step "账号B 提交诊断" {
        $r = Invoke-LumTrace -Method POST -Path "/diagnosis/submit" -Token $userB.token -Body @{
            symptomIds      = @($firstSymptomId)
            selfDescription = "头痛两天"
            age             = 28
            gender          = 2
        }
        Assert-ApiOk $r
        $r.data.recordId
    }
    if ($recordB) {
        Step "越权校验：患者A 读患者B 记录应 403" {
            $r = Invoke-LumTrace -Method GET -Path "/diagnosis/$recordB" -Token $token
            if ($r.code -ne 403) { throw ("期望 code=403，实际 code={0}" -f $r.code) }
            $r
        } | Out-Null
        Step "本人读取：患者B 读自己记录应 200" {
            $r = Invoke-LumTrace -Method GET -Path "/diagnosis/$recordB" -Token $userB.token
            Assert-ApiOk $r
            $r
        } | Out-Null
    }
}

# 8. 禁忌查询（知识库优先）
Step "禁忌查询 GET /drug-food/query?name=头孢" {
    $r = Invoke-LumTrace -Method GET -Path "/drug-food/query?name=%E5%A4%B4%E5%AD%A2" -Token $token
    Assert-ApiOk $r
    if ($r.data.source -notin @("KB", "AI", "NONE")) { throw "source 取值异常: $($r.data.source)" }
    if (-not $r.data.disclaimer) { throw "未返回免责声明" }
    Write-Host ("      source={0}，drugName={1}，contraindication={2}" -f $r.data.source, $r.data.drugName, $r.data.contraindication) -ForegroundColor Gray
    $r.data
} | Out-Null

Step "禁忌清单 GET /drug-food/list" {
    $r = Invoke-LumTrace -Method GET -Path "/drug-food/list" -Token $token
    Assert-ApiOk $r
    Write-Host ("      知识库药品数：{0}" -f $r.data.Count) -ForegroundColor Gray
    $r.data
} | Out-Null

# 9. 分诊规则调试端点
Step "分诊规则 GET /ai/dept-triage" {
    $text = [System.Uri]::EscapeDataString("咳嗽咳痰三天")
    $r = Invoke-LumTrace -Method GET -Path "/ai/dept-triage?text=$text" -Token $token
    Assert-ApiOk $r
    if (-not $r.data.hit) { throw "「咳嗽咳痰三天」未命中规则库，请确认 60 条规则已导入" }
    Write-Host ("      deptName={0}，score={1}，redFlag={2}" -f $r.data.deptName, $r.data.score, $r.data.redFlag) -ForegroundColor Gray
    $r.data
} | Out-Null

# 10. 大模型冒烟（无 Key 时只记 WARN）
if ($SkipAi) {
    Add-Result "WARN" "大模型冒烟 GET /ai/smoke" "已按 -SkipAi 跳过"
} else {
    $smoke = Step "大模型冒烟 GET /ai/smoke" {
        $r = Invoke-LumTrace -Method GET -Path "/ai/smoke?text=%E4%BD%A0%E5%A5%BD" -Token $token
        Assert-ApiOk $r
        if (-not $r.data.success) { throw ("调用失败：" + $r.data.error) }
        Write-Host ("      costMs={0}" -f $r.data.costMs) -ForegroundColor Gray
        $r.data
    }
    if ($null -eq $smoke) {
        $results[$results.Count - 1].Status = "WARN"
        Add-Result "WARN" "大模型冒烟说明" "未配置 LUMTRACE_LLM_API_KEY 时失败属预期，不影响离线演示"
    }
}

# 汇总
$pass = ($results | Where-Object { $_.Status -eq "PASS" }).Count
$warn = ($results | Where-Object { $_.Status -eq "WARN" }).Count
$fail = ($results | Where-Object { $_.Status -eq "FAIL" }).Count
Write-Host ""
Write-Host "=== 汇总：PASS=$pass WARN=$warn FAIL=$fail ===" -ForegroundColor Cyan
if ($fail -gt 0) { exit 1 } else { exit 0 }
