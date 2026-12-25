# Third-party inventory for private 2.2 review

Source snapshot 30af5f5. Paths below start at source/1.9 unless stated. This records declared inputs. Unknown means the exact upstream metadata or final package has not been checked. Notice status records observed files only. No determination of obligations or permission is implied.

## Sodium decided by Sondrel

* Desktop presets: decided 2026-12-24. The Sodium + Vesper engine setup is the default. The launcher downloads Sodium.
* Mobile apps: decided 2026-12-25. The Android and iOS apps keep shipping with Sodium inside. Both take the same unmodified jar, sodium-fabric-0.8.12+mc1.21.11.jar, pinned by SHA-512 in resources/catalog.tsv.
* The Sodium mesh bridge stays out of released files.
* Mobile notice: root mobile/native/licences.py puts Sodium's authors, licence name, links and full licence text in both apps (vesper/vesper-licences and the Open-source licences section of the profile content screen). The text comes from the bundled jar or a reviewed copy in mobile/licences. Staging and packaging fail without it. A desktop copy of the jar has a LICENSE.md of 5 to 6 KB at its root. Its wording has not been read and that copy's SHA-512 has not been checked yet. No reviewed copy is in the repository. The mrpack does not contain Sodium. It includes a file naming the licence and links.
* The desktop launcher's notice status is still unknown.

* Desktop downloads Sodium 0.8.12 (PolyForm Shield 1.0.0, owner supplied) via resources/catalog.tsv project AANobbMI, version NFkjnzWE. Engine.chosenForOpenGL adds core to every managed preset including FPS + QoL and Competitive PvP, skips Custom and resolves dependencies and overrides. RenderBackend filters Sodium and dependents for VulkanMod. The launcher embeds the catalog. No standalone Sodium jar appears in tracked desktop resources.
* Review recommendations in src/Vesper.java and PresetOptions.java, options and warnings in PerformanceChoices, PerformancePage and PerformanceWarnings, backend trials and Nvidium fallback in BackendTrial and GpuRenderer. Check Modrinth search, updates, profile import and Modpack export for indirect links. Compatibility, ConflictPopup, ConflictResolver, ModScanner and PresetMetadata also recognize it. Detection alone does not install it.
* Root mobile/defaults.py selects Sodium by default. mobile/build.py fetches and hashes it and writes a download link into the mrpack. mobile/native/prepare.py downloads and **bundles** it in both apps. Android's profiles/android.patch includes a runtime check. Both routes read the same catalog.
* Developer inputs include root .github/render-research.txt, tools/local-game/run_local.py, functional-gate/configs-gate.json and bench-matrix lineups and archives. Keep VESPER_PRIVATE_SODIUM_BRIDGE unset and verify stage-engine.cjs exclusions with CheckEngineJar.java. Historical RELEASE-2.2-preview.md describes the former recommendation.
* If the decision is reversed, remove the managed download, mobile selections and recommendations, regenerate metadata and rebuild all payloads. Revisit every direct dependency (voxy, iris, better-block-entities, sodium-extra, nvidium, sspb, cull-fewer-leaves), their dependents and Sodium Relief. Check imports, overrides, research downloads and old cached libraries for reintroduction. Preserve user files and conflict detection. Test clean and upgraded OpenGL profiles without Sodium and check the resulting archives and indexes.

## Packaged software and runtime inputs

