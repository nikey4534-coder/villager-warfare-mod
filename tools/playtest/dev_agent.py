#!/usr/bin/env python3
"""
Dev-only client playtest controller CLI for Villager Warfare (Scheme A).
Communicates with com.villagerwarfare.client.devtest.DevTestAgentController
over atomic JSON IPC under <repo>/run/dev_agent/.
Uses Python standard library only.
"""

from __future__ import annotations

import argparse
import json
import os
import sys
import time
import uuid
from pathlib import Path
from typing import Any


def default_agent_dir() -> Path:
    return Path(__file__).resolve().parents[2] / "run" / "dev_agent"


def read_state(agent_dir: Path) -> dict[str, Any] | None:
    state_file = agent_dir / "state.json"
    if not state_file.is_file():
        return None
    try:
        return json.loads(state_file.read_text(encoding="utf-8"))
    except Exception:
        return None


def send_command(
    agent_dir: Path,
    payload: dict[str, Any],
    timeout: float = 20.0,
    check_alive: bool = True,
    clean_response: bool = True,
) -> dict[str, Any]:
    inbox = agent_dir / "inbox"
    outbox = agent_dir / "outbox"
    inbox.mkdir(parents=True, exist_ok=True)
    outbox.mkdir(parents=True, exist_ok=True)

    if check_alive:
        state = read_state(agent_dir)
        if state is None:
            raise RuntimeError(
                f"Client heartbeat not found at {agent_dir / 'state.json'}. "
                "Start the dev client first (e.g., Start-VillagerWarfare.bat)."
            )
        age_sec = max(0.0, (time.time() * 1000.0 - float(state.get("timestampMs", 0))) / 1000.0)
        if age_sec > 8.0:
            raise RuntimeError(
                f"Client heartbeat is stale ({age_sec:.1f}s old). Is the dev client still running?"
            )

    req_id = f"{int(time.time() * 1000)}_{uuid.uuid4().hex[:6]}"
    cmd = dict(payload)
    cmd["id"] = req_id

    tmp_file = inbox / f"cmd_{req_id}.json.tmp"
    cmd_file = inbox / f"cmd_{req_id}.json"
    resp_file = outbox / f"resp_{req_id}.json"

    tmp_file.write_text(json.dumps(cmd, ensure_ascii=False, indent=2), encoding="utf-8")
    os.replace(tmp_file, cmd_file)

    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        if resp_file.is_file():
            try:
                raw = resp_file.read_text(encoding="utf-8")
                data = json.loads(raw)
            except Exception:
                time.sleep(0.03)
                continue
            if clean_response:
                try:
                    resp_file.unlink(missing_ok=True)
                except OSError:
                    pass
            return data
        time.sleep(0.05)

    raise TimeoutError(
        f"Timed out after {timeout:.1f}s waiting for response to action={payload.get('action')} (id={req_id})"
    )


def print_status(state: dict[str, Any] | None) -> None:
    if state is None:
        print(json.dumps({"online": False, "error": "state.json not found"}, ensure_ascii=False, indent=2))
        return
    age_sec = max(0.0, (time.time() * 1000.0 - float(state.get("timestampMs", 0))) / 1000.0)
    out = dict(state)
    out["online"] = age_sec <= 8.0
    out["heartbeatAgeSec"] = round(age_sec, 2)
    print(json.dumps(out, ensure_ascii=False, indent=2))


def parse_csv(value: str | None) -> list[str]:
    if not value:
        return []
    return [part.strip() for part in value.split(",") if part.strip()]


def parse_int_csv(value: str | None) -> list[int]:
    return [int(x) for x in parse_csv(value)]


