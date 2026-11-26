[CmdletBinding()]
param(
    [string]$Path = (Join-Path $PSScriptRoot '../../local-data'),
    [ValidateRange(1, 100)][int]$ThresholdPercent = 80,
    [ValidateRange(1, 168)][int]$CooldownHours = 6,
    [switch]$SendSlack
)

$ErrorActionPreference = 'Stop'
$lock = $null
try {
    # Run in a child process because the checker uses exit codes.
    $shell = (Get-Process -Id $PID).Path
    $raw = & $shell -NoProfile -NonInteractive -File (Join-Path $PSScriptRoot 'check-disk-usage.ps1') -Path $Path -ThresholdPercent $ThresholdPercent
    $checkExit = $LASTEXITCODE
    if ($checkExit -notin @(0, 2)) { throw 'Disk check failed.' }
    $result = ($raw -join "`n") | ConvertFrom-Json
    if ($checkExit -eq 0) {
        Write-Output 'OK: disk usage is below the threshold. No message sent.'
        exit 0
    }
    $message = "[AX Portal] Disk warning: drive $($result.Drive), used $($result.UsedPercent)% (threshold $ThresholdPercent%), free $($result.FreeGiB) GiB."
    if (-not $SendSlack) {
        Write-Output "DRY RUN: $message"
        exit 2
    }
    $webhook = $env:DISK_ALERT_SLACK_WEBHOOK_URL
    if ($webhook -notmatch '^https://hooks\.slack\.com/services/[A-Za-z0-9_-]+/[A-Za-z0-9_-]+/[A-Za-z0-9_-]+$') {
        throw 'Set DISK_ALERT_SLACK_WEBHOOK_URL to a valid Slack incoming webhook in the process environment.'
    }
    $stateDir = Join-Path $PSScriptRoot '../../local-data/disk-alerts'
    New-Item -ItemType Directory -Path $stateDir -Force | Out-Null
    # Serialize concurrent runs before checking and writing notification state.
    $lock = [IO.File]::Open((Join-Path $stateDir 'notification.lock'), 'OpenOrCreate', 'ReadWrite', 'None')
    $key = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($result.CheckedPath)))
    $stateFile = Join-Path $stateDir "$key.json"
    if (Test-Path -LiteralPath $stateFile) {
        $previous = Get-Content -LiteralPath $stateFile -Raw | ConvertFrom-Json
        if (([DateTimeOffset]::UtcNow - [DateTimeOffset]::Parse($previous.LastSentUtc)).TotalHours -lt $CooldownHours) {
            Write-Output "SUPPRESSED: warning already sent within $CooldownHours hours."
            exit 2
        }
    }
    try {
        $body = @{ text = $message } | ConvertTo-Json -Compress
        $response = Invoke-WebRequest -Uri $webhook -Method Post -ContentType 'application/json; charset=utf-8' -Body ([Text.Encoding]::UTF8.GetBytes($body)) -TimeoutSec 15 -MaximumRedirection 0
        if ($response.StatusCode -ne 200 -or $response.Content.Trim() -ne 'ok') {
            throw 'Unexpected Slack response.'
        }
    } catch {
        # Do not log request URI or exception details: the URI contains a secret.
        throw 'Slack delivery failed. Notification state was not updated.'
    }
    @{ LastSentUtc = [DateTimeOffset]::UtcNow.ToString('o') } | ConvertTo-Json | Set-Content -LiteralPath $stateFile -Encoding utf8
    Write-Output 'SENT: disk warning delivered to Slack.'
    exit 2
} catch {
    Write-Error -Message $_.Exception.Message -ErrorAction Continue
    exit 1
} finally {
    if ($null -ne $lock) { $lock.Dispose() }
}
