#!/usr/bin/env python3
"""Procedural multi-material OpenUSD/USDZ/GLB furniture & spatial marker generator for RoomCraft Spatial.

Builds dimensioned, Y-up, floor-anchored ([0,0,0] = center of bottom footprint) MeshSpec JSON files
and exports native USD, USDZ, and GLB files via PICO's official pico-openusd-mesh exporter.
"""

from __future__ import annotations

import json
import math
import shutil
import subprocess
import sys
from pathlib import Path
from typing import Dict, List, Tuple

PROJECT_ROOT = Path(__file__).resolve().parent.parent
ASSET_SRC_DIR = PROJECT_ROOT / "assets_src"
APP_MODELS_DIR = PROJECT_ROOT / "app" / "src" / "main" / "assets" / "models"
EXPORTER = Path(
    "/Users/achbj/.gemini/config/plugins/pico-general-agentic-tools/skills/pico-openusd-mesh/scripts/export_mesh.py"
)
OPENUSD_PYTHON = (
    PROJECT_ROOT
    / ".pico-cache"
    / "openusd"
    / "4acbd610be78ecf7ae232d13"
    / "venv"
    / "bin"
    / "python"
)


class MeshBuilder:
    """Builds clean CCW, outward-facing flat-shaded geometry for MeshSpec v1."""

    def __init__(self, name: str, materials: List[Dict]):
        self.name = name
        self.materials = materials
        self.meshes: List[Dict] = []

    def add_box(
        self,
        path: str,
        cx: float,
        cy: float,
        cz: float,
        sx: float,
        sy: float,
        sz: float,
        mat_idx: int,
        yaw_deg: float = 0.0,
    ) -> None:
        hx, hy, hz = sx / 2.0, sy / 2.0, sz / 2.0
        local_corners = [
            (-hx, -hy, -hz),  # 0
            (hx, -hy, -hz),   # 1
            (hx, hy, -hz),    # 2
            (-hx, hy, -hz),   # 3
            (-hx, -hy, hz),   # 4
            (hx, -hy, hz),    # 5
            (hx, hy, hz),     # 6
            (-hx, hy, hz),    # 7
        ]
        rad = math.radians(yaw_deg)
        ca, sa = math.cos(rad), math.sin(rad)

        def xform(p: Tuple[float, float, float]) -> List[float]:
            x, y, z = p
            rx = x * ca + z * sa
            rz = -x * sa + z * ca
            return [round(cx + rx, 5), round(cy + y, 5), round(cz + rz, 5)]

        pts = [xform(c) for c in local_corners]
        # 6 faces, CCW outward winding
        quads = [
            (4, 5, 6, 7),  # +Z front
            (1, 0, 3, 2),  # -Z back
            (5, 1, 2, 6),  # +X right
            (0, 4, 7, 3),  # -X left
            (7, 6, 2, 3),  # +Y top
            (0, 1, 5, 4),  # -Y bottom
        ]
        points: List[List[float]] = []
        tris: List[List[int]] = []
        mat_indices: List[int] = []
        for a, b, c, d in quads:
            base = len(points)
            points.extend([pts[a], pts[b], pts[c], pts[d]])
            tris.append([base, base + 1, base + 2])
            tris.append([base, base + 2, base + 3])
            mat_indices.extend([mat_idx, mat_idx])
        self.meshes.append(
            {
                "path": path,
                "points": points,
                "triangles": tris,
                "materialIndices": mat_indices,
            }
        )

    def add_cylinder(
        self,
        path: str,
        cx: float,
        y_bottom: float,
        cz: float,
        radius_bottom: float,
        radius_top: float,
        height: float,
        mat_idx: int,
        segments: int = 16,
    ) -> None:
        y0 = y_bottom
        y1 = y_bottom + height
        points: List[List[float]] = []
        tris: List[List[int]] = []
        mat_indices: List[int] = []

        # Side quads
        for i in range(segments):
            a0 = 2.0 * math.pi * i / segments
            a1 = 2.0 * math.pi * ((i + 1) % segments) / segments
            # Right-handed Y-up: angle goes +X -> -Z so outward normal is radially out
            p00 = [cx + radius_bottom * math.cos(a0), y0, cz - radius_bottom * math.sin(a0)]
            p10 = [cx + radius_bottom * math.cos(a1), y0, cz - radius_bottom * math.sin(a1)]
            p11 = [cx + radius_top * math.cos(a1), y1, cz - radius_top * math.sin(a1)]
            p01 = [cx + radius_top * math.cos(a0), y1, cz - radius_top * math.sin(a0)]
            base = len(points)
            points.extend([[round(v, 5) for v in p] for p in (p00, p10, p11, p01)])
            tris.append([base, base + 1, base + 2])
            tris.append([base, base + 2, base + 3])
            mat_indices.extend([mat_idx, mat_idx])

        # Top cap
        top_center_idx = len(points)
        points.append([round(cx, 5), round(y1, 5), round(cz, 5)])
        for i in range(segments):
            a0 = 2.0 * math.pi * i / segments
            a1 = 2.0 * math.pi * ((i + 1) % segments) / segments
            p0 = [round(cx + radius_top * math.cos(a0), 5), round(y1, 5), round(cz - radius_top * math.sin(a0), 5)]
            p1 = [round(cx + radius_top * math.cos(a1), 5), round(y1, 5), round(cz - radius_top * math.sin(a1), 5)]
            b = len(points)
            points.extend([p0, p1])
            tris.append([top_center_idx, b, b + 1])
            mat_indices.append(mat_idx)

        # Bottom cap
        bot_center_idx = len(points)
        points.append([round(cx, 5), round(y0, 5), round(cz, 5)])
        for i in range(segments):
            a0 = 2.0 * math.pi * i / segments
            a1 = 2.0 * math.pi * ((i + 1) % segments) / segments
            p0 = [round(cx + radius_bottom * math.cos(a0), 5), round(y0, 5), round(cz - radius_bottom * math.sin(a0), 5)]
            p1 = [round(cx + radius_bottom * math.cos(a1), 5), round(y0, 5), round(cz - radius_bottom * math.sin(a1), 5)]
            b = len(points)
            points.extend([p0, p1])
            tris.append([bot_center_idx, b + 1, b])
            mat_indices.append(mat_idx)

        self.meshes.append(
            {
                "path": path,
                "points": points,
                "triangles": tris,
                "materialIndices": mat_indices,
            }
        )

    def add_octahedron(
        self,
        path: str,
        cx: float,
        cy: float,
        cz: float,
        rx: float,
        ry: float,
        rz: float,
        mat_idx: int,
    ) -> None:
        verts = [
            [cx, cy + ry, cz],  # 0 top
            [cx + rx, cy, cz],  # 1 +X
            [cx, cy, cz - rz],  # 2 -Z
            [cx - rx, cy, cz],  # 3 -X
            [cx, cy, cz + rz],  # 4 +Z
            [cx, cy - ry, cz],  # 5 bottom
        ]
        faces = [
            (0, 4, 1),
            (0, 1, 2),
            (0, 2, 3),
            (0, 3, 4),
            (5, 1, 4),
            (5, 2, 1),
            (5, 3, 2),
            (5, 4, 3),
        ]
        points: List[List[float]] = []
        tris: List[List[int]] = []
        mat_indices: List[int] = []
        for a, b, c in faces:
            base = len(points)
            points.extend([[round(v, 5) for v in verts[idx]] for idx in (a, b, c)])
            tris.append([base, base + 1, base + 2])
            mat_indices.append(mat_idx)
        self.meshes.append(
            {
                "path": path,
                "points": points,
                "triangles": tris,
                "materialIndices": mat_indices,
            }
        )

    def to_spec(self) -> Dict:
        return {
            "schemaVersion": 1,
            "name": self.name,
            "materials": self.materials,
            "meshes": self.meshes,
        }


