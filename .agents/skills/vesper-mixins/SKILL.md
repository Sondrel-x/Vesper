---
name: vesper-mixins
description: Change Minecraft 1.21.11 code with Mixin and MixinExtras without breaking other mods.
---

# Mixins

## Use the gentlest one that works
1. A Fabric event, no mixin.
2. `@Inject`, to watch or add.
3. MixinExtras `@ModifyExpressionValue`, `@ModifyReturnValue`, `@WrapOperation`, `@WrapWithCondition`. Several mods can stack these.
4. `@ModifyArg`, `@ModifyVariable`.
5. `@Redirect`, `@ModifyConstant`: one mod owns the spot. Prefer step 3.
6. `@Overwrite`: last resort.

## Rules
- **The package named in `mixins.json` holds mixins only.** Any normal class in it crashes the game at start. Compiling does not show this. (Verified by a real start.)
- Read the target method first: null returns, early returns, which side, how often it runs.
- `RETURN` hits every return. `TAIL` only the last, which may not be the bottom of the source.
- `@Local` instead of `LocalCapture`. `ordinal` or a slice when a call appears twice.
- In `@WrapOperation`, call `original` exactly once unless skipping it is the feature.
- Name handlers `modid$name`. `@Unique` on added members.
- `@Inject` with a callback creates an object per call. Do not leave one in a hot method for a feature that is off. Vesper's `source/1.9/hud/src/vesper/render/OptInMixinPlugin.java` does not apply such mixins at all.

## Optional hooks, Vesper style
- `require = 0, expect = 0`: the game still starts when another version moved the code.
- Check targets before mixing: `source/1.9/hud/src/vesper/engine/HookTargets.java` lists class, method, field and call for each module.
- Count runs and report them. "On" with zero runs means it never landed.
- On an error, switch the module off for the session and let the vanilla path continue.
- A mixin on a class that was already loaded stops the game. C2ME's thread pool class is one (see `source/1.9/hud/src/vesper/engine/ThreadPlan.java`).

## Examples
[PlayerMixin.java](examples/PlayerMixin.java), [OptionalHookMixin.java](examples/OptionalHookMixin.java), [HookReport.java](examples/HookReport.java), [demo.mixins.json](examples/demo.mixins.json)

Debug switches and injection points: [debug.md](references/debug.md)

## Testing
Start the game with `MixinEnvironment.getCurrentEnvironment().audit()` in a test entry point: it applies every mixin at once. Then test together with Sodium, VulkanMod and the Optimal preset.

## Compatibility
1.21.11. MixinExtras comes with Loader 0.15+. Vesper compiles against 0.4.1, so newer features are not available there. In Vesper write intermediary targets such as `method_1507`. Before 26.x, check every target string by hand.
