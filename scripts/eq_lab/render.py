"""Local PCM rendering for the PodsPaw pilot. No capture, streaming or normalization service."""

from __future__ import annotations

import csv
import io
import json
import math
import subprocess
import wave
from dataclasses import dataclass
from pathlib import Path
from typing import Dict, List, Tuple

REPOSITORY = Path(__file__).resolve().parents[2]
REPORTS = REPOSITORY / "app/build/reports/eq-pilot"
RATES = (44100, 48000)
PCM_FORMATS = {2: "s16le", 3: "s24le", 4: "s32le"}
MAX_SPREAD_LU = 0.1
CEILING_DBTP = -1.0


@dataclass(frozen=True)
class Clip:
    rate: int
    channels: int
    width: int
    frames: int
    data: bytes

    @classmethod
    def read(cls, path: Path) -> Clip:
        with wave.open(str(path), "rb") as f:
            rate, channels, width = f.getframerate(), f.getnchannels(), f.getsampwidth()
            frames = f.getnframes()
            if rate not in RATES or channels not in (1, 2) or width not in PCM_FORMATS:
                raise ValueError("Supply mono or stereo PCM WAV at 44.1 or 48 kHz, 16/24/32 bit")
            if not 4 * rate <= frames <= 60 * rate:
                raise ValueError("Use an excerpt between 4 and 60 seconds")
            raw = f.readframes(frames)
        if len(raw) != frames * channels * width:
            raise ValueError("Truncated PCM clip")
        return cls(rate, channels, width, frames, raw)

    def wav(self, pcm16: bytes) -> bytes:
        if len(pcm16) != 2 * self.channels * self.frames:
            raise ValueError("Renderer changed the excerpt length")
        output = io.BytesIO()
        with wave.open(output, "wb") as wav:
            wav.setframerate(self.rate)
            wav.setnchannels(self.channels)
            wav.setsampwidth(2)
            wav.writeframes(pcm16)
        return output.getvalue()


@dataclass(frozen=True)
class Curve:
    points: List[Tuple[float, float]]
    preamp: float


@dataclass(frozen=True)
class Meter:
    lufs: float
    dbtp: float


@dataclass(frozen=True)
class Stimulus:
    wav: bytes
    original: Meter
    matched: Meter
    gain_db: float


def load_curves(model: str, rate: int, reports: Path = REPORTS) -> Dict[str, Curve]:
    if model not in ("pro3", "ap4anc") or rate not in RATES:
        raise ValueError("Unsupported pilot or sample rate")
    groups: Dict[str, Curve] = {}
    path = reports / model / "projections.tsv"
    if not path.is_file():
        raise ValueError("Generate the pilot inputs first with ./scripts/verify.sh --eq-lab")
    with path.open(encoding="utf-8") as stream:
        for row in csv.DictReader(stream, delimiter="\t"):
            if int(row["rate"]) != rate:
                continue
            identifier = row["candidate"]
            hz, gain, preamp = (float(row[key]) for key in ("hz", "gain_db", "strict_db"))
            curve = groups.setdefault(identifier, Curve([], preamp))
            if not (20 <= hz <= 20000 and -18 <= gain <= 18 and -24 <= preamp <= 0 and preamp == curve.preamp):
                raise ValueError("Invalid projection value")
            if curve.points and hz <= curve.points[-1][0]:
                raise ValueError("Unordered band frequencies")
            curve.points.append((hz, gain))
    for curve in groups.values():
        if len(curve.points) != 127 or curve.points[0][0] != 20 or curve.points[-1][0] != 20000:
            raise ValueError("Incomplete 127-band projection")
        peak = max(g for _, g in curve.points)
        expected = 0 if peak <= 1e-6 else -peak - 0.5
        if abs(expected - curve.preamp) > 1e-5:
            raise ValueError("Expected strict preamp")
    if "A" not in groups or any(g != 0.0 for _, g in groups["A"].points):
        raise ValueError("Missing flat control")
    return groups


