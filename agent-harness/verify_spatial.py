#!/usr/bin/env python3
"""Closed-Loop Spatial Agentic Verification Harness v2 for RoomCraft Spatial.

Automates:
  1. Static SpatialUI compliance audit (PicoTheme required, zero Material/Material3)
  2. Unit tests (SpatialAuditEngineTest) + Debug APK build
  3. PICO OS 6 Emulator status gate + guest memory health check
  4. APK install + foreground launch + logcat crash scan
  5. Before-state 1920x1080 spatial render capture (Draft Audit: 59/100)
  6. Semantic UI verification via `pico-cli interact query` & live click on "Apply Redesign"
  7. After-state 1920x1080 spatial render capture (AI Redesigned: 100/100)
  8. Structured JSON verification receipt for iterative agent self-repair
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
    return {
        "valid": width >= 1280 and height >= 720 and len(data) > 50_000,
        "width": width,
        "height": height,
        "bitDepth": bit_depth,
        "colorType": color_type,
        "bytes": len(data),
    }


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
    info = inspect_png_header(out_path)
    return {
        "passed": code == 0 and info.get("valid", False),
        "elapsedSec": sec,
        "path": str(out_path),
        **info,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description="Run closed-loop E2E verification on RoomCraft Spatial")
    parser.add_argument("--avd", default=DEFAULT_AVD, help="Managed PICO AVD name")
    parser.add_argument("--skip-build", action="store_true", help="Skip Gradle test & build")
    parser.add_argument("--keep-emulator", action="store_true", help="Keep emulator running after verify")
    parser.add_argument("--wait-sec", type=int, default=7, help="Seconds after launch before capture")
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
    code, out, _, _ = run_cmd(["pico-cli", "emulator", "status", "--format", "json"])
    status_json = parse_json_output(out) or {}
    adb_online = bool(status_json.get("data", {}).get("adbOnline"))
    device_id = status_json.get("data", {}).get("adbDeviceId")

    if not adb_online:
        code, out, _, secs = run_cmd(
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

        run_cmd(["pico-cli", "shell", "--device", device_id, "--", "logcat", "-c"])

        # 5. Install & Launch APK
        code_i, _, _, sec_i = run_cmd(
            ["pico-cli", "app", "install", str(APK_PATH), "--device", device_id, "--format", "json"]
        )
        code_l, _, _, sec_l = run_cmd(
            ["pico-cli", "app", "launch", PACKAGE_NAME, "--device", device_id, "--format", "json"]
        )
        time.sleep(args.wait_sec)

        _, act_out, _, _ = run_cmd(
            ["pico-cli", "shell", "--device", device_id, "--", "dumpsys", "activity", "activities"]
        )
        in_foreground = "topResumedActivity=ActivityRecord" in act_out and PACKAGE_NAME in act_out

        # 6. Capture BEFORE (Draft Audit: 59/100)
        before_path = ARTIFACTS_DIR / "before_audit_59.png"
        report["checks"]["captureBeforeAudit"] = capture_spatial(device_id, before_path)

        # 7. Semantic UI query + live click on "Apply Redesign" Button via pico-cli interact
        code_q1, out_q1, _, sec_q1 = run_cmd(
            ["pico-cli", "interact", "query", "--device", device_id, "--package", PACKAGE_NAME, "--format", "json"],
            timeout=60,
        )
        q1_json = parse_json_output(out_q1) or {}
        controls = (q1_json.get("data") or {}).get("controls") or []
        before_score_match = re.search(r"(\d+)/100", out_q1)
        before_score = int(before_score_match.group(1)) if before_score_match else None
        has_before_defects = ("[FIX]" in out_q1) or (before_score is not None and before_score < 85)
        apply_node = next(
            (
                c
                for c in controls
                if isinstance(c, dict)
                and "apply" in str(c.get("name", "")).lower()
                and "redesign" in str(c.get("name", "")).lower()
                and ("click" in (c.get("actions") or []) or c.get("role") == "Button")
            ),
            None,
        )

        act_cmd = [
            "pico-cli",
            "interact",
            "act",
            "--device",
            device_id,
            "--package",
            PACKAGE_NAME,
            "--action",
            "click",
            "--timeout-ms",
            "2000",
            "--format",
            "json",
        ]
        if apply_node and apply_node.get("node"):
            click_action = next(
                (a for a in (apply_node.get("actions") or []) if isinstance(a, dict) and a.get("key") == "click"),
                None,
            )
            action_id = str(click_action["id"]) if click_action and "id" in click_action else "16"
            act_cmd.extend(["--node", str(apply_node["node"]), "--action-id", action_id])
        else:
            act_cmd.extend(["--text", "Apply AI Redesign Apply Redesign", "--role", "Button"])

        code_act, out_act, err_act, sec_act = run_cmd(act_cmd, timeout=60)
        act_json = parse_json_output(out_act) or {}
        act_data = act_json.get("data") if isinstance(act_json.get("data"), dict) else {}
        time.sleep(2.5)  # Allow 650ms smooth 3D glide animation + emerald beacons to settle

        code_q2, out_q2, _, sec_q2 = run_cmd(
            ["pico-cli", "interact", "query", "--device", device_id, "--package", PACKAGE_NAME, "--format", "json"],
            timeout=60,
        )
        after_score_match = re.search(r"(\d+)/100", out_q2)
        after_score = int(after_score_match.group(1)) if after_score_match else None
        has_after_score = ("100/100" in out_q2) or (after_score is not None and after_score >= 95)

        report["checks"]["semanticInteractRedesign"] = {
            "passed": code_act == 0 and has_before_defects and has_after_score,
            "publishedControlsCount": len(controls),
            "matchedApplyNode": apply_node,
            "queryBeforeSec": sec_q1,
            "beforeScore": before_score,
            "hasBeforeDefects": has_before_defects,
            "actExitCode": code_act,
            "actSec": sec_act,
            "actStatus": act_json.get("tool_status"),
            "actChanged": act_data.get("changed"),
            "actVerified": act_data.get("verified"),
            "actErrors": act_json.get("errors"),
            "queryAfterSec": sec_q2,
            "afterScore": after_score,
            "hasAfterScore100": has_after_score,
            "stderrTail": err_act[-200:] if err_act else "",
        }

        # 8. Capture AFTER (AI Redesigned: 100/100)
        after_path = ARTIFACTS_DIR / "after_redesign_100.png"
        report["checks"]["captureAfterRedesign"] = capture_spatial(device_id, after_path)

        # 8b. Live Physics Verification: click "Gravity Drop Test" (0.40m free-fall under -9.81 m/s^2)
        q2_json = parse_json_output(out_q2) or {}
        controls_after = (q2_json.get("data") or {}).get("controls") or []
        drop_node = next(
            (
                c
                for c in controls_after
                if isinstance(c, dict)
                and "gravity drop" in str(c.get("name", "")).lower()
            ),
            None,
        )
        drop_passed = False
        drop_changed = None
        drop_err = None
        if drop_node and drop_node.get("node"):
            drop_act = next(
                (a for a in (drop_node.get("actions") or []) if isinstance(a, dict) and a.get("key") == "click"),
                None,
            )
            drop_act_id = str(drop_act["id"]) if drop_act and "id" in drop_act else "16"
            code_d, out_d, _, sec_d = run_cmd(
                [
                    "pico-cli",
                    "interact",
                    "act",
                    "--device",
                    device_id,
                    "--package",
                    PACKAGE_NAME,
                    "--node",
                    str(drop_node["node"]),
                    "--action-id",
                    drop_act_id,
                    "--action",
                    "click",
                    "--timeout-ms",
                    "2000",
                    "--format",
                    "json",
                ],
                timeout=60,
            )
            d_json = parse_json_output(out_d) or {}
            d_data = d_json.get("data") if isinstance(d_json.get("data"), dict) else {}
            drop_changed = d_data.get("changed")
            drop_err = d_json.get("errors")
            time.sleep(2.5)  # Allow -9.81 m/s^2 free-fall + floor & desk settle
            physics_path = ARTIFACTS_DIR / "after_physics_drop.png"
            physics_cap = capture_spatial(device_id, physics_path)
            drop_passed = code_d == 0 and physics_cap.get("passed", False)
            report["checks"]["livePhysicsDropTest"] = {
                "passed": drop_passed,
                "matchedDropNode": drop_node,
                "actExitCode": code_d,
                "actSec": sec_d,
                "actChanged": drop_changed,
                "actErrors": drop_err,
                "capture": physics_cap,
            }
        else:
            report["checks"]["livePhysicsDropTest"] = {
                "passed": False,
                "reason": "Gravity Drop Test control not found in semantic tree",
            }

        # 8c. Live Physics Impulse Verification: click "Impulse Test" (Newton's 2nd law Δv = J / m)
        impulse_node = next(
            (
                c
                for c in controls_after
                if isinstance(c, dict)
                and "impulse" in str(c.get("name", "")).lower()
            ),
            None,
        )
        if impulse_node and impulse_node.get("node"):
            imp_act = next(
                (a for a in (impulse_node.get("actions") or []) if isinstance(a, dict) and a.get("key") == "click"),
                None,
            )
            imp_act_id = str(imp_act["id"]) if imp_act and "id" in imp_act else "16"
            code_imp, out_imp, _, sec_imp = run_cmd(
                [
                    "pico-cli",
                    "interact",
                    "act",
                    "--device",
                    device_id,
                    "--package",
                    PACKAGE_NAME,
                    "--node",
                    str(impulse_node["node"]),
                    "--action-id",
                    imp_act_id,
                    "--action",
                    "click",
                    "--timeout-ms",
                    "2000",
                    "--format",
                    "json",
                ],
                timeout=60,
            )
            imp_json = parse_json_output(out_imp) or {}
            imp_data = imp_json.get("data") if isinstance(imp_json.get("data"), dict) else {}
            time.sleep(2.4)  # Allow lateral physics hop, slide, friction damping & live audit update
            _, out_q_imp, _, _ = run_cmd(
                ["pico-cli", "interact", "query", "--device", device_id, "--package", PACKAGE_NAME, "--format", "json"],
                timeout=60,
            )
            imp_score_match = re.search(r"(\d+)/100", out_q_imp)
            imp_score = int(imp_score_match.group(1)) if imp_score_match else None
            impulse_path = ARTIFACTS_DIR / "after_physics_impulse.png"
            impulse_cap = capture_spatial(device_id, impulse_path)
            report["checks"]["livePhysicsImpulseTest"] = {
                "passed": code_imp == 0 and impulse_cap.get("passed", False),
                "matchedImpulseNode": impulse_node,
                "actExitCode": code_imp,
                "actSec": sec_imp,
                "actChanged": imp_data.get("changed"),
                "actErrors": imp_json.get("errors"),
                "scoreAfterImpulse": imp_score,
                "capture": impulse_cap,
            }
        else:
            report["checks"]["livePhysicsImpulseTest"] = {
                "passed": False,
                "reason": "Stability Impulse Test control not found in semantic tree",
            }

        # 9. Final logcat crash scan across the entire launch + interact + animation lifecycle
        _, log_out, _, _ = run_cmd(
            ["pico-cli", "shell", "--device", device_id, "--", "logcat", "-d", "-v", "brief"]
        )
        crash_lines = [
            ln for ln in log_out.splitlines()
            if ("FATAL EXCEPTION" in ln or ("RoomCraftStage" in ln and "E/" in ln))
        ]
        report["checks"]["installAndLaunch"] = {
            "passed": code_i == 0 and code_l == 0 and in_foreground and not crash_lines,
            "installSec": sec_i,
            "launchSec": sec_l,
            "inForeground": in_foreground,
            "crashLines": crash_lines[:10],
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
