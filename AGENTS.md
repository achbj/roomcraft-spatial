# RoomCraft Spatial — Project Agent Guidance

## Overview
**RoomCraft Spatial** (`com.achbj.roomcraft`) is a native Android/Kotlin **PICO Spatial SDK 6.3.4** (`stage` template, `StageStyle.Mixed`) AI interior & workstation architect built for the **PICO Space Program: Build with AI**.

## Architecture & Key Files
- `app/src/main/java/com/achbj/roomcraft/Main.kt`: `DefaultStage` wrapped in `PicoTheme` hosting `HomeStage()`.
- `app/src/main/java/com/achbj/roomcraft/content/HomeStage.kt`: Unified `SpatialView` managing ECS 3D `.usdz` furniture entities, floating 3D AI audit beacons, tap-to-select & floor-locked drag gestures (in separate `pointerInput` blocks), and two curved-wing SpatialUI `AttachmentPanel`s (`studio_console` and `ai_copilot`).
- `app/src/main/java/com/achbj/roomcraft/ui/RoomCraftPanels.kt`: 100% SpatialUI (`PicoTheme`, `Button`, `Text`, `Material.Regular`, `spatialHoverEffect`) — zero Material/Material3 imports.
- `app/src/main/java/com/achbj/roomcraft/model/RoomCraftModels.kt`: 7 furniture catalog definitions, 3 room presets (`draft_audit`, `focus_studio`, `ml_lab`), and audit schemas.
- `app/src/main/java/com/achbj/roomcraft/engine/SpatialAuditEngine.kt`: Deterministic 3D ergonomic setback, glare-cone, clearance-gap, and BOM analyzer + auto-redesign solver.
- `app/src/main/java/com/achbj/roomcraft/ai/FrontierSpatialCopilot.kt`: Live Gemini / Claude JSON spatial reasoning client with coordinate validation guardrails and seamless offline fallback.
- `tools/generate_assets.py`: Procedural multi-material OpenUSD (`pico-openusd-mesh`) exporter producing all 9 verified `.usdz` / `.glb` / `.usd` assets in `app/src/main/assets/models/`.
- `agent-harness/verify_spatial.py`: Automated closed-loop verification harness (`pico-cli` + Gradle + SpatialUI audit + emulator health + launch + spatial PNG capture).

## Hard Constraints
- **SpatialUI only:** All 2D UI must use `com.pico.spatial.ui.design.*` inside `PicoTheme`. Never add `androidx.compose.material` or `material3`.
- **Entity naming safety:** Never use hyphens in `Entity.setName(...)`; use underscores only.
- **Separate gesture blocks:** Keep `detectSpatialTapGesture` and `detectSpatialDragGesture` in separate `Modifier.pointerInput(...)` calls.
- **No committed secrets:** Pass optional `GEMINI_API_KEY` or `ANTHROPIC_API_KEY` via `local.properties` or environment variables only.

## Build, Test & Verify
```bash
# Regenerate all 9 OpenUSD 3D assets
python3 tools/generate_assets.py

# Unit tests + Debug APK
./gradlew testDebugUnitTest assembleDebug --no-daemon

# Full closed-loop emulator verification (boots Pico_Space_6_3, installs, captures 1920x1080 spatial view, stops cleanly)
python3 agent-harness/verify_spatial.py
```
