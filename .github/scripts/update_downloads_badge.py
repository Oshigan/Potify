#!/usr/bin/env python3
"""Maintains cumulative GitHub release download stats on the badges branch."""
import argparse
import json
import os
import subprocess
import sys
from pathlib import Path
from typing import Any

BASE_OFFSET = 378
RESTORED_V132_DELETED = 343
BADGE_FILES = ("downloads.json", "offset.txt", "state.json", ".restored_v132_343")


def read_int(path: Path, default: int) -> int:
    if not path.is_file():
        return default
    raw = path.read_text(encoding="utf-8").strip()
    return int(raw) if raw.isdigit() else default


def read_prev_total(path: Path) -> int:
    if not path.is_file():
        return 0
    try:
        msg = str(json.loads(path.read_text(encoding="utf-8")).get("message", "")).strip().rstrip("+")
        return int(msg) if msg.isdigit() else 0
    except Exception:
        return 0


def read_state(path: Path) -> tuple[dict[str, dict[str, Any]], dict[str, int]]:
    if not path.is_file():
        return {}, {}
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
        if not isinstance(data, dict):
            return {}, {}
        live = data.get("live", {})
        retired_raw = data.get("retired", {})
        retired = (
            {str(k): max(0, int(v)) for k, v in retired_raw.items()}
            if isinstance(retired_raw, dict)
            else {}
        )
        return live if isinstance(live, dict) else {}, retired
    except Exception:
        return {}, {}


def parse_deleted_assets(spec: str) -> dict[str, int]:
    deleted: dict[str, int] = {}
    for entry in spec.split(","):
        entry = entry.strip()
        if "=" not in entry:
            continue
        aid, raw_count = entry.split("=", 1)
        aid = aid.strip()
        raw_count = raw_count.strip()
        if aid and raw_count.isdigit():
            deleted[aid] = max(deleted.get(aid, 0), int(raw_count))
    return deleted


