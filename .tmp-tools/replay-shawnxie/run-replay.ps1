param([int]$Worker = 0, [int]$Total = 3)

# 批量回放脚本：把 shawnxie@taihe.com 的历史提问逐条以新会话发给 ai-tdc
$base = "e:\workSpace\trae-solo\refact\ai-tdc\.tmp-tools\replay-shawnxie"
$questions = Get-Content "$base\questions.json" -Raw -Encoding UTF8 | ConvertFrom-Json
$mine = @($questions | Where-Object { ([array]::IndexOf(@($questions), $_)) % $Total -eq $Worker })

$log = "$base\progress-w$Worker.log"
foreach ($q in $mine) {
    $out = "$base\results\$($q.id).sse.txt"
    if (Test-Path $out) { continue }   # 断点续跑：已有结果直接跳过

    $bodyObj = @{ message = $q.content; model = "deepseek-v4-flash"; thinking = $true }
    $bodyFile = "$base\.body-w$Worker.tmp"
    [IO.File]::WriteAllText($bodyFile, ($bodyObj | ConvertTo-Json), (New-Object Text.UTF8Encoding($false)))

    $start = Get-Date
    curl.exe -s -N -X POST "http://localhost:8280/ai-tdc/chat/send" `
        -H "Authorization: Bearer 63404f528a819867a1a29333be729a19" `
        -H "Content-Type: application/json" `
        --data-binary "@$bodyFile" --max-time 1500 -o $out
    $code = $LASTEXITCODE
    $size = 0
    if (Test-Path $out) { $size = (Get-Item $out).Length }
    "$($q.id)|$($start.ToString('MM-dd HH:mm:ss'))|$((Get-Date).ToString('HH:mm:ss'))|exit=$code|size=$size" |
        Add-Content $log -Encoding UTF8
}
"WORKER$Worker DONE" | Add-Content "$base\done.log" -Encoding UTF8
