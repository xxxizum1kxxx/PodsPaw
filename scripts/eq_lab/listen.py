#!/usr/bin/env python3
"""Create an offline blind block, or score completed blocks alongside their local keys."""

from __future__ import annotations

import argparse
import base64
import collections
import hashlib
import json
import math
import random
import secrets
import subprocess
import sys
import wave
from dataclasses import asdict
from pathlib import Path

from render import Clip, REPORTS, REPOSITORY, load_curves, render

TEMPLATE = Path(__file__).with_name("player.html")
CONDITIONS = ("listener", "volume", "step", "mode", "fit", "firmware", "android", "route")
CHOICES = ("A", "B", "C", "D", "first", "latest", "main", "fit")


def assign(clip_ids, pair, trials, phase, rng):
    """Balance excerpts, shuffle locations independently, and hide one identical pair."""
    if trials < 1 or trials > 120 or not clip_ids or trials % len(clip_ids):
        raise ValueError("Choose 1–120 scored trials in complete rounds across all excerpts")
    if len(set(pair)) != 2 or not set(pair).issubset(CHOICES):
        raise ValueError("Choose two distinct candidates")
    if phase not in ("abx", "preference"):
        raise ValueError("Choose an ABX or preference block")
    order = list(range(len(clip_ids))) * (trials // len(clip_ids))
    schedule = [(index, False) for index in order] + [(rng.randrange(len(clip_ids)), True)]
    rng.shuffle(schedule)
    public, private = [], []
    for index, identical in schedule:
        clip = clip_ids[index]
        labels = list(pair)
        rng.shuffle(labels)
        if identical:
            labels[1] = labels[0]
        ids = [clip[name] for name in labels]
        x = rng.randrange(2) if phase == "abx" else None
        public.append(ids + ([ids[x]] if x is not None else []))
        private.append(dict(clip=index, labels=labels, x=x, identical=identical))
    return public, private


def prepare(args):
    out = args.out.expanduser().resolve()
    if REPOSITORY == out or REPOSITORY in out.parents:
        raise ValueError("Choose a new output directory outside the repository for private audio")
    if out.exists():
        raise ValueError("Choose a new output directory to avoid overwriting an earlier block")
    rng = random.SystemRandom()
    session = secrets.token_hex(8)
    sounds, clips, audit = {}, [], []
    rate = None
    fingerprints = set()
    if len(args.clips) > 12:
        raise ValueError("Use at most 12 excerpts per offline block")
    if args.trials % len(args.clips) or not 1 <= args.trials <= 120 or len(set(args.pair)) != 2:
        raise ValueError("Choose two distinct candidates and 1–120 trials in complete rounds across all excerpts")
    for path in args.clips:
        clip = Clip.read(path)
        if rate is not None and rate != clip.rate:
            raise ValueError("Use the same sample rate throughout a block")
        rate = clip.rate
        fingerprint = hashlib.sha256(clip.data).hexdigest()
        if fingerprint in fingerprints:
            raise ValueError("Repeated excerpt. Set the number of trials to repeat it")
        fingerprints.add(fingerprint)
        curves = load_curves(args.model, clip.rate)
        stimuli = render(clip, {name: curves[name] for name in args.pair})
        token_map, levels = {}, {}
        for name, stimulus in stimuli.items():
            token = secrets.token_hex(8)
            token_map[name] = token
            sounds[token] = base64.b64encode(stimulus.wav).decode("ascii")
            levels[name] = dict(original=asdict(stimulus.original), matched=asdict(stimulus.matched),
                                attenuation_db=stimulus.gain_db)
        clips.append(token_map)
        audit.append(dict(pcm_sha256=fingerprint, channels=clip.channels, frames=clip.frames, levels=levels))
    trials, answers = assign(clips, args.pair, args.trials, args.phase, rng)
    # The listening page contains no key, file names, candidate labels or level readouts.
    shuffled = list(sounds.items())
    rng.shuffle(shuffled)
    packet = dict(session=session, rate=rate, phase=args.phase, trials=trials, sounds=dict(shuffled))
    projections = (REPORTS / args.model / "projections.tsv").read_bytes()
    key = dict(session=session, model=args.model, phase=args.phase, pair=args.pair, rate=rate,
               material=args.material, trials=answers, audit=audit,
               projections_sha256=hashlib.sha256(projections).hexdigest())
    page = TEMPLATE.read_text(encoding="utf-8").replace("__PACKET__", json.dumps(packet, separators=(",", ":")))
    out.mkdir(mode=0o700, parents=True)
    (out / "key.json").write_text(json.dumps(key, indent=2) + "\n", encoding="utf-8")
    (out / "listen.html").write_text(page, encoding="utf-8")
    return out / "listen.html"


def score(key, result):
    if result["session"] != key["session"] or len(result["answers"]) != len(key["trials"]):
        raise ValueError("Mismatched key or incomplete response")
    conditions = {k: result["conditions"][k].strip() for k in CONDITIONS}
    if not all(conditions.values()):
        raise ValueError("Missing listening conditions")
    abx = key["phase"] == "abx"
    counts = collections.Counter()
    by_clip = collections.defaultdict(list)
    catch = []
    notes = []
    for trial, answer in zip(key["trials"], result["answers"]):
        choice = answer["choice"]
        if type(choice) is not int or choice not in ((0, 1) if abx else (0, 1, 2)):
            raise ValueError("Invalid response")
        if trial["identical"]:
            catch.append("unscored" if abx else "tie" if choice == 2 else "side selected")
            continue
        if abx:
            selected = "correct" if choice == trial["x"] else "incorrect"
        else:
            selected = "tie" if choice == 2 else trial["labels"][choice]
        counts[selected] += 1
        by_clip[trial["clip"]].append(selected)
        if answer.get("notes"):
            notes.append(dict(clip=trial["clip"], choice=selected, text=answer["notes"]))
    n = sum(counts.values())
    if n == 0 or len(catch) != 1:
        raise ValueError("Incomplete block")
    summary = dict(phase=key["phase"], pair=key["pair"], material=key["material"],
                   model=key["model"], session=key["session"], conditions=conditions,
                   projections_sha256=key["projections_sha256"], scored=n, catch=catch[0],
                   pcm_sha256=[item["pcm_sha256"] for item in key["audit"]],
                   counts=dict(counts), by_clip=dict(by_clip), notes=notes)
    if abx:
        k = counts["correct"]
        summary["one_sided_binomial_if_independent"] = sum(math.comb(n, i) for i in range(k, n + 1)) / 2**n
    else:
        for option in list(key["pair"]) + ["tie"]:
            summary["counts"].setdefault(option, 0)
        summary["clips_with_reversals"] = [
            clip for clip, choices in by_clip.items() if len(set(choices) - {"tie"}) > 1
        ]
    return summary


def aggregate(blocks):
    groups = {}
    seen = set()
    material_by_clip = {}
    for block in blocks:
        for fingerprint in block["pcm_sha256"]:
            previous = material_by_clip.setdefault(fingerprint, block["material"])
            if previous != block["material"]:
                raise ValueError("An exploratory clip is also marked as held out")
        conditions = block["conditions"]
        marker = (block["session"], conditions["listener"])
        if marker in seen:
            raise ValueError("Duplicate response from one listener in the same randomized block")
        seen.add(marker)
        group = (block["model"], conditions["volume"], conditions["mode"], block["phase"],
                 block["material"], tuple(block["pair"]), block["projections_sha256"])
        bucket = groups.setdefault(group, dict(listeners=set(), counts=collections.Counter(), trials=0,
                                               reversals=0, catch_choices=0))
        bucket["listeners"].add(conditions["listener"])
        bucket["counts"].update(block["counts"])
        bucket["trials"] += block["scored"]
        bucket["reversals"] += len(block.get("clips_with_reversals", []))
        bucket["catch_choices"] += int(block["catch"] == "side selected")
    return [dict(model=m, volume=v, mode=mode, phase=p, material=material, pair=pair, projections_sha256=version,
                 distinct_listener_ids=len(bucket["listeners"]), trials=bucket["trials"],
                 counts=dict(bucket["counts"]), clips_with_reversals=bucket["reversals"],
                 identical_pair_side_choices=bucket["catch_choices"])
            for (m, v, mode, p, material, pair, version), bucket in groups.items()]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    make = commands.add_parser("prepare", help="Create a private self-contained listen.html")
    make.add_argument("--model", required=True, choices=("pro3", "ap4anc"))
    make.add_argument("--phase", required=True, choices=("abx", "preference"))
    make.add_argument("--material", choices=("exploratory", "held-out"), default="exploratory")
    make.add_argument("--pair", nargs=2, choices=CHOICES, default=("A", "B"))
    make.add_argument("--trials", type=int, default=12, help="Scored trials, plus one hidden identical control")
    make.add_argument("--out", type=Path, required=True)
    make.add_argument("clips", nargs="+", type=Path, help="Local PCM WAV excerpts you own")
    summarize = commands.add_parser("score", help="Score one or more key and response pairs")
    summarize.add_argument("--block", action="append", type=Path, nargs=2, required=True, metavar=("KEY", "RESPONSE"))
    args = parser.parse_args()
    try:
        if args.command == "prepare":
            page = prepare(args)
            print(f"Open only {page} on the listening device. Keep key.json separate.")
        else:
            def read(path):
                return json.loads(path.read_text(encoding="utf-8"))

            blocks = [score(read(key), read(result)) for key, result in args.block]
            print(json.dumps(dict(groups=aggregate(blocks), blocks=blocks), indent=2, ensure_ascii=False))
    except (KeyError, ValueError, TypeError, OSError, EOFError, wave.Error, subprocess.SubprocessError) as exc:
        sys.exit(f"Cannot complete this block ({exc})")


if __name__ == "__main__":
    main()
