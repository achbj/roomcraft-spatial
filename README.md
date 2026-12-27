# RoomCraft Spatial

**AI-Powered 3D Mixed-Reality Interior & Workstation Architect for PICO OS 6**

Built natively on **PICO Spatial SDK 6.3.4 (Android / Kotlin)** with **real native ECS rigid-body physics (`-9.81 m/s²`)**, **11 procedural multi-material OpenUSD `.usdz` assets**, **grounding contact shadows**, **100% SpatialUI (`PicoTheme`) glass panels**, a **custom 2-layer 3D spatial launcher icon**, a **Frontier AI Spatial Copilot (Gemini / Claude + deterministic offline solver)**, and an automated **Closed-Loop `pico-cli` Agentic Verification & Demo Recording Harness**.

> Submitted for **PICO Space Program: Build with AI** — Track A (Android / Native Spatial SDK) · University Cup (Universität Hildesheim) · Best Use of Agentic Workflow · Best Use of Frontier Models.

### Live Demo Video & Verified Emulator Captures (`PICO OS 6.3.1`)
- **Watch the 1080p Spatial Demo Reel (18.4 s, cursor-free 16:9 captured directly on PICO Emulator 6.3.1):** [`docs/demo/roomcraft_spatial_demo_1080p.mp4`](docs/demo/roomcraft_spatial_demo_1080p.mp4)
- **Full Machine-Readable Verification & Recording Receipt:** [`docs/verification_receipt_v4.json`](docs/verification_receipt_v4.json) (`0` crashes, `62/60 FPS` PxrMetric, `5` dynamic bodies verified in `logcat`)

| 1. Live Physics Draft (`90/100` · Clearance Warning) | 2. 1-Tap AI Spatial Redesign (`100/100` · All Pass) |
| :---: | :---: |
| ![Live Physics Draft](docs/screenshots/before_audit_live_physics.png) | ![After AI Redesign 100/100](docs/screenshots/after_redesign_100.png) |

| 3. Live Gravity Drop (`+0.65 m` Free-Fall · `-9.81 m/s²`) | 4. Floor-Level Ergonomic Zone & Contact Grounding |
| :---: | :---: |
| ![Mid-Air Gravity Drop](docs/screenshots/gravity_drop_midair.png) | ![Floor Close-Up Ergonomic Zone](docs/screenshots/floor_ergo_zone_closeup.png) |

*How the Physics-to-AI Loop Works:*
1. **Draft (Audit)** spawns with overlapping geometry (`59/100` in JUnit unit tests). PICO's native rigid-body physics (`PhysicsWorldComponent` + `RigidBodyComponent` + `CollisionComponent`) immediately pushes interpenetrating furniture apart on spawn (`90/100`, leaving a `0.00 m` walkway clearance defect flagged by a coral-amber 3D beacon).
2. Tapping **Apply Redesign** temporarily switches dynamic bodies to kinematic, glides all 3D meshes smoothly (650 ms cubic-out) into an ergonomic, glare-free `100/100` layout with all 4 emerald beacons, and re-engages live dynamic physics.
3. Tapping **Gravity Drop** lifts all 5 dynamic rigid-body items (`ergonomic_chair`, `monitor_rig`, `floor_lamp`, `bookshelf`, `potted_plant` — `77.5 kg` dynamic / `120 kg` total) by `+0.65 m` above the kinematic walnut desk & static floor collider and drops them under `-9.81 m/s²` gravity while the **Live Physics Telemetry HUD** (`5 dynamic · 120 kg · Settled / Active m/s`) tracks real-time motion.

---

## Core Capabilities