|Component and version|Delivery and use|Licence|Notice|
|---|---|---|---|
|Optis / Osmium 1.0.0|Bundled optis-intermediary.jar repair, src/RenderCompatibility.java|CC0 per source|LICENSE_osmium present in tracked jar|
|Inter via flatlaf-fonts-inter 4.1|Downloaded by tools/fetch-vendor.sh and merged into launcher|SIL OFL for font, wrapper unknown|unknown|
|Gson, Fabric Loader API and remaining vendor jars, versions unknown|Launcher imports and merged vendor directory from v1.6 Source.zip via build-release.sh|unknown|unknown, check duplicate paths in tools/pack_launcher.py|
|Java runtime, Windows build unknown, macOS 21 and 25|Bundled runtime-input and macos/package.sh images|unknown|unknown|
|Azul Zulu 21.0.13.1 and 25.0.5.1|Windows runtime downloads pinned by SHA-256 in windows/main.go|unknown|unknown|
|Go runtime and NSIS installer stub, exact versions unknown|Windows launcher and setup|unknown|unknown|
|Fabric intermediary 1.21.11, Loader 0.20.1 and profile libraries|Windows build input and desktop profile resolution, src/Engine.java|unknown|unknown|
|Minecraft Java 1.21.11, assets, natives and game libraries|Game downloads per manifest, resolved versions unknown|unknown|unknown|
|Amethyst Android 9423d6054115767b56de7ed0b83ed18fc1eba3c2|Android app runtime, mobile/native/prepare.py|unknown|README mentions credits, packaged notice unknown|
|Amethyst iOS f98c4133c72d39e06ceac42b57cc4477c52105fc|iOS app runtime, same script|unknown|unknown|
|Fabric Loader 0.19.5 and manifest libraries|Mobile profile download, native profile JSON bundled, menu compiles against 0.18.4|unknown|unknown|

The combined HUD 0.5.0 includes engine code. tools/build-engine.sh also creates split jars. No nested jar or licence/notice filename was found in tracked resources/vesper-hud.jar or mobile/native/wardrobe/sonder-hud.jar. Recheck rebuilt jars and the mobile v1.9 HUD. Build classpaths alone do not establish bundling. Enumerate all merged classes, nested jars, native dependencies, vendor versions, manifest libraries and notices from actual outputs before sign-off. These external inputs remain unresolved.

## Desktop preset and optional downloads

One row per resources/catalog.tsv entry. Filename supplies the version where encoded, otherwise unknown. The TSV also pins URLs and SHA-512. Group shows selection context. Overrides and user-selected content can differ. Licence and notice apply to each listed download.