def build_standing_desk() -> Dict:
    mb = MeshBuilder(
        "StandingDesk",
        [
            {"name": "WalnutWood", "baseColor": [0.36, 0.21, 0.12], "roughness": 0.42, "metallic": 0.0},
            {"name": "MatteSteel", "baseColor": [0.10, 0.11, 0.13], "roughness": 0.35, "metallic": 0.78},
            {"name": "DeskMat", "baseColor": [0.18, 0.20, 0.23], "roughness": 0.85, "metallic": 0.0},
        ],
    )
    # Tabletop: 1.40m W x 0.036m H x 0.72m D, top at y=0.75m
    mb.add_box("Top/Slab", 0.0, 0.732, 0.0, 1.40, 0.036, 0.72, 0)
    # Felt desk mat on top
    mb.add_box("Top/DeskMat", 0.0, 0.752, 0.06, 0.86, 0.004, 0.40, 2)
    # Steel T-legs
    for side, x in (("Left", -0.58), ("Right", 0.58)):
        mb.add_box(f"Frame/{side}Foot", x, 0.015, 0.0, 0.07, 0.03, 0.62, 1)
        mb.add_box(f"Frame/{side}Column", x, 0.37, 0.0, 0.065, 0.69, 0.085, 1)
        mb.add_box(f"Frame/{side}Bracket", x, 0.70, 0.0, 0.06, 0.03, 0.56, 1)
    # Crossbar & cable tray
    mb.add_box("Frame/Crossbar", 0.0, 0.68, -0.14, 1.12, 0.04, 0.04, 1)
    mb.add_box("Frame/CableTray", 0.0, 0.62, -0.26, 0.80, 0.05, 0.11, 1)
    return mb.to_spec()


