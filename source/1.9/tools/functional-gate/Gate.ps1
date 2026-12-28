# Offline only. No process control or game directory access.
Add-Type -AssemblyName System.Drawing
if (-not ('GatePixels' -as [type])) {
    Add-Type -ReferencedAssemblies System.Drawing -TypeDefinition @"
using System;
using System.Collections.Generic;
using System.Drawing;
public static class GatePixels {
    static int Apart(int a, int b) {
        return Math.Max(Math.Abs((a>>16&255)-(b>>16&255)), Math.Max(Math.Abs((a>>8&255)-(b>>8&255)), Math.Abs((a&255)-(b&255))));
    }
    // Null when the picture shows only the background, flat or gently graded, otherwise the reason.
    public static string Background(Bitmap image, int spread, int neighbour, int groundDistance) {
        if (image.RawFormat.Guid != System.Drawing.Imaging.ImageFormat.Png.Guid) return "not a PNG";
        int[] row = new int[image.Width], low = {255,255,255}, high = new int[3];
        int first = image.GetPixel(0,0).ToArgb() & 0xffffff;
        for (int y=0; y<image.Height; y++)
            for (int x=0; x<image.Width; x++) {
                Color pixel = image.GetPixel(x,y);
                if (pixel.A != 255) return "transparent at " + x + "," + y;
                int rgb = pixel.ToArgb() & 0xffffff;
                bool bad = (x>0 && Apart(rgb,row[x-1])>neighbour) || (y>0 && Apart(rgb,row[x])>neighbour);
                row[x] = rgb;
                for (int c=0;c<3;c++) {
                    int v = (rgb >> (8*c)) & 255;
                    low[c] = Math.Min(low[c],v);
                    high[c] = Math.Max(high[c],v);
                    if (high[c]-low[c]>spread) bad = true;
                }
                if (bad)
                    return "not only background: #" + rgb.ToString("x6") + " at " + x + "," + y + ", #" + first.ToString("x6") + " at 0,0";
            }

        return Apart(first,0) <= groundDistance ? "black, nothing was drawn" : null;
    }
    // Same view twice: {ground pixels before, of those now sky, pixels that changed clearly, background pixels before}.
    // The sky colours come only from the background picture, never from the view itself: terrain may fill its top edge.
    // Fog has the colour of the sky, so fully fogged ground counts as sky. Black counts as sky too: nothing was drawn.
    public static long[] Holes(Bitmap background, Bitmap before, Bitmap after, int skyTolerance, int groundDistance) {
        if (before.Size != after.Size) throw new ArgumentException();
        Dictionary<int,int> sky = new Dictionary<int,int>(), apart = new Dictionary<int,int>();
        for (int y=0; y<background.Height; y++)
            for (int x=0; x<background.Width; x++) sky[background.GetPixel(x,y).ToArgb() & 0xffffff] = 0;
        sky[0] = 0;
        long ground = 0, holes = 0, changed = 0, shown = 0;
        for (int y=0; y<before.Height; y++)
            for (int x=0; x<before.Width; x++) {
                int a = before.GetPixel(x,y).ToArgb() & 0xffffff, b = after.GetPixel(x,y).ToArgb() & 0xffffff;
                if (Apart(a,b) > groundDistance) changed++;
                int far = FromSky(a,sky,apart);
                if (far <= skyTolerance && Apart(a,0) > groundDistance) shown++;
                if (far <= groundDistance) continue;
                ground++;
                if (FromSky(b,sky,apart) <= skyTolerance) holes++;
            }
        return new long[] { ground, holes, changed, shown };
    }
    static int FromSky(int rgb, Dictionary<int,int> sky, Dictionary<int,int> known) {
        int least;
        if (known.TryGetValue(rgb, out least)) return least;
        least = 255;
        foreach (int colour in sky.Keys) least = Math.Min(least, Apart(rgb,colour));
        known[rgb] = least;
        return least;
    }
    // Null when the picture shows something, otherwise the reason. One colour is no picture, whatever the colour.
    public static string Problem(Bitmap image) {
        if (image.RawFormat.Guid != System.Drawing.Imaging.ImageFormat.Png.Guid) return "not a PNG";
        int first = -1;
        for (int y=0; y<image.Height; y++)
            for (int x=0; x<image.Width; x++) {
                Color pixel = image.GetPixel(x,y);
                if (pixel.A == 0) continue;
                int rgb = pixel.ToArgb() & 0xffffff;
                if (first < 0) first = rgb;
                if (first != rgb) return null;
            }
        return first < 0 ? "every pixel is transparent" : "every visible pixel is #" + first.ToString("x6");
    }
    public static long Count(Bitmap a, Bitmap b) {
        if (a.Size != b.Size) throw new System.ArgumentException();
        long count = 0;
        for (int y=0; y<a.Height; y++)
            for (int x=0; x<a.Width; x++)
                if (a.GetPixel(x,y).ToArgb()!=b.GetPixel(x,y).ToArgb()) count++;
        return count;
    }
}
"@
}

