#!/usr/bin/env python3
"""Automated 16:9 Spatial Demo Video & Clean Multi-State Capture Pipeline for RoomCraft Spatial.

Runs a fresh, centered PICO OS 6.3.1 emulator session and records a continuous
cursor-free 16:9 MP4 video showcasing:
  1. Live Physics Draft (90/100, coral 3D warning pin)
  2. 1-Tap AI Spatial Redesign (650ms smooth glide -> 100/100, 4 emerald beacons)
  3. Live Gravity Drop Test (+0.40m free-fall under -9.81 m/s^2)
  4. Live Newton's 2nd-Law Stability Impulse Test (mass-scaled lateral displacement)
  5. AI Auto-Recovery back to 100/100
  6. Smooth in-place 3D showcase pan across both SpatialUI panels and passthrough room
"""

from __future__ import annotations

import argparse
import json
import os
import re
import struct
import subprocess
import time
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

PROJECT_ROOT = Path(__file__).resolve().parent.parent
DEFAULT_AVD = "Pico_Space_6_3"
PACKAGE_NAME = "com.achbj.roomcraft"
APK_PATH = PROJECT_ROOT / "app" / "build" / "outputs" / "apk" / "debug" / "app-debug.apk"
ARTIFACTS_DIR = PROJECT_ROOT / "agent-harness" / "artifacts"


def pico_env() -> Dict[str, str]:
    env = os.environ.copy()
    env.setdefault("PICO_HOME", str(Path.home() / "Library" / "PICO" / "sdk"))
    android_sdk = str(Path.home() / "Library" / "Android" / "sdk")
    env.setdefault("ANDROID_HOME", android_sdk)
    env.setdefault("ANDROID_SDK_ROOT", android_sdk)
    extra_paths = [
        f"{android_sdk}/platform-tools",
        str(Path.home() / ".pico" / "bin"),
    ]
    env["PATH"] = ":".join(extra_paths) + ":" + env.get("PATH", "")
    return env


def run_cmd(cmd: List[str], timeout: int = 240) -> Tuple[int, str, str, float]:
    t0 = time.time()
    proc = subprocess.run(
        cmd,
        cwd=str(PROJECT_ROOT),
        env=pico_env(),
        capture_output=True,
        text=True,
        timeout=timeout,
    )
    return proc.returncode, proc.stdout, proc.stderr, round(time.time() - t0, 2)


def parse_json(text: str) -> Optional[Dict[str, Any]]:
    raw = text.strip()
    if not raw:
        return None
    try:
        return json.loads(raw)
    except json.JSONDecodeError:
        idx = raw.rfind("\n{")
        if idx != -1:
            try:
                return json.loads(raw[idx + 1 :])
            except json.JSONDecodeError:
                return None
        return None


def inspect_png(png_path: Path) -> Dict[str, Any]:
    if not png_path.exists():
        return {"valid": False, "reason": "missing"}
    data = png_path.read_bytes()
    if len(data) < 33 or data[:8] != b"\x89PNG\r\n\x1a\n":
        return {"valid": False, "reason": "bad_png"}
    w, h, bd, ct = struct.unpack(">IIBB", data[16:26])
    return {"valid": w >= 1280 and h >= 720 and len(data) > 50_000, "width": w, "height": h, "bytes": len(data)}


def capture_spatial(device_id: str, out_path: Path) -> Dict[str, Any]:
    code, _, _, sec = run_cmd(
        [
            "pico-cli",
            "capture",
            "screenshot",
            "--device",
            device_id,
            "--spatial",
            "--size",
            "1920x1080",
            "--out",
            str(out_path),
            "--replace",
            "--format",
            "json",
        ]
    )
    info = inspect_png(out_path)
    return {"passed": code == 0 and info.get("valid", False), "elapsedSec": sec, "path": str(out_path), **info}


def query_controls(device_id: str) -> Tuple[List[Dict[str, Any]], str]:
    _, out, _, _ = run_cmd(
        ["pico-cli", "interact", "query", "--device", device_id, "--package", PACKAGE_NAME, "--format", "json"],
        timeout=60,
    )
    parsed = parse_json(out) or {}
    controls = (parsed.get("data") or {}).get("controls") or []
    return [c for c in controls if isinstance(c, dict)], out