def build_ergonomic_chair() -> Dict:
    mb = MeshBuilder(
        "ErgonomicChair",
        [
            {"name": "GraphiteMesh", "baseColor": [0.16, 0.18, 0.21], "roughness": 0.78, "metallic": 0.0},
            {"name": "BrushedAluminum", "baseColor": [0.68, 0.70, 0.73], "roughness": 0.28, "metallic": 0.88},
            {"name": "TealAccent", "baseColor": [0.10, 0.46, 0.48], "roughness": 0.65, "metallic": 0.0},
        ],
    )
    # 5-star wheel base
    mb.add_cylinder("Base/Hub", 0.0, 0.05, 0.0, 0.045, 0.045, 0.06, 1, 14)
    mb.add_cylinder("Base/Cylinder", 0.0, 0.10, 0.0, 0.028, 0.028, 0.32, 1, 14)
    for i in range(5):
        ang = i * 72.0
        rad = math.radians(ang)
        mx = 0.16 * math.sin(rad)
        mz = 0.16 * math.cos(rad)
        mb.add_box(f"Base/Spoke{i}", mx, 0.065, mz, 0.038, 0.028, 0.30, 1, yaw_deg=ang)
        cx = 0.29 * math.sin(rad)
        cz = 0.29 * math.cos(rad)
        mb.add_cylinder(f"Base/Caster{i}", cx, 0.0, cz, 0.026, 0.026, 0.052, 0, 10)
    # Seat cushion
    mb.add_box("Seat/Pan", 0.0, 0.445, 0.02, 0.50, 0.07, 0.48, 0)
    mb.add_box("Seat/AccentTrim", 0.0, 0.415, 0.02, 0.51, 0.018, 0.49, 2)
    # Backrest & lumbar
    mb.add_box("Back/Spine", 0.0, 0.68, -0.23, 0.08, 0.48, 0.04, 1)
    mb.add_box("Back/Frame", 0.0, 0.77, -0.20, 0.46, 0.52, 0.045, 0)
    mb.add_box("Back/Lumbar", 0.0, 0.63, -0.18, 0.42, 0.11, 0.035, 2)
    mb.add_box("Back/Headrest", 0.0, 1.07, -0.19, 0.28, 0.11, 0.05, 0)
    # Armrests
    for side, x in (("Left", -0.28), ("Right", 0.28)):
        mb.add_box(f"Arms/{side}Post", x, 0.54, -0.02, 0.032, 0.20, 0.04, 1)
        mb.add_box(f"Arms/{side}Pad", x, 0.65, 0.01, 0.075, 0.028, 0.25, 0)
    return mb.to_spec()


