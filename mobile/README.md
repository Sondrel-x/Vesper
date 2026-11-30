# Vesper Mobile Android preview

This first Android profile targets Java Edition 1.21.11 on Amethyst with Java 21. It packages the HUD and wardrobe from Vesper 1.6 and downloads the exact Fabric API, Lithium, and FerriteCore builds pinned by the desktop catalog. The preset starts at six chunks of view distance, five chunks of simulation distance and a 60 FPS cap. GPU-specific renderer mods are deferred until phone testing.

1. In Amethyst, sign in with a Microsoft account that owns Java Edition. Choose the option to create a modpack profile, then **Import Zip or mrpack** and select the Vesper file.
2. Select **Vesper Mobile**, use a Java 21 runtime and launch. The first launch requires internet.
3. In the touch controls editor, add a button bound to **Right Shift**, or load the supplied Vesper touch layout. Tap **Vesper** in a world to open the HUD editor and wardrobe.

Build with Python 3 and curl from the repository root:

    python3 mobile/build.py Vesper-Mobile-0.1.mrpack

The build verifies each mod against Vesper's SHA-512 pin before recording its size and SHA-1 in the import manifest. To adapt a preferred Amethyst controls file, use:

    python3 mobile/touch_layout.py original.json Vesper-Touch.json

The preview layout supplied for testing uses Amethyst's default layout at commit 9423d6054115767b56de7ed0b83ed18fc1eba3c2. The existing launcher provides the runtime, Microsoft login, renderer and touch controls. Device startup, touch placement, wardrobe rendering and sustained frame times still require an Android phone test. iOS and standalone launcher packaging are outside this first preview.
