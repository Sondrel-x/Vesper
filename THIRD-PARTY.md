# Third-party inventory for private 2.2 review

Original snapshot 30af5f5, license review at 492cffa. Paths below start at source/1.9 unless stated. This records declared inputs. Unknown means the exact upstream metadata or final package has not been checked. Notice status records observed files only. No determination of obligations or permission is implied.

## Sodium decided by Sondrel: kept on desktop and mobile

* Desktop presets: decided 2026-12-24. The Sodium + Vesper engine setup is the default. The launcher downloads Sodium.
* Mobile apps: decided 2026-12-25. The Android and iOS apps keep shipping with Sodium inside. Both take the same unmodified jar, sodium-fabric-0.8.12+mc1.21.11.jar, pinned by SHA-512 in resources/catalog.tsv.
* The Sodium mesh bridge stays out of released files.
* Mobile notice: root mobile/native/licences.py puts Sodium's authors, license name, links and full license text in both apps (vesper/vesper-licences and the Open-source licenses section of the profile content screen). The license text comes only from the pinned jar, byte for byte, after its SHA-512 is checked. Staging and packaging fail if the jar has no license text or the packaged text differs. The mrpack does not contain Sodium. It includes a file naming the license and links.
* The desktop launcher's notice status is still unknown.

* Desktop downloads Sodium 0.8.12 (PolyForm Shield 1.0.0, owner supplied) via resources/catalog.tsv project AANobbMI, version NFkjnzWE. Engine.chosenForOpenGL adds core to every managed preset including FPS + QoL and Competitive PvP, skips Custom and resolves dependencies and overrides. RenderBackend filters Sodium and dependents for VulkanMod. The launcher embeds the catalog. No standalone Sodium jar appears in tracked desktop resources.
* Review recommendations in src/Vesper.java and PresetOptions.java, options and warnings in PerformanceChoices, PerformancePage and PerformanceWarnings, backend trials and Nvidium fallback in BackendTrial and GpuRenderer. Check Modrinth search, updates, profile import and Modpack export for indirect links. Compatibility, ConflictPopup, ConflictResolver, ModScanner and PresetMetadata also recognize it. Detection alone does not install it.
* Root mobile/defaults.py selects Sodium by default. mobile/build.py fetches and hashes it and writes a download link into the mrpack. mobile/native/prepare.py downloads and **bundles** it in both apps. Android's profiles/android.patch includes a runtime check. Both routes read the same catalog.
* Developer inputs include root .github/render-research.txt, tools/local-game/run_local.py, functional-gate/configs-gate.json and bench-matrix lineups and archives. Keep VESPER_PRIVATE_SODIUM_BRIDGE unset and verify stage-engine.cjs exclusions with CheckEngineJar.java. Historical RELEASE-2.2-preview.md describes the former recommendation.
* If the decision is reversed, remove the managed download, mobile selections and recommendations, regenerate metadata and rebuild all payloads. Revisit every direct dependency (voxy, iris, better-block-entities, sodium-extra, nvidium, sspb, cull-fewer-leaves), their dependents and Sodium Relief. Check imports, overrides, research downloads and old cached libraries for reintroduction. Preserve user files and conflict detection. Test clean and upgraded OpenGL profiles without Sodium and check the resulting archives and indexes.

## Packaged software and runtime inputs