def build_parser() -> argparse.ArgumentParser:
    p = argparse.ArgumentParser(description="Villager Warfare dev-only client playtest CLI")
    p.add_argument("--dir", type=Path, default=default_agent_dir(), help="Path to run/dev_agent directory")
    p.add_argument("--no-check", action="store_true", help="Skip state.json freshness pre-check")
    p.add_argument("--timeout", type=float, default=20.0, help="Command response timeout in seconds")
    p.add_argument("--shot", type=str, default=None, help="Capture post-action screenshot into run/dev_agent/shots/<name>.png")
    p.add_argument("--compact", action="store_true", help="Omit full state telemetry from CLI JSON output")

    sub = p.add_subparsers(dest="subcommand", required=True)

    sub.add_parser("status", help="Read live state.json heartbeat without queueing a command")
    sub.add_parser("ping", help="Ping the live client and fetch fresh state telemetry")

    sess = sub.add_parser("session", help="Begin or end an interactive playtest session")
    sess.add_argument("mode", choices=["start", "end"])

    lw = sub.add_parser("load-world", help="Open a singleplayer save from TitleScreen")
    lw.add_argument("world", nargs="?", default=None, help="Save folder name (default: most recently played)")
    lw.add_argument("--timeout-ticks", type=int, default=600)

    cmd = sub.add_parser("cmd", help="Execute a server slash command as the player")
    cmd.add_argument("command", nargs="+", help="Command text (with or without leading /)")
    cmd.add_argument("--wait-ticks", type=int, default=2)

    look = sub.add_parser("look", help="Set or aim camera orientation")
    look.add_argument("--yaw", type=float, default=None)
    look.add_argument("--pitch", type=float, default=None)
    look.add_argument("--dyaw", type=float, default=None)
    look.add_argument("--dpitch", type=float, default=None)
    look.add_argument("--pos", type=float, nargs=3, metavar=("X", "Y", "Z"), default=None)
    look.add_argument("--entity", type=str, default=None, help="Aim at nearest entity of type")
    look.add_argument("--entity-id", type=int, default=None)
    look.add_argument("--y-offset", type=float, default=None)
    look.add_argument("--smooth", type=int, default=1, help="Interpolation ticks")

    turn = sub.add_parser("turn", help="Simulate mouse turn deltas via player.turn")
    turn.add_argument("dx", type=float)
    turn.add_argument("dy", type=float)
    turn.add_argument("--ticks", type=int, default=1)

    mv = sub.add_parser("move", help="Hold movement keys for N ticks")
    mv.add_argument("--w", action="store_true")
    mv.add_argument("--s", action="store_true")
    mv.add_argument("--a", action="store_true")
    mv.add_argument("--d", action="store_true")
    mv.add_argument("--jump", action="store_true")
    mv.add_argument("--sneak", action="store_true")
    mv.add_argument("--sprint", action="store_true")
    mv.add_argument("--ticks", type=int, default=10)
    mv.add_argument("--capture-at", type=str, default=None, help="Comma-separated tick offsets for mid-move shots")
    mv.add_argument("--shot-prefix", type=str, default="move")

    keys = sub.add_parser("keys", help="Persistent or timed multi-key control")
    keys.add_argument("--down", type=str, default=None, help="Comma-separated keys to press and keep held")
    keys.add_argument("--up", type=str, default=None, help="Comma-separated persistent keys to release")
    keys.add_argument("--hold", type=str, default=None, help="Comma-separated keys to hold for --ticks")
    keys.add_argument("--tap-on-start", type=str, default=None)
    keys.add_argument("--ticks", type=int, default=10)
    keys.add_argument("--capture-at", type=str, default=None)
    keys.add_argument("--shot-prefix", type=str, default="hold")
    keys.add_argument("--release-all", action="store_true")

    hb = sub.add_parser("hotbar", help="Select hotbar slot 0..8")
    hb.add_argument("slot", type=int)

    atk = sub.add_parser("attack", help="Left-click attack tap or hold")
    atk.add_argument("--hold", type=int, default=0, help="Hold duration in ticks (0 = tap)")
    atk.add_argument("--wait-ticks", type=int, default=2)
    atk.add_argument("--capture-at", type=str, default=None)
    atk.add_argument("--shot-prefix", type=str, default="attack")

    use = sub.add_parser("use", help="Right-click use/ADS tap or hold")
    use.add_argument("--hold", type=int, default=0, help="Hold duration in ticks (0 = tap)")
    use.add_argument("--wait-ticks", type=int, default=2)
    use.add_argument("--hold-breath", action="store_true", help="Also hold Sneak while scoped")
    use.add_argument("--fire-ticks", type=str, default=None, help="START,END tick offsets to fire while scoped")
    use.add_argument("--capture-at", type=str, default=None)
    use.add_argument("--shot-prefix", type=str, default="use")

    rld = sub.add_parser("reload", help="Trigger manual reload (R)")
    rld.add_argument("--wait-complete", action="store_true")
    rld.add_argument("--wait-ticks", type=int, default=3)

    cam = sub.add_parser("camera", help="Switch camera perspective")
    cam.add_argument("mode", choices=["first", "third_back", "third_front"])

    wm = sub.add_parser("weapon-mod", help="Open WeaponModScreen and equip/remove attachments via real container clicks")
    wm.add_argument("--slot", type=int, default=None)
    wm.add_argument("--optic", type=str, default=None, help="1x|4x|8x|none|item_id")
    wm.add_argument("--muzzle", type=str, default=None, help="suppressor|none|item_id")
    wm.add_argument("--mag", type=str, default=None, help="extended|none|item_id")
    wm.add_argument("--keep-open", action="store_true")
    wm.add_argument("--shot-open", type=str, default=None, help="Screenshot name captured while workbench is open")

    cs = sub.add_parser("click-slot", help="Execute handleInventoryMouseClick on open container")
    cs.add_argument("menu_slot", type=int)
    cs.add_argument("--button", type=int, default=0)
    cs.add_argument("--type", dest="click_type", default="QUICK_MOVE", choices=["PICKUP", "QUICK_MOVE", "SWAP", "THROW", "CLONE"])

    sub.add_parser("open-inventory", help="Press inventory key (E)")
    owm = sub.add_parser("open-weapon-mod", help="Send C2SOpenWeaponModPayload for a weapon slot")
    owm.add_argument("--slot", type=int, default=None)
    sub.add_parser("close-screen", help="Close active screen/container")
    sub.add_parser("resume", help="Dismiss PauseScreen if paused")

    wt = sub.add_parser("wait", help="Wait N client ticks")
    wt.add_argument("ticks", type=int)

    sh = sub.add_parser("shot", help="Capture a client framebuffer PNG")
    sh.add_argument("name", nargs="?", default=None)

    bt = sub.add_parser("batch", help="Run a multi-step JSON scenario file")
    bt.add_argument("json_file", type=Path)

    return p


