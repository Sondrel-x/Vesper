$ErrorActionPreference = 'Stop'
$env:VESPER_DEV_CACHE = Join-Path ([IO.Path]::GetTempPath()) ([guid]::NewGuid())
$game = Join-Path $env:VESPER_DEV_CACHE local-game
[void][IO.Directory]::CreateDirectory($game)
function py {
    $global:LASTEXITCODE = 0
    "fake $args"
}
try {
    $script = "$PSScriptRoot\bench.ps1"
    $plan = @(& $script -DryRun)
    if (($plan -match ' to .* (short|A) ').Count -ne 20 -or $plan[-1] -notmatch 'night --dry-run') { throw 'plan' }
    [IO.File]::WriteAllText("$game\NO-BENCHMARKS",'')
    if ((& $script)[-1] -notmatch 'NO-BENCHMARKS') { throw 'hold' }
    $lock = [IO.File]::Open("$game\campaign.lock",'OpenOrCreate','ReadWrite','None')
    try {
        if ((& $script -Phase check) -notmatch 'Another session') { throw 'lock' }
    } finally { $lock.Dispose() }
    function Set-Clipboard { process {} }
    [void][IO.Directory]::CreateDirectory("$game\frozen-22")
    [IO.File]::WriteAllText("$game\frozen-22\report.txt",'in progress')
    if ((& $script -Phase report) -notmatch 'fake .*report') { throw 'report' }
    'PASS fake bench tests'
} finally {
    if ((Split-Path $env:VESPER_DEV_CACHE -Leaf) -as [guid] -and
        (Split-Path $env:VESPER_DEV_CACHE -Parent) -eq [IO.Path]::GetTempPath().TrimEnd('\')) {
        Remove-Item -LiteralPath $env:VESPER_DEV_CACHE -Recurse -Force
    }
}