1. **Real Native PICO ECS Physics & Contact Shadows (`StageStyle.Mixed`)**
   - Isolated `physics_world_root` (`PhysicsWorldComponent` with `gravity = (0, -9.81, 0)`) keeping UI `AttachmentPanel`s out of the collision graph, paired with an invisible static `14 × 0.4 × 14 m` floor collider (`COLLIDER_FULL`, top surface at `y = 0.0`).
   - Realistic furniture masses (`4.5–38.0 kg`): `standing_desk` (`38 kg`) and `acoustic_panel` (`4.5 kg`) act as kinematic anchors while 5 dynamic bodies simulate with upright pitch/roll locking (`Bool3(true, false, true)`), tuned damping/friction, fresh `RigidBodyComponent` + `PhysicsVelocityComponent` dispatch, and **12 Hz pose & `Δp/Δt` velocity readback** into the Studio Console telemetry HUD, audit score, selection ring, and 3D beacons.
   - Recursive `GroundShadowComponent(castsShadowEnabled = true, receivesShadowEnabled = true)` on every loaded entity for floor and desktop contact shadows.
   - Native SpatialUI `Button` controls for **Gravity Drop**, **Impulse Test** (mass-scaled Newton's 2nd-law lateral shockwave `Δv = J / m`), and **Mode: Live / Snap**, plus native `LocalAudioEffectPlayer` system sounds.
2. **11 Dimensioned OpenUSD `.usdz` Spatial Assets (~136 KB total)**
   - Procedurally generated from deterministic geometric specs via [`tools/generate_assets.py`](tools/generate_assets.py): Walnut Standing Desk, Ergonomic Mesh Chair, 34" Ultrawide Studio Monitor Rig + speakers/keyboard, Nordic Brass Floor Lamp, 4-Tier Nordic Oak Bookshelf, Terracotta Studio Plant, 15-Slat Oak Acoustic Wall Panel, plus coral/emerald 3D beacons, selection ring, and ergonomic floor clearance zone.
3. **Frontier AI Spatial Audit & 1-Tap Redesign**
   - Sends the structured 3D ECS scene graph (including live physics-settled coordinates) to **Gemini / Claude** with strict coordinate guardrails and seamless offline fallback to the deterministic geometric solver (`SpatialAuditEngine.kt`).
   - Evaluates **Ergonomics**, **Screen Glare Cone**, **Walkway Clearance**, and **Bill of Materials (`€`)** in real time across 3 optimization goals (`Ergonomics`, `Zero Glare`, `Compact`).
4. **Custom 2-Layer 3D Spatial Launcher Icon**
   - Generated procedurally via [`tools/generate_icon_layers.py`](tools/generate_icon_layers.py), validated with `check_icon_quality.py`, and compiled into PICO OS 6 multi-layer + SDF drawable resources via `pico-cli project icon create`.
5. **Closed-Loop Spatial Agentic Verification & Recording Harness**
   - [`agent-harness/verify_spatial.py`](agent-harness/verify_spatial.py): 9 automated quality gates covering SpatialUI compliance (`PicoTheme`, zero Material3), JUnit tests, Gradle APK build, PICO Emulator `6.3.1` lifecycle + PSS memory health, APK install + logcat crash scan, live semantic UI clicking via `pico-cli interact act` (**Apply Redesign**, **Gravity Drop**, **Impulse Test**), and `1920×1080` `--spatial` PNG captures.
   - [`agent-harness/record_demo.py`](agent-harness/record_demo.py): Automates fresh-centered 16:9 cursor-free recording via the PICO Emulator Test Server (`pico-cli capture record start/stop --aspect 16:9 --no-cursor`), choreographed semantic button clicks, `pico-cli capture camera move` showcase pans, and machine-readable logcat + media verification receipts.

---

## Project Structure

```text
roomcraft-spatial/
├── app/src/main/
│   ├── assets/models/              # 11 multi-material OpenUSD .usdz assets (~136 KB total)
│   ├── res/                        # Custom 2-layer 3D spatial launcher icon + SDF resources
│   └── java/com/achbj/roomcraft/
│       ├── Main.kt                 # DefaultStage + PicoTheme entry
│       ├── content/HomeStage.kt    # SpatialView ECS, isolated PhysicsWorld, shadows, gestures, twin panels
│       ├── ui/RoomCraftPanels.kt   # 100% SpatialUI Studio Console (Physics Telemetry HUD) & AI Copilot
│       ├── model/RoomCraftModels.kt# Catalog (mass/physics), PhysicsTelemetry, presets, audit contracts
│       ├── engine/SpatialAuditEngine.kt   # 3D ergonomics/glare/clearance solver
│       └── ai/FrontierSpatialCopilot.kt   # Live Gemini / Claude structured JSON client
├── app/src/test/                   # 4 JUnit suites (audit, multi-goal convergence, mass/anchor invariants)
├── tools/
│   ├── generate_assets.py          # Procedural OpenUSD MeshSpec -> USD/USDZ/GLB pipeline
│   └── generate_icon_layers.py     # 1024x1024 2-layer spatial launcher icon generator
├── docs/
│   ├── demo/roomcraft_spatial_demo_1080p.mp4 # Verified 18.4s 1080p 16:9 spatial showcase video
│   ├── screenshots/                # Verified emulator renders + mid-air drop & floor close-up
│   └── verification_receipt_v4.json# Latest automated verification & demo recording receipt
└── agent-harness/
    ├── verify_spatial.py           # 9-gate closed-loop pico-cli verification harness
    └── record_demo.py              # Automated 16:9 spatial demo video + camera pan pipeline
```

---

## Quick Start (Emulator — No Headset Required)

```bash
# 1. Run unit tests & build APK
./gradlew testDebugUnitTest assembleDebug --no-daemon

# 2. Run the 9-gate automated PICO Emulator verification loop
python3 agent-harness/verify_spatial.py

# 3. Record a fresh 16:9 spatial demo video + multi-state screenshots
python3 agent-harness/record_demo.py
```

### Optional: Enable Live Frontier AI API Calls
Add either key to your untracked `local.properties` (never commit keys):
```properties
GEMINI_API_KEY=your_key_here
# or
ANTHROPIC_API_KEY=your_key_here
```
Without an API key, `RoomCraft Spatial` runs its deterministic 3D geometric audit & redesign solver seamlessly offline.

## License
Apache-2.0
