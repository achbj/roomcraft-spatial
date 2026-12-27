# RoomCraft Spatial

**AI-Powered 3D Mixed-Reality Interior & Workstation Architect for PICO OS 6**

Built natively on **PICO Spatial SDK 6.3.4 (Android / Kotlin)** with **real native rigid-body physics (`-9.81 m/s²`)**, **11 procedural multi-material OpenUSD `.usdz` assets**, **grounding contact shadows**, **100% SpatialUI (`PicoTheme`) glass panels**, a **custom 2-layer 3D spatial launcher icon**, a **Frontier AI Spatial Copilot (Gemini / Claude + deterministic offline solver)**, and an automated **Closed-Loop `pico-cli` Agentic Verification Harness**.

> Submitted for **PICO Space Program: Build with AI** — Track A (Android / Native Spatial SDK) · University Cup (Universität Hildesheim) · Best Use of Agentic Workflow · Best Use of Frontier Models.

### Live End-to-End Verification on PICO OS 6.3.1 Emulator
Captured autonomously by [`agent-harness/verify_spatial.py`](agent-harness/verify_spatial.py) via `pico-cli interact act` (`actionId=16`) and `pico-cli capture screenshot --spatial --size 1920x1080` ([full JSON receipt](docs/verification_receipt_v3.json)):

| 1. Live Physics Draft (`90/100` · Clearance Warning) | 2. After 1-Tap AI Redesign (`100/100` · All Pass) | 3. After Live Gravity Drop (`+0.40 m`, `-9.81 m/s²`) |
| :---: | :---: | :---: |
| ![Live Physics Draft](docs/screenshots/before_audit_live_physics.png) | ![After AI Redesign 100/100](docs/screenshots/after_redesign_100.png) | ![After Gravity Drop Test](docs/screenshots/after_physics_drop.png) |

*Notice the physics-to-AI interaction loop above:* the **Draft (Audit)** preset starts with overlapping static geometry (`59/100` in JUnit unit tests). On spawn, PICO's native rigid-body physics (`PhysicsWorldComponent` + `RigidBodyComponent` + `CollisionComponent`) drops dynamic furniture onto the static floor and desk colliders, resolving physical interpenetration in real time (`90/100`, leaving a `68` walkway clearance defect flagged by a coral-amber 3D beacon). Tapping **Apply Redesign** glides all meshes smoothly into an ergonomic, glare-free `100/100` layout with emerald beacons. Tapping **Gravity Drop Test** lifts all 5 dynamic rigid-body meshes (`ergonomic_chair`, `monitor_rig`, `floor_lamp`, `bookshelf`, `potted_plant`) by `+0.40 m` and lets gravity + box colliders settle them upright while preserving `100/100` score and zero crashes.

---

## Core Capabilities

1. **Real Native PICO ECS Physics & Contact Shadows (`StageStyle.Mixed`)**
   - Shared `PhysicsWorldComponent` with an invisible static `14 × 0.4 × 14 m` floor collider (`COLLIDER_FULL`, top surface at `y = 0.0`).
   - Realistic furniture masses (`4.5 kg` terracotta plant up to `38.0 kg` standing desk): `standing_desk` and `acoustic_panel` act as kinematic anchors while `ergonomic_chair`, `monitor_rig`, `floor_lamp`, `bookshelf`, and `potted_plant` simulate dynamically with upright pitch/roll lock (`Bool3(true, false, true)`), tuned linear/angular damping, and live **12 Hz pose readback** into the spatial audit engine, selection halo, and 3D beacons.
   - Recursive `GroundShadowComponent(castsShadowEnabled = true, receivesShadowEnabled = true)` on every 3D entity for realistic floor & desktop contact grounding.
   - Interactive **Physics: Live / Snap** toggle and **Gravity Drop Test** trigger directly in the SpatialUI Studio Console, plus kinematic handoff during 650 ms cubic-out smooth redesign glides and native `LocalAudioEffectPlayer` system audio feedback.
