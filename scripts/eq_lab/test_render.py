"""Non-musical controls for the offline listening renderer."""

import array
import cmath
import io
import math
import random
import tempfile
import unittest
import wave
from pathlib import Path

from render import Clip, RATES, filter_curve, load_curves, measure, render


def noise(rate, channels):
    generator = random.Random(734192)
    values = array.array("h", (generator.randrange(-21000, 21001) for _ in range(4 * channels * rate)))
    return Clip(rate, channels, 2, 4 * rate, values.tobytes())


class RendererTest(unittest.TestCase):
    def test_flat_is_aligned_sample_for_sample_at_both_rates(self):
        for rate in RATES:
            clip = noise(rate, 2)
            filtered = array.array("f", filter_curve(clip, load_curves("ap4anc", rate)["A"]))
            self.assertEqual(len(filtered), clip.frames * 2)
            original = array.array("h", clip.data)
            self.assertLess(max(abs(x / 32768 - y) for x, y in zip(original, filtered)), 1e-6)

    def test_impulse_has_one_common_delay_and_reproduces_the_requested_gains(self):
        for rate in RATES:
            impulse = array.array("h", [0]) * (2 * rate)
            impulse[rate] = impulse[rate + 1] = 16384
            clip = Clip(rate, 2, 2, rate, impulse.tobytes())
            for model, name in (("pro3", "C"), ("ap4anc", "B"), ("ap4anc", "latest")):
                curve = load_curves(model, rate)[name]
                filtered = array.array("f", filter_curve(clip, curve))
                self.assertEqual(filtered[::2], filtered[1::2])
                left = filtered[::2]
                self.assertEqual(rate // 2, left.index(max(left)))
                for freq, gain in curve.points[::14]:
                    omega = -2j * math.pi * freq / rate
                    value = sum(left[i] * cmath.exp(omega * i) for i in range(rate // 4, rate * 3 // 4))
                    self.assertAlmostEqual(20 * math.log10(2 * abs(value)), gain + curve.preamp, delta=0.04)

    def test_remeasured_levels_and_true_peaks_use_attenuation_only(self):
        for rate, channels in [(44100, 1), (48000, 2)]:
            clip = noise(rate, channels)
            curves = load_curves("pro3", rate)
            stimuli = render(clip, {k: curves[k] for k in ("A", "B", "C")})
            levels = [stimulus.matched.lufs for stimulus in stimuli.values()]
            self.assertLessEqual(max(levels) - min(levels), 0.1)
            for stimulus in stimuli.values():
                self.assertLessEqual(stimulus.gain_db, 0.0)
                self.assertLessEqual(stimulus.matched.dbtp, -1.0)
                with wave.open(io.BytesIO(stimulus.wav)) as wav:
                    self.assertEqual(rate, wav.getframerate())
                    self.assertEqual(channels, wav.getnchannels())
                    self.assertEqual(clip.frames, wav.getnframes())
                    data = wav.readframes(clip.frames)
                    self.assertEqual(stimulus.matched, measure(clip, data, "s16le"))

    def test_rejects_silence_short_clips_and_unsupported_rates(self):
        clip = Clip(48000, 1, 2, 192000, bytes(384000))
        with self.assertRaises(ValueError):
            measure(clip, clip.data, "s16le")
        with self.assertRaises(ValueError):
            load_curves("pro3", 22050)
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "local.wav"
            short = Clip(48000, 1, 2, 48000, bytes(96000))
            path.write_bytes(short.wav(short.data))
            with self.assertRaises(ValueError):
                Clip.read(path)


if __name__ == "__main__":
    unittest.main()
