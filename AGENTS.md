# RoomCraft Spatial — Project Agent Guidance

## Overview
**RoomCraft Spatial** (`com.achbj.roomcraft`) is a native Android/Kotlin **PICO Spatial SDK 6.3.4** (`stage` template, `StageStyle.Mixed`) AI interior & workstation architect with real native ECS rigid-body physics, live velocity/mass telemetry, grounding contact shadows, 11 procedural OpenUSD `.usdz` assets, and a custom 2-layer 3D spatial launcher icon, built for the **PICO Space Program: Build with AI**.

## Architecture & Key Files
- `app/src/main/java/com/achbj/roomcraft/Main.kt`: `DefaultStage` wrapped in `PicoTheme` hosting `HomeStage()`.
- `app/src/main/java/com/achbj/roomcraft/content/HomeStage.kt`: Unified `SpatialView` with an isolated `physics_world_root` (`PhysicsWorldComponent`, `gravity = -9.81 m/s²`), static floor collider, upright-locked `RigidBodyComponent` + `CollisionComponent` (`COLLIDER_FULL`) + `PhysicsVelocityComponent` (with native resource `.close()`), recursive `GroundShadowComponent`, 12 Hz dynamic pose & `Δp/Δt` velocity readback, floating 3D AI audit beacons with in-flight async load guards, 650 ms smooth glide transitions, tap-to-select & floor-locked drag gestures (in separate `pointerInput` blocks), `LocalAudioEffectPlayer` feedback, and twin SpatialUI `AttachmentPanel`s (`studio_console` and `ai_copilot`).
- `app/src/main/java/com/achbj/roomcraft/ui/RoomCraftPanels.kt`: 100% SpatialUI (`PicoTheme`, `Button`, `Text`, `Material.Regular`, `spatialHoverEffect`) with Live Physics Telemetry HUD (`5 dynamic · 120 kg · Settled / Active m/s`), native SpatialUI `Button`s for **Gravity Drop** & **Impulse Test**, high-contrast score pill, and mass/coordinate inspector — zero Material/Material3 imports.
- `app/src/main/java/com/achbj/roomcraft/model/RoomCraftModels.kt`: 7 furniture catalog definitions (dimensions, prices, `massKg`, `isDynamicPhysics`), `PhysicsTelemetry`, 3 room presets (`draft_audit`, `focus_studio`, `ml_lab`), and audit schemas.
- `app/src/main/java/com/achbj/roomcraft/engine/SpatialAuditEngine.kt`: Deterministic 3D ergonomic setback, glare-cone, clearance-gap, and BOM analyzer + multi-goal auto-redesign solver.
- `app/src/main/java/com/achbj/roomcraft/ai/FrontierSpatialCopilot.kt`: Live Gemini / Claude JSON spatial reasoning client with coordinate validation guardrails and seamless offline fallback.
- `tools/generate_assets.py`: Procedural multi-material OpenUSD (`pico-openusd-mesh`) exporter producing all 11 verified `.usdz` assets in `app/src/main/assets/models/`.
- `tools/generate_icon_layers.py`: Generates 1024×1024 background & foreground PNG layers integrated via `pico-cli project icon create --target-module :app`.
- `agent-harness/verify_spatial.py`: Automated 9-gate closed-loop verification harness (`pico-cli` + Gradle + SpatialUI audit + emulator health + launch + live `interact act` redesign, gravity drop & impulse tests + `1920×1080` `--spatial` PNG capture).
- `agent-harness/record_demo.py`: Automated 16:9 cursor-free spatial demo recorder (`pico-cli capture record start/stop --aspect 16:9 --no-cursor`) with choreographed `interact act` clicks and `capture camera move` showcase pans.

## Hard Constraints
- **SpatialUI only:** All 2D UI must use `com.pico.spatial.ui.design.*` inside `PicoTheme`. Never add `androidx.compose.material` or `material3`. Use native SpatialUI `Button` for primary actions targeted by `pico-cli interact act`.
- **Entity naming safety:** Never use hyphens in `Entity.setName(...)`; use underscores only.
- **Physics ownership:** Keep UI `AttachmentPanel`s outside `physics_world_root`. Re-attach fresh `RigidBodyComponent` when switching `KINEMATIC ↔ DYNAMIC`, dispatch fresh `PhysicsVelocityComponent` via `entity.components.set(...)`, and `.close()` temporary `ShapeResource` / `PhysicsMaterialResource` handles after attaching `CollisionComponent`. Keep async `Entity.loadSuspend` jobs guarded against active in-flight cancellation during 12 Hz pose readback.
- **Separate gesture blocks:** Keep `detectSpatialTapGesture` and `detectSpatialDragGesture` in separate `Modifier.pointerInput(...)` calls.
- **No committed secrets:** Pass optional `GEMINI_API_KEY` or `ANTHROPIC_API_KEY` via `local.properties` or environment variables only.

## Build, Test & Verify
```bash
# Regenerate all 11 OpenUSD 3D assets
python3 tools/generate_assets.py

# Unit tests + Debug APK
./gradlew testDebugUnitTest assembleDebug --no-daemon

# Full 9-gate closed-loop emulator verification
python3 agent-harness/verify_spatial.py

# Record fresh 16:9 demo video & centered screenshots
python3 agent-harness/record_demo.py
```
