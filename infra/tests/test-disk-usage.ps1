# Deterministic boundary tests; no Slack, scheduler or real disk writes.
$ErrorActionPreference = 'Stop'
$checker = (Resolve-Path (Join-Path $PSScriptRoot '../scripts/check-disk-usage.ps1')).Path.Replace("'", "''")
$shell = (Get-Process -Id $PID).Path
$existingPath = $PSScriptRoot.Replace("'", "''")

foreach ($case in @(
    @{ Free = 21; Exit = 0; Status = 'OK'; Used = 79 },
    @{ Free = 20; Exit = 2; Status = 'WARNING'; Used = 80 },
    @{ Free = 0; Exit = 2; Status = 'WARNING'; Used = 100 }
)) {
    # Function takes precedence over the cmdlet inside this isolated process.
    $command = "function Get-Volume { [pscustomobject]@{ Size = 100GB; SizeRemaining = $($case.Free)GB; DriveLetter = 'C' } }; & '$checker' -Path '$existingPath' -ThresholdPercent 80; exit " + '$LASTEXITCODE'
    $encoded = [Convert]::ToBase64String([Text.Encoding]::Unicode.GetBytes($command))
    $output = & $shell -NoProfile -NonInteractive -EncodedCommand $encoded
    $code = $LASTEXITCODE
    if ($code -ne $case.Exit) { throw "Expected exit $($case.Exit), got $code" }
    $result = ($output -join "`n") | ConvertFrom-Json
    if ($result.Status -ne $case.Status -or $result.UsedPercent -ne $case.Used) {
        throw "Unexpected disk warning result for free space $($case.Free)%"
    }
}
$missing = Join-Path $PSScriptRoot ([guid]::NewGuid().ToString())
& $shell -NoProfile -NonInteractive -File $checker -Path $missing 2>$null | Out-Null
if ($LASTEXITCODE -ne 1) { throw 'Missing path must fail with exit 1.' }
Write-Output 'PASS: below threshold, exact threshold, full disk, missing path.'
# The final child intentionally exits 1. Do not leak that expected failure to
# GitHub Actions' PowerShell wrapper, which propagates LASTEXITCODE.
exit 0
