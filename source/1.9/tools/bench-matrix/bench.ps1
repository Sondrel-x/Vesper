[CmdletBinding()]
param(
    [ValidateSet('night','check','short','A','report')] [string]$Phase = 'night',
    [ValidatePattern('^([01][0-9]|2[0-3]):[0-5][0-9]$')] [string]$Until = '08:00',
    [string]$Jar, [string]$Server = $env:VESPER_BENCH_SERVER,
    [switch]$EulaAccepted, [switch]$DryRun
)
$ErrorActionPreference = 'Stop'
$cache = if ($env:VESPER_DEV_CACHE) { $env:VESPER_DEV_CACHE } else { "$HOME\.cache\vesper-dev" }
$game = Join-Path $cache local-game
$sha = 'acb9956f8c360726e84b15e65f46c19ad2f50b73f402c102787a13e694562c5f'
$Phase = if ($Phase -eq 'A') {'A'} else {$Phase.ToLowerInvariant()}
$python = "py"
$flags = @("-3","-B")
if (!(Get-Command py -ErrorAction SilentlyContinue)) {
    $python = "$env:LOCALAPPDATA\Programs\Python\Launcher\py.exe"
    if (!(Test-Path $python -ErrorAction SilentlyContinue)) {
        $framework = Get-Content "$HOME\.cache\codex-runtimes\codex-primary-runtime\selected-framework" -ErrorAction SilentlyContinue
        $python = "$framework\dependencies\python\python.exe"
        $flags = @("-B")
    }
}
$now = Get-Date
$end = $now.Date.Add([timespan]::Parse($Until))
if ($end -le $now) { $end = $end.AddDays(1) }
if ($Phase -eq 'night') {
    "Discovery then eligible engine comparisons on Sodium and VulkanMod until $($end.ToString('ddd yyyy-MM-dd HH:mm'))."
    'Keep the PC on, plugged in and unused. The screen may turn off automatically. Do not let the PC sleep. Press Q between pairs to pause.'
}
if ($DryRun) {
    $names = (Get-Content "$PSScriptRoot\configs.json" -Raw | ConvertFrom-Json).configs.name
    $cursor = $now
    'Planning only. Assume 3 minutes per arm, 4 discovery pairs and 12 first-look pairs per cell. Extra looks and retries add time.'
    foreach ($stage in 'short','A') {
        if ($Phase -notin 'night',$stage) { continue }
        $cells = if ($stage -eq 'short') {
            foreach ($s in 'normal','combat-hud','multiplayer','fly','far') {
                foreach ($r in 'sodium','vulkanmod') { "$s-$r" }
            }
        } else {
            foreach ($r in 'sodium','vulkanmod') {
                foreach ($s in 'normal','fly','combat-hud') { "$s-$r" }
            }
            'multiplayer-sodium','multiplayer-vulkanmod','far-sodium','far-vulkanmod'
        }
        foreach ($cell in $cells) {
            if ($cell -notin $names) { throw "Missing template $cell" }
            $minutes = if ($stage -eq 'short') {24} else {72}
            $next = $cursor.AddMinutes($minutes)
            $later = if ($next -gt $end) {' (continues another night)'} else {''}
            "$($cursor.ToString('ddd HH:mm')) to $($next.ToString('ddd HH:mm')) $stage $cell$later"
            $cursor = $next
        }
    }
    if (!(Get-Command $python -ErrorAction SilentlyContinue)) { 'Python unavailable. Template validation skipped.'; return }
    & $python @flags "$PSScriptRoot\campaign.py" $Phase --dry-run
    if ($LASTEXITCODE) { throw 'Python plan failed' }
    return
}
$oldUntil = $env:VESPER_UNTIL
$lock = $null
try {
    if ($Phase -ne 'report') {
        if ($Phase -ne 'check' -and (Test-Path "$game\NO-BENCHMARKS")) {
            'NO-BENCHMARKS is active. Wait for clearance before starting.'; return
        }
        [void][IO.Directory]::CreateDirectory($game)
        try { $lock = [IO.File]::Open("$game\campaign.lock",'OpenOrCreate','ReadWrite','None') }
        catch [IO.IOException] { 'Another session is active. Close it before continuing.'; return }
        if (!$Jar) {
            $artifact = 'control/state/builds/hud-7e24bd19c3-82ab/vesper-hud.jar'
            $Jar = "$env:LOCALAPPDATA\VesperControl\state\$artifact"
            if (!(Test-Path -LiteralPath $Jar -PathType Leaf)) {
                $Jar = "$game\frozen-7e24bd19c3.jar"
                & $python @flags -c 'import subprocess,sys,pathlib; pathlib.Path(sys.argv[1]).write_bytes(subprocess.check_output(sys.argv[2:]))' $Jar git -C "$HOME\Projects\combined-work" show "origin/claude/wonderful-planck-bxo04j:$artifact"
                if ($LASTEXITCODE) { $Jar = $null }
            }
        }
        if (!$Jar -or !(Test-Path -LiteralPath $Jar -PathType Leaf) -or (Get-FileHash -LiteralPath $Jar).Hash -ne $sha) {
            'The frozen HUD is missing. Ask the coordinator to stage the 7e24bd1 jar.'; return
        }
    }
    $options = @()
    if ($Jar) { $options += @('--jar',$Jar) }
    if ($Server) { $options += @('--server',$Server) }
    if ($EulaAccepted) { $options += '--accepted' }
    if ($Phase -eq 'night') { $env:VESPER_UNTIL = ([DateTimeOffset]$end).ToUnixTimeSeconds() }
    if (!(Get-Command $python -ErrorAction SilentlyContinue)) { 'Python is missing. Install Python 3 with the Windows launcher.'; return }
    & $python @flags "$PSScriptRoot\campaign.py" $Phase @options
    if (!$LASTEXITCODE -and $Phase -eq 'report') {
        Get-Content "$game\frozen-22\report.txt" -Raw -Encoding UTF8 | Set-Clipboard
    }
} finally {
    $env:VESPER_UNTIL = $oldUntil
    if ($lock) { $lock.Dispose() }
}