function Get-GatePlan {
    $config = Get-Content -Raw -LiteralPath "$PSScriptRoot/configs-gate.json" | ConvertFrom-Json
    $steps = $config.providers + $config.restart
    if ($config.rounds -ne 1 -or $steps.Count * $config.timeoutSeconds -ge 1500) {
        throw 'Invalid gate budget'
    }
    if ($config.restart.pictures.Count -lt 3 -or $config.restart.pictures[0] -cne 'background' -or
        !($config.holes.minGround -gt 0) -or !($config.holes.minBackground -gt 0) -or $null -eq $config.holes.maxHoles) {
        throw 'Invalid gate picture check'
    }
    if (!$config.modules -or @($steps | ForEach-Object { $_.on } | Where-Object { $_ -and $_ -cnotin $config.modules }).Count) {
        throw 'Invalid gate module list'
    }
    return $config
}

function Read-GateFile($path) {
    if (Test-Path -LiteralPath $path -PathType Leaf) {
        return Get-Content -LiteralPath $path -Raw -Encoding UTF8 -ErrorAction SilentlyContinue
    }
}

function Read-GateObject($path) {
    try {
        $value = Read-GateFile $path | ConvertFrom-Json -ErrorAction Stop
        if ($value -is [pscustomobject]) { return $value }
    } catch {}
}

