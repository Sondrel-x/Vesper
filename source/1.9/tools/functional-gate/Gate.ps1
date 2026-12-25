# Offline only. No process control or game directory access.
Add-Type -AssemblyName System.Drawing
if (-not ('GatePixels' -as [type])) {
    Add-Type -ReferencedAssemblies System.Drawing -TypeDefinition @"
using System.Drawing;
public static class GatePixels {
    public static bool HasContent(Bitmap image) {
        if (image.RawFormat.Guid != System.Drawing.Imaging.ImageFormat.Png.Guid) return false;
        int first = -1;
        for (int y=0; y<image.Height; y++)
            for (int x=0; x<image.Width; x++) {
                Color pixel = image.GetPixel(x,y);
                if (pixel.A == 0) continue;
                int rgb = pixel.ToArgb() & 0xffffff;
                if (first < 0) first = rgb;
                if (first != rgb) return true;
            }
        return false;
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
    $camera = (Read-GateObject "$root/vanilla/run.json").origin
    function Write-GateCheck($label, $ok) {
        if ($ok) { Write-Output "PASS $name $label" }
        else { Write-Output "FAIL $name $label"; $result.code = 1 }
    }
    foreach ($step in ($plan.providers + $plan.restart)) {
        $name = $step.name
        $dir = Join-Path $root $name
        $run = Read-GateObject "$dir/run.json"
        $log = Read-GateFile "$dir/latest.log"
        Write-GateCheck 'no crash report' (($run.crashReports -is [int] -or $run.crashReports -is [long]) -and $run.crashReports -eq 0 -and
            !(Get-ChildItem -LiteralPath "$dir/crash-reports" -File -ErrorAction SilentlyContinue))
        Write-GateCheck 'log' (![string]::IsNullOrWhiteSpace($log) -and
            $log -notmatch 'mixin.*(error|fail|exception|fatal)|(error|fatal|exception|fail).*mixin')
        if ($step.refusal) {
            Write-GateCheck 'clean refusal' ($run.booted -is [bool] -and !$run.booted -and
                $run.refusal -ceq $step.refusal -and $run.cleanExit -is [bool] -and $run.cleanExit)
            continue
        }
        Write-GateCheck 'boot' ($run.booted -is [bool] -and $run.booted)
        Write-GateCheck 'exit' (($run.exitCode -is [int] -or $run.exitCode -is [long]) -and $run.exitCode -eq 0)
        # The driver must say it finished: a missing problem field is not the same as no problem.
        Write-GateCheck 'driver' ($run -and $run.psobject.Properties['problem'] -and $null -eq $run.problem -and
            $run.worldReady -is [bool] -and $run.worldReady)
        Write-GateCheck 'time' ($run.withinTime -is [bool] -and $run.withinTime -and $run.runner -ceq 'exited')
        Write-GateCheck 'camera' ($run.origin -is [string] -and $run.origin -match '^-?\d+,-?\d+$' -and $run.origin -ceq $camera)
        $report = Read-GateObject "$dir/vesper-engine.json"
        Write-GateCheck 'engine report' ($null -ne $report)
        $envInfo = $report.environment
        Write-GateCheck 'profile' ($null -eq $envInfo.failure -and $envInfo.profile -is [string] -and $envInfo.profile -ceq $step.profile -and
            ($name -ne 'boost-engine' -or ($envInfo.fpsBoost -is [bool] -and $envInfo.fpsBoost -and $envInfo.preset -ceq 'fps-boost')))
        # The engine as a whole: off in the controls, on at its defaults in the setup steps.
        if ($step.engine) { Write-GateCheck 'engine' ($report.engine.state -ceq $step.engine) }
        $mods = $report.modules.psobject.Properties
        $valid = $report.modules -is [pscustomobject] -and @($mods).Count -gt 0
        # A truncated report must not pass: every module of this build has to be listed.
        foreach ($id in $plan.modules) {
            if (@($mods | ForEach-Object { $_.Name }) -cnotcontains $id) { $valid = $false }
        }
        foreach ($id in $step.on) {
            if ($report.modules.$id.state -cne 'on') { $valid = $false }
        }
        foreach ($mod in $mods) {
            if ($mod.Name -cnotin $step.on -and $mod.Value.state -cne 'off') { $valid = $false }
        }
        Write-GateCheck 'modules' $valid
        $terrain = $report.modules.vesperterrain
        if ($step.reuse) {
            $first = Read-GateObject "$root/$($step.reuse)/run.json"
            Write-GateCheck 'persistence' ($first.savedSettings -match '^[a-f0-9]{64}$' -and
                $run.loadedSettings -ceq $first.savedSettings -and $first.savedProfile -ceq $step.profile -and
                $run.loadedProfile -ceq $first.savedProfile)
            # The failure latch adds one to fallbacks. Require a frame fallback too.
            Write-GateCheck 'fallback' ($terrain.state -ceq 'off' -and
                $terrain.failure -ceq $step.forceFailure -and !$terrain.translucentFailure -and
                $terrain.reason -ceq "fell back to $($step.fallback): $($step.forceFailure)" -and
                ($terrain.fallbacks -is [int] -or $terrain.fallbacks -is [long]) -and $terrain.fallbacks -ge 2 -and
                $run.worldReady -is [bool] -and $run.worldReady)
            continue
        }
        if ($step.renderer) {
            Write-GateCheck 'renderer' ($terrain.state -ceq 'on' -and !$terrain.failure -and
                ($terrain.drawsSubmitted -is [int] -or $terrain.drawsSubmitted -is [long]) -and $terrain.drawsSubmitted -gt 0)
        }
        foreach ($scene in $plan.shots) {
            $shot = $reference = $null
            try {
                $shot = [Drawing.Bitmap]::new("$dir/$scene.png")
                if (![GatePixels]::HasContent($shot)) { throw 'Empty or invalid PNG' }
                if ($name -ne 'vanilla') {
                    $reference = [Drawing.Bitmap]::new("$root/vanilla/$scene.png")
                    if ($shot.Size -ne $reference.Size) { throw 'Resolution mismatch' }
                }
                if ($name -eq 'standalone') {
                    $count = [GatePixels]::Count($shot,$reference)
                    $total = $shot.Width * $shot.Height
                    $label = "$scene $count/$total differing pixels"
                    if ($count -gt $total * $plan.reviewFraction) {
                        Write-Output "REVIEW $name $label"
                        if (!$result.code) { $result.code = 2 }
                    } else { Write-GateCheck $label $true }
                } else { Write-GateCheck $scene $true }
            } catch { Write-GateCheck $scene $false }
            finally {
                if ($shot) { $shot.Dispose() }
                if ($reference) { $reference.Dispose() }
            }
        }
    }
    $result.code
}

if ($MyInvocation.InvocationName -ne '.') {
    if ($args.Count -ne 1) { throw 'Supply an evidence directory' }
    $lines = @(Invoke-GateEvaluation (Resolve-Path -LiteralPath $args[0]).Path)
    $lines[0..($lines.Count-2)]
    exit $lines[-1]
}