|Group|Project|Pinned file|Licence|Notice|
|---|---|---|---|---|
|core|fabric-api|fabric-api-0.141.7+1.21.11.jar|unknown|unknown|
|core|sodium|sodium-fabric-0.8.12+mc1.21.11.jar|PolyForm Shield 1.0.0|unknown|
|core|lithium|lithium-fabric-0.21.4+mc1.21.11.jar|unknown|unknown|
|core|ferrite-core|ferritecore-8.2.0-fabric.jar|unknown|unknown|
|core|immediatelyfast|ImmediatelyFast-Fabric-1.14.4+1.21.11.jar|unknown|unknown|
|core|entityculling|entityculling-fabric-1.12.3-mc1.21.11.jar|unknown|unknown|
|core|dynamic-fps|dynamic-fps-3.11.6+minecraft-1.21.11-fabric.jar|unknown|unknown|
|qol|modmenu|modmenu-17.0.1.jar|unknown|unknown|
|qol|appleskin|appleskin-fabric-mc1.21.11-3.0.8.jar|unknown|unknown|
|qol|shulkerboxtooltip|shulkerboxtooltip-fabric-5.2.16+1.21.11.jar|unknown|unknown|
|qol|simple-voice-chat|voicechat-fabric-1.21.11-2.6.24.jar|unknown|unknown|
|terrain|voxy|voxy-0.2.16-beta+1.21.11.jar|unknown|unknown|
|terrain|lKiXKLvv|lod-server-support-fabric-0.22.0+1.21.11.jar|unknown|unknown|
|maps|xaeros-minimap|xaerominimap-fabric-1.21.11-26.6.2.jar|unknown|unknown|
|maps|xaeros-world-map|xaeroworldmap-fabric-1.21.11-1.47.2.jar|unknown|unknown|
|qol|eXts2L7r|placeholder-api-2.8.2+1.21.10.jar|unknown|unknown|
|iris|iris|iris-fabric-1.10.8+mc1.21.11.jar|unknown|unknown|
|essential|essential|Essential_1-5-2_fabric_1-21-11.jar|unknown|unknown|
|krypton|krypton|krypton-0.2.10.jar|unknown|unknown|
|fast-ip-ping|fast-ip-ping|fast-ip-ping-v1.0.12-mc1.21.11-fabric.jar|unknown|unknown|
|fadeless|fadeless|fadeless-2.0.7-1.21.11.jar|unknown|unknown|
|voxy-extra|voxy-extra|voxy-extra-0.2.4.jar|unknown|unknown|
|c2me-fabric|c2me-fabric|c2me-fabric-mc1.21.11-0.4.0-alpha.0.28.jar|unknown|unknown|
|voxy-extra|9s6osm5g|cloth-config-21.11.169-fabric.jar|unknown|unknown|
|fullbright|full-brightness-toggle|fullbrightnesstoggle-1.21.11-4.5.jar|unknown|unknown|
|reload|rrls|rrlsFabric-5.1.15+mc.1.21.11.jar|unknown|unknown|
|fullbright|e0M1UDsY|collective-1.21.11-8.32.jar|unknown|unknown|
|reload|ohNO6lps|ForgeConfigAPIPort-v21.11.1-mc1.21.11-Fabric.jar|unknown|unknown|
|oneclient|modernfix|modernfix-5.26.3-build.2.jar|unknown|unknown|
|oneclient|zfastnoise|zfastnoise-1.1.2+1.21.11.jar|unknown|unknown|
|oneclient|particle_core|particle_core-0.3.2+1.21.11.jar|unknown|unknown|
|oneclient|fzzy_config|fzzy_config-0.7.7+1.21.11.jar|unknown|unknown|
|oneclient|zconfig|zconfig-1.0.0+1.21.x.jar|unknown|unknown|
|oneclient|fabric-language-kotlin|fabric-language-kotlin-1.14.4+kotlin.2.5.0.jar|unknown|unknown|
|core|moreculling|moreculling-fabric-1.21.11-1.6.2.jar|unknown|unknown|
|zoom|1eAoo2KR|yet_another_config_lib_v3-3.8.2+1.21.11-fabric.jar|unknown|unknown|
|zoom|zoomify|zoomify-2.15.2+1.21.11.jar|unknown|unknown|
|core|sodium-relief|sodiumrelief-mc12111-1.3.0.jar|unknown|unknown|
|extra-render|better-block-entities|bbe-fabric-1.3.4+mc1.21.11.jar|unknown|unknown|
|extra-render|badoptimizations|BadOptimizations-2.4.1-1.21.11.jar|unknown|unknown|
|threadtweak|threadtweak|threadtweak-fabric-0.1.8+mc1.21.11.jar|unknown|unknown|
|optional-performance|optis|osmium-1.0.0.jar|unknown|unknown|
|optional-performance|gnetum|Gnetum-4.7.0+1.21.11-fabric.jar|unknown|unknown|
|optional-performance|scalablelux|ScalableLux-0.1.6+fabric.c25518a-all.jar|unknown|unknown|
|optional-performance|lomka|lomka-0.7.0-fabric+1.21.11.jar|unknown|unknown|
|optional-performance|asynclogger|asynclogger-2.2.3+1.21.11-fabric.jar|unknown|unknown|
|optional-performance|fastquit|fastquit-3.1.3+mc1.21.11.jar|unknown|unknown|
|experimental|ixeris|Ixeris-4.7.1+1.21.11-fabric.jar|unknown|unknown|
|experimental|exordium|exordium-fabric-2.1.1-mc1.21.11.jar|unknown|unknown|
|experimental|perceptiframe|perceptiframe-2.0.0.jar|unknown|unknown|
|experimental|ayg7iYUG|fpsflow-1.8.3-mc1.21.11-java21.jar|unknown|unknown|
|perf-visual|sodium-extra|sodium-extra-fabric-0.9.1+mc1.21.11.jar|unknown|unknown|
|perf-visual|entity-view-distance|entity-view-distance-1.7.1+1.21.11.jar|unknown|unknown|
|perf-visual|block-entity-rd|BlockEntityRenderDistance-1.0.0+mc1.21.11.jar|unknown|unknown|
|perf-visual|better-biome-blend|betterbiomeblend-fabric-1.21.11-1.4.0.jar|unknown|unknown|
|perf-loading|quick-pack|quick-pack-fabric-1.5.2+1.21.11.jar|unknown|unknown|
|perf-loading|language-reload|language-reload-1.7.7+1.21.11.jar|unknown|unknown|
|perf-loading|0pack2reload|0Pack2Reload-Fabric-1.21.11-1.1.0.jar|unknown|unknown|
|perf-loading|dimension-leak-fix|dimension-leak-fix-mc1.21.11-fabric-1.0.4.jar|unknown|unknown|
|perf-loading|hotbar-lag-fixer|hotbarlagfixer-1.1.0.jar|unknown|unknown|
|perf-audio|sound-culling|soundculling-2.1.0.jar|unknown|unknown|
|perf-audio|framepacer|framepacer-1.2-1.15-1.21.11-multiloader.jar|unknown|unknown|
|perf-alt|nvidium|nvidium-0.4.3-beta13-1.21.11.jar|unknown|unknown|
|perf-alt|renderscale|renderscale-1.4.0-alpha.4-fabric+1.21.11.jar|unknown|unknown|
|perf-alt|obe|obe+1.21.11-1.2.16.jar|unknown|unknown|
|perf-alt|fastchest-revived|fastchestrevived-fabric-2.0.jar|unknown|unknown|
|perf-alt|cull-leaves|cullleaves-fabric-4.1.1.1+1.21.11.jar|unknown|unknown|
|perf-alt|optileaves-fabric|OptiLeaves-fabric-1.21.11-2.0.1.jar|unknown|unknown|
|perf-alt|smart-particles|smart_particles+mc1.21.11-1.11.10.jar|unknown|unknown|
|perf-alt|particull|PartiCull-fabric-1.21.11-v2.2.jar|unknown|unknown|
|perf-alt|particleculling|particleculling-1.0.0+mc1.21.11.jar|unknown|unknown|
|perf-alt|lazy-language-loader|lazy-language-loader-0.3.9.jar|unknown|unknown|
|perf-alt|async-pack-scan|async-pack-scan-0.2.14.jar|unknown|unknown|
|perf-alt|resourcepackcached|rpc-1.3.0+1.20.3-1.21.11-fabric.jar|unknown|unknown|
|perf-alt|forcecloseworldloadingscreen|forcecloseloadingscreen-2.3.4.jar|unknown|unknown|
|perf-alt|smooth-boot|SmoothBoot+1.21.11-1.0.0.jar|unknown|unknown|
|perf-alt|rsls|rsls-1.1.18.jar|unknown|unknown|
|perf-alt|audiothrottle|audiothrottle-1.0.1-1.21.11.jar|unknown|unknown|
|perf-alt|audio-engine-tweaks|audio_engine_tweaks-1.2.13+MC1.21.11 build 3.jar|unknown|unknown|
|perf-alt|fps-reducer|FpsReducer2-fabric-1.21.11-2.15.jar|unknown|unknown|
|perf-alt|idletweaks|IdleTweaks-1.2.1.jar|unknown|unknown|
|perf-alt|fastserverpings|FastServerPings-1.1.4+1.21.11.jar|unknown|unknown|
|perf-dep|midnightlib|midnightlib-fabric-1.10.1+1.21.11.jar|unknown|unknown|
|perf-dep|libjf|libjf-3.19.12.jar|unknown|unknown|
|oneclient|debugify|debugify-1.21.11+1.2.jar|unknown|unknown|
|oneclient|vmp|vmp-fabric-mc1.21.11-0.2.0+beta.7.227-all.jar|unknown|unknown|
|oneclient|sspb|sodium-shadowy-path-blocks-fabric-6.0.1.jar|unknown|unknown|
|oneclient|log-cleaner|logcleaner-1.0.0.jar|unknown|unknown|
|oneclient|structure-layout-optimizer|structure_layout_optimizer-1.1.5+1.21.11-fabric.jar|unknown|unknown|
|perf-alt|cull-fewer-leaves|cull-fewer-leaves-1.1.2+1.21.11-fabric.jar|unknown|unknown|
|iris|fastershadowmapper|fastershadowmapper+1.21.11-1.0.2.jar|unknown|unknown|
|perf-alt|sciophobia|sciophobia-1.2.5+1.21.11-fabric.jar|unknown|unknown|
|os-windows|windows-priority-boost|WindowsPriorityBoost-1.0.0.jar|unknown|unknown|
|os-mac|macos-input-fixes|macos-input-fixes-1.17.jar|unknown|unknown|
|os-linux|fix-keyboard-on-linux|fix-keyboard-on-linux-1.0.2.jar|unknown|unknown|
|mac-boost|gla|gla-1.2.0.jar|unknown|unknown|
|mac-boost|slipstream|slipstream-1.21.11-fabric-0.2.0.jar|unknown|unknown|
|perf-dep|resourceful-config|ResourcefulConfig-fabric-1.21.11-3.11.3.jar|unknown|unknown|
|vulkan|vulkanmod|VulkanMod-0.6.8+1.21.11.jar|unknown|unknown|