def build_monitor_rig() -> Dict:
    mb = MeshBuilder(
        "MonitorRig",
        [
            {"name": "AnodizedAluminum", "baseColor": [0.62, 0.64, 0.67], "roughness": 0.26, "metallic": 0.85},
            {"name": "DisplayBezel", "baseColor": [0.06, 0.07, 0.09], "roughness": 0.30, "metallic": 0.25},
            {"name": "ScreenUI", "baseColor": [0.10, 0.28, 0.42], "roughness": 0.15, "metallic": 0.10},
            {"name": "AccentCyan", "baseColor": [0.16, 0.68, 0.78], "roughness": 0.20, "metallic": 0.05},
        ],
    )
    # Floor-anchored at y=0 (sits on desk when placed at y=0.75, or freestanding stand)
    # Ultrawide base & riser
    mb.add_box("Stand/Base", 0.0, 0.01, -0.02, 0.28, 0.02, 0.20, 0)
    mb.add_box("Stand/Column", 0.0, 0.18, -0.08, 0.055, 0.34, 0.035, 0)
    # Main 34" ultrawide screen
    mb.add_box("Display/Chassis", 0.0, 0.33, -0.04, 0.82, 0.37, 0.028, 1)
    mb.add_box("Display/Screen", 0.0, 0.33, -0.023, 0.79, 0.34, 0.006, 2)
    mb.add_box("Display/CodeBar", -0.22, 0.33, -0.018, 0.26, 0.26, 0.004, 3)
    # Compact studio speakers flanking monitor
    for side, x in (("Left", -0.51), ("Right", 0.51)):
        mb.add_box(f"Audio/{side}Speaker", x, 0.11, -0.04, 0.12, 0.22, 0.14, 1)
        mb.add_cylinder(f"Audio/{side}Woofer", x, 0.06, 0.032, 0.036, 0.036, 0.012, 0, 12)
    # Mechanical keyboard & mouse in front
    mb.add_box("Input/Keyboard", -0.04, 0.012, 0.18, 0.34, 0.024, 0.125, 0)
    mb.add_box("Input/Keycaps", -0.04, 0.026, 0.18, 0.31, 0.008, 0.105, 1)
    mb.add_box("Input/Mouse", 0.21, 0.016, 0.18, 0.062, 0.032, 0.105, 1)
    return mb.to_spec()


def build_floor_lamp() -> Dict:
    mb = MeshBuilder(
        "FloorLamp",
        [
            {"name": "TravertineStone", "baseColor": [0.76, 0.72, 0.65], "roughness": 0.65, "metallic": 0.0},
            {"name": "WarmBrass", "baseColor": [0.76, 0.58, 0.24], "roughness": 0.24, "metallic": 0.90},
            {"name": "WarmLinenShade", "baseColor": [0.95, 0.89, 0.76], "roughness": 0.82, "metallic": 0.0},
        ],
    )
    mb.add_cylinder("Base/StoneDisc", 0.0, 0.0, 0.0, 0.17, 0.16, 0.045, 0, 20)
    mb.add_cylinder("Stem/MainPole", 0.0, 0.045, 0.0, 0.014, 0.012, 1.38, 1, 14)
    mb.add_box("Stem/ArmTop", 0.0, 1.43, 0.10, 0.022, 0.022, 0.22, 1)
    mb.add_cylinder("Shade/Diffuser", 0.0, 1.24, 0.20, 0.20, 0.13, 0.24, 2, 20)
    mb.add_cylinder("Shade/Cap", 0.0, 1.47, 0.20, 0.05, 0.05, 0.02, 1, 14)
    return mb.to_spec()


def build_bookshelf() -> Dict:
    mb = MeshBuilder(
        "Bookshelf",
        [
            {"name": "NordicOak", "baseColor": [0.64, 0.48, 0.30], "roughness": 0.48, "metallic": 0.0},
            {"name": "CharcoalFrame", "baseColor": [0.12, 0.13, 0.15], "roughness": 0.40, "metallic": 0.65},
            {"name": "BookNavy", "baseColor": [0.12, 0.22, 0.42], "roughness": 0.75, "metallic": 0.0},
            {"name": "BookTerracotta", "baseColor": [0.68, 0.28, 0.18], "roughness": 0.75, "metallic": 0.0},
            {"name": "CeramicCream", "baseColor": [0.88, 0.85, 0.79], "roughness": 0.32, "metallic": 0.0},
        ],
    )
    # 4 vertical posts (0.90m W x 1.46m H x 0.34m D)
    for sx_i, x in enumerate((-0.43, 0.43)):
        for sz_i, z in enumerate((-0.15, 0.15)):
            mb.add_box(f"Frame/Post_{sx_i}_{sz_i}", x, 0.73, z, 0.028, 1.46, 0.028, 1)
    # 4 oak shelves
    shelf_ys = (0.14, 0.56, 0.98, 1.40)
    for idx, y in enumerate(shelf_ys):
        mb.add_box(f"Shelves/Tier{idx}", 0.0, y, 0.0, 0.88, 0.028, 0.32, 0)
    # Decor: hardcover books & ceramic vase
    mb.add_box("Decor/BooksLeft", -0.24, 0.70, 0.0, 0.18, 0.25, 0.20, 2)
    mb.add_box("Decor/BooksMid", -0.06, 0.68, 0.0, 0.14, 0.21, 0.20, 3)
    mb.add_cylinder("Decor/Vase", 0.22, 0.574, 0.0, 0.065, 0.045, 0.22, 4, 14)
    mb.add_box("Decor/BooksTop", 0.18, 1.11, 0.0, 0.22, 0.23, 0.20, 2)
    mb.add_box("Decor/StorageBox", -0.20, 0.29, 0.0, 0.32, 0.26, 0.26, 4)
    return mb.to_spec()