function Invoke-GateEvaluation($root) {
    $plan = Get-GatePlan
    $result = @{code=0}
    $steps = @($plan.providers) + $plan.restart
    # collect.py --partial says so in the manifest. Only this one pair may be judged alone, and never with exit 0.
    $manifest = Read-GateObject "$root/manifest.json"
    $recovered = $false
    foreach ($repeat in $manifest.repeats) {
        foreach ($prior in $repeat.steps) {
            $oldDir = "$root/$($repeat.archive)/$prior"
            if (-not (Test-Path -LiteralPath $oldDir)) { continue }
            $old = Read-GateObject "$oldDir/run.json"
            if ($old.crashReports -gt 0 -or $null -eq $old.exitCode -or $old.exitCode -ne 0 -or
                (Get-ChildItem -LiteralPath "$oldDir/crash-reports" -File -ErrorAction SilentlyContinue)) {
                $recovered = $true
                Write-Output "REVIEW prior crash $prior exit $($old.exitCode) $($old.exitHex) in $($repeat.archive)"
            }
        }
        Write-Output "repeated steps: $($repeat.steps -join ', ') ($($repeat.reason), archive $($repeat.archive))"
    }
    $partial = $manifest -and $manifest.psobject.Properties['partial'] -and $manifest.partial -ne $false
    if ($partial) {
        $steps = @($steps | Where-Object { $_.name -cin $plan.restart.reuse,$plan.restart.name })
        Write-Output "PARTIAL run: only $($steps.name -join ' and ') are judged. It cannot pass the whole gate."
    }
    $base = $steps[0].name # the first step sets the camera and the reference pictures: vanilla in a whole run
    $camera = (Read-GateObject "$root/$base/run.json").origin
    function Write-GateCheck($label, $ok, $why) {
        if ($ok) { Write-Output "PASS $name $label" }
        else { Write-Output "FAIL $name $label$(if ($why) { ": $why" })"; $result.code = 1 }
    }
    $java21 = '^21(?:\.\d+)*(?:[-+][\w.+-]+)?\z'
    $name = 'manifest'
    Write-GateCheck 'Java 21' ($manifest.java -is [string] -and $manifest.java -match $java21) "got '$($manifest.java)'"
    foreach ($step in $steps) {
        $name = $step.name
        $dir = Join-Path $root $name
        $run = Read-GateObject "$dir/run.json"
        $log = Read-GateFile "$dir/latest.log"
        Write-GateCheck 'Java 21' ($run.java -is [string] -and $run.java -match $java21) "got '$($run.java)'"
        Write-GateCheck 'no crash report' (($run.crashReports -is [int] -or $run.crashReports -is [long]) -and $run.crashReports -eq 0 -and
            !(Get-ChildItem -LiteralPath "$dir/crash-reports" -File -ErrorAction SilentlyContinue)) 'crash report present or count missing'
        $mixin = [regex]::Match("$log", '(?im)^.*(mixin.*(error|fail|exception|fatal)|(error|fatal|exception|fail).*mixin).*$').Value.Trim()
        Write-GateCheck 'log' (![string]::IsNullOrWhiteSpace($log) -and
            $log -notmatch 'mixin.*(error|fail|exception|fatal)|(error|fatal|exception|fail).*mixin') $(if ($mixin) { $mixin } else { 'missing or empty' })
        if ($step.refusal) {
            Write-GateCheck 'clean refusal' ($run.booted -is [bool] -and !$run.booted -and
                $run.refusal -ceq $step.refusal -and $run.cleanExit -is [bool] -and $run.cleanExit) "booted '$($run.booted)', refusal '$($run.refusal)', cleanExit '$($run.cleanExit)'"
            continue
        }
        Write-GateCheck 'boot' ($run.booted -is [bool] -and $run.booted) "booted '$($run.booted)'"
        Write-GateCheck 'exit' (($run.exitCode -is [int] -or $run.exitCode -is [long]) -and $run.exitCode -eq 0) "exitCode '$($run.exitCode)'"
        # The driver must say it finished: a missing problem field is not the same as no problem.
        Write-GateCheck 'driver' ($run -and $run.psobject.Properties['problem'] -and $null -eq $run.problem -and
            $run.worldReady -is [bool] -and $run.worldReady) "problem '$($run.problem)', worldReady '$($run.worldReady)'"
        Write-GateCheck 'time' ($run.withinTime -is [bool] -and $run.withinTime -and $run.runner -ceq 'exited') "withinTime '$($run.withinTime)', runner '$($run.runner)'"
        Write-GateCheck 'camera' ($run.origin -is [string] -and $run.origin -match '^-?\d+,-?\d+$' -and $run.origin -ceq $camera) "origin '$($run.origin)', $base '$camera'"
        $report = Read-GateObject "$dir/vesper-engine.json"
        Write-GateCheck 'engine report' ($null -ne $report) 'missing or not JSON'
        if ($step.validation -or ($report -and $report.psobject.Properties['finalReport'])) {
            Write-GateCheck 'final report' ($report.finalReport -is [bool] -and $report.finalReport) 'expected finalReport=true from shutdown'
        }
        $envInfo = $report.environment
        Write-GateCheck 'profile' ($null -eq $envInfo.failure -and $envInfo.profile -is [string] -and $envInfo.profile -ceq $step.profile -and
            ($name -ne 'boost-engine' -or ($envInfo.fpsBoost -is [bool] -and $envInfo.fpsBoost -and $envInfo.preset -ceq 'fps-boost'))) "profile '$($envInfo.profile)', preset '$($envInfo.preset)', failure '$($envInfo.failure)'"
        # The engine as a whole: off in the controls, on at its defaults in the setup steps.
        if ($step.engine) { Write-GateCheck 'engine' ($report.engine.state -ceq $step.engine) "'$($report.engine.state)', expected $($step.engine)" }
        if ($step.validation) {
            $vk = $report.modules.vkgame
            Write-GateCheck "Vulkan" ($vk.drawsTheGame -is [bool] -and $vk.drawsTheGame -and
                ($vk.framesShown -is [int] -or $vk.framesShown -is [long]) -and $vk.framesShown -gt 0) "expected Vulkan drawing and at least one presented frame"
        }
        if ($step.validation -and $step.profile -ceq 'sodium') {
            $versions = $envInfo.versions
            Write-GateCheck 'loaded mods' ($versions.sodium -ceq '0.8.12+mc1.21.11' -and
                $versions.lithium -is [string] -and ![string]::IsNullOrWhiteSpace($versions.lithium)) 'expected supported Sodium and a loaded Lithium version'
        }
        $mods = $report.modules.psobject.Properties
        $wrong = @()
        if ($report.modules -isnot [pscustomobject] -or !@($mods).Count) { $wrong += 'no module list' }
        # A truncated report must not pass: every module of this build has to be listed.
        foreach ($id in $plan.modules) {
            if (@($mods | ForEach-Object { $_.Name }) -cnotcontains $id) { $wrong += "$id missing" }
        }
        foreach ($id in $step.on) {
            $entry = $report.modules.$id
            if ($id -ceq 'taskbudget' -and $name -cin 'standalone','restart' -and $entry.state -ceq 'off' -and
                $entry.reason -is [string] -and
                $entry.reason -cmatch '\Afailed, off for this session: a deferred packet waited ([0-9]+\.[0-9]+(?:E[0-9]+)?) ms, over the 20 ms limit\z' -and
                [double]$Matches[1] -gt 20) {
                Write-Output "NOTE $name taskbudget off: $($entry.reason)"
                continue
            }
            if ($report.modules.$id.state -cne 'on') { $wrong += "$id not on" }
        }
        foreach ($mod in $mods) {
            if ($mod.Name -cnotin $step.on -and $mod.Value.state -cne 'off') { $wrong += "$($mod.Name) not off" }
        }
        Write-GateCheck 'modules' (!$wrong.Count) ($wrong -join ', ')
        $terrain = $report.modules.vesperterrain
        if ($step.reuse) {
            $first = Read-GateObject "$root/$($step.reuse)/run.json"
            Write-GateCheck 'persistence' ($first.savedSettings -match '^[a-f0-9]{64}$' -and
                $run.loadedSettings -ceq $first.savedSettings -and $first.savedProfile -ceq $step.profile -and
                $run.loadedProfile -ceq $first.savedProfile) 'settings or profile differ from the saved ones'
            # The failure latch adds one to fallbacks. Require a frame fallback too.
            Write-GateCheck 'fallback' ($terrain.state -ceq 'off' -and
                $terrain.failure -ceq $step.forceFailure -and !$terrain.translucentFailure -and
                $terrain.reason -ceq "fell back to $($step.fallback): $($step.forceFailure)" -and
                ($terrain.fallbacks -is [int] -or $terrain.fallbacks -is [long]) -and $terrain.fallbacks -ge 2 -and
                $run.worldReady -is [bool] -and $run.worldReady) "vesperterrain '$($terrain.state)', reason '$($terrain.reason)', fallbacks '$($terrain.fallbacks)'"
            # One view before the failure, in the failing frame and five seconds later: ground must not turn into sky.
            # What counts as sky comes from a picture without any terrain, and the view before the failure has to confirm it.
            $background, $views = $step.pictures
            $first = $views[0]
            $usable = $false
            $sky = $null
            try {
                try { $sky = [Drawing.Bitmap]::new("$dir/$background.png") } catch { throw 'picture missing or unreadable' }
                $problem = [GatePixels]::Background($sky,$plan.holes.skySpread,$plan.holes.skyNeighbour,$plan.holes.groundDistance)
                if ($problem) { throw $problem }
                $usable = $true
                Write-GateCheck $background $true
            } catch { Write-GateCheck $background $false $_.Exception.Message }
            foreach ($picture in $views) {
                $shot = $reference = $null
                try {
                    try { $shot = [Drawing.Bitmap]::new("$dir/$picture.png") } catch { throw 'picture missing or unreadable' }
                    $problem = [GatePixels]::Problem($shot)
                    if ($problem) { throw $problem }
                    try { $reference = [Drawing.Bitmap]::new("$dir/$first.png") } catch { throw "$first picture missing or unreadable" }
                    if ($shot.Size -ne $reference.Size) {
                        throw "$($shot.Width)x$($shot.Height), $first has $($reference.Width)x$($reference.Height)"
                    }
                    if (!$usable) { throw "no valid $background picture to compare with" }
                    if ($sky.Size -ne $reference.Size) {
                        throw "$background is $($sky.Width)x$($sky.Height), $first has $($reference.Width)x$($reference.Height)"
                    }
                    $ground, $holes, $changed, $shown = [GatePixels]::Holes($sky,$reference,$shot,$plan.holes.skyTolerance,$plan.holes.groundDistance)
                    $total = $shot.Width * $shot.Height
                    # A background colour the view never shows is unproven: holes of another colour would go unnoticed.
                    if ($shown -lt $total * $plan.holes.minBackground) { throw "only $shown/$total pixels of $first show the background, its colour is not confirmed" }
                    # Without ground in the first picture nothing could be lost, so the comparison would prove nothing.
                    if ($ground -lt $total * $plan.holes.minGround) { throw "only $ground/$total pixels of $first show ground" }
                    if ($holes -gt $total * $plan.holes.maxHoles) { throw "$holes/$total pixels show sky where ground was" }
                    if ($changed -gt $total * $plan.reviewFraction) {
                        Write-Output "REVIEW $name $picture $changed/$total changed pixels, no holes to the sky"
                        if (!$result.code) { $result.code = 2 }
                    } else { Write-GateCheck "$picture $holes/$total pixels lost their ground" $true }
                } catch { Write-GateCheck $picture $false $_.Exception.Message }
                finally {
                    if ($shot) { $shot.Dispose() }
                    if ($reference) { $reference.Dispose() }
                }
            }
            if ($sky) { $sky.Dispose() }
            continue
        }
        if ($step.renderer) {
            Write-GateCheck 'renderer' ($terrain.state -ceq 'on' -and !$terrain.failure -and
                ($terrain.drawsSubmitted -is [int] -or $terrain.drawsSubmitted -is [long]) -and $terrain.drawsSubmitted -gt 0) "vesperterrain '$($terrain.state)', failure '$($terrain.failure)', drawsSubmitted '$($terrain.drawsSubmitted)'"
        }
        foreach ($scene in $plan.shots) {
            $shot = $reference = $null
            try {
                try { $shot = [Drawing.Bitmap]::new("$dir/$scene.png") } catch { throw 'picture missing or unreadable' }
                $problem = [GatePixels]::Problem($shot)
                if ($problem) { throw $problem }
                if ($name -ne $base) {
                    try { $reference = [Drawing.Bitmap]::new("$root/$base/$scene.png") } catch { throw "$base picture missing or unreadable" }
                    if ($shot.Size -ne $reference.Size) {
                        throw "$($shot.Width)x$($shot.Height), $base has $($reference.Width)x$($reference.Height)"
                    }
                }
                if ($name -eq 'standalone' -and !$partial) { # a partial run has no vanilla to compare with
                    $count = [GatePixels]::Count($shot,$reference)
                    $total = $shot.Width * $shot.Height
                    $label = "$scene $count/$total differing pixels"
                    if ($count -gt $total * $plan.reviewFraction) {
                        Write-Output "REVIEW $name $label"
                        if (!$result.code) { $result.code = 2 }
                    } else { Write-GateCheck $label $true }
                } else { Write-GateCheck $scene $true }
            } catch { Write-GateCheck $scene $false $_.Exception.Message }
            finally {
                if ($shot) { $shot.Dispose() }
                if ($reference) { $reference.Dispose() }
            }
        }
    }
    if ($partial -and !$result.code) { $result.code = 3 } # the judged steps are fine, the gate is still open
    if ($recovered -and !$result.code) {
        Write-Output 'Passed after repeating a step with incomplete or crash evidence. A person decides.'
        $result.code = 4
    }
    $result.code
}

if ($MyInvocation.InvocationName -ne '.') {
    if ($args.Count -ne 1) { throw 'Supply an evidence directory' }
    $lines = @(Invoke-GateEvaluation (Resolve-Path -LiteralPath $args[0]).Path)
    $lines[0..($lines.Count-2)]
    exit $lines[-1]
}