## Mobile mods

Native apps bundle defaults in mods and optional jars in vesper-library. The mrpack links defaults only. Native desktop_content.py copies source/1.9/resources/catalog.tsv and mobile/build.py reads the same file, so the pinned files are those in the table above. Apart from Sodium, the apps add no notice for any mod below. Whether each jar carries its own licence file has not been checked, and the licences remain unknown.

* Defaults (26) include fabric-api, lithium, ferrite-core, krypton, fast-ip-ping, modmenu, appleskin, dynamic-fps, entityculling, 9s6osm5g, fzzy_config, zconfig, fabric-language-kotlin, sodium, sodium-relief, moreculling, immediatelyfast, better-block-entities, threadtweak, c2me-fabric, modernfix, rrls, ohNO6lps, fadeless, particle_core, zfastnoise.
* Optional (8) include iris, gnetum, scalablelux, smart-particles, quick-pack, block-entity-rd, sound-culling, lazy-language-loader.

## Bundled packs

Windows full setup (installer/setup.nsi) lists the following files. Mobile desktop_content.py stages packs from the older installer using setup filenames. Compare actual mobile and macOS contents separately. For each file, version is as named or unknown, licence and notice unknown. Windows also references Photo-Credits.txt from external inputs.

* BSL_v7.1.04.1.zip
* Berserk-Mace.zip
* Blue_Edit_Texture_Pack.zip
* Frixion's White Rose Pack.zip
* Fullbright-UB-1.21 fub-6.0.zip
* Gold_Edit_Texture_Pack.zip
* InfusePack.zip
* Orange_Edit_Texture_Pack.zip
* PigPurp.zip
* PigPurp_Dark_Violet_Trims.zip
* Pink_Edit_Texture_Pack.zip
* Re-Zero-Totem-Sound-v1.21.9.zip
* Red_Edit_Muted_Vanilla_Wood.zip
* Red_Edit_Texture_Pack.zip
* Transparent Fog v3.zip
* TrimSMP-S2.zip
* White_Edit_Texture_Pack.zip
* reimagined_incendium_textures-v1.1.zip
* tgk @wend_rp.zip
