[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidateSet('check','short','A','report')] [string]$Phase,
    [string]$Jar, [string]$Server = $env:VESPER_BENCH_SERVER,
    [switch]$EulaAccepted, [switch]$DryRun
)
$ErrorActionPreference = 'Stop'
$cache = if ($env:VESPER_DEV_CACHE) { $env:VESPER_DEV_CACHE } else { "$HOME\.cache\vesper-dev" }
$game = Join-Path $cache local-game
$stop = Join-Path $game NO-BENCHMARKS
$sha = 'acb9956f8c360726e84b15e65f46c19ad2f50b73f402c102787a13e694562c5f'
$Phase = if ($Phase -eq 'A') {'A'} else {$Phase.ToLowerInvariant()}
if (Test-Path $stop) {
    Write-Warning "Owner hold at $stop. Leave it intact. Wait for coordinator clearance before short or A."
    if (!$DryRun -and $Phase -in 'short','A') { throw 'Benchmarks paused' }
}
Write-Warning 'Connect AC power, disable automatic sleep for the session and keep power mode unchanged. Close games. Press Q between runs to pause.'
if ($Jar) {
    $Jar = (Resolve-Path -LiteralPath $Jar).Path
    if ((Get-FileHash -LiteralPath $Jar).Hash -ne $sha) { throw 'Wrong HUD SHA-256' }
}
if ($DryRun) {
    $templates = (Get-Content "$PSScriptRoot\configs.json" -Raw | ConvertFrom-Json).configs
    foreach ($renderer in 'sodium','vulkanmod') {
        foreach ($scene in 'normal','fly','combat-hud','multiplayer','far') {
            if ("$scene-$renderer" -notin $templates.name) { throw "Missing template $scene-$renderer" }
            $world = switch ($scene) {
                far {'seed-8675309-rd32'}
                normal {'seed-8675309'}
                fly {'seed-8675309-fly'}
                default {'isolated loopback'}
            }
            Write-Output "Plan only $Phase $renderer $scene $world Java 21.0.13.1"
        }
    }
    if (Get-Command py -ErrorAction SilentlyContinue) {
        & py -3 -B "$PSScriptRoot\campaign.py" $Phase --dry-run
        if ($LASTEXITCODE) { throw 'Python plan failed' }
    }
    return
}
if (!$Jar -and $Phase -ne 'report') {
    $state = "$env:LOCALAPPDATA\VesperControl\state"
    $Jar = Get-ChildItem -LiteralPath $state -Filter *.jar -File -Recurse |
        Where-Object { (Get-FileHash -LiteralPath $_.FullName).Hash -eq $sha } |
        Select-Object -First 1 -ExpandProperty FullName
    if (!$Jar) { throw 'Supply -Jar with the published 7e24bd1 HUD' }
}
$options = @()
if ($Jar) { $options += @('--jar',$Jar) }
if ($Server) { $options += @('--server',(Resolve-Path -LiteralPath $Server).Path) }
if ($EulaAccepted) { $options += '--accepted' }
& py -3 -B "$PSScriptRoot\campaign.py" $Phase @options
if ($LASTEXITCODE) { throw 'Stopped. Review the message above before resuming. A is not cleared.' }
if ($Phase -ne 'check') {
    Get-Content "$game\frozen-22\$Phase.txt" -Raw | Set-Clipboard
}