def click_control(device_id: str, controls: List[Dict[str, Any]], *keywords: str) -> Dict[str, Any]:
    node = next(
        (
            c
            for c in controls
            if all(kw.lower() in str(c.get("name", "")).lower() for kw in keywords)
            and any(isinstance(a, dict) and a.get("key") == "click" for a in (c.get("actions") or []))
        ),
        None,
    )
    if not node or not node.get("node"):
        return {"passed": False, "keywords": list(keywords), "reason": "control_not_found"}
    click_act = next(
        (a for a in (node.get("actions") or []) if isinstance(a, dict) and a.get("key") == "click"),
        None,
    )
    action_id = str(click_act["id"]) if click_act and "id" in click_act else "16"
    code, out, err, sec = run_cmd(
        [
            "pico-cli",
            "interact",
            "act",
            "--device",
            device_id,
            "--package",
            PACKAGE_NAME,
            "--node",
            str(node["node"]),
            "--action-id",
            action_id,
            "--action",
            "click",
            "--timeout-ms",
            "2000",
            "--format",
            "json",
        ],
        timeout=60,
    )
    parsed = parse_json(out) or {}
    data = parsed.get("data") if isinstance(parsed.get("data"), dict) else {}
    return {
        "passed": code == 0,
        "keywords": list(keywords),
        "nodeName": node.get("name"),
        "elapsedSec": sec,
        "changed": data.get("changed"),
        "errors": parsed.get("errors") or [],
        "stderrTail": err[-160:] if err else "",
    }


