"""The answer key stays with the experimenter. No listener data is required for these tests."""

import argparse
import json
import random
import re
import tempfile
import unittest
from pathlib import Path

from listen import CONDITIONS, aggregate, assign, prepare, score
from test_render import noise


class BlindTest(unittest.TestCase):
    def block(self, phase, pair=("B", "latest")):
        ids = [{"B": "q", "latest": "r"}, {"B": "j", "latest": "k"}]
        public, trials = assign(ids, pair, 12, phase, random.Random(525))
        self.assertEqual(13, len(trials))
        self.assertEqual(1, sum(t["identical"] for t in trials))
        for clip in (0, 1):
            self.assertEqual(6, sum(t["clip"] == clip and not t["identical"] for t in trials))
        for t, tokens in zip(trials, public):
            self.assertEqual(tokens[0] == tokens[1], t["identical"])
            self.assertEqual(tokens[:2], [ids[t["clip"]][n] for n in t["labels"]])
            if phase == "abx":
                self.assertEqual(tokens[t["x"]], tokens[2])
        key = dict(session="test", phase=phase, pair=pair, model="pro3", trials=trials,
                   audit=[dict(pcm_sha256="example")], material="exploratory", projections_sha256="fixture")
        result = dict(session="test", conditions={k: "one" for k in CONDITIONS})
        return key, result

    def test_abx_excludes_identical_control_and_rejects_incomplete_answers(self):
        key, result = self.block("abx")
        result["answers"] = [dict(choice=t["x"]) for t in key["trials"]]
        report = score(key, result)
        self.assertEqual(12, report["counts"]["correct"])
        self.assertEqual(1 / 4096, report["one_sided_binomial_if_independent"])
        self.assertEqual("unscored", report["catch"])
        result["answers"][0]["choice"] = 2
        with self.assertRaises(ValueError):
            score(key, result)
        result["answers"].pop()
        with self.assertRaises(ValueError):
            score(key, result)

    def test_ties_reversals_and_listener_counts_are_kept_separate(self):
        key, result = self.block("preference")
        answers = []
        first = True
        for t in key["trials"]:
            if t["identical"] or t["clip"] == 0:
                answers.append(dict(choice=2))
            else:
                answers.append(dict(choice=t["labels"].index("B" if first else "latest"), notes="body"))
                first = False
        result["answers"] = answers
        report = score(key, result)
        self.assertEqual({"B": 1, "latest": 5, "tie": 6}, report["counts"])
        self.assertEqual("tie", report["catch"])
        self.assertEqual([1], report["clips_with_reversals"])
        self.assertEqual(6, len(report["notes"]))
        with self.assertRaises(ValueError):
            aggregate([report, report])
        repeat = dict(report, session="repeat")
        second = dict(report, conditions=dict(report["conditions"], listener="other"))
        quiet = dict(repeat, session="quiet", conditions=dict(report["conditions"], volume="quiet"))
        combined = aggregate([report, repeat, second, quiet])
        self.assertEqual(2, len(combined))
        self.assertEqual(2, combined[0]["distinct_listener_ids"])
        self.assertEqual(36, combined[0]["trials"])
        with self.assertRaises(ValueError):
            aggregate([report, dict(repeat, material="held-out")])

    def test_prepare_creates_a_local_page_without_condition_labels_or_file_names(self):
        with tempfile.TemporaryDirectory() as root:
            directory = Path(root)
            clip = noise(44100, 1)
            path = directory / "private_excerpt.wav"
            path.write_bytes(clip.wav(clip.data))
            args = argparse.Namespace(out=directory / "block", model="pro3", trials=2, phase="abx",
                                      pair=("first", "latest"), clips=[path], material="held-out")
            page = prepare(args).read_text()
            with self.assertRaises(ValueError):
                prepare(args)
            packet = json.loads(re.search(r'<script id="packet" type="application/json">(.*?)</script>', page)[1])
            key = json.loads((args.out / "key.json").read_text())
            self.assertEqual(packet["session"], key["session"])
            self.assertEqual({"sounds", "rate", "session", "trials", "phase"}, set(packet))
            self.assertEqual(2, len(packet["sounds"]))
            self.assertTrue(all(len(ids) == 3 for ids in packet["trials"]))
            for private in ["private_excerpt", '"latest"', '"first"', "key.json", "lufs", "gain_db"]:
                self.assertNotIn(private, page)
            self.assertIn("connect-src 'none'", page)
            self.assertNotIn("https://", page)

    def test_randomization_rejects_unbalanced_or_degenerate_plans(self):
        for n, pair in [(0, ("B", "C")), (3, ("B", "C")), (4, ("B", "B"))]:
            with self.assertRaises(ValueError):
                assign([{}, {}], pair, n, "preference", random.Random(734))


if __name__ == "__main__":
    unittest.main()
