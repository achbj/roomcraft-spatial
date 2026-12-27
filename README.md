# RoomCraft Spatial

**AI-Powered 3D Mixed-Reality Interior & Workstation Architect for PICO OS 6**

Built natively on **PICO Spatial SDK 6.3.4 (Android / Kotlin)** with procedural **OpenUSD 3D assets**, **SpatialUI glass panels**, a **Frontier Multimodal AI Spatial Copilot (Gemini / Claude)**, and an automated **Closed-Loop `pico-cli` Agentic Verification Harness**.

> Submitted for **PICO Space Program: Build with AI** — Track A (Android / Native Spatial SDK) · University Cup (Universität Hildesheim) · Best Use of Agentic Workflow · Best Use of Frontier Models.

### Live Before → After Verification on PICO OS 6.3.1 Emulator
Captured autonomously by [`agent-harness/verify_spatial.py`](agent-harness/verify_spatial.py) using `pico-cli interact act` (`actionId=16` click on **Apply Redesign**) and `pico-cli capture screenshot --spatial --size 1920x1080`:

| Before AI Audit (`59/100` · 3 Critical Defects) | After 1-Tap AI Redesign (`100/100` · All Pass) |
| :---: | :---: |
| ![Before AI Audit 59/100](docs/screenshots/before_audit_59.png) | ![After AI Redesign 100/100](docs/screenshots/after_redesign_100.png) |

---

## What It Does

1. **Live 3D Passthrough Workstation & Room Staging (`StageStyle.Mixed`)**
   - Spawn, select, drag across the floor, rotate, snap, and remove 7 dimensioned, multi-material 3D `.usdz` furniture objects directly inside PICO OS 6 passthrough:
     - Walnut Standing Desk (`1.40 × 0.72 m`)
     - Ergonomic Mesh Chair with teal lumbar support
     - 34" Ultrawide Studio Monitor Rig + studio speakers + keyboard
     - Nordic Brass Floor Lamp with travertine base & linen diffuser
     - 4-Tier Nordic Oak Bookshelf with books & ceramic decor
     - Terracotta Studio Plant
     - 15-Slat Oak Acoustic Wall Panel
2. **Frontier AI Spatial Audit & 1-Tap Redesign**
   - Launch on the **Draft (Audit)** preset containing 3 real spatial defects (chair colliding with desk leg zone, floor lamp sitting inside the screen glare cone, and bookshelf crowding walkway clearance — initial score **~65/100**).
   - Tap **Run AI Audit**: sends the structured 3D ECS scene graph to **Gemini / Claude** (with deterministic geometric guardrails and zero-crash offline fallback), computes Ergonomics, Lighting, Clearance, and Bill of Materials (`€`), and floats **3D coral-amber warning beacons** above offending items in the room.
   - Tap **Apply Redesign**: snaps every 3D mesh to an optimized ergonomic, glare-free layout (**96–100/100**) and flips all 3D beacons to **emerald-mint optimal pins**.
3. **Closed-Loop Spatial Agentic Verification Harness (`agent-harness/verify_spatial.py`)**
   - Automates SpatialUI compliance auditing (`PicoTheme` check, zero Material3), JUnit tests, Gradle APK build, PICO Emulator `6.3.1` lifecycle & PSS memory checks, APK deployment, foreground activity + logcat crash inspection, and `1920×1080` `--spatial` render verification into a machine-readable JSON receipt.

---

## Project Structure

```text
roomcraft-spatial/
├── app/src/main/
│   ├── assets/models/              # 9 multi-material OpenUSD .usdz assets (~140 KB total)
│   └── java/com/achbj/roomcraft/
│       ├── Main.kt                 # DefaultStage + PicoTheme entry
│       ├── content/HomeStage.kt    # Unified SpatialView ECS + gestures + twin AttachmentPanels
│       ├── ui/RoomCraftPanels.kt   # 100% SpatialUI Studio Console & AI Copilot panels
│       ├── model/RoomCraftModels.kt# Catalog, presets, audit data contracts
│       ├── engine/SpatialAuditEngine.kt   # 3D geometry/ergonomics/glare solver
│       └── ai/FrontierSpatialCopilot.kt   # Live Gemini / Claude structured JSON client
├── app/src/test/                   # JUnit spatial audit & redesign convergence tests
├── tools/generate_assets.py        # Procedural OpenUSD MeshSpec -> USD/USDZ/GLB pipeline
└── agent-harness/verify_spatial.py # Closed-loop pico-cli agentic verification harness
```

---

## Quick Start (Emulator — No Headset Required)

```bash
# 1. Run unit tests & build APK
./gradlew testDebugUnitTest assembleDebug --no-daemon

# 2. Run the full automated PICO Emulator verification loop
python3 agent-harness/verify_spatial.py
```

### Optional: Enable Live Frontier AI API Calls
Add either key to your untracked `local.properties` (never commit keys):
```properties
GEMINI_API_KEY=your_key_here
# or
ANTHROPIC_API_KEY=your_key_here
```
Without an API key, `RoomCraft Spatial` automatically runs its deterministic 3D geometric audit & redesign solver so every interaction works cleanly offline.

## License
Apache-2.0
