$ErrorActionPreference='Stop'
$base=(Resolve-Path "$PSScriptRoot\..\..").Path
$cache="$HOME\.cache\vesper-dev"
$hud="$cache\hud-1.21.11"
$root=Join-Path $cache ("qa-"+[guid]::NewGuid().ToString('N').Substring(0,8))
Write-Output $root
if ($env:VESPER_PRIVATE_SODIUM_BRIDGE) {throw 'Use default staging'}
node "$base/tools/stage-engine.cjs" "$root/stage"
if ($LASTEXITCODE) {throw 'stage'}
$src="$root/stage/src/vesper/play/mixin/TitleMixin.java"
$code=[IO.File]::ReadAllText($src).Replace('if(vesperMenu!=null)vesperMenu.background(g);','if(vesperMenu!=null){vesperMenu.background(g); if(++qaFrames==100)System.out.println("QA title Play="+vesperMenu.showing());}').Replace('@Unique private PlayMenu','@Unique private int qaFrames; @Unique private PlayMenu')
[IO.File]::WriteAllText($src,$code)
Get-ChildItem "$root/stage/src","$base/hud/sodium-vulkan" -Recurse -Filter *.java | ForEach-Object {'"'+$_.FullName.Replace('\','/')+'"'} | Set-Content "$root/files" -Encoding ascii
javac -proc:none --release 21 -encoding UTF-8 -nowarn -cp "$hud/mapped.jar;$hud/loader.jar;$hud/libs/*;$cache/mods/sodium-fabric-0.8.12+mc1.21.11.jar" -d "$root/classes" "@$root/files"
if ($LASTEXITCODE) {throw 'compile'}
jar cf "$root/hud.jar" -C "$root/classes" . -C "$root/stage/resources" .
if ($LASTEXITCODE) {throw 'jar'}
$fabric=Get-Content "$cache/fabric-1.21.11-0.20.1.json" -Raw | ConvertFrom-Json
$game=Get-Content "$cache/game-1.21.11.json" -Raw | ConvertFrom-Json
$names=@()
$cp=foreach($lib in $fabric.libraries){
    $g,$a,$v=$lib.name.Split(':')
    $names+="$g/$a"
    "$cache/libraries/$($g.Replace('.','/'))/$a/$v/$a-$v.jar"
}
foreach($lib in $game.libraries){
    if($lib.rules | Where-Object {($_.action -eq 'allow' -and $_.os.name -and $_.os.name -ne 'windows') -or ($_.action -eq 'disallow' -and (!$_.os.name -or $_.os.name -eq 'windows'))}){continue}
    $g,$a,$v,$extra=$lib.name.Split(':')
    if(!$extra -and "$g/$a" -in $names){continue}
    if($lib.downloads.artifact){$cp+="$cache/libraries/$($lib.downloads.artifact.path)"}
}
$client="$cache/client-1.21.11.jar"
if((Get-FileHash $client -Algorithm SHA1).Hash -ne $game.downloads.client.sha1){throw 'client hash'}
$cp+=$client
foreach($path in $cp){if(!(Test-Path $path)){throw $path}}
$failed=$false; $lock=[IO.File]::Open("$cache/local-game/.gpu.lock",'Open','ReadWrite','ReadWrite')
try {
    $lock.Lock(0,1)
    foreach($look in 'vesper','vanilla'){
        if(Get-Process java,javaw -ErrorAction SilentlyContinue){throw 'Java already running'}
        $dir="$root/$look"
        New-Item -ItemType Directory "$dir/mods","$dir/assets/indexes","$dir/tmp" | Out-Null
        Copy-Item "$root/hud.jar" "$dir/mods"
        '{"objects":{}}' | Set-Content "$dir/assets/indexes/local.json" -Encoding ascii
        'onboardAccessibility:false' | Set-Content "$dir/options.txt" -Encoding ascii
        $argsFile=@(
            "-Xmx3G -Duser.home=$dir -Djava.io.tmpdir=$dir/tmp -Dvesper.menus=$look"
            '-Dvesper.engine.vkdevice=off -Dvesper.engine.vkterrain=off'
            ('-cp "'+($cp -join ';')+'" '+$fabric.mainClass)
            '--username VesperLocalTest --accessToken 0 --version 1.21.11 --gameDir . --assetsDir assets --assetIndex local --width 1600 --height 900'
        )
        ($argsFile -replace '\\','/') | Set-Content "$dir/launch.args" -Encoding ascii
        $proc=Start-Process java.exe -WindowStyle Hidden -WorkingDirectory $dir -ArgumentList '@launch.args' -PassThru -RedirectStandardOutput "$dir/out.log" -RedirectStandardError "$dir/err.log"
        try {
            for($i=0;$i -lt 110;$i++){
                if($proc.WaitForExit(1000)){break}
                if(Select-String 'QA title' "$dir/out.log" -Quiet){Start-Sleep 3;break}
            }
        } finally {if(!$proc.HasExited){$proc.Kill();$proc.WaitForExit()}}
        Get-Content "$dir/out.log","$dir/err.log" -Tail 6
        if(!(Select-String "QA title Play=$($look -eq 'vesper')" "$dir/out.log" -Quiet)){$failed=$true;Write-Warning "Unverified $look"}
    }
} finally {$lock.Dispose()}
if($failed){throw "Incomplete title checks"}