def ffmpeg(clip: Clip, data: bytes, source: str, filters: str, output: str) -> bytes:
    measuring = output == "null"
    args = [
        "ffmpeg", "-hide_banner", "-nostdin", "-nostats", "-loglevel", "info" if measuring else "error",
        "-filter_threads", "1", "-f", source, "-ar", str(clip.rate), "-ac", str(clip.channels),
        "-i", "pipe:0", "-af", filters, "-f", output, "pipe:1",
    ]
    result = subprocess.run(args, input=data, capture_output=True, timeout=180)
    if result.returncode:
        raise ValueError(result.stderr.decode(errors="replace")[-600:])
    return result.stderr if measuring else result.stdout


def measure(clip: Clip, data: bytes, source: str) -> Meter:
    # Only the input measurements from FFmpeg's loudness meter are consumed.
    # Meter output is discarded, so its automatic gain cannot reach a stimulus.
    report = ffmpeg(clip, data, source, "loudnorm=print_format=json", "null").decode(errors="replace")
    if "{" not in report:
        raise ValueError("Missing integrated loudness measurement")
    stats = json.JSONDecoder().raw_decode(report[report.rfind("{"):])[0]
    measured = Meter(float(stats["input_i"]), float(stats["input_tp"]))
    if not all(math.isfinite(v) for v in (measured.lufs, measured.dbtp)) or measured.lufs <= -70:
        raise ValueError("Silent or ungated excerpt. Choose a different local recording")
    return measured


def filter_curve(clip: Clip, curve: Curve) -> bytes:
    # A shared linear-phase FIR models the nominal control points. Dense interpolation
    # avoids a dependence on FFmpeg's interpretation of log-axis control coordinates.
    points = curve.points
    knots = [(0.0, points[0][1])]
    for (f0, g0), (f1, g1) in zip(points, points[1:]):
        for k in range(4):
            t = k / 4
            knots.append((f0 * (f1 / f0) ** t, g0 + (g1 - g0) * t))
    knots.extend([points[-1], (clip.rate / 2, points[-1][1])])
    # Group the ordered entry calls to stay within libavutil's expression depth.
    calls = [f"entry({f:.6f},{g + curve.preamp:.8f})" for f, g in knots]
    entries = ";".join("(" + ";".join(calls[i:i + 24]) + ")" for i in range(0, len(calls), 24))
    delay = clip.rate // 5  # 200 ms at both supported rates
    pad = bytes(delay * clip.width * clip.channels)
    graph = (
        f"firequalizer=gain_entry='{entries}':scale=linlog:delay=0.2:accuracy=1:wfunc=hann,"
        f"atrim=start_sample={2 * delay}:end_sample={2 * delay + clip.frames},asetpts=PTS-STARTPTS"
    )
    pcm = ffmpeg(clip, pad + clip.data + pad, PCM_FORMATS[clip.width], graph, "f32le")
    if len(pcm) != 4 * clip.channels * clip.frames:
        raise ValueError("FIR alignment failed")
    return pcm


def render(clip: Clip, curves: Dict[str, Curve]) -> Dict[str, Stimulus]:
    if len(curves) < 2:
        raise ValueError("Select at least two candidates")
    signals = {name: filter_curve(clip, curve) for name, curve in curves.items()}
    before = {name: measure(clip, data, "f32le") for name, data in signals.items()}
    # Never increase any signal. Reserve 0.2 dB for measurement rounding and requantization.
    target = min(m.lufs + min(0.0, CEILING_DBTP - 0.2 - m.dbtp) for m in before.values())
    for _ in range(3):
        matched = {}
        for name, signal in signals.items():
            gain = min(0.0, target - before[name].lufs)
            data = ffmpeg(clip, signal, "f32le", f"volume={gain:.8f}dB:precision=double", "s16le")
            meter = measure(clip, data, "s16le")
            matched[name] = Stimulus(clip.wav(data), before[name], meter, gain)
        levels = [item.matched.lufs for item in matched.values()]
        peak = max(item.matched.dbtp for item in matched.values())
        if max(levels) - min(levels) <= MAX_SPREAD_LU + 1e-7 and peak <= CEILING_DBTP:
            return matched
        target -= max(0.5, peak - CEILING_DBTP + 0.2)
    raise ValueError("Level or true-peak gate failed after constant attenuation. Choose another clip")
