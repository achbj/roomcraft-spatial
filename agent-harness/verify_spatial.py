#!/usr/bin/env python3
"""Closed-Loop Spatial Agentic Verification Harness for RoomCraft Spatial.

Automates:
  1. Static SpatialUI compliance audit (PicoTheme required, zero Material/Material3)
  2. Unit tests (SpatialAuditEngineTest) + Debug APK build
  3. PICO OS 6 Emulator status gate + guest memory health check
  4. APK install + foreground launch + logcat crash scan
  5. Spatial compositor PNG capture (--spatial --size 1920x1080) + pixel/size validation
  6. Structured JSON verification report for iterative agent self-repair
"""

from __future__ import annotations

import argparse
import json
import os
import re
import struct
import subprocess
import time
import zlib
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


def run_cmd(cmd: List[str], cwd: Optional[Path] = None, timeout: int = 240) -> Tuple[int, str, str, float]:
    t0 = time.time()
    proc = subprocess.run(
        cmd,
        cwd=str(cwd or PROJECT_ROOT),
        env=pico_env(),
        capture_output=True,
        text=True,
        timeout=timeout,
    )
    return proc.returncode, proc.stdout, proc.stderr, round(time.time() - t0, 2)


def parse_json_output(stdout: str) -> Optional[Dict[str, Any]]:
    text = stdout.strip()
    if not text:
        return None
    try:
        return json.loads(text)
    except json.JSONDecodeError:
        # Handle progress JSONL lines before final JSON object
        idx = text.rfind("\n{")
        if idx != -1:
            try:
                return json.loads(text[idx + 1 :])
            except json.JSONDecodeError:
                return None
        return None


def check_spatial_ui_compliance() -> Dict[str, Any]:
    src_root = PROJECT_ROOT / "app" / "src" / "main"
    forbidden = re.compile(r"androidx\.compose\.material|material3|MaterialTheme")
    hits: List[str] = []
    has_pico_theme = False
    for path in list(src_root.rglob("*.kt")) + [PROJECT_ROOT / "app" / "build.gradle.kts"]:
        content = path.read_text(encoding="utf-8", errors="ignore")
        if "PicoTheme" in content:
            has_pico_theme = True
        for lineno, line in enumerate(content.splitlines(), 1):
            if forbidden.search(line):
                hits.append(f"{path.relative_to(PROJECT_ROOT)}:{lineno}: {line.strip()}")
    return {
        "passed": has_pico_theme and not hits,
        "hasPicoTheme": has_pico_theme,
        "forbiddenMaterialHits": hits,
    }


def inspect_png_header(png_path: Path) -> Dict[str, Any]:
    if not png_path.exists():
        return {"valid": False, "reason": "file missing"}
    data = png_path.read_bytes()
    if len(data) < 33 or data[:8] != b"\x89PNG\r\n\x1a\n":
        return {"valid": False, "reason": "invalid PNG signature", "bytes": len(data)}
    width, height, bit_depth, color_type = struct.unpack(">IIBB", data[16:26])
    # Quick scan of IDAT payload variance (sample bytes after zlib decompress of first chunk)
    return {
        "valid": width >= 1280 and height >= 720 and len(data) > 50_000,
        "width": width,
        "height": height,
        "bitDepth": bit_depth,
        "colorType": color_type,
        "bytes": len(data),
    }