def build_payload(args: argparse.Namespace) -> dict[str, Any]:
    sc = args.subcommand
    if sc == "ping":
        payload: dict[str, Any] = {"action": "ping"}
    elif sc == "session":
        payload = {"action": "begin_session" if args.mode == "start" else "end_session"}
    elif sc == "load-world":
        payload = {"action": "load_world", "timeoutTicks": args.timeout_ticks}
        if args.world:
            payload["world"] = args.world
    elif sc == "cmd":
        payload = {"action": "run_command", "command": " ".join(args.command), "waitTicks": args.wait_ticks}
    elif sc == "look":
        payload = {"action": "look", "smoothTicks": args.smooth}
        if args.yaw is not None:
            payload["yaw"] = args.yaw
        if args.pitch is not None:
            payload["pitch"] = args.pitch
        if args.dyaw is not None:
            payload["deltaYaw"] = args.dyaw
        if args.dpitch is not None:
            payload["deltaPitch"] = args.dpitch
        if args.pos is not None:
            payload["targetPos"] = args.pos
        if args.entity is not None:
            payload["entityType"] = args.entity
        if args.entity_id is not None:
            payload["entityId"] = args.entity_id
        if args.y_offset is not None:
            payload["yOffset"] = args.y_offset
    elif sc == "turn":
        payload = {"action": "turn_mouse", "dx": args.dx, "dy": args.dy, "ticks": args.ticks}
    elif sc == "move":
        payload = {
            "action": "move",
            "w": args.w,
            "s": args.s,
            "a": args.a,
            "d": args.d,
            "jump": args.jump,
            "sneak": args.sneak,
            "sprint": args.sprint,
            "ticks": args.ticks,
            "shotPrefix": args.shot_prefix,
        }
        if args.capture_at:
            payload["captureAtTicks"] = parse_int_csv(args.capture_at)
    elif sc == "keys":
        if args.release_all:
            payload = {"action": "release_all"}
        elif args.down:
            payload = {"action": "key_down", "keys": parse_csv(args.down)}
        elif args.up:
            payload = {"action": "key_up", "keys": parse_csv(args.up)}
        elif args.hold:
            payload = {
                "action": "hold_keys",
                "keys": parse_csv(args.hold),
                "ticks": args.ticks,
                "shotPrefix": args.shot_prefix,
            }
            if args.tap_on_start:
                payload["tapOnStart"] = parse_csv(args.tap_on_start)
            if args.capture_at:
                payload["captureAtTicks"] = parse_int_csv(args.capture_at)
        else:
            raise ValueError("Specify --down, --up, --hold, or --release-all")
    elif sc == "hotbar":
        payload = {"action": "select_hotbar", "slot": args.slot}
    elif sc == "attack":
        if args.hold > 0:
            payload = {"action": "attack", "mode": "hold", "ticks": args.hold, "shotPrefix": args.shot_prefix}
            if args.capture_at:
                payload["captureAtTicks"] = parse_int_csv(args.capture_at)
        else:
            payload = {"action": "attack", "mode": "tap", "waitTicks": args.wait_ticks}
    elif sc == "use":
        if args.hold > 0:
            payload = {
                "action": "use",
                "mode": "hold",
                "ticks": args.hold,
                "holdBreath": args.hold_breath,
                "shotPrefix": args.shot_prefix,
            }
            if args.fire_ticks:
                payload["fireTicks"] = parse_int_csv(args.fire_ticks)
            if args.capture_at:
                payload["captureAtTicks"] = parse_int_csv(args.capture_at)
        else:
            payload = {"action": "use", "mode": "tap", "waitTicks": args.wait_ticks}
    elif sc == "reload":
        payload = {"action": "reload", "waitComplete": args.wait_complete, "waitTicks": args.wait_ticks}
    elif sc == "camera":
        payload = {"action": "set_camera", "mode": args.mode}
    elif sc == "weapon-mod":
        payload = {"action": "mod_weapon", "keepOpen": args.keep_open}
        if args.slot is not None:
            payload["slot"] = args.slot
        if args.optic is not None:
            payload["optic"] = args.optic
        if args.muzzle is not None:
            payload["muzzle"] = args.muzzle
        if args.mag is not None:
            payload["magazine"] = args.mag
        if args.shot_open:
            payload["screenshotWhileOpen"] = args.shot_open
    elif sc == "click-slot":
        payload = {
            "action": "click_slot",
            "menuSlot": args.menu_slot,
            "button": args.button,
            "clickType": args.click_type,
        }
    elif sc == "open-inventory":
        payload = {"action": "open_inventory"}
    elif sc == "open-weapon-mod":
        payload = {"action": "open_weapon_mod"}
        if args.slot is not None:
            payload["slot"] = args.slot
    elif sc == "close-screen":
        payload = {"action": "close_screen"}
    elif sc == "resume":
        payload = {"action": "resume_game"}
    elif sc == "wait":
        payload = {"action": "wait", "ticks": args.ticks}
    elif sc == "shot":
        payload = {"action": "screenshot"}
        if args.name:
            payload["name"] = args.name
    elif sc == "batch":
        raw = json.loads(args.json_file.read_text(encoding="utf-8"))
        if not isinstance(raw, dict):
            raise ValueError("Batch file root must be a JSON object")
        payload = raw
    else:
        raise ValueError(f"Unsupported subcommand: {sc}")

    if args.shot and sc != "shot":
        payload["screenshot"] = args.shot
    return payload


def main() -> int:
    parser = build_parser()
    args = parser.parse_args()

    if args.subcommand == "status":
        print_status(read_state(args.dir))
        return 0

    try:
        payload = build_payload(args)
        timeout = args.timeout
        if args.subcommand == "load-world" and timeout < 60.0:
            timeout = 60.0
        if args.subcommand == "batch" and timeout < 180.0:
            timeout = 180.0
        resp = send_command(args.dir, payload, timeout=timeout, check_alive=not args.no_check)
    except Exception as exc:
        print(json.dumps({"ok": False, "error": str(exc)}, ensure_ascii=False, indent=2), file=sys.stderr)
        return 1

    if args.compact and "state" in resp:
        state = resp.pop("state")
        resp["summary"] = {
            "inWorld": state.get("inWorld"),
            "screen": (state.get("screen") or {}).get("simpleName") if isinstance(state.get("screen"), dict) else None,
            "lastActionBar": (state.get("lastActionBar") or {}).get("text") if isinstance(state.get("lastActionBar"), dict) else None,
            "ads": state.get("ads"),
        }

    print(json.dumps(resp, ensure_ascii=False, indent=2))
    return 0 if resp.get("ok", False) else 2


if __name__ == "__main__":
    raise SystemExit(main())
