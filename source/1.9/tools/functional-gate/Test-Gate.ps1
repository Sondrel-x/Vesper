$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/Gate.ps1"
function Assert-Gate($ok, $label) { if (!$ok) { throw $label } }
# Every failure line has to give a reason after the check's name.
function Test-Fail($lines, $check) { @($lines -match "^FAIL $([regex]::Escape($check)): \S").Count -eq 1 }
$plan = Get-GatePlan
Assert-Gate (($plan.providers.name -join ',') -ceq 'vanilla,standalone,sodium,sodium-engine,vulkanmod,vulkanmod-engine,boost-engine,vesper-vulkan,vesper-vulkan-sodium-lithium,conflict') 'providers'
Assert-Gate ($plan.rounds -eq 1 -and $plan.restart.reuse -eq 'standalone' -and 11*$plan.timeoutSeconds -lt 1500) 'budget'
# The plan must match the build: AutoRules has one row per registered module (AutoRulesCheck), its two switches are the Sodium and VulkanMod defaults.
$rules = Get-Content -Raw -LiteralPath "$PSScriptRoot/../../hud/src/vesper/engine/AutoRules.java"
$rows = [regex]::Matches($rules, 'Map\.entry\((?:"(\w+)"|ThreadPlan\.ID), new Rule\((true|false), (true|false)')
$known = @($rows | ForEach-Object { if ($_.Groups[1].Success) { $_.Groups[1].Value } else { 'threadplan' } })
$defaults = @{
    sodium = @($rows | Where-Object { $_.Groups[2].Value -ceq 'true' } | ForEach-Object { $_.Groups[1].Value })
    vulkanmod = @($rows | Where-Object { $_.Groups[3].Value -ceq 'true' } | ForEach-Object { $_.Groups[1].Value })
}
Assert-Gate ($rows.Count -eq [regex]::Matches($rules, 'Map\.entry\(').Count) 'every AutoRules row parsed'
Assert-Gate ((($known | Sort-Object) -join ',') -ceq (($plan.modules | Sort-Object) -join ',')) 'module list matches AutoRules'
foreach ($step in ($plan.providers + $plan.restart)) {
    if ($step.refusal) { continue }
    $on = @($step.on | Where-Object { $_ })
    if ($step.validation) { Assert-Gate ($on -ccontains "vkgame") "Vulkan switch"; continue }
    if ($step.engine -ceq "off") { Assert-Gate (($on -join ",") -ceq "videosettings") "control settings" }
    if ($step.defaults) {
        # No module switches: exactly what AutoRules turns on in this setup.
        $expected = ($defaults[$step.profile] | Sort-Object) -join ','
        Assert-Gate ($step.engine -ceq 'on' -and $expected -and (($on | Sort-Object) -join ',') -ceq $expected) "$($step.name) expects the $($step.profile) defaults"
    } elseif ($on.Count) {
        Assert-Gate ($on -ccontains 'videosettings') "$($step.name) expects videosettings"
    } else {
        Assert-Gate ($step.engine -ceq 'off') "$($step.name) is a control with the engine off"
    }
}
foreach ($setup in 'sodium','vulkanmod') {
    $steps = @($plan.providers | Where-Object { $_.profile -ceq $setup })
    Assert-Gate (@($steps | Where-Object { $_.defaults }).Count -ge 1 -and
        @($steps | Where-Object { $_.engine -ceq 'off' }).Count -eq 1) "$setup has steps with the engine on and off"
}
$root = Join-Path ([IO.Path]::GetTempPath()) ([guid]::NewGuid().ToString())
$img = [Drawing.Bitmap]::new(10,10)
$views = 'before','failed','after'
# The restart view: background in the upper 40 rows, ground in the lower 60. Then rectangles: x, y, width, height, colour.
function Save-View($path, $rectangles) {
    $view = [Drawing.Bitmap]::new(100,100)
    $brush = [Drawing.SolidBrush]::new([Drawing.Color]::Black)
    $canvas = [Drawing.Graphics]::FromImage($view)
    try {
        foreach ($r in @(@(0,0,100,40,'#b5d0ff'),@(0,40,100,60,'#4a7a30')) + @($rectangles)) {
            if (!$r) { continue }
            $brush.Color = [Drawing.ColorTranslator]::FromHtml($r[4])
            $canvas.FillRectangle($brush,[int]$r[0],[int]$r[1],[int]$r[2],[int]$r[3])
        }
        $view.Save($path,[Drawing.Imaging.ImageFormat]::Png)
    } finally { $canvas.Dispose(); $brush.Dispose(); $view.Dispose() }
}
# The background picture: one colour everywhere.
function Save-Background($path, $colour = '#b5d0ff') { Save-View $path @(,@(0,0,100,100,$colour)) }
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
        @{java='21.0.13.1';booted=!$step.refusal;cleanExit=$true;refusal=$step.refusal;exitCode=0;crashReports=0
          savedSettings='a'*64;loadedSettings='a'*64;savedProfile='standalone';loadedProfile='standalone'
          renderer=if ($step.reuse) {'vanilla'} else {'GL'}
          failedRenderer='GL';worldReady=$true
          problem=$null;origin='-3,12';withinTime=$true;runner='exited'} | ConvertTo-Json | Set-Content "$dir/run.json"
        if ($step.refusal) { continue }
        $modules = @{extra=@{state='off'}}
        foreach ($id in $plan.modules) { $modules[$id]=@{state='off'} }
        foreach ($id in $step.on) { $modules[$id]=@{state='on'} }
        if ($step.engine -ceq "off") { $modules.videosettings.state="on" }
        if ($step.validation) { $modules.vkgame.drawsTheGame=$true; $modules.vkgame.framesShown=1 }
        if ($step.renderer) { $modules.vesperterrain.drawsSubmitted=1 }
        if ($step.reuse) {
            $modules.vesperterrain=@{state='off';failure='gate simulated GL failure'
                reason='fell back to vanilla: gate simulated GL failure';fallbacks=2}
        }
        @{engine=@{state=if ($step.engine) {$step.engine} else {'off'}}
          environment=@{versions=@{sodium='0.8.12+mc1.21.11';lithium='0.21'};profile=$step.profile;fpsBoost=$true;preset='fps-boost'}
          finalReport=$true; modules=$modules} | ConvertTo-Json -Depth 5 | Set-Content "$dir/vesper-engine.json"
        if ($step.reuse) {
            Save-Background "$dir/background.png"
            foreach ($picture in $views) { Save-View "$dir/$picture.png" }
        }
        else { foreach ($scene in $plan.shots) { $img.Save("$dir/$scene.png",[Drawing.Imaging.ImageFormat]::Png) } }
    }
    $img.SetPixel(0,0,[Drawing.Color]::Red)
    '{"java":"21.0.13.1","partial":false}' | Set-Content "$root/manifest.json"
    $img.Save("$root/standalone/hud.png",[Drawing.Imaging.ImageFormat]::Png)
    $lines = @(Invoke-GateEvaluation $root)
    Assert-Gate ($lines[-1] -eq 0 -and $lines -contains 'PASS standalone hud 1/100 differing pixels' -and !($lines -match 'fps')) "threshold $($lines -match '^FAIL')"
    Assert-ExitCode 0
    foreach ($file in 'manifest.json','vanilla/run.json','conflict/run.json') {
        $original = Get-Content -Raw "$root/$file"
        foreach ($bad in '25.0.5','') {
            $original.Replace('21.0.13.1',$bad) | Set-Content "$root/$file"
            $lines = @(Invoke-GateEvaluation $root)
            Assert-Gate ($lines[-1] -eq 1 -and ($lines -match '^FAIL .* Java 21')) "Java $file"
        }
        $original | Set-Content "$root/$file"
    }
    '{"java":"21.0.13.1","partial":false,"repeats":[{"steps":["vanilla"],"reason":"native crash","archive":"previous-1"}]}' | Set-Content "$root/manifest.json"
    $lines = @(Invoke-GateEvaluation $root)
    Assert-Gate ($lines[-1] -eq 0) 'previously unrun step'
    New-Item -ItemType Directory "$root/previous-1/vanilla" -Force | Out-Null
    '{}' | Set-Content "$root/previous-1/vanilla/run.json"
    $lines = @(Invoke-GateEvaluation $root)
    Assert-Gate ($lines[-1] -eq 4) 'missing exit code'
    '{"exitCode":0}' | Set-Content "$root/previous-1/vanilla/run.json"
    $lines = @(Invoke-GateEvaluation $root)
    Assert-Gate ($lines[-1] -eq 0 -and $lines -contains 'repeated steps: vanilla (native crash, archive previous-1)') 'repeat history'
    '{"exitCode":3221225477,"exitHex":"0xC0000005"}' | Set-Content "$root/previous-1/vanilla/run.json"
    $lines = @(Invoke-GateEvaluation $root)
    Assert-Gate ($lines[-1] -eq 4 -and ($lines -match 'prior crash vanilla .*0xC0000005')) 'crash review'
    '{"java":"21.0.13.1","partial":false}' | Set-Content "$root/manifest.json"
    foreach ($stepName in 'standalone','restart') {
        $path = "$root/$stepName/vesper-engine.json"
        $original = Get-Content -Raw $path
        $report = Read-GateObject $path
        $reason = 'failed, off for this session: a deferred packet waited 21.123 ms, over the 20 ms limit'
        foreach ($why in $reason,"$reason extra",$reason.Replace('21.123','19.0'),'other failure') {
            $report.modules.taskbudget = @{state='off';reason=$why}
            $report | ConvertTo-Json -Depth 8 | Set-Content $path
            $lines = @(Invoke-GateEvaluation $root)
            if ($why -eq $reason) { Assert-Gate ($lines -contains "NOTE $stepName taskbudget off: $reason") 'wait note' }
            Assert-Gate (($lines[-1] -eq 0) -eq ($why -eq $reason)) "$stepName $why"
        }
        $original | Set-Content $path
    }
    $path = "$root/restart/background.png"
    Save-View $path @(@(0,0,100,100,'#b5d0ff'),@(0,0,50,100,'#805020'))
    $lines = @(Invoke-GateEvaluation $root)
    Assert-Gate ($lines -match '^FAIL restart background:') 'distinct sky colours'
    Save-View $path @(@(0,0,100,100,'#b5d0ff'),@(45,75,10,10,'#ffffff'))
    $lines = @(Invoke-GateEvaluation $root)
    Assert-Gate (Test-Fail $lines 'restart background') 'bright square in sky'
    foreach ($step in 2,3,5,20) {
        $edge = '#b5{0:x2}ff' -f (208+$step)
        Save-View $path @(@(0,0,100,100,'#b5d0ff'),@(50,0,50,100,$edge))
        $lines = @(Invoke-GateEvaluation $root)
        if ($step -eq 2) {
            Assert-Gate ($lines[-1] -eq 0 -and $lines -contains 'PASS restart background') 'two-level sky edge'
        } else {
            Assert-Gate ($lines[-1] -eq 1 -and ($lines -match '^FAIL restart background:')) "$step-level sky edge"
        }
    }
    foreach ($limit in 5,1,12,13,20,-1) {
        $gradient = [Drawing.Bitmap]::new(100,100)
        for ($y=0; $y -lt 100; $y++) {
            $v = [Math]::Min($limit,[Math]::Floor($y/4))
            $colour = [Drawing.Color]::FromArgb(181,208+$v,255)
            for ($x=0; $x -lt 100; $x++) { $gradient.SetPixel($x,$y,$colour) }
        }
        if ($limit -lt 0) { $gradient.SetPixel(1,1,[Drawing.Color]::Transparent) }
        $gradient.Save($path,[Drawing.Imaging.ImageFormat]::Png)
        $gradient.Dispose()
        $lines = @(Invoke-GateEvaluation $root)
        Assert-Gate (($lines[-1] -eq 0) -eq ($limit -in 1,5,12)) "gradient $limit"
    }
    Save-Background $path
    foreach ($provider in "vesper-vulkan","vesper-vulkan-sodium-lithium") {
        $path = "$root/$provider/vesper-engine.json"
        $original = Get-Content -Raw $path
        $report = Read-GateObject $path
        $report.psobject.Properties.Remove("finalReport")
        $report.modules.vkgame.framesShown=0
        $report | ConvertTo-Json -Depth 5 | Set-Content $path
        $bad = @(Invoke-GateEvaluation $root)
        Assert-Gate ((Test-Fail $bad "$provider final report") -and (Test-Fail $bad "$provider Vulkan")) "incomplete Vulkan evidence"
        Set-Content $path $original
    }
    $path = "$root/vanilla/vesper-engine.json"
    $report = Read-GateObject $path
    foreach ($marker in $false,'true',$null,$true) {
        $report | Add-Member NoteProperty finalReport $marker -Force
        $report | ConvertTo-Json -Depth 5 | Set-Content $path
        $lines = @(Invoke-GateEvaluation $root)
        if ($marker -is [bool] -and $marker) {
            Assert-Gate ($lines[-1] -eq 0 -and $lines -contains 'PASS vanilla final report') 'shutdown report'
        } else {
            Assert-Gate ($lines[-1] -eq 1 -and ($lines -match '^FAIL vanilla final report')) "invalid marker '$marker'"
        }
    }
    # The pictures around the simulated failure. Identical ones pass.
    Assert-Gate ($lines -contains 'PASS restart background') 'background'
    foreach ($picture in $views) {
        Assert-Gate ($lines -contains "PASS restart $picture 0/10000 pixels lost their ground") "identical $picture"
    }
    # Exit code, line, rectangles over the ground. 5 of 10000 pixels are allowed to turn into sky, 100 to change.
    foreach ($picture in 'failed','after') {
        foreach ($case in @(1,"FAIL restart ${picture}: 256/10000 pixels show sky where ground was",@(,@(30,60,16,16,'#b5d0ff'))),
            @(1,"FAIL restart ${picture}: 5900/10000 pixels show sky where ground was",@(,@(0,41,100,59,'#b5d0ff'))),
            @(1,"FAIL restart ${picture}: 64/10000 pixels show sky where ground was",@(,@(0,40,8,8,'#b2d0ff'))),
            @(1,"FAIL restart ${picture}: 100/10000 pixels show sky where ground was",@(,@(90,90,10,10,'#000000'))),
            @(1,"FAIL restart ${picture}: 6/10000 pixels show sky where ground was",@(,@(50,50,6,1,'#b5d0ff'))),
            @(0,"PASS restart $picture 5/10000 pixels lost their ground",@(,@(50,50,5,1,'#b5d0ff'))),
            @(0,"PASS restart $picture 0/10000 pixels lost their ground",@(,@(0,40,100,60,'#548a40'))),
            @(2,"REVIEW restart $picture 400/10000 changed pixels, no holes to the sky",@(,@(20,50,20,20,'#7a5030')))) {
            Save-View "$root/restart/$picture.png" $case[2]
            $lines = @(Invoke-GateEvaluation $root)
            Assert-Gate ($lines[-1] -eq $case[0] -and $lines -contains $case[1] -and
                @($lines -match '^(FAIL|REVIEW)').Count -eq [int]($case[0] -ne 0)) "$($case[1]) instead of $($lines -match "restart $picture")"
        }
        # Missing, unreadable, one flat colour or another size.
        Remove-Item -LiteralPath "$root/restart/$picture.png"
        $lines = @(Invoke-GateEvaluation $root)
        Assert-Gate ($lines[-1] -eq 1 -and $lines -contains "FAIL restart ${picture}: picture missing or unreadable" -and
            @($lines -match '^FAIL').Count -eq 1) "missing $picture"
        Save-View "$root/restart/$picture.png" @(,@(0,0,100,100,'#b5d0ff'))
        $lines = @(Invoke-GateEvaluation $root)
        Assert-Gate ($lines[-1] -eq 1 -and $lines -contains "FAIL restart ${picture}: every visible pixel is #b5d0ff") "flat $picture"
        $img.Save("$root/restart/$picture.png",[Drawing.Imaging.ImageFormat]::Png)
        $lines = @(Invoke-GateEvaluation $root)
        Assert-Gate ($lines[-1] -eq 1 -and $lines -contains "FAIL restart ${picture}: 10x10, before has 100x100") "size $picture"
        Save-View "$root/restart/$picture.png"
    }
    # A first picture that is missing or shows hardly any ground leaves nothing to compare with.
    Remove-Item -LiteralPath "$root/restart/before.png"
    $lines = @(Invoke-GateEvaluation $root)
    Assert-Gate ($lines[-1] -eq 1 -and @($lines -match '^FAIL').Count -eq 3 -and
        $lines -contains 'FAIL restart after: before picture missing or unreadable') 'missing before'
    foreach ($picture in $views) { Save-View "$root/restart/$picture.png" @(,@(0,40,100,45,'#b5d0ff')) }
    $lines = @(Invoke-GateEvaluation $root)
    Assert-Gate ($lines[-1] -eq 1 -and @($lines -match '^FAIL').Count -eq 3 -and
        $lines -contains 'FAIL restart before: only 1500/10000 pixels of before show ground') 'no ground before'
    # Terrain across the whole top edge is ground too: its colours must not be taken for sky, and a hole there counts.
    $mountain = @(0,0,100,30,'#7a6a58')
    foreach ($picture in $views) { Save-View "$root/restart/$picture.png" @(,$mountain) }
    $lines = @(Invoke-GateEvaluation $root)
    Assert-Gate ($lines[-1] -eq 0 -and $lines -contains 'PASS restart after 0/10000 pixels lost their ground') 'terrain at the top edge'
    foreach ($picture in 'failed','after') {
        Save-View "$root/restart/$picture.png" @($mountain,@(20,0,16,16,'#b5d0ff'))
        $lines = @(Invoke-GateEvaluation $root)
        Assert-Gate ($lines[-1] -eq 1 -and @($lines -match '^(FAIL|REVIEW)').Count -eq 1 -and
            $lines -contains "FAIL restart ${picture}: 256/10000 pixels show sky where ground was") "hole at the top edge $picture"
        Save-View "$root/restart/$picture.png" @(,$mountain)
    }
    # Terrain everywhere: nothing confirms the background colour, so the comparison proves nothing.
    foreach ($picture in $views) { Save-View "$root/restart/$picture.png" @(,@(0,0,100,40,'#7a6a58')) }
    $lines = @(Invoke-GateEvaluation $root)
    Assert-Gate ($lines[-1] -eq 1 -and @($lines -match '^FAIL').Count -eq 3 -and
        $lines -contains 'FAIL restart after: only 0/10000 pixels of before show the background, its colour is not confirmed') 'terrain only'
    foreach ($picture in $views) { Save-View "$root/restart/$picture.png" }
    # Another colour than the view's background, black, terrain in the picture, or no picture at all: nothing is compared.
    $path = "$root/restart/background.png"
    Save-Background $path '#7a6a58'
    $lines = @(Invoke-GateEvaluation $root)
    Assert-Gate ($lines[-1] -eq 1 -and @($lines -match '^FAIL').Count -eq 3 -and
        $lines -contains 'FAIL restart before: only 0/10000 pixels of before show the background, its colour is not confirmed') 'wrong background'
    foreach ($case in 'black, nothing was drawn','not only background: #4a7a30 at 0,40, #b5d0ff at 0,0','picture missing or unreadable') {
        if ($case -like 'black*') { Save-Background $path '#000000' }
        elseif ($case -like 'not*') { Save-View $path }
        else { Remove-Item -LiteralPath $path }
        $lines = @(Invoke-GateEvaluation $root)
        Assert-Gate ($lines[-1] -eq 1 -and @($lines -match '^FAIL').Count -eq 4 -and $lines -contains "FAIL restart background: $case" -and
            $lines -contains 'FAIL restart after: no valid background picture to compare with') "background $case"
    }
    $img.Save($path,[Drawing.Imaging.ImageFormat]::Png)
    $lines = @(Invoke-GateEvaluation $root)
    Assert-Gate ($lines[-1] -eq 1 -and @($lines -match '^FAIL restart background: ').Count -eq 1) 'background of another scene'
    Save-Background $path
    # A partial run judges its two steps and can never pass. Without the mark in the manifest it is a broken whole run.
    $whole = $root
    $root = "$whole/partial"
    New-Item -ItemType Directory -Path $root | Out-Null
    Copy-Item -Recurse "$whole/standalone","$whole/restart" $root
    '{"java":"21.0.13.1","partial":false}' | Set-Content "$root/manifest.json"
    Assert-ExitCode 1
    '{"java":"21.0.13.1","partial":true}' | Set-Content "$root/manifest.json"
    $lines = @(Invoke-GateEvaluation $root)
    Assert-Gate ($lines[-1] -eq 3 -and $lines[0] -match '^PARTIAL run: only standalone and restart .*cannot pass the whole gate' -and
        !($lines -match '^(FAIL|REVIEW)') -and $lines -contains 'PASS standalone hud' -and
        $lines -contains 'PASS restart after 0/10000 pixels lost their ground' -and
        !($lines -match '^PASS (?!standalone |restart |manifest Java 21$)')) "partial $($lines -match '^FAIL')"
    Assert-ExitCode 3
    Save-View "$root/restart/after.png" @(,@(30,60,16,16,'#b5d0ff'))
    Assert-ExitCode 1
    # All nine steps do not help while the manifest says partial.
    $root = $whole
    '{"java":"21.0.13.1","partial":true}' | Set-Content "$root/manifest.json"
    Assert-ExitCode 3
    '{"java":"21.0.13.1","partial":false}' | Set-Content "$root/manifest.json"
    Assert-ExitCode 0
    # One opaque colour is no picture. The first real run had VulkanMod's flat sky, a dead renderer gives black.
    $path = "$root/vulkanmod/opaque.png"
    $whole = [IO.File]::ReadAllBytes($path)
    foreach ($case in @(181,208,255,'b5d0ff'),@(0,0,0,'000000')) {
        $flat = [Drawing.Bitmap]::new(10,10)
        try {
            foreach ($x in 0..9) { foreach ($y in 0..9) { $flat.SetPixel($x,$y,[Drawing.Color]::FromArgb(255,$case[0],$case[1],$case[2])) } }
            $flat.Save($path,[Drawing.Imaging.ImageFormat]::Png)
        } finally { $flat.Dispose() }
        $lines = @(Invoke-GateEvaluation $root)
        Assert-Gate ($lines[-1] -eq 1 -and @($lines -match '^FAIL').Count -eq 1 -and
            $lines -contains "FAIL vulkanmod opaque: every visible pixel is #$($case[3])") "flat $($case[3])"
    }
    [IO.File]::WriteAllBytes($path,$whole)
    # A report cut short is a failure, whether the missing module was expected on or off.
    foreach ($case in @('sodium','vesperterrain'),@('sodium-engine','entityocclusion'),@('boost-engine','videosettings')) {
        $path = "$root/$($case[0])/vesper-engine.json"
        $whole = Get-Content -Raw -LiteralPath $path
        $report = Read-GateObject $path
        $report.modules.psobject.Properties.Remove($case[1])
        $report | ConvertTo-Json -Depth 5 | Set-Content $path
        $lines = @(Invoke-GateEvaluation $root)
        Assert-Gate ($lines[-1] -eq 1 -and @($lines -match "^FAIL $($case[0]) modules: $($case[1]) missing").Count -eq 1) "missing $($case[1])"
        $whole | Set-Content $path
    }
    # What the collector reports as INCOMPLETE must fail here on its own, with everything else in order.
    foreach ($case in @('sodium','problem','screenshot not saved','driver'),@('vanilla','worldReady',$false,'driver'),
        @('restart','problem','left the world','driver'),@('vulkanmod','withinTime',$false,'time'),
        @('sodium-engine','runner','timeout','time'),@('standalone','origin','-4,12','camera'),
        @('restart','origin',$null,'camera')) {
        $path = "$root/$($case[0])/run.json"
        $whole = Get-Content -Raw -LiteralPath $path
        foreach ($change in 'set','remove') {
            $run = $whole | ConvertFrom-Json
            if ($change -eq 'set') { $run.($case[1]) = $case[2] }
            else { $run.psobject.Properties.Remove($case[1]) }
            $run | ConvertTo-Json | Set-Content $path
            $lines = @(Invoke-GateEvaluation $root)
            Assert-Gate ($lines[-1] -eq 1 -and @($lines -match '^FAIL').Count -eq 1 -and
                (Test-Fail $lines "$($case[0]) $($case[3])")) "$change $($case[0]) $($case[1])"
        }
        $whole | Set-Content $path
    }
    # Without vanilla's camera there is nothing to compare with.
    $path = "$root/vanilla/run.json"
    $whole = Get-Content -Raw -LiteralPath $path
    $run = $whole | ConvertFrom-Json
    $run.origin = $null
    $run | ConvertTo-Json | Set-Content $path
    $lines = @(Invoke-GateEvaluation $root)
    Assert-Gate ($lines[-1] -eq 1 -and @($lines -match '^FAIL \S+ camera: ').Count -eq 10) 'missing vanilla camera'
    $whole | Set-Content $path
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
    foreach ($provider in 'vesper-vulkan-sodium-lithium','standalone','boost-engine','sodium-engine','sodium','restart','vanilla') {
        $path = "$root/$provider/vesper-engine.json"
        $report = Read-GateObject $path
        switch ($provider) {
            standalone { $report.modules.vesperterrain.drawsSubmitted=0 }
            vesper-vulkan-sodium-lithium { $report.environment.versions.lithium='' }
            boost-engine { $report.environment.preset='default' }
            sodium-engine { $report.modules.lightscan.state='off'; $report.engine.state='off' }
            sodium { $report.engine.state='on' }
            restart { $report.modules.vesperterrain.fallbacks=1 }
            vanilla { $report.environment | Add-Member NoteProperty failure 'detection failed' }
        }
        $report | ConvertTo-Json -Depth 5 | Set-Content $path
    }
    Assert-ExitCode 1
    $lines = @(Invoke-GateEvaluation $root)
    foreach ($failure in 'vesper-vulkan-sodium-lithium loaded mods','standalone renderer','boost-engine profile','sodium-engine modules','sodium-engine engine','sodium engine','restart fallback',
        'vanilla profile','vanilla no crash report','sodium entities','vulkanmod hud','vulkanmod-engine boot',
        'vulkanmod-engine driver','vulkanmod-engine time','vulkanmod-engine camera','vulkanmod-engine leaves') {
        Assert-Gate (Test-Fail $lines $failure) $failure
    }
    foreach ($line in 'FAIL sodium entities: every pixel is transparent','FAIL vulkanmod hud: 3x3, vanilla has 10x10',
        'FAIL vulkanmod-engine leaves: picture missing or unreadable') {
        Assert-Gate ($lines -contains $line) $line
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
        Assert-Gate (Test-Fail $lines $failure) $failure
    }
    'PASS fake gate tests'
} finally {
    $img.Dispose()
    if ((Split-Path $root -Parent) -eq [IO.Path]::GetTempPath().TrimEnd('\') -and (Split-Path $root -Leaf) -as [guid]) {
        Remove-Item -LiteralPath $root -Recurse -Force
    }
}
