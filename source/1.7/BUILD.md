Sonder 0.9 • Java 21 / Fabric 1.21.11 / Windows x64

Compile src/*.java with Java 21, FlatLaf 3.6.1 and Gson 2.13.2. For windows/Sonder.jar package the compiled classes, resources at archive root and the two dependency JAR contents (retain multi-release entries and licenses; omit module-info.class). Set Main-Class to Sonder and Multi-Release to true. Compile the windows directory with Go 1.24+, GO111MODULE=off, GOOS=windows, GOARCH=amd64, CGO_ENABLED=0. The syso includes the application icon. NSIS compiles installer/setup.nsi. Use the supplied pack files in the upload folder and adapt the build output path.

Minecraft starts directly through the bundled Java game installer, which uses publisher manifests for 1.21.11 and Fabric 0.20.1. Java is provisioned from Azul. Game binaries and account tokens are not embedded. resources/sonder-public.properties supplies Sonder’s public Microsoft application ID. The application must have desktop redirect http://localhost and permission to access Minecraft Services. Browser authorization uses PKCE; refresh tokens are encrypted with Windows DPAPI for the current user. Owner override: SONDER_MICROSOFT_CLIENT_ID. CurseForge opens the official site and imports the selected download by default. A developer can enable in-app CurseForge search and compatible direct downloads through an authorized SONDER_CURSEFORGE_API_KEY environment setting. Modrinth search and installation work without a key.

The included HUD binary targets the 1.21.11 intermediary game names. Build its supplied source using the official client remapped with Fabric intermediary mappings and Fabric Loader/Sponge Mixin plus game dependencies. Include hud/resources. The selected pack ZIPs and original art stay local to the install. Older 0.2 profiles are discovered in place; new profiles go under .sonder-client/instances.

Version 0.9 includes matching game and Fabric manifests for each supported release. Java 25 is provisioned for 26.x.

Version 0.10 includes matching game and Fabric manifests for each supported release. Java 25 is provisioned for 26.x.

Version 0.10 includes matching game and Fabric manifests for each supported release. Java 25 is provisioned for 26.x.

Version 0.10 includes matching game and Fabric manifests for each supported release. Java 25 is provisioned for 26.x.

Version 0.10 includes matching game and Fabric manifests for each supported release. Java 25 is provisioned for 26.x.

Version 0.10 includes matching game and Fabric manifests for each supported release. Java 25 is provisioned for 26.x.

Vesper 1.1 uses the TwelveMonkeys ImageIO WebP 3.12.0 modules and Fabric Loader 0.16.14 version-predicate classes supplied in vendor/. Preserve ImageIO service descriptors in the launcher JAR.