|Component and version|Delivery and use|License|Notice|
|---|---|---|---|
|Optis / Osmium 1.0.0|Bundled optis-intermediary.jar repair, src/RenderCompatibility.java|CC0-1.0 per fabric.mod.json|LICENSE_osmium present in tracked jar|
|Inter via flatlaf-fonts-inter 4.1|Downloaded by tools/fetch-vendor.sh and merged into launcher|SIL OFL for font, wrapper unknown|unknown|
|Gson, Fabric Loader API and remaining vendor jars, versions unknown|Launcher imports and merged vendor directory from v1.6 Source.zip via build-release.sh|[Gson](https://github.com/google/gson) and [Loader](https://github.com/FabricMC/fabric-loader) projects Apache-2.0, exact inputs unknown|unknown, check duplicate paths in tools/pack_launcher.py|
|Java runtime, Windows build unknown, macOS 21 and 25|Bundled runtime-input and macos/package.sh images|unknown|unknown|
|Azul Zulu 21.0.13.1 and 25.0.5.1|Windows runtime downloads pinned by SHA-256 in windows/main.go|unknown|unknown|
|Go runtime and NSIS installer stub, exact versions unknown|Windows launcher and setup|[Go BSD terms](https://go.dev/LICENSE), [NSIS zlib/libpng with exceptions](https://nsis.sourceforge.io/License), exact inputs unknown|unknown|
|Fabric intermediary 1.21.11, Loader 0.20.1 and profile libraries|Windows build input and desktop profile resolution, src/Engine.java|[Loader project Apache-2.0](https://github.com/FabricMC/fabric-loader), remaining inputs unknown|unknown|
|Minecraft Java 1.21.11, assets, natives and game libraries|Game downloads per manifest, resolved versions unknown|unknown|unknown|
|Amethyst Android 9423d6054115767b56de7ed0b83ed18fc1eba3c2|Android app runtime, mobile/native/prepare.py|unknown|README mentions credits, packaged notice unknown|
|Amethyst iOS f98c4133c72d39e06ceac42b57cc4477c52105fc|iOS app runtime, same script|unknown|unknown|
|Fabric Loader 0.19.5 and manifest libraries|Mobile profile download, native profile JSON bundled, menu compiles against 0.18.4|[Loader project Apache-2.0](https://github.com/FabricMC/fabric-loader), libraries unknown|unknown|

The combined HUD 0.5.0 includes engine code. tools/build-engine.sh also creates split jars. No nested jar or license/notice filename was found in tracked resources/vesper-hud.jar or mobile/native/wardrobe/sonder-hud.jar. Recheck rebuilt jars and the mobile v1.9 HUD. Build classpaths alone do not establish bundling. Enumerate all merged classes, nested jars, native dependencies, vendor versions, manifest libraries and notices from actual outputs before sign-off. These external inputs remain unresolved.

Tracked inputs checked by tools/audit-licences.ps1 (SHA-512, paths relative to repository root).

* source/1.9/resources/optis-intermediary.jar `968e9e4ba8954ec30704b65c2e4c6d152b5efe75e1d119e435829a207d9bc27838eaffaed35b380d0242c7ee99b74460b30af8bb1b4ca187a3cb0db0218a3555`
* source/1.9/resources/vesper-hud.jar `eefd25657e2b3ddf90bcf41cf250be24bb4f6993c2c6bf57da0ed2e9884c771bb08af4a9d01dfb76948413b260ebf788af8b915ad819bc4f2afe380ad30fc79d`
* mobile/native/wardrobe/sonder-hud.jar `b10c00acf9d58efdda5fe20e85c9f461630ab55880190510cd0e3a73f45b7c2a9965e3092ccc9ebba03cc1ea8e0ca2e2417682b940930eef305faa2b05776928`

## Desktop preset and optional downloads

One row per resources/catalog.tsv entry. Filename supplies the version where encoded, otherwise unknown. The TSV also pins URLs and SHA-512. Group shows selection context. Overrides and user-selected content can differ. Each project link points to its Modrinth license label, which can change and does not establish terms for an older build. ARR means All Rights Reserved. Desktop downloads use the catalog CDN links. The mobile column identifies additional native app bundles. The Optis repair above is a separate file.

Run `./source/1.9/tools/audit-licences.ps1` from the repository root with the development cache available. The last three columns record root fabric.mod.json license, matching archive entry names and measured SHA-512 for exact catalog matches only. “None found” covers filename matches only, without inspecting nested archives or final installers. Unknown hash means no JAR inspection, including Essential (project page only).

|Group|Project|Pinned file|Project license|Mobile bundle|JAR declaration|Notice files|SHA-512|
|---|---|---|---|---|---|---|---|
|core|fabric-api|fabric-api-0.141.7+1.21.11.jar|[Apache-2.0](https://modrinth.com/mod/fabric-api)|Defaults|Apache-2.0|LICENSE-fabric-api|`23758d496268e905b228311dd61fe1c5409323f5ae703d618bce47f50553d1bd882aec218a831079ebf98702646a5f1e12a2c50746a6a1e04c0ddccd8f267487`|
|core|sodium|sodium-fabric-0.8.12+mc1.21.11.jar|[Polyform Shield 1.0.0](https://modrinth.com/mod/sodium)|Defaults|Polyform-Shield-1.0.0|LICENSE.md|`17fdb8240670d069e9bb4d00cd3d17afe28ea3f7ea7daf27fd32844f302516e7a889686429db81f2c7b73ad4afce703cac8963a8c3943cfebf45d2c570bd8256`|
|core|lithium|lithium-fabric-0.21.4+mc1.21.11.jar|[LGPL-3.0-only](https://modrinth.com/mod/lithium)|Defaults|LGPL-3.0-only|LICENSE.md|`f14a5c3d2fad786347ca25083f902139694f618b7c103947f2fd067a7c5ee88a63e1ef8926f7d693ea79ed7d00f57317bae77ef9c2d630bf5ed01ac97a752b94`|
|core|ferrite-core|ferritecore-8.2.0-fabric.jar|[MIT](https://modrinth.com/mod/ferrite-core)|Defaults|MIT|None found|`3210926a82eb32efd9bcebabe2f6c053daf5c4337eebc6d5bacba96d283510afbde646e7e195751de795ec70a2ea44fef77cb54bf22c8e57bb832d6217418869`|
|core|immediatelyfast|ImmediatelyFast-Fabric-1.14.4+1.21.11.jar|[LGPL-3.0-or-later](https://modrinth.com/mod/immediatelyfast)|Defaults|LGPL-3.0-or-later|LICENSE_ImmediatelyFast|`d8e22ec825a94e10aed6d2b3da258eed2517b86f67c8ef1f5a8cb014ca96227c6d52223c33e39dafefc0ecd3223d87fd13348a9ea8286c1271d3de952586cf27`|
|core|entityculling|entityculling-fabric-1.12.3-mc1.21.11.jar|[tr7zw Protective License](https://modrinth.com/mod/entityculling)|Defaults|tr7zw Protective License|LICENSE-EntityCulling|`9a69ae25c533997be328954819393c58ec33682f9d3d0eae5fe006753542e1708e8146298a800170a27c128444d434479e5d97963be66fee30131ed47e04dbdf`|
|core|dynamic-fps|dynamic-fps-3.11.6+minecraft-1.21.11-fabric.jar|[MIT](https://modrinth.com/mod/dynamic-fps)|Defaults|unknown|unknown|unknown|
|qol|modmenu|modmenu-17.0.1.jar|[MIT](https://modrinth.com/mod/modmenu)|Defaults|unknown|unknown|unknown|
|qol|appleskin|appleskin-fabric-mc1.21.11-3.0.8.jar|[Unlicense](https://modrinth.com/mod/appleskin)|Defaults|unknown|unknown|unknown|
|qol|shulkerboxtooltip|shulkerboxtooltip-fabric-5.2.16+1.21.11.jar|[MIT](https://modrinth.com/mod/shulkerboxtooltip)|—|unknown|unknown|unknown|
|qol|simple-voice-chat|voicechat-fabric-1.21.11-2.6.24.jar|[ARR](https://modrinth.com/mod/simple-voice-chat)|—|unknown|unknown|unknown|
|terrain|voxy|voxy-0.2.16-beta+1.21.11.jar|[ARR](https://modrinth.com/mod/voxy)|—|All-Rights-Reserved|None found|`d5159e2e745a9c50f16c67c54303b8a991dc5a1954e5cd7edc235c6f24ad2a045cb493e128717ed4e97352366ae83b03b3d73815342421e631c2a8995c48cccb`|
|terrain|lKiXKLvv|lod-server-support-fabric-0.22.0+1.21.11.jar|[MIT](https://modrinth.com/mod/lKiXKLvv)|—|MIT|LICENSE_lod-server-support-fabric, THIRD-PARTY-NOTICES|`9d906d8a40cc71813dde75615b950be0f5d1ba77b0cae56a440b47c9352d342d83183e037a4f622466c0b63bd57081b165818ce10d6975bd3347e37be656bdf4`|
|maps|xaeros-minimap|xaerominimap-fabric-1.21.11-26.6.2.jar|[ARR](https://modrinth.com/mod/xaeros-minimap)|—|All Rights Reserved|LICENSE_xaerohud|`dd6cb67230b0790f22c4eb7c4bd383a3fe7047e5d0cb0c3acf53b263eaef25c6410ede7b6b5789f2a77d7b6cd294f08d7301f3ceea48d85d2328594de02438fd`|
|maps|xaeros-world-map|xaeroworldmap-fabric-1.21.11-1.47.2.jar|[ARR](https://modrinth.com/mod/xaeros-world-map)|—|All Rights Reserved|None found|`85fba137b461bd6b68dee71468072082d081d8f8ed2ff2edd13bd57dc3d19bbce5ed77856b360a40384e4a6607fbad48c7c232e179a2504491c215817078aad1`|
|qol|eXts2L7r|placeholder-api-2.8.2+1.21.10.jar|[LGPL-3.0-only](https://modrinth.com/mod/eXts2L7r)|—|unknown|unknown|unknown|
|iris|iris|iris-fabric-1.10.8+mc1.21.11.jar|[LGPL-3.0-only](https://modrinth.com/mod/iris)|Optional|LGPL-3.0-only|None found|`f0cad4b6af593b6fc25738c4ef5a2b346125f9693d25a0d486858e54798d2ea87b24d1497e1bb4391729d7d9e490f42771f7fb468d4e1420e372d8643f9e2055`|
|essential|essential|Essential_1-5-2_fabric_1-21-11.jar|[ARR](https://modrinth.com/mod/essential)|—|unknown|unknown|unknown|
|krypton|krypton|krypton-0.2.10.jar|[LGPL-3.0-only](https://modrinth.com/mod/krypton)|Defaults|LGPL-3.0|LICENSE|`4dcd7228d1890ddfc78c99ff284b45f9cf40aae77ef6359308e26d06fa0d938365255696af4cc12d524c46c4886cdcd19268c165a2bf0a2835202fe857da5cab`|
|fast-ip-ping|fast-ip-ping|fast-ip-ping-v1.0.12-mc1.21.11-fabric.jar|[LGPL-3.0-only](https://modrinth.com/mod/fast-ip-ping)|Defaults|LGPL-3.0|LICENSE_fast-ip-ping|`965b6d26c426550951e071679b58f09fed9b8ff68e6d38b3b867477c080009d1f2bbbe909ae47457a55377ae1b8f12e860650b2fd22728eb603e309a38126a0c`|
|fadeless|fadeless|fadeless-2.0.7-1.21.11.jar|[MIT](https://modrinth.com/mod/fadeless)|Defaults|MIT|LICENSE_fadeless|`f60607aa38891129f77c3e5905afe806689411c6bb7e207866fc804f7ebfc84b3589fcab8d8e74980f7a0cfc663444bb4b84ff890bb8092dfbe82e98337a0eec`|
|voxy-extra|voxy-extra|voxy-extra-0.2.4.jar|[LGPL-3.0-only](https://modrinth.com/mod/voxy-extra)|—|LGPLv3|LICENSE_voxy-extra|`094021f614313b3357319dd6f4e3d5ca129de33fdb28cbdae2be36a0b48f2942dae078d7826a3fd50350bdbf1046d7494c9938788c54b3f2ceb94c9105d8e738`|
|c2me-fabric|c2me-fabric|c2me-fabric-mc1.21.11-0.4.0-alpha.0.28.jar|[LGPL-3.0-only](https://modrinth.com/mod/c2me-fabric)|Defaults|MIT|LICENSE-MIT.txt|`035f1722ea7b23e8a78d28f159d57cae89222f64e611230f452095f4f9d023ebdacd0fb89f03ebd04581642f134ed284e4d82f376706e8835711771bb27f9e3e`|
|voxy-extra|9s6osm5g|cloth-config-21.11.169-fabric.jar|[LGPL-3.0-only](https://modrinth.com/mod/9s6osm5g)|Defaults|GNU LGPLv3|LICENSE.md|`c3be6c1c8a94c69a888b5694e88dfece1e4512944bc32b7ca03f9ff0dbff056c52794598348b661064e68443e973647db76536431c11322a9d66875105ae4d0d`|
|fullbright|full-brightness-toggle|fullbrightnesstoggle-1.21.11-4.5.jar|[ARR](https://modrinth.com/mod/full-brightness-toggle)|—|All Right Reserved|LICENSE_fullbrightnesstoggle|`a1a8a35b32df2d022f646d432717557ab51baf15ad188e2d2b9362673747edcb338d7ab46b32a07d8d5f86ab4ff11b81e96d31fdf2a410f18adc14927ac15d2d`|
|reload|rrls|rrlsFabric-5.1.15+mc.1.21.11.jar|[OSL-3.0](https://modrinth.com/mod/rrls)|HUD-disabled fallback|OSL-3.0|LICENSE|`7f45e1ff141bd8a93bcebb1fe8ed612cdfc673253ff7952f1a0141ba01a8cae1c5d044a73b9f0b84a93b0db4b7f41a089ca8651900def7a1dcfac29cf63d135a`|
|fullbright|e0M1UDsY|collective-1.21.11-8.32.jar|[ARR](https://modrinth.com/mod/e0M1UDsY)|—|All Rights Reserved|LICENSE_collective|`25fceab7df75a0ff8ce8c3f998a9d86e279b0da8d971ac539d135052bfb7d651ad159af23892c250ebdd3064489aea47db677d3c2be6e4df20ac5e25551f5909`|
|reload|ohNO6lps|ForgeConfigAPIPort-v21.11.1-mc1.21.11-Fabric.jar|[MPL-2.0](https://modrinth.com/mod/ohNO6lps)|Defaults|MPL-2.0|LICENSE-ASSETS.md, LICENSE.md|`28791c992d613da14b8685505d3ef632ed53b5f1e1d517f0b41677d10f8419f192dfbde991308df6cda5d0f113c0aa8fc18ecf4a0834029403b16d2f68dc52d6`|
|oneclient|modernfix|modernfix-5.26.3-build.2.jar|[LGPL-3.0-only](https://modrinth.com/mod/modernfix)|Defaults|LGPL-3.0|LICENSE_modernfix|`81c991b1ab4e13a68cf79c25cd39cd3073348907ec002745c030d6a5d26fe5abd6eab1d35325e66acccdada2b78786c742581bd92e4e8ad9f3a424a0e98fe006`|
|oneclient|zfastnoise|zfastnoise-1.1.2+1.21.11.jar|[MPL-2.0](https://modrinth.com/mod/zfastnoise)|Defaults|Mozilla Public License 2.0|None found|`d118e3cc36290eb12de9b88eef51bd4bf6eb0b64b7d6a0131ca924bfcb61ee51002abbcbbb59f06196feecb8e880cce8981b97531f5094a3d48dd775746f65c2`|
|oneclient|particle_core|particle_core-0.3.2+1.21.11.jar|[MIT](https://modrinth.com/mod/RSeLon5O)|Defaults|MIT License|particle_core_LICENSE|`a31cfc8cdf8be7f4a7a6351b3c8e48c6576334436c7bcd07db998fd84ca8aa65c061bd4480884fa866d9c4705890a20d7d007cbdc034361fc8c0fd83a3ff944e`|
|oneclient|fzzy_config|fzzy_config-0.7.7+1.21.11.jar|[TDL M](https://modrinth.com/mod/hYykXjDp)|Defaults|Timefall Development Licence - Modified 1.3|fzzy_config_LICENSE|`4831d81b938eb379fffc355af19e24316cb8eb883daed7abedcdfa7d5a9392ca931b6b930b493fc9b4e4c4b16610b8079a53b561f15070312c697611743ef5b4`|
|oneclient|zconfig|zconfig-1.0.0+1.21.x.jar|[MPL-2.0](https://modrinth.com/mod/zconfig)|Defaults|Mozilla Public License 2.0|LICENSE_zconfig|`706819e56672a79a814a6b04a96cf5be585679c093a3027f5a2652ca60678c9bd24d5596fa7e373447e582a1360ab4c8540b023ca744ebabca1be426166d0b84`|
|oneclient|fabric-language-kotlin|fabric-language-kotlin-1.14.4+kotlin.2.5.0.jar|[Apache-2.0](https://modrinth.com/mod/fabric-language-kotlin)|Defaults|Apache-2.0|LICENSE_fabric-language-kotlin|`abba59557a24f1a8d01d5d34106bea4ab3af5e20a3329ca09ec838247105eacdcadf8c6bbf8c94a7849623df6b28efab17dd6fbe3729a57c83af982db6e9aac7`|
|core|moreculling|moreculling-fabric-1.21.11-1.6.2.jar|[GPL-3.0-only](https://modrinth.com/mod/moreculling)|Defaults|GPL-3.0-only|None found|`58cec88e84835c543d8604411f89a0984abe51f0332860354355ede290d2442fc33a86ecda1766e0b1a82ba4edfab27f3c9f6855c0af3234e200218b892756f2`|
|zoom|1eAoo2KR|yet_another_config_lib_v3-3.8.2+1.21.11-fabric.jar|[LGPL-3.0-or-later](https://modrinth.com/mod/1eAoo2KR)|—|unknown|unknown|unknown|
|zoom|zoomify|zoomify-2.15.2+1.21.11.jar|[LGPL-3.0-only](https://modrinth.com/mod/zoomify)|—|unknown|unknown|unknown|
|core|sodium-relief|sodiumrelief-mc12111-1.3.0.jar|[MIT](https://modrinth.com/mod/sodium-relief)|Defaults|MIT|LICENSE_sodiumrelief-mc12111|`76df06aeb0d28d330236c351bb8793c7b5778c084ef7f0ae3065f49fc99d9b443baa40b27c810d42ba537f2e1343160ae44e036b112dfd3fc40ac0cd14168f20`|
|extra-render|better-block-entities|bbe-fabric-1.3.4+mc1.21.11.jar|[LGPL-3.0-or-later](https://modrinth.com/mod/better-block-entities)|Defaults|LGPLv3|LICENSE|`1c8a513af8d9694cf9c41765cb8359aa3680ba9a1b8806d99c472ae325597db2c493a0389e602e3cf07b33c938b35012192504d5775c9cd3f308ab8c16376280`|
|extra-render|badoptimizations|BadOptimizations-2.4.1-1.21.11.jar|[ISC](https://modrinth.com/mod/badoptimizations)|—|unknown|None found|`ff91f1866f21a13a32d379080b8efb5d4e07577591228c1d307b34d052696c9bdcbaf7706208dfbac56abc2c29482a15edcbf11f69fc0a01e459c4c20a5c2c28`|
|threadtweak|threadtweak|threadtweak-fabric-0.1.8+mc1.21.11.jar|[MIT](https://modrinth.com/mod/threadtweak)|Defaults|MIT|LICENSE_threadtweak-fabric|`cab444eaecaa108b0d00eea9aa29415c4e2664ba64de3eedba3f63228686bc2d334f7de06bda22367244cfa0a4b21b7788e924108eef04bfe077bceff1c4b34e`|
|optional-performance|optis|osmium-1.0.0.jar|[MIT](https://modrinth.com/mod/optis)|—|unknown|unknown|unknown|
|optional-performance|gnetum|Gnetum-4.7.0+1.21.11-fabric.jar|[LGPL-3.0-only](https://modrinth.com/mod/gnetum)|Optional|LGPL-3.0-only|LICENSE|`c15fa5c4cec3328aa7fadd026e57b83631440f2e33090fd1a7c79f5f9ba8f017144a24a10d92a466c5a45096f304b5468c49f614be776c9b039f5cb0ef262036`|
|optional-performance|scalablelux|ScalableLux-0.1.6+fabric.c25518a-all.jar|[LGPL-3.0-only](https://modrinth.com/mod/scalablelux)|Optional|LGPL-3.0-only|None found|`729515c1e75cf8d9cd704f12b3487ddb9664cf9928e7b85b12289c8fbbc7ed82d0211e1851375cbd5b385820b4fedbc3f617038fff5e30b302047b0937042ae7`|
|optional-performance|lomka|lomka-0.7.0-fabric+1.21.11.jar|[LGPL-3.0-only](https://modrinth.com/mod/lomka)|—|unknown|unknown|unknown|
|optional-performance|asynclogger|asynclogger-2.2.3+1.21.11-fabric.jar|[LGPL-3.0-only](https://modrinth.com/mod/asynclogger)|—|LGPL-3.0-only|LICENSE, LICENSE_NightConfig, LICENSE_disruptor|`c85dca36e9f58981bac003f33e20c5d7dae425cbcb0a3f8af691cfd32f94e11905d50bae631a3d04c77a473dc22f489c6b4920394eb7c556e28996685a28cbf7`|
|optional-performance|fastquit|fastquit-3.1.3+mc1.21.11.jar|[MIT](https://modrinth.com/mod/fastquit)|—|MIT|LICENSE_fastquit|`29f080e82b58833cc2bb6af677c7b49825dbfeee8340d6952aadacbf83a3f5cdb71e2d1145b0e60f7454274577930c3600f3fe8a6f95cb5a423fa6f80d409a01`|
|experimental|ixeris|Ixeris-4.7.1+1.21.11-fabric.jar|[LGPL-3.0-only](https://modrinth.com/mod/ixeris)|—|LGPL-3.0-only|LICENSE, LICENSE-NightConfig|`b7f6282ff05aad44b2f6d20c0c1bc24f31ba679239463d0b77864667c85f0d115ffaaa2acd7d7e770c0f04f20e5fbd9f8814583b1de29a89b0220bef192cf793`|
|experimental|exordium|exordium-fabric-2.1.1-mc1.21.11.jar|[GPL-3.0-only](https://modrinth.com/mod/exordium)|—|unknown|unknown|unknown|
|experimental|perceptiframe|perceptiframe-2.0.0.jar|[MIT](https://modrinth.com/mod/perceptiframe)|—|unknown|unknown|unknown|
|experimental|ayg7iYUG|fpsflow-1.8.3-mc1.21.11-java21.jar|[AGPL-3.0-only](https://modrinth.com/mod/ayg7iYUG)|—|unknown|unknown|unknown|
|perf-visual|sodium-extra|sodium-extra-fabric-0.9.1+mc1.21.11.jar|[LGPL-3.0-only](https://modrinth.com/mod/sodium-extra)|—|LGPLv3|LICENSE.txt|`6fb4228c2466efd5f2a4766f5c29ba31123e75842fdcfd3699f45646abe1ed17418f47d1468066f4e059e6d8f20d583b6d77696e78f3dd8a0af5e041dec84487`|
|perf-visual|entity-view-distance|entity-view-distance-1.7.1+1.21.11.jar|[LGPL-3.0-only](https://modrinth.com/mod/entity-view-distance)|—|unknown|unknown|unknown|
|perf-visual|block-entity-rd|BlockEntityRenderDistance-1.0.0+mc1.21.11.jar|[MIT](https://modrinth.com/mod/block-entity-rd)|Optional|unknown|unknown|unknown|
|perf-visual|better-biome-blend|betterbiomeblend-fabric-1.21.11-1.4.0.jar|[Unlicense](https://modrinth.com/mod/better-biome-blend)|—|unknown|unknown|unknown|
|perf-loading|quick-pack|quick-pack-fabric-1.5.2+1.21.11.jar|[MIT](https://modrinth.com/mod/quick-pack)|Optional|GPLv3|None found|`d97c4d3ed4b64220afa93e3a74005c022c4042adeb2e60b867e1c026e01c12c6a28f59f401ee15c86afcca71f6034dca1b285e8502a59b67d55b68958f0b5f35`|
|perf-loading|language-reload|language-reload-1.7.7+1.21.11.jar|[MIT](https://modrinth.com/mod/language-reload)|—|MIT|LICENSE|`9524eac303b875382fabba4ae15e70408c668daa3ed9ffbee2a538b57c55e890a178d36899cfc369c20c8f19a7aaa6b07b8f5dd83f346ed5e78122bcb3b20198`|
|perf-loading|0pack2reload|0Pack2Reload-Fabric-1.21.11-1.1.0.jar|[Nova Relay License 1.0](https://modrinth.com/mod/0pack2reload)|—|unknown|unknown|unknown|
|perf-loading|dimension-leak-fix|dimension-leak-fix-mc1.21.11-fabric-1.0.4.jar|[ARR](https://modrinth.com/mod/dimension-leak-fix)|—|unknown|unknown|unknown|
|perf-loading|hotbar-lag-fixer|hotbarlagfixer-1.1.0.jar|[GPL-3.0-only](https://modrinth.com/mod/hotbar-lag-fixer)|—|unknown|unknown|unknown|
|perf-audio|sound-culling|soundculling-2.1.0.jar|[MIT](https://modrinth.com/mod/sound-culling)|Optional|unknown|unknown|unknown|
|perf-audio|framepacer|framepacer-1.2-1.15-1.21.11-multiloader.jar|[MIT](https://modrinth.com/mod/framepacer)|—|unknown|unknown|unknown|
|perf-alt|nvidium|nvidium-0.4.3-beta13-1.21.11.jar|[LGPL-3.0-only](https://modrinth.com/mod/nvidium)|—|unknown|unknown|unknown|
|perf-alt|renderscale|renderscale-1.4.0-alpha.4-fabric+1.21.11.jar|[MIT](https://modrinth.com/mod/renderscale)|—|unknown|unknown|unknown|
|perf-alt|obe|obe+1.21.11-1.2.16.jar|[LGPL-3.0-or-later](https://modrinth.com/mod/obe)|—|LGPL-3.0-or-later|LICENSE_obe|`e4b70dae732e4242f5643d1b4c28f0a4434041884bc7c9813885265dfe37652be2211b5e500c97da3ed6d083b14df3843026d37be2d1d2058ce5762e103caffb`|
|perf-alt|fastchest-revived|fastchestrevived-fabric-2.0.jar|[MIT](https://modrinth.com/mod/fastchest-revived)|—|unknown|unknown|unknown|
|perf-alt|cull-leaves|cullleaves-fabric-4.1.1.1+1.21.11.jar|[MIT](https://modrinth.com/mod/cull-leaves)|—|unknown|unknown|unknown|
|perf-alt|optileaves-fabric|OptiLeaves-fabric-1.21.11-2.0.1.jar|[PolyForm Shield License 1.0.0](https://modrinth.com/mod/optileaves-fabric)|—|unknown|unknown|unknown|
|perf-alt|smart-particles|smart_particles+mc1.21.11-1.11.10.jar|[MIT](https://modrinth.com/mod/smart-particles)|Optional|unknown|unknown|unknown|
|perf-alt|particull|PartiCull-fabric-1.21.11-v2.2.jar|[PolyForm Shield License 1.0.0](https://modrinth.com/mod/particull)|—|unknown|unknown|unknown|
|perf-alt|particleculling|particleculling-1.0.0+mc1.21.11.jar|[MIT](https://modrinth.com/mod/particleculling)|—|unknown|unknown|unknown|
|perf-alt|lazy-language-loader|lazy-language-loader-0.3.9.jar|[LGPL-3.0-only](https://modrinth.com/mod/lazy-language-loader)|Optional|unknown|unknown|unknown|
|perf-alt|async-pack-scan|async-pack-scan-0.2.14.jar|[MIT](https://modrinth.com/mod/async-pack-scan)|—|unknown|unknown|unknown|
|perf-alt|resourcepackcached|rpc-1.3.0+1.20.3-1.21.11-fabric.jar|[GPL-3.0-only](https://modrinth.com/mod/resourcepackcached)|—|unknown|unknown|unknown|
|perf-alt|forcecloseworldloadingscreen|forcecloseloadingscreen-2.3.4.jar|[MIT](https://modrinth.com/mod/forcecloseworldloadingscreen)|—|unknown|unknown|unknown|
|perf-alt|smooth-boot|SmoothBoot+1.21.11-1.0.0.jar|[MIT](https://modrinth.com/mod/smooth-boot)|—|unknown|unknown|unknown|
|perf-alt|rsls|rsls-1.1.18.jar|[MIT](https://modrinth.com/mod/rsls)|—|unknown|unknown|unknown|
|perf-alt|audiothrottle|audiothrottle-1.0.1-1.21.11.jar|[CC-BY-NC-ND-4.0](https://modrinth.com/mod/audiothrottle)|—|unknown|unknown|unknown|
|perf-alt|audio-engine-tweaks|audio_engine_tweaks-1.2.13+MC1.21.11 build 3.jar|[LGPL-3.0-only](https://modrinth.com/mod/audio-engine-tweaks)|—|unknown|unknown|unknown|
|perf-alt|fps-reducer|FpsReducer2-fabric-1.21.11-2.15.jar|[ARR](https://modrinth.com/mod/fps-reducer)|—|unknown|unknown|unknown|
|perf-alt|idletweaks|IdleTweaks-1.2.1.jar|[CC-BY-NC-ND-4.0](https://modrinth.com/mod/idletweaks)|—|unknown|unknown|unknown|
|perf-alt|fastserverpings|FastServerPings-1.1.4+1.21.11.jar|[MIT](https://modrinth.com/mod/fastserverpings)|—|MIT|LICENSE_root project 'FastServerPings'|`4ae7ba3069b301cfeecb301ab7403569c8dcfe20fc3668783e2b14da0695fa414e70b76519eda3b1b8dc142ca30097e20ea7283365981d72f3bb6dba0be3a9de`|
|perf-dep|midnightlib|midnightlib-fabric-1.10.1+1.21.11.jar|[MIT](https://modrinth.com/mod/midnightlib)|—|unknown|unknown|unknown|
|perf-dep|libjf|libjf-3.19.12.jar|[LGPL-3.0-or-later](https://modrinth.com/mod/libjf)|—|unknown|unknown|unknown|
|oneclient|debugify|debugify-1.21.11+1.2.jar|[LGPL-3.0-only](https://modrinth.com/mod/debugify)|—|LGPLv3|None found|`763d64b7ae392e19384fbc5d70cfd48f6444d49ef38a43174c98406e741b305eff0bbe35652364b68a4ae489dfb376f919e9c963117633261bcd18a7f214ff74`|
|oneclient|vmp|vmp-fabric-mc1.21.11-0.2.0+beta.7.227-all.jar|[MIT](https://modrinth.com/mod/wnEe9KBa)|—|MIT|LICENSE|`5534a5b0ec88b58f1a395753e4810dde9a8f0f97a88898f4b61e960bd219ec28ea60c6676d7ee24d5b465939a4ff9470520d9015bb9cdb10d9357ff82c36fdab`|
|oneclient|sspb|sodium-shadowy-path-blocks-fabric-6.0.1.jar|[LGPL-3.0-only](https://modrinth.com/mod/EIa1eiMm)|—|LGPLv3|None found|`67505afd3994e13bcf7580f2165b84d8a658328214704035a6d7def6ea16aa01f0269acdf382f63e47a7289ad02f0b16b61f792e01545bcd220a3def92f16e0e`|
|oneclient|log-cleaner|logcleaner-1.0.0.jar|[GPL-3.0-only](https://modrinth.com/mod/log-cleaner)|—|GPL-3.0-only|None found|`15fb0be504ba6ff727688fec8e4b654b23d69d515a600512b4549f604bb3ec4550fa17e9bf14a98f9d39de57f3441313e774027e892def2e87287601f16ab1fb`|
|oneclient|structure-layout-optimizer|structure_layout_optimizer-1.1.5+1.21.11-fabric.jar|[MIT](https://modrinth.com/mod/structure-layout-optimizer)|—|MIT|LICENSE.txt|`c01c05250a29418b795929ac977176b694716c41db4237ecc964e396f17f982b9998b81659eee1067fbbe2da7e2b5f50509aa3ea479a65b55120a6bd1eb0ac00`|
|perf-alt|cull-fewer-leaves|cull-fewer-leaves-1.1.2+1.21.11-fabric.jar|[LGPL-3.0-only](https://modrinth.com/mod/cull-fewer-leaves)|—|unknown|unknown|unknown|
|iris|fastershadowmapper|fastershadowmapper+1.21.11-1.0.2.jar|[MIT](https://modrinth.com/mod/OsnvQwPM)|—|MIT|LICENSE_fastershadowmapper|`d09c11e490409786029a47410fe85e94692dd2353b7644afb1c2142db2f3801b8a1a1ae845fd496c3c352e5f34a0f994e97eea946c6d5f8a84909fc1c26b5508`|
|perf-alt|sciophobia|sciophobia-1.2.5+1.21.11-fabric.jar|[LGPL-3.0-only](https://modrinth.com/mod/sciophobia)|—|unknown|unknown|unknown|
|os-windows|windows-priority-boost|WindowsPriorityBoost-1.0.0.jar|[MIT](https://modrinth.com/mod/windows-priority-boost)|—|MIT|None found|`ff6d522295a0d80ead6dbce4d7d4823aa07c6e81110b4835e44f884849665d49f675e5a88f08e23b966e76bbd34cc56f5e54d2a66a2fd8fcdd512c880fa5d2d5`|
|os-mac|macos-input-fixes|macos-input-fixes-1.17.jar|[BSD-3-Clause](https://modrinth.com/mod/macos-input-fixes)|—|unknown|unknown|unknown|
|os-linux|fix-keyboard-on-linux|fix-keyboard-on-linux-1.0.2.jar|[MIT](https://modrinth.com/mod/fix-keyboard-on-linux)|—|unknown|unknown|unknown|
|mac-boost|gla|gla-1.2.0.jar|[ARR](https://modrinth.com/mod/gla)|—|unknown|unknown|unknown|
|mac-boost|slipstream|slipstream-1.21.11-fabric-0.2.0.jar|[MIT](https://modrinth.com/mod/slipstream)|—|unknown|unknown|unknown|
|perf-dep|resourceful-config|ResourcefulConfig-fabric-1.21.11-3.11.3.jar|[MIT](https://modrinth.com/mod/resourceful-config)|—|MIT|None found|`c09556d4673f91953a14d719c5522380ec0756177f3f79cdbcabf2d5dda18eb400d22bed09aef784f15fbd3953f2be69ce6e1b65ac99ac36c461cbd2e50ca67d`|
|vulkan|vulkanmod|VulkanMod-0.6.8+1.21.11.jar|[LGPL-3.0-only](https://modrinth.com/mod/vulkanmod)|—|unknown|LICENSE_VulkanMod|`cbc25c9baee5e3d0e187476ce0b461a5b278341140df9764f4032d1186d8eab8607680480ce09f63887772a7547626d57b11b6a8a90bd5f53de0196bbfc573bb`|

## Mobile mods

Native apps bundle defaults in mods and optional jars in vesper-library. The mrpack links defaults only. Native desktop_content.py copies source/1.9/resources/catalog.tsv and mobile/build.py reads the same file, so the pinned files are those in the table above. Apart from Sodium, the apps add no notice for any mod below. See the matching rows above for JAR evidence. Selections follow root mobile/defaults.py.

* Defaults (25) include fabric-api, lithium, ferrite-core, krypton, fast-ip-ping, modmenu, appleskin, dynamic-fps, entityculling, 9s6osm5g, fzzy_config, zconfig, fabric-language-kotlin, sodium, sodium-relief, moreculling, immediatelyfast, better-block-entities, threadtweak, c2me-fabric, modernfix, ohNO6lps, fadeless, particle_core, zfastnoise.
* RRLS is a fallback for the reload option when the Vesper HUD is disabled.
* Optional (8) include iris, gnetum, scalablelux, smart-particles, quick-pack, block-entity-rd, sound-culling, lazy-language-loader.

## Bundled packs

Windows full setup (installer/setup.nsi) lists the following files. Mobile desktop_content.py stages packs from the older installer using setup filenames. Compare actual mobile and macOS contents separately. For each file, version is as named or unknown, license and notice unknown. Windows also references Photo-Credits.txt from external inputs.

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

## Owner review before packaging

* **Fzzy Config (both apps, default)** — fzzy_config_LICENSE §2 prohibits distribution and bundling with code. §2.2 describes modpack manifests downloading from CurseForge or Modrinth and explicit written permission for overrides. Check permission for the native copies separately from the mrpack.
* **Mobile notice gaps** — ferrite-core, moreculling, zfastnoise, iris, scalablelux and quick-pack have no matching notice filename and no app-added notice identified. Seven other mobile JARs remain unchecked (dynamic-fps, modmenu, appleskin, smart-particles, block-entity-rd, sound-culling, lazy-language-loader). Verify final packages, including merged launcher vendors, runtime notices, HUDs and packs. No final package was inspected.
* **Specific terms** — Sodium LICENSE.md covers noncompetition and passing on terms and required notices. LICENSE-EntityCulling calls for retaining copyright and permission notices. Review rrls LICENSE §§1–3 for distribution and source terms, GPL/LGPL source availability and MPL file notices. Desktop project labels also include Shield (optileaves-fabric, particull), Nova Relay (0pack2reload) and attribution/noncommercial/no derivatives (audiothrottle, idletweaks).
* **ARR project pages, desktop downloads only** — simple-voice-chat, voxy, xaeros-minimap, xaeros-world-map, essential, full-brightness-toggle, e0M1UDsY (Collective), dimension-leak-fix, fps-reducer and gla. LICENSE_fullbrightnesstoggle and LICENSE_collective both contain CC0 1.0 Universal despite reserved-rights metadata.
* **Other evidence differences** — c2me-fabric declares MIT versus LGPL on the page, quick-pack declares GPLv3 versus MIT, and the CC0 Optis repair differs from the MIT project label. VulkanMod has no observed declaration but LICENSE_VulkanMod contains GNU LGPL version 3. Keep version-specific evidence with the hashes above.
