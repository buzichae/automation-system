# Scheduled-task entry point. Refresh the user's secret without logging it.
$ErrorActionPreference = 'Stop'
try {
    $logDir = Join-Path $PSScriptRoot '../../local-data/disk-alert-runs'
    New-Item -ItemType Directory -Path $logDir -Force | Out-Null
    $logFile = Join-Path $logDir ((Get-Date -Format 'yyyy-MM-dd') + '.log')
    Add-Content -LiteralPath $logFile -Value ("--- " + [DateTimeOffset]::Now.ToString('o'))
    $env:DISK_ALERT_SLACK_WEBHOOK_URL = [Environment]::GetEnvironmentVariable('DISK_ALERT_SLACK_WEBHOOK_URL', 'User')
    if ([string]::IsNullOrWhiteSpace($env:DISK_ALERT_SLACK_WEBHOOK_URL)) {
        throw 'User environment variable DISK_ALERT_SLACK_WEBHOOK_URL is missing.'
    }
    $temporaryLog = "$logFile.tmp"
    & (Get-Process -Id $PID).Path -NoProfile -NonInteractive -File (Join-Path $PSScriptRoot 'notify-disk-usage.ps1') -ThresholdPercent 80 -CooldownHours 6 -SendSlack *> $temporaryLog
    $resultCode = $LASTEXITCODE
    Get-Content -LiteralPath $temporaryLog | Add-Content -LiteralPath $logFile
    Remove-Item -LiteralPath $temporaryLog
    # A delivered or suppressed warning is a successful monitoring run.
    if ($resultCode -in @(0, 2)) { exit 0 }
    exit 1
} catch {
    if ($logFile) { Add-Content -LiteralPath $logFile -Value $_.Exception.Message }
    exit 1
}