2. **11 Dimensioned OpenUSD `.usdz` Spatial Assets (~136 KB total)**
   - Procedurally generated from deterministic geometric specs via [`tools/generate_assets.py`](tools/generate_assets.py):
     - Walnut Standing Desk (`1.40 × 0.72 m`, `38.0 kg`)
     - Ergonomic Mesh Chair with teal lumbar support (`15.5 kg`)
     - 34" Ultrawide Studio Monitor Rig + studio speakers + keyboard (`9.2 kg`)
     - Nordic Brass Floor Lamp with travertine base & linen diffuser (`6.8 kg`)
     - 4-Tier Nordic Oak Bookshelf with books & ceramic decor (`24.0 kg`)
     - Terracotta Studio Plant (`4.5 kg`)
     - 15-Slat Oak Acoustic Wall Panel (`12.0 kg`)
     - Plus 4 spatial overlays: coral-amber warning beacon, emerald optimal beacon, selection ring, and ergonomic floor clearance zone guide.
3. **Frontier AI Spatial Audit & 1-Tap Redesign**
   - Sends the structured 3D ECS scene graph (including live physics-settled coordinates) to **Gemini / Claude** with strict coordinate-validation guardrails and seamless offline fallback to the deterministic geometric solver (`SpatialAuditEngine.kt`).
   - Evaluates **Ergonomics**, **Screen Glare Cone**, **Walkway Clearance**, and **Bill of Materials (`€`)** in real time as objects move or settle.
4. **Custom 2-Layer 3D Spatial Launcher Icon**
   - Generated procedurally via [`tools/generate_icon_layers.py`](tools/generate_icon_layers.py), validated with `check_icon_quality.py`, and compiled into PICO OS 6 multi-layer + SDF drawable resources via `pico-cli project icon create`.
5. **Closed-Loop Spatial Agentic Verification Harness (`agent-harness/verify_spatial.py`)**
   - Runs 8 automated quality gates on every iteration: SpatialUI compliance (`PicoTheme`, zero Material3), JUnit tests, Gradle APK build, PICO Emulator `6.3.1` boot + PSS memory check (`< 600 MB`), APK install + foreground + logcat crash scan, live semantic UI clicking via `pico-cli interact query/act` (**Apply Redesign** + **Gravity Drop Test**), and `1920×1080` `--spatial` PNG capture, saving a machine-readable JSON receipt ([`docs/verification_receipt_v3.json`](docs/verification_receipt_v3.json)).

---

## Project Structure

```text
roomcraft-spatial/
├── app/src/main/
│   ├── assets/models/              # 11 multi-material OpenUSD .usdz assets (~136 KB total)
│   ├── res/                        # Custom 2-layer 3D spatial launcher icon + SDF resources
│   └── java/com/achbj/roomcraft/
│       ├── Main.kt                 # DefaultStage + PicoTheme entry
│       ├── content/HomeStage.kt    # SpatialView ECS, rigid-body physics, contact shadows, gestures, twin panels
│       ├── ui/RoomCraftPanels.kt   # 100% SpatialUI Studio Console & AI Copilot panels
│       ├── model/RoomCraftModels.kt# Catalog (mass/physics), presets, audit data contracts
│       ├── engine/SpatialAuditEngine.kt   # 3D geometry/ergonomics/glare/clearance solver
│       └── ai/FrontierSpatialCopilot.kt   # Live Gemini / Claude structured JSON client
├── app/src/test/                   # JUnit spatial audit & redesign convergence tests
├── tools/
│   ├── generate_assets.py          # Procedural OpenUSD MeshSpec -> USD/USDZ/GLB pipeline
│   └── generate_icon_layers.py     # 1024x1024 2-layer spatial launcher icon generator
├── docs/
│   ├── screenshots/                # Verified 1920x1080 emulator spatial captures
│   └── verification_receipt_v3.json# Latest 8-gate automated E2E verification report
└── agent-harness/verify_spatial.py # Closed-loop pico-cli agentic verification harness
```

---

## Quick Start (Emulator — No Headset Required)

```bash
# 1. Run unit tests & build APK
./gradlew testDebugUnitTest assembleDebug --no-daemon

# 2. Run the full 8-gate automated PICO Emulator verification loop
python3 agent-harness/verify_spatial.py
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
