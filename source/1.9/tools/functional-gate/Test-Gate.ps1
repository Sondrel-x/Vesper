$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/Gate.ps1"
function Assert-Gate($ok, $label) { if (!$ok) { throw $label } }
$plan = Get-GatePlan
Assert-Gate (($plan.providers.name -join ',') -ceq 'vanilla,standalone,sodium,sodium-engine,vulkanmod,vulkanmod-engine,boost-engine,conflict') 'providers'
Assert-Gate ($plan.rounds -eq 1 -and $plan.restart.reuse -eq 'standalone' -and 9*$plan.timeoutSeconds -lt 1500) 'budget'
$root = Join-Path ([IO.Path]::GetTempPath()) ([guid]::NewGuid().ToString())
$img = [Drawing.Bitmap]::new(10,10)
function Assert-ExitCode($expected) {
    $output = & "$PSHOME/powershell.exe" -NoProfile -ExecutionPolicy Bypass -File "$PSScriptRoot/Gate.ps1" $root
    Assert-Gate ($LASTEXITCODE -eq $expected -and $output -match '^PASS ') "entry point $expected"
}
try {
    $img.SetPixel(8,8,[Drawing.Color]::White)
    $img.SetPixel(9,9,[Drawing.Color]::Black)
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
        if ($step.renderer) { $modules.vesperterrain.drawsSubmitted=1 }
        if ($step.reuse) {
            $modules.vesperterrain=@{state='off';failure='gate simulated GL failure'
                reason='fell back to vanilla: gate simulated GL failure';fallbacks=2}
        }
        @{environment=@{profile=$step.profile;fpsBoost=$true;preset='fps-boost'}
          modules=$modules} | ConvertTo-Json -Depth 5 | Set-Content "$dir/vesper-engine.json"
        foreach ($scene in $plan.shots) { $img.Save("$dir/$scene.png",[Drawing.Imaging.ImageFormat]::Png) }
    }
    $img.SetPixel(0,0,[Drawing.Color]::Red)
    $img.Save("$root/standalone/hud.png",[Drawing.Imaging.ImageFormat]::Png)
    $lines = @(Invoke-GateEvaluation $root)
    Assert-Gate ($lines[-1] -eq 0 -and $lines -contains 'PASS standalone hud 1/100 differing pixels' -and !($lines -match 'fps')) "threshold $($lines -match '^FAIL')"
    Assert-ExitCode 0
    $img.SetPixel(0,1,[Drawing.Color]::Red)
    $img.Save("$root/standalone/hud.png",[Drawing.Imaging.ImageFormat]::Png)
    $lines = @(Invoke-GateEvaluation $root)
    Assert-Gate ($lines[-1] -eq 2 -and $lines -contains 'REVIEW standalone hud 2/100 differing pixels') 'review'
    Assert-ExitCode 2
    $blank = [Drawing.Bitmap]::new(10,10)
    try { $blank.Save("$root/sodium/entities.png",[Drawing.Imaging.ImageFormat]::Png) }
    finally { $blank.Dispose() }
    $small = $img.Clone([Drawing.Rectangle]::new(7,7,3,3),$img.PixelFormat)
    try { $small.Save("$root/vulkanmod/hud.png",[Drawing.Imaging.ImageFormat]::Png) }
    finally { $small.Dispose() }
    Rename-Item "$root/vulkanmod-engine" 'missing'
    New-Item -ItemType File -Force "$root/vanilla/crash-reports/crash.txt" | Out-Null
    foreach ($provider in 'standalone','boost-engine','sodium-engine','restart','vanilla') {
        $path = "$root/$provider/vesper-engine.json"
        $report = Read-GateObject $path
        switch ($provider) {
            standalone { $report.modules.vesperterrain.drawsSubmitted=0 }
            boost-engine { $report.environment.preset='default' }
            sodium-engine { $report.modules.taskbudget.state='off' }
            restart { $report.modules.vesperterrain.fallbacks=1 }
            vanilla { $report.environment | Add-Member NoteProperty failure 'detection failed' }
        }
        $report | ConvertTo-Json -Depth 5 | Set-Content $path
    }
    Assert-ExitCode 1
    $lines = @(Invoke-GateEvaluation $root)
    foreach ($failure in 'standalone renderer','boost-engine profile','sodium-engine modules','restart fallback',
        'vanilla profile','vanilla no crash report','sodium entities','vulkanmod hud','vulkanmod-engine boot') {
        Assert-Gate ($lines -contains "FAIL $failure") $failure
    }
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