def extract_metrics(raw_query: str) -> Dict[str, Any]:
    score_m = re.search(r"(\d+)/100", raw_query)
    setback_m = re.search(r"(\d+\.\d+)\s*m\s*setback", raw_query)
    bias_m = re.search(r"(\d+\.\d+)\s*m\s*side\s*bias", raw_query)
    gap_m = re.search(r"(\d+\.\d+)\s*m\s*(?:min\s*)?gap", raw_query)
    return {
        "score": int(score_m.group(1)) if score_m else None,
        "chairSetbackM": float(setback_m.group(1)) if setback_m else None,
        "lampSideBiasM": float(bias_m.group(1)) if bias_m else None,
        "minGapM": float(gap_m.group(1)) if gap_m else None,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description="Record clean 16:9 RoomCraft Spatial demo video")
    parser.add_argument("--avd", default=DEFAULT_AVD)
    parser.add_argument("--out", default=str(ARTIFACTS_DIR / "roomcraft_spatial_demo.mp4"))
    parser.add_argument("--keep-emulator", action="store_true")
    args = parser.parse_args()

    ARTIFACTS_DIR.mkdir(parents=True, exist_ok=True)
    video_path = Path(args.out).resolve()
    video_path.parent.mkdir(parents=True, exist_ok=True)
    if video_path.exists():
        video_path.unlink()

    receipt: Dict[str, Any] = {
        "project": "RoomCraft Spatial",
        "avd": args.avd,
        "timestampUtc": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "videoPath": str(video_path),
        "steps": {},
        "passed": False,
    }

    # 1. Clean restart of emulator so head pose is guaranteed neutral centered (0, 1.5, 0)
    run_cmd(["pico-cli", "emulator", "stop", "--avd", args.avd, "--format", "json"], timeout=90)
    time.sleep(2.0)

    code_s, out_s, _, sec_s = run_cmd(
        ["pico-cli", "emulator", "start", "--avd", args.avd, "--format", "json"], timeout=240
    )
    start_j = parse_json(out_s) or {}
    if code_s != 0 or not start_j.get("data", {}).get("bootCompleted"):
        receipt["steps"]["emulatorStart"] = {"passed": False, "raw": out_s[-400:]}
        (ARTIFACTS_DIR / "demo_recording_receipt.json").write_text(json.dumps(receipt, indent=2))
        return 1
    device_id = start_j["data"]["adbDeviceId"]
    receipt["steps"]["emulatorStart"] = {
        "passed": True,
        "elapsedSec": sec_s,
        "deviceId": device_id,
        "bundleVersion": start_j["data"].get("bundleVersion"),
    }

    recording_started = False
    record_session_id: Optional[str] = None
    try:
        # 2. Target classification gate
        _, dev_out, _, _ = run_cmd(["pico-cli", "device", "list", "--format", "json"])
        dev_j = parse_json(dev_out) or {}
        receipt["steps"]["deviceTarget"] = {
            "targetType": "emulator" if "emulator" in dev_out else "unknown",
            "devices": (dev_j.get("data") or {}).get("devices"),
        }

        # 3. Install & launch fresh APK cleanly
        run_cmd(["pico-cli", "shell", "--device", device_id, "--", "logcat", "-c"])
        code_i, _, _, sec_i = run_cmd(
            ["pico-cli", "app", "install", str(APK_PATH), "--device", device_id, "--format", "json"]
        )
        code_l, _, _, sec_l = run_cmd(
            ["pico-cli", "app", "launch", PACKAGE_NAME, "--device", device_id, "--format", "json"]
        )
        time.sleep(6.5)  # Allow all 11 USDZ assets & physics settle
        receipt["steps"]["installAndLaunch"] = {"passed": code_i == 0 and code_l == 0, "installSec": sec_i, "launchSec": sec_l}

        # 4. Capture crisp front-view BEFORE screenshot & read controls
        before_png = ARTIFACTS_DIR / "before_audit_live_physics.png"
        receipt["steps"]["captureBefore"] = capture_spatial(device_id, before_png)
        controls_1, raw_q1 = query_controls(device_id)
        receipt["steps"]["metricsBefore"] = extract_metrics(raw_q1)

        # 5. Start 16:9 cursor-free emulator Test Server recording (no --session, no --time)
        code_rs, out_rs, err_rs, sec_rs = run_cmd(
            [
                "pico-cli",
                "capture",
                "record",
                "start",
                "--device",
                device_id,
                "--aspect",
                "16:9",
                "--no-cursor",
                "--out",
                str(video_path),
                "--format",
                "json",
            ],
            timeout=60,
        )
        rs_j = parse_json(out_rs) or {}
        recording_started = code_rs == 0
        record_session_id = (rs_j.get("data") or {}).get("sessionId")
        receipt["steps"]["recordStart"] = {
            "passed": recording_started,
            "elapsedSec": sec_rs,
            "status": rs_j.get("tool_status"),
            "data": rs_j.get("data"),
            "errors": rs_j.get("errors"),
            "stderrTail": err_rs[-200:] if err_rs else "",
        }
        time.sleep(1.8)

        # 6a. Tap Apply AI Redesign (smooth 650ms glide -> 100/100)
        receipt["steps"]["clickRedesign"] = click_control(device_id, controls_1, "apply", "redesign")
        time.sleep(2.4)
        controls_2, raw_q2 = query_controls(device_id)
        receipt["steps"]["metricsAfterRedesign"] = extract_metrics(raw_q2)
        receipt["steps"]["captureAfterRedesign"] = capture_spatial(device_id, ARTIFACTS_DIR / "after_redesign_100.png")

        # 6b. Tap Gravity Drop Test (+0.40m free-fall under -9.81 m/s^2)
        receipt["steps"]["clickGravityDrop"] = click_control(device_id, controls_2, "gravity drop")
        time.sleep(2.5)
        controls_3, raw_q3 = query_controls(device_id)
        receipt["steps"]["metricsAfterDrop"] = extract_metrics(raw_q3)
        receipt["steps"]["captureAfterDrop"] = capture_spatial(device_id, ARTIFACTS_DIR / "after_physics_drop.png")

        # 6c. Tap Stability Impulse Test (Newton's 2nd-law lateral shockwave Δv = J/m)
        receipt["steps"]["clickImpulse"] = click_control(device_id, controls_3, "impulse")
        time.sleep(2.6)
        controls_4, raw_q4 = query_controls(device_id)
        receipt["steps"]["metricsAfterImpulse"] = extract_metrics(raw_q4)
        receipt["steps"]["captureAfterImpulse"] = capture_spatial(device_id, ARTIFACTS_DIR / "after_physics_impulse.png")

        # 6d. Tap Apply AI Redesign again -> instant AI spatial recovery to 100/100
        receipt["steps"]["clickRecoverRedesign"] = click_control(device_id, controls_4, "apply", "redesign")
        time.sleep(2.2)

        # 6e. Smooth in-place 3D showcase pan left -> right -> center -> reset
        pan_plan = json.dumps(
            {
                "version": 1,
                "sourceText": "gentle showcase pan left 14 degrees, across to right 14 degrees, return to center and reset",
                "steps": [
                    {"kind": "in-place", "horizontalDegrees": -14, "verticalDegrees": 0, "durationMs": 1400},
                    {"kind": "in-place", "horizontalDegrees": 14, "verticalDegrees": 0, "durationMs": 2200},
                    {"kind": "in-place", "horizontalDegrees": 0, "verticalDegrees": 0, "durationMs": 1400},
                    {"kind": "reset"},
                ],
            }
        )
        code_cam, out_cam, err_cam, sec_cam = run_cmd(
            [
                "pico-cli",
                "capture",
                "camera",
                "move",
                "--device",
                device_id,
                "--intent-json",
                pan_plan,
                "--format",
                "json",
            ],
            timeout=60,
        )
        cam_j = parse_json(out_cam) or {}
        receipt["steps"]["cameraShowcasePan"] = {
            "passed": code_cam == 0,
            "elapsedSec": sec_cam,
            "status": cam_j.get("tool_status"),
            "errors": cam_j.get("errors"),
            "stderrTail": err_cam[-200:] if err_cam else "",
        }
        time.sleep(0.8)

        # 7. Stop recording & inspect MP4 metadata
        if recording_started and record_session_id:
            code_st, out_st, err_st, sec_st = run_cmd(
                ["pico-cli", "capture", "record", "stop", "--session", record_session_id, "--format", "json"],
                timeout=90,
            )
            st_j = parse_json(out_st) or {}
            recording_started = False
            actual_path = Path(
                (st_j.get("data") or {}).get("filePath")
                or (st_j.get("data") or {}).get("outPath")
                or (st_j.get("data") or {}).get("path")
                or str(video_path)
            )
            receipt["steps"]["recordStop"] = {
                "passed": code_st == 0 and actual_path.exists() and actual_path.stat().st_size > 100_000,
                "elapsedSec": sec_st,
                "sessionId": record_session_id,
                "status": st_j.get("tool_status"),
                "outPath": str(actual_path),
                "bytes": actual_path.stat().st_size if actual_path.exists() else 0,
                "data": st_j.get("data"),
                "errors": st_j.get("errors"),
                "stderrTail": err_st[-200:] if err_st else "",
            }

        # 8. Logcat crash & physics dispatch telemetry check
        _, log_out, _, _ = run_cmd(
            ["pico-cli", "shell", "--device", device_id, "--", "logcat", "-d", "-v", "brief"]
        )
        crashes = [
            ln for ln in log_out.splitlines()
            if ("FATAL EXCEPTION" in ln or ("RoomCraftStage" in ln and "E/" in ln))
        ]
        physics_logs = [
            ln for ln in log_out.splitlines()
            if ("RoomCraftStage" in ln and ("GravityDrop" in ln or "Impulse" in ln))
        ]
        receipt["steps"]["crashScan"] = {
            "passed": len(crashes) == 0,
            "crashLines": crashes[:10],
            "physicsDispatchLogs": physics_logs[:16],
        }

        receipt["passed"] = (
            receipt["steps"]["installAndLaunch"]["passed"]
            and receipt["steps"]["captureBefore"]["passed"]
            and receipt["steps"]["captureAfterRedesign"]["passed"]
            and receipt["steps"]["captureAfterDrop"]["passed"]
            and receipt["steps"]["captureAfterImpulse"]["passed"]
            and receipt["steps"].get("recordStop", {}).get("passed", False)
            and receipt["steps"]["crashScan"]["passed"]
        )
    finally:
        if recording_started and record_session_id:
            run_cmd(
                ["pico-cli", "capture", "record", "stop", "--session", record_session_id, "--format", "json"],
                timeout=60,
            )
        run_cmd(["pico-cli", "capture", "camera", "reset", "--device", device_id, "--format", "json"], timeout=30)
        if not args.keep_emulator:
            run_cmd(["pico-cli", "emulator", "stop", "--avd", args.avd, "--format", "json"], timeout=90)
            receipt["emulatorStopped"] = True

    out_receipt = ARTIFACTS_DIR / "demo_recording_receipt.json"
    out_receipt.write_text(json.dumps(receipt, indent=2))
    print(json.dumps(receipt, indent=2))
    return 0 if receipt["passed"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