def build_potted_plant() -> Dict:
    mb = MeshBuilder(
        "PottedPlant",
        [
            {"name": "TerracottaPot", "baseColor": [0.68, 0.34, 0.20], "roughness": 0.70, "metallic": 0.0},
            {"name": "DarkSoil", "baseColor": [0.14, 0.10, 0.08], "roughness": 0.95, "metallic": 0.0},
            {"name": "SageLeaf", "baseColor": [0.16, 0.42, 0.22], "roughness": 0.55, "metallic": 0.0},
            {"name": "DeepLeaf", "baseColor": [0.10, 0.30, 0.16], "roughness": 0.50, "metallic": 0.0},
        ],
    )
    mb.add_cylinder("Pot/Body", 0.0, 0.0, 0.0, 0.14, 0.18, 0.34, 0, 18)
    mb.add_cylinder("Pot/Soil", 0.0, 0.31, 0.0, 0.165, 0.165, 0.025, 1, 16)
    mb.add_cylinder("Plant/Trunk", 0.0, 0.32, 0.0, 0.022, 0.015, 0.42, 1, 10)
    # Stylized architectural foliage crown
    fronds = [
        (0.0, 0.80, 0.0, 0.16, 0.11, 0.16, 2),
        (0.14, 0.66, 0.10, 0.14, 0.09, 0.14, 3),
        (-0.15, 0.68, 0.08, 0.14, 0.09, 0.14, 2),
        (0.05, 0.64, -0.15, 0.15, 0.10, 0.15, 3),
        (-0.10, 0.56, -0.12, 0.13, 0.08, 0.13, 2),
        (0.15, 0.55, -0.06, 0.12, 0.08, 0.12, 3),
    ]
    for i, (x, y, z, rx, ry, rz, m) in enumerate(fronds):
        mb.add_octahedron(f"Foliage/Crown{i}", x, y, z, rx, ry, rz, m)
    return mb.to_spec()


def build_acoustic_panel() -> Dict:
    mb = MeshBuilder(
        "AcousticPanel",
        [
            {"name": "AcousticFelt", "baseColor": [0.11, 0.12, 0.14], "roughness": 0.92, "metallic": 0.0},
            {"name": "WarmOakSlat", "baseColor": [0.58, 0.40, 0.23], "roughness": 0.46, "metallic": 0.0},
        ],
    )
    # Vertical slat wall panel (1.16m W x 0.78m H x 0.045m D), bottom at y=0
    mb.add_box("Backing/Felt", 0.0, 0.39, -0.012, 1.16, 0.78, 0.02, 0)
    num_slats = 15
    start_x = -0.53
    step = 1.06 / (num_slats - 1)
    for i in range(num_slats):
        x = start_x + i * step
        mb.add_box(f"Slats/Slat{i}", x, 0.39, 0.01, 0.042, 0.76, 0.024, 1)
    return mb.to_spec()


def build_audit_pin(name: str, color: List[float]) -> Dict:
    mb = MeshBuilder(
        name,
        [
            {"name": "BeaconPrimary", "baseColor": color, "roughness": 0.22, "metallic": 0.15},
            {"name": "BeaconRing", "baseColor": [0.95, 0.96, 0.98], "roughness": 0.25, "metallic": 0.60},
        ],
    )
    mb.add_octahedron("Pin/Gem", 0.0, 0.11, 0.0, 0.065, 0.095, 0.065, 0)
    mb.add_cylinder("Pin/Collar", 0.0, 0.0, 0.0, 0.035, 0.012, 0.03, 1, 14)
    return mb.to_spec()


def build_selection_ring() -> Dict:
    mb = MeshBuilder(
        "SelectionRing",
        [
            {"name": "CyanHalo", "baseColor": [0.14, 0.76, 0.86], "roughness": 0.20, "metallic": 0.25},
        ],
    )
    # 12-segment slim architectural floor halo (radius ~0.46m, height 0.012m)
    segs = 12
    r = 0.46
    for i in range(segs):
        a0 = 2.0 * math.pi * i / segs
        a1 = 2.0 * math.pi * ((i + 1) % segs) / segs
        am = 0.5 * (a0 + a1)
        chord = 2.0 * r * math.sin(math.pi / segs) * 1.03
        cx = r * math.sin(am)
        cz = r * math.cos(am)
        mb.add_box(f"Halo/Seg{i}", cx, 0.008, cz, chord, 0.012, 0.024, 0, yaw_deg=math.degrees(am))
    return mb.to_spec()


