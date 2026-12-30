# Debugging mixins

Sources: Mixin wiki `b2a73a7`, MixinExtras wiki.

| JVM option | Does |
| --- | --- |
| `-Dmixin.debug.export=true` | Writes the changed classes to `.mixin.out`. Decompile to see what really happened |
| `-Dmixin.debug.export.filter=net.minecraft.client.Mine*` | Only these classes, much faster |
| `-Dmixin.debug.verbose=true` | Logs each mixin as it is applied |
| `-Dmixin.debug.countInjections=true` | Too few hits become an error (`expect`) |
| `-Dmixin.dumpTargetOnFailure=true` | Saves the class when a mixin fails |

`mixin.debug.verify` is for working on Mixin itself.

| `@At` | Lands |
| --- | --- |
| `HEAD` | First instruction |
| `RETURN` | Before every return. The only one an `@Inject` into a constructor may use, says the old wiki |
| `TAIL` | Before the last return |
| `INVOKE` | Before a call. Give the full target |
| `INVOKE_ASSIGN` | After a call and storing its result |
| `FIELD`, `NEW`, `CONSTANT` | Before a field use, an object creation, a constant |

## Common errors
| Message | Cause |
| --- | --- |
| "is in a defined mixin package ... cannot be referenced directly" | A normal class in the mixin package, or code that names a mixin class |
| "Critical injection failure" | The target moved. Check names, descriptor and version |
| "was loaded too early" | Something used the class before mixing |
| Works alone, breaks with another mod | Two redirects on one call, or an `@Overwrite` |

The wiki still shows Forge and `LocalCapture`. Its core rules hold; prefer MixinExtras.
