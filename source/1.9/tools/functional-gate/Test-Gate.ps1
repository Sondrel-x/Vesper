$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/Gate.ps1"
function Assert-Gate($ok, $label) { if (!$ok) { throw $label } }
$plan = Get-GatePlan
Assert-Gate (($plan.providers.name -join ',') -ceq 'vanilla,standalone,sodium,sodium-engine,vulkanmod,vulkanmod-engine,boost-engine,conflict') 'providers'
Assert-Gate ($plan.rounds -eq 1 -and $plan.restart.reuse -eq 'standalone' -and 9*$plan.timeoutSeconds -lt 1500) 'budget'
$root = Join-Path ([IO.Path]::GetTempPath()) ([guid]::NewGuid().ToString())
$img = [Drawing.Bitmap]::new(10,10)
try {
    foreach ($step in ($plan.providers + $plan.restart)) {
        $dir = (New-Item -ItemType Directory -Path "$root/$($step.name)" -Force).FullName
        'normal' | Set-Content "$dir/latest.log"
        @{booted=!$step.refusal;cleanExit=$true;refusal=$step.refusal;exitCode=0;crashReports=0
          savedSettings='a'*64;loadedSettings='a'*64;savedProfile='standalone';loadedProfile='standalone'
          renderer=if ($step.reuse) {'vanilla'} else {'GL'}
          failedRenderer='GL';worldReady=$true} | ConvertTo-Json | Set-Content "$dir/run.json"
        if ($step.refusal) { continue }
        $modules = @{extra=@{state='off'}}
        foreach ($id in $step.on) { $modules[$id]=@{state='on'} }
        @{environment=@{profile=$step.profile;fpsBoost=$true;preset='fps-boost'}
          modules=$modules} | ConvertTo-Json -Depth 5 | Set-Content "$dir/vesper-engine.json"
        foreach ($scene in $plan.shots) { $img.Save("$dir/$scene.png",[Drawing.Imaging.ImageFormat]::Png) }
    }
    $img.SetPixel(0,0,[Drawing.Color]::Red)
    $img.Save("$root/standalone/hud.png",[Drawing.Imaging.ImageFormat]::Png)
    $lines = @(Invoke-GateEvaluation $root)
    Assert-Gate ($lines[-1] -eq 0 -and $lines -contains 'PASS standalone hud 1/100 differing pixels' -and !($lines -match 'fps')) "threshold $($lines -match '^FAIL')"
    $img.SetPixel(0,1,[Drawing.Color]::Red)
    $img.Save("$root/standalone/hud.png",[Drawing.Imaging.ImageFormat]::Png)
    $lines = @(Invoke-GateEvaluation $root)
    Assert-Gate ($lines[-1] -eq 2 -and $lines -contains 'REVIEW standalone hud 2/100 differing pixels') 'review'
    'Mixin apply failed' | Set-Content "$root/sodium/latest.log"
    '{}' | Set-Content "$root/restart/run.json"
    '{}' | Set-Content "$root/conflict/run.json"
    'bad' | Set-Content "$root/vanilla/leaves.png"
    'bad' | Set-Content "$root/vulkanmod/vesper-engine.json"
    '{"modules":{"extra":{"state":"on"}}}' | Set-Content "$root/sodium/vesper-engine.json"
    $lines = @(Invoke-GateEvaluation $root)
    Assert-Gate ($lines[-1] -eq 1) 'failure precedence'
    foreach ($failure in 'sodium log','restart persistence','restart fallback','restart boot','restart exit',
        'restart no crash report','conflict clean refusal','vanilla leaves','vulkanmod engine report','sodium modules','sodium profile') {
        Assert-Gate ($lines -contains "FAIL $failure") $failure
    }
    'PASS fake gate tests'
} finally {
    $img.Dispose()
    if ((Split-Path $root -Parent) -eq [IO.Path]::GetTempPath().TrimEnd('\') -and (Split-Path $root -Leaf) -as [guid]) {
        Remove-Item -LiteralPath $root -Recurse -Force
    }
}
