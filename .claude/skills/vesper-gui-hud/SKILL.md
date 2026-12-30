---
name: vesper-gui-hud
description: Draw HUD elements, screens, text and tooltips in Minecraft 1.21.11 cheaply and at every scale.
---

# HUD and screens

## How drawing works in 1.21.11 (Verified: Fabric docs)
`GuiGraphics` calls only collect what to draw. The GPU work comes later, in `GuiRenderer`. So do not mix in raw OpenGL, and do not expect a call to have drawn anything yet.

## Rules
- Register with `HudElementRegistry`. `HudRenderCallback` is deprecated.
- Colours are ARGB. `0xFFFFFF` is fully transparent: write `0xFFFFFFFF` or `ARGB.opaque(...)`.
- Textures: `RenderPipelines.GUI_TEXTURED`.
- `enableScissor` and `disableScissor` always in pairs.
- Tooltip: `setTooltipForNextFrame`.
- Animate with `Util.getMillis()` for real time. Use `DeltaTracker` to blend between game ticks.
- Lay text out when the value changes, not every frame. Vesper caches it in `source/1.9/hud/src/vesper/hud/Glyphs.java`.
- Add widgets in `init()`. It runs again on every resize, so keep state outside it.
- Respect "hide HUD" (F1), the GUI scale and the safe area. Position from an edge or centre, not from a fixed pixel.
- Show only what the player could know anyway. See [rules](../vesper-knowledge/references/rules.md).

## Examples
[FpsElement.java](examples/FpsElement.java) (cached text), [FluidWidget.java](examples/FluidWidget.java) (sprites, scissor, tooltip)

Design advice: [design.md](references/design.md)

## Testing
Scales 1 to 4 and Auto, 854x480 to 4K, a very wide window, long translations, F1, F3 open, chat open, resize while open, keyboard only. Unit checks: `source/1.9/hud/tests/`.

## Compatibility
1.21.11. Checked: compiled and loaded in a real client. Not checked: seen on screen. In Vesper use intermediary names. Raw GL in a mod stops working from 26.2.
