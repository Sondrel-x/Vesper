# packwiz and .mrpack

Source: packwiz docs, `source/1.9/src/Modpack.java`.

| Command | Does |
| --- | --- |
| `packwiz init` | New pack: `pack.toml`, `index.toml` |
| `packwiz modrinth install sodium` | Adds `mods/sodium.pw.toml` |
| `packwiz pin <mod>` | Keeps it out of updates |
| `packwiz update --all` | Newest versions. Read the diff before testing |
| `packwiz refresh` | After changing a file by hand |
| `packwiz serve` | Test server for packwiz-installer |
| `packwiz modrinth export` | Makes the `.mrpack`. Needs a version in `pack.toml` |

`side` in each mod file: `client`, `server` or `both`.

## .mrpack
A zip with `modrinth.index.json` (`formatVersion` 1) and `overrides/`, `client-overrides/`, `server-overrides/`. Each file has a path, SHA-1, SHA-512, size, sides and download links. Paths can attack: refuse `..`, drive letters, backslashes and Windows device names such as `CON`. Vesper's importer does. `build_pack.py --check` covers all but the device names.

## Vesper's import limits
512 MB per file, 4 GB in total, 20,000 files, only `minecraft` and `fabric-loader` as dependencies.
