[CmdletBinding()]
param(
    [string]$Path = (Join-Path $PSScriptRoot '../../local-data'),
    [ValidateRange(1, 100)]
    [int]$ThresholdPercent = 80
)

$ErrorActionPreference = 'Stop'
try {
    $resolvedPath = (Resolve-Path -LiteralPath $Path -ErrorAction Stop).ProviderPath
    if ($env:OS -ne 'Windows_NT') {
        throw 'This script currently supports Windows only.'
    }
    # Query the host filesystem, not the container filesystem.
    # UNC paths and mounted folders need a separate volume-aware implementation.
    $root = [IO.Path]::GetPathRoot($resolvedPath)
    if ($root -notmatch '^[A-Za-z]:\\$') {
        throw 'Only local drive-letter paths are supported.'
    }
    $volume = Get-Volume -FilePath $resolvedPath -ErrorAction Stop
    if (@($volume).Count -ne 1 -or $volume.Size -le 0) {
        throw 'Cannot determine a single filesystem volume for the selected path.'
    }
    $total = [double]$volume.Size
    $free = [double]$volume.SizeRemaining
    $usedPercent = (($total - $free) / $total) * 100
    $warning = $usedPercent -ge $ThresholdPercent
    $status = if ($warning) { 'WARNING' } else { 'OK' }
    [pscustomobject]@{
        Status = $status
        CheckedPath = $resolvedPath
        Drive = $volume.DriveLetter
        UsedPercent = [math]::Round($usedPercent, 2)
        ThresholdPercent = $ThresholdPercent
        FreeGiB = [math]::Round($free / 1GB, 2)
        TotalGiB = [math]::Round($total / 1GB, 2)
        CheckedAt = [DateTimeOffset]::Now.ToString('o')
    } | ConvertTo-Json
    if ($warning) { exit 2 }
    exit 0
} catch {
    Write-Error -Message $_.Exception.Message -ErrorAction Continue
    exit 1
}