def update_badge_files(
    work_dir: Path,
    releases: list[dict[str, Any]],
    deleted_assets: dict[str, int],
) -> dict[str, int]:
    """Updates downloads.json, offset.txt, state.json, and marker monotonically."""
    offset_path = work_dir / "offset.txt"
    downloads_path = work_dir / "downloads.json"
    state_path = work_dir / "state.json"
    restored_marker = work_dir / ".restored_v132_343"

    offset = read_int(offset_path, BASE_OFFSET)
    prev_total = read_prev_total(downloads_path)
    prev_live, retired = read_state(state_path)

    # One-time backfill for the 343 v1.3.2 downloads lost before REST download_count tracking.
    if not restored_marker.exists():
        offset += RESTORED_V132_DELETED
        restored_marker.write_text(f"{RESTORED_V132_DELETED}\n", encoding="utf-8")

    current_live: dict[str, dict[str, Any]] = {}
    for rel in releases:
        tag = str(rel.get("tag", ""))
        for asset in rel.get("assets", []):
            aid = str(asset["id"])
            raw_count = max(0, int(asset.get("download_count", 0)))
            prev_info = prev_live.get(aid, {})
            prev_count = int(prev_info.get("count", 0)) if isinstance(prev_info, dict) else 0
            current_live[aid] = {
                "tag": tag,
                "name": str(asset.get("name", "")),
                "count": max(raw_count, prev_count),
            }

    # Fold explicitly replaced APKs once without double-counting across concurrent runs.
    for aid, del_count in deleted_assets.items():
        if aid in current_live:
            continue
        prev_info = prev_live.get(aid, {})
        prev_count = int(prev_info.get("count", 0)) if isinstance(prev_info, dict) else 0
        already_retired = retired.get(aid, 0)
        target = max(del_count, prev_count, already_retired)
        if target > already_retired:
            offset += target - already_retired
            retired[aid] = target

    # Auto-preserve counts for any other previously live asset that was deleted manually.
    for aid, prev_info in prev_live.items():
        if aid in current_live or aid in deleted_assets:
            continue
        prev_count = int(prev_info.get("count", 0)) if isinstance(prev_info, dict) else 0
        already_retired = retired.get(aid, 0)
        if prev_count > already_retired:
            offset += prev_count - already_retired
            retired[aid] = prev_count

    live_sum = sum(item["count"] for item in current_live.values())
    total = live_sum + offset

    if total < prev_total:
        offset += prev_total - total
        total = prev_total

    offset_path.write_text(f"{offset}\n", encoding="utf-8")
    state_payload = {"live": current_live, "retired": retired}
    state_path.write_text(json.dumps(state_payload, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    badge_payload = {
        "schemaVersion": 1,
        "label": "Downloads",
        "message": str(total),
        "color": "2ea44f",
        "cacheSeconds": 300,
    }
    downloads_path.write_text(json.dumps(badge_payload, indent=2) + "\n", encoding="utf-8")
    return {"live": live_sum, "offset": offset, "total": total}


def run_cmd(cmd: list[str], check: bool = True) -> subprocess.CompletedProcess[str]:
    proc = subprocess.run(cmd, text=True, capture_output=True)
    if check and proc.returncode != 0:
        raise RuntimeError(
            f"Command {cmd} failed with {proc.returncode}: {proc.stderr.strip() or proc.stdout.strip()}"
        )
    return proc


def fetch_releases(repo: str) -> list[dict[str, Any]]:
    proc = run_cmd([
        "gh", "api", "--paginate", f"/repos/{repo}/releases?per_page=100",
        "--jq", '.[] | {tag: .tag_name, assets: [.assets[] | {id: .id, name: .name, download_count: .download_count}]}',
    ])
    return [json.loads(line) for line in proc.stdout.splitlines() if line.strip()]


def publish(commit_message: str, deleted_assets: dict[str, int]) -> None:
    repo = os.environ["GITHUB_REPOSITORY"]
    releases = fetch_releases(repo)

    run_cmd(["git", "config", "user.name", "github-actions[bot]"])
    run_cmd(["git", "config", "user.email", "41898282+github-actions[bot]@users.noreply.github.com"])

    for attempt in range(1, 4):
        run_cmd(["git", "fetch", "origin", "badges"], check=False)
        has_remote = run_cmd(["git", "rev-parse", "--verify", "origin/badges"], check=False).returncode == 0
        if has_remote:
            run_cmd(["git", "checkout", "-f", "-B", "badges", "origin/badges"])
        else:
            run_cmd(["git", "checkout", "--orphan", "badges"])
            run_cmd(["git", "rm", "-rf", "--quiet", "."], check=False)

        stats = update_badge_files(Path("."), releases, deleted_assets)
        print(
            f"attempt={attempt} live={stats['live']} offset={stats['offset']} "
            f"deleted={sum(deleted_assets.values())} total={stats['total']}"
        )

        run_cmd(["git", "add", *BADGE_FILES])
        if not run_cmd(["git", "status", "--porcelain"]).stdout.strip():
            print("No changes to commit on badges branch.")
            return

        run_cmd(["git", "commit", "-m", commit_message])
        push = run_cmd(["git", "push", "origin", "badges"], check=False)
        if push.returncode == 0:
            print("Pushed updated downloads badge to origin/badges.")
            return
        print(f"Push attempt {attempt} failed: {push.stderr.strip()}", file=sys.stderr)

    sys.exit("Failed to push badges branch after 3 attempts.")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--deleted-assets", default="")
    parser.add_argument("--commit-message", default="Update downloads badge")
    parser.add_argument("--publish", action="store_true")
    parser.add_argument("--live-json", type=Path)
    args = parser.parse_args()

    deleted_assets = parse_deleted_assets(args.deleted_assets)
    if args.publish:
        publish(args.commit_message, deleted_assets)
        return

    if not args.live_json:
        sys.exit("--live-json is required unless --publish is set")
    releases = [json.loads(line) for line in args.live_json.read_text(encoding="utf-8").splitlines() if line.strip()]
    stats = update_badge_files(Path("."), releases, deleted_assets)
    print(f"live={stats['live']} offset={stats['offset']} total={stats['total']}")


if __name__ == "__main__":
    main()