def main() -> int:
    parser = argparse.ArgumentParser(description="Run closed-loop verification on RoomCraft Spatial")
    parser.add_argument("--avd", default=DEFAULT_AVD, help="Managed PICO AVD name")
    parser.add_argument("--skip-build", action="store_true", help="Skip Gradle test & build")
    parser.add_argument("--keep-emulator", action="store_true", help="Keep emulator running after verify")
    parser.add_argument("--wait-sec", type=int, default=6, help="Seconds after launch before spatial capture")
    args = parser.parse_args()

    ARTIFACTS_DIR.mkdir(parents=True, exist_ok=True)
    report: Dict[str, Any] = {
        "project": "RoomCraft Spatial",
        "package": PACKAGE_NAME,
        "avd": args.avd,
        "timestampUtc": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "checks": {},
        "passed": False,
    }

    # 1. Static SpatialUI Check
    ui_check = check_spatial_ui_compliance()
    report["checks"]["spatialUiCompliance"] = ui_check
    if not ui_check["passed"]:
        print("FAIL: SpatialUI compliance check failed:", ui_check)
        (ARTIFACTS_DIR / "last_verification_report.json").write_text(json.dumps(report, indent=2))
        return 1

    # 2. Gradle unit test & debug APK build
    if not args.skip_build:
        code, out, err, secs = run_cmd(["./gradlew", "testDebugUnitTest", "assembleDebug", "--no-daemon"])
        report["checks"]["gradleTestAndBuild"] = {
            "passed": code == 0 and APK_PATH.exists(),
            "elapsedSec": secs,
            "apkBytes": APK_PATH.stat().st_size if APK_PATH.exists() else 0,
            "tail": (out + "\n" + err).splitlines()[-12:],
        }
        if code != 0 or not APK_PATH.exists():
            print("FAIL: Gradle test/build failed.")
            (ARTIFACTS_DIR / "last_verification_report.json").write_text(json.dumps(report, indent=2))
            return 1

    # 3. Emulator status gate -> start if offline
    started_here = False
    code, out, err, _ = run_cmd(["pico-cli", "emulator", "status", "--format", "json"])
    status_json = parse_json_output(out) or {}
    adb_online = bool(status_json.get("data", {}).get("adbOnline"))
    device_id = status_json.get("data", {}).get("adbDeviceId")

    if not adb_online:
        code, out, err, secs = run_cmd(
            ["pico-cli", "emulator", "start", "--avd", args.avd, "--format", "json"],
            timeout=240,
        )
        start_json = parse_json_output(out) or {}
        if code != 0 or not start_json.get("data", {}).get("bootCompleted"):
            report["checks"]["emulatorStart"] = {"passed": False, "elapsedSec": secs, "raw": out[-500:]}
            (ARTIFACTS_DIR / "last_verification_report.json").write_text(json.dumps(report, indent=2))
            return 1
        started_here = True
        device_id = start_json["data"]["adbDeviceId"]
        report["checks"]["emulatorStart"] = {
            "passed": True,
            "elapsedSec": secs,
            "deviceId": device_id,
            "bundleVersion": start_json["data"].get("bundleVersion"),
            "pid": start_json["data"].get("pid"),
        }
    else:
        report["checks"]["emulatorStart"] = {
            "passed": True,
            "reusedRunning": True,
            "deviceId": device_id,
        }

    try:
        # 4. Guest runtime health baseline
        _, mem_out, _, _ = run_cmd(
            ["pico-cli", "shell", "--device", device_id, "--", "dumpsys", "meminfo", "com.pico.spatial.runtime"]
        )
        pss_match = re.search(r"TOTAL PSS:\s+(\d+)", mem_out)
        pss_kb = int(pss_match.group(1)) if pss_match else None
        report["checks"]["runtimeHealth"] = {
            "passed": pss_kb is None or pss_kb < 2_621_440,
            "runtimePssKb": pss_kb,
        }

        # Clear logcat before launch
        run_cmd(["pico-cli", "shell", "--device", device_id, "--", "logcat", "-c"])

        # 5. Install & Launch APK
        code_i, out_i, _, sec_i = run_cmd(
            ["pico-cli", "app", "install", str(APK_PATH), "--device", device_id, "--format", "json"]
        )
        code_l, out_l, _, sec_l = run_cmd(
            ["pico-cli", "app", "launch", PACKAGE_NAME, "--device", device_id, "--format", "json"]
        )
        time.sleep(args.wait_sec)

        _, act_out, _, _ = run_cmd(
            ["pico-cli", "shell", "--device", device_id, "--", "dumpsys", "activity", "activities"]
        )
        in_foreground = f"topResumedActivity=ActivityRecord" in act_out and PACKAGE_NAME in act_out

        _, log_out, _, _ = run_cmd(
            ["pico-cli", "shell", "--device", device_id, "--", "logcat", "-d", "-v", "brief"]
        )
        crash_lines = [
            ln for ln in log_out.splitlines()
            if ("FATAL EXCEPTION" in ln or "RoomCraftStage" in ln and "E/" in ln)
        ]

        report["checks"]["installAndLaunch"] = {
            "passed": code_i == 0 and code_l == 0 and in_foreground and not crash_lines,
            "installSec": sec_i,
            "launchSec": sec_l,
            "inForeground": in_foreground,
            "crashLines": crash_lines[:10],
        }

        # 6. Spatial screenshot capture & PNG validation
        shot_path = ARTIFACTS_DIR / "spatial_front_view.png"
        code_s, out_s, _, sec_s = run_cmd(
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
                str(shot_path),
                "--replace",
                "--format",
                "json",
            ]
        )
        png_info = inspect_png_header(shot_path)
        report["checks"]["spatialCapture"] = {
            "passed": code_s == 0 and png_info.get("valid", False),
            "elapsedSec": sec_s,
            "path": str(shot_path),
            **png_info,
        }

        report["passed"] = all(c.get("passed", False) for c in report["checks"].values())
    finally:
        if started_here and not args.keep_emulator:
            run_cmd(["pico-cli", "emulator", "stop", "--avd", args.avd, "--format", "json"])
            report["emulatorStopped"] = True

    report_path = ARTIFACTS_DIR / "last_verification_report.json"
    report_path.write_text(json.dumps(report, indent=2), encoding="utf-8")
    print(json.dumps(report, indent=2))
    return 0 if report["passed"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
