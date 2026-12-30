# Endpoints

Source: Modrinth's openapi file at `40db6f5`.

| Call | For |
| --- | --- |
| `GET /search?query=&facets=[["project_type:mod"],["versions:1.21.11"],["categories:fabric"]]` | Search. Outer list is AND, inner is OR |
| `GET /project/{id}` | Sides, licence, status |
| `GET /projects?ids=["a","b"]` | Many at once |
| `GET /project/{id}/version?loaders=["fabric"]&game_versions=["1.21.11"]` | Fitting versions |
| `GET /version_file/{hash}?algorithm=sha512` | Which version is this file? |
| `POST /version_files` | The same for many hashes |
| `POST /version_files/update` | Newest fitting version per hash. Can be a beta: look at `version_type` |
| `GET /tag/game_version`, `/tag/loader` | Valid values |

A dependency has `project_id`, `version_id` (both can be null) and `dependency_type`: `required`, `optional`, `incompatible` or `embedded`. `embedded` is already inside the jar.

`client_side` and `server_side`: `required`, `optional`, `unsupported` or `unknown`. Libraries often say `optional` on both sides although your pack needs them.