def build_ergo_zone() -> Dict:
    mb = MeshBuilder(
        "ErgoZone",
        [
            {"name": "ZoneBorder", "baseColor": [0.16, 0.72, 0.54], "roughness": 0.30, "metallic": 0.15},
            {"name": "ChairTarget", "baseColor": [0.20, 0.62, 0.88], "roughness": 0.25, "metallic": 0.20},
        ],
    )
    # Outer ergonomic clearance frame centered on desk (1.96m W x 1.56m D, shifted +0.30m toward chair)
    w, d, cz_off = 1.96, 1.56, 0.30
    bar = 0.022
    y = 0.006
    mb.add_box("Border/Back", 0.0, y, cz_off - d / 2.0, w, 0.010, bar, 0)
    mb.add_box("Border/Front", 0.0, y, cz_off + d / 2.0, w, 0.010, bar, 0)
    mb.add_box("Border/Left", -w / 2.0, y, cz_off, bar, 0.010, d, 0)
    mb.add_box("Border/Right", w / 2.0, y, cz_off, bar, 0.010, d, 0)
    # Ideal chair setback target reticle at z = +0.69m relative to desk
    mb.add_box("Target/CrossX", 0.0, y + 0.002, 0.69, 0.28, 0.010, 0.020, 1)
    mb.add_box("Target/CrossZ", 0.0, y + 0.002, 0.69, 0.020, 0.010, 0.28, 1)
    return mb.to_spec()


def main() -> int:
    if not OPENUSD_PYTHON.exists():
        print(f"ERROR: OpenUSD python not found at {OPENUSD_PYTHON}", file=sys.stderr)
        return 1
    ASSET_SRC_DIR.mkdir(parents=True, exist_ok=True)
    APP_MODELS_DIR.mkdir(parents=True, exist_ok=True)

    builders = {
        "standing_desk": build_standing_desk(),
        "ergonomic_chair": build_ergonomic_chair(),
        "monitor_rig": build_monitor_rig(),
        "floor_lamp": build_floor_lamp(),
        "bookshelf": build_bookshelf(),
        "potted_plant": build_potted_plant(),
        "acoustic_panel": build_acoustic_panel(),
        "audit_pin_warn": build_audit_pin("AuditPinWarn", [0.92, 0.30, 0.18]),
        "audit_pin_ok": build_audit_pin("AuditPinOk", [0.14, 0.78, 0.52]),
        "selection_ring": build_selection_ring(),
        "ergo_zone": build_ergo_zone(),
    }

    manifest = {}
    for slug, spec in builders.items():
        task_dir = ASSET_SRC_DIR / slug
        out_dir = task_dir / "rev1"
        task_dir.mkdir(parents=True, exist_ok=True)
        out_dir.mkdir(parents=True, exist_ok=True)
        spec_path = task_dir / f"{slug}.mesh.json"
        spec_path.write_text(json.dumps(spec, indent=2), encoding="utf-8")

        proc = subprocess.run(
            [
                str(OPENUSD_PYTHON),
                str(EXPORTER),
                "--spec",
                str(spec_path),
                "--output-dir",
                str(out_dir),
                "--name",
                slug,
            ],
            capture_output=True,
            text=True,
            check=False,
        )
        if proc.returncode != 0:
            print(f"FAILED {slug}: {proc.stderr}\n{proc.stdout}", file=sys.stderr)
            return 1
        receipt = json.loads(proc.stdout)
        usdz_src = out_dir / f"{slug}.usdz"
        usdz_dst = APP_MODELS_DIR / f"{slug}.usdz"
        shutil.copy2(usdz_src, usdz_dst)
        manifest[slug] = {
            "triangles": receipt["triangleCount"],
            "boundsMeters": receipt["boundsMeters"],
            "usdzAsset": f"models/{slug}.usdz",
            "usdzBytes": usdz_dst.stat().st_size,
        }
        print(f"OK {slug}: {receipt['triangleCount']} tris, {usdz_dst.stat().st_size} bytes, bounds={receipt['boundsMeters']}")

    (ASSET_SRC_DIR / "asset_manifest.json").write_text(json.dumps(manifest, indent=2), encoding="utf-8")
    print(f"Generated {len(manifest)} verified USDZ assets into {APP_MODELS_DIR}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
