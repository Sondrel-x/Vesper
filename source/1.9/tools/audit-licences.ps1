Add-Type -AssemblyName System.IO.Compression.FileSystem
$catalog = @{}
Get-Content "$PSScriptRoot/../resources/catalog.tsv" | ForEach-Object {
    $fields = $_ -split "`t"
    $catalog[$fields[4]] = $fields[1]
}
$files = Get-ChildItem "$HOME/.cache/vesper-dev/mods" -Filter *.jar -Recurse
$files += Get-Item "$PSScriptRoot/../resources/*.jar", "$PSScriptRoot/../../../mobile/native/wardrobe/sonder-hud.jar"
foreach ($file in $files) {
    if ($file.Name -match 'essential|polydium|hotwire') { continue }
    $hash = (Get-FileHash -LiteralPath $file.FullName -Algorithm SHA512).Hash.ToLowerInvariant()
    $project = $catalog[$hash]
    if (!$project) {
        if ($file.Name -notin 'sonder-hud.jar','vesper-hud.jar','optis-intermediary.jar') { continue }
        $project = $file.Name
    }
    $zip = [IO.Compression.ZipFile]::OpenRead($file.FullName)
    try {
        $license = $null
        $meta = $zip.GetEntry('fabric.mod.json')
        if ($meta) {
            $reader = [IO.StreamReader]::new($meta.Open())
            try { $license = ($reader.ReadToEnd() | ConvertFrom-Json).license -join ', ' }
            finally { $reader.Dispose() }
        }
        $names = $zip.Entries.FullName -match '(^|/)[^/]*(licen[sc]e|notice|copying|copyright)[^/]*$' -notmatch '\.class$'
        [pscustomobject]@{Project=$project; SHA512=$hash; License=$license; Notices=$names -join ', '}
    } finally { $zip.Dispose() }
}
