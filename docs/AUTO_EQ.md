# Auto-EQ pilot and listening guide

## Current decision

The APK retains all 24 factory PEQs from `d3fdc85`, including their IDs and order. New installs use strict headroom. The experimental generator proposes a flat **new model correction** for both pilots. Neither proposal has replaced the factory catalog. Existing edits, personal tone and the selected style can still change the sound. Use ordinary EQ off to hear stock playback.

| Model | Evidence available to this revision | Disposition |
| --- | --- | --- |
| AirPods Pro 3 | The early estimate was reconstructed from a target and EQ. Neither that estimate nor the later approximation qualifies as a measurement. No eligible raw/reference pair. | Leave the automatic proposal flat. Test treble and lower mids separately. No inferred firmware or bass compensation. |
| AirPods 4 ANC | One RTINGS source family with ANC on, with unknown fit, volume and firmware. Holding it out leaves no training observations. | Leave the automatic proposal flat. Test lower mids first, then treble. Limit this trial and the measured display layers to confirmed ANC. |

The calculations below describe a digital filter or a published fixture response. They cannot reveal the pressure at a listener's eardrum, firmware changes, how Apple's adaptive processing responds, or perceived loudness at a given volume step. No hardware result or listening preference has been recorded for either pilot.

## Start with the Android product check

Build a Debug APK with `./scripts/verify.sh --full`. Its path is `app/build/outputs/apk/debug/app-debug.apk`. The release variant omits the trial controls and candidate definitions.

1. Connect and route media to the identified model. Use ordinary local material with player normalization and other EQ disabled. Set an intentional hardware tone baseline and keep it fixed. For AirPods 4 ANC, wait for the earbuds to report ANC on.
2. Turn on Auto-EQ and check for an active DynamicsProcessing path. In session mode start an eligible player first. Leave any comparison, then open **Auto-EQ → Pro → Try candidates from EQ off (Debug)**. The sheet starts at A. It uses 100% strength, neutral tone and strict headroom, independently of the saved preset.
3. At a fixed comfortable Bluetooth volume, compare A with B. For B, C or D, switch **Preamp only** on to hear flat bands with that candidate's attenuation. Switch it off to hear the filters at the same preamp. Compare B with C to isolate the second move. D tests the second move alone. At zero preamp the flat condition should add no attenuation.
4. Repeat in a separate quiet block. Record model, firmware if known, phone, Android version, player, route, band count, mode, fit, volume step, preamp, and any changes in bass, voice, glare or fatigue. Closing the sheet restores the saved settings. Keep this sighted check separate from the blind test.

The following are peaking filters. Values use 48 kHz, 127 centers and a K-weighted pink-spectrum estimate. The phone recomputes levels for its own layout.

| Model | Choice | Frequency, gain and Q | Strict preamp (dB) | Estimated shift (LU) |
| --- | --- | --- | ---: | ---: |
| Both | A | PodsPaw processing off | 0.00 | 0.00 |
| Pro 3 | B | 7,500 Hz, −2.0 dB, 1.0 | 0.00 | −0.46 |
| Pro 3 | C | Both B and D | −1.29 | −1.59 |
| Pro 3 | D | 650 Hz, +0.8 dB, 0.8 | −1.30 | −1.16 |
| 4 ANC | B | 600 Hz, +0.6 dB, 0.85 | −1.10 | −1.00 |
| 4 ANC | C | Both B and D | −1.09 | −1.23 |
| 4 ANC | D | 7,500 Hz, −1.0 dB, 1.0 | 0.00 | −0.24 |

## Reproduce the decision

Run these from the repository root, one at a time. Generation requires the normal Android build environment. The listening tools use Python 3 and an FFmpeg installation with `firequalizer` and `loudnorm`.

```sh
./scripts/verify.sh --eq-lab
python3 -B -m unittest discover -s scripts/eq_lab
```

Open `app/build/reports/eq-pilot/index.html` locally. The generator runs twice and compares bytes. All inputs are pinned in [the test resources](../app/src/test/resources/eq/) and covered by [the source manifest](../app/src/test/resources/eq/sources.json) and [NOTICE](../NOTICE). It needs no network measurements, live fitting, audio capture or microphone permission.

| Output under `eq-pilot/` | Question it answers |
| --- | --- |
| `parameters.txt`, `sources.json` | Which strategy, data hashes, source families, unknowns, rights, target, budgets and assumptions are in scope? |
| `{pro3,ap4anc}/catalog.json`, `decisions.tsv` | Which corrections were requested or withheld? How do the shared base and optional styles compose? |
| `metrics.tsv`, `folds.tsv` inside each model folder | How much support does each window have? What changes under alignment, seal, resonance and mode stress or a held-out family? |
| `digital.tsv`, `projections.tsv`, `presence.tsv` | What are the projected gains, peak margin, level estimate, local errors and nonzero presence behavior? |
| `apo/{B,C,D}.txt` | Which candidate can be imported for manual inspection? Use the projections as the blind renderer input. |

The historical controls are main `fb5b394`, first `d3aa6d2` and latest `d3fdc85`. The contrast revision `13e446c` matches latest at zero presence. [Snapshots](../app/src/test/resources/eq/catalog-snapshots.tsv) retain historical levels. Common strict headroom separates filter shape from the choice of preamp.

For AirPods 4 ANC, the primary centered RMS of the ERB-smoothed residual over 40–6,500 Hz is **0.895 dB** for A, **0.838** for B, **0.915** for C and **0.956** for D. Historical main, first and latest score 1.818, 0.882 and 1.130 dB on the same frozen open-fit design reference. B improves this one metric by 0.057 dB while the maximum absolute unsmoothed error stays near 4.06 dB. This tiny single-source improvement cannot establish preference. The Pro 3 metrics file has only a header because support is missing.

## Run the blind comparison

Choose 1–12 distinct, local PCM WAV excerpts you own. Each must be 4–60 seconds, mono or stereo, 16/24/32-bit integer at 44.1 or 48 kHz. Use one rate per block. A few short, clean excerpts with natural starts and ends keep the embedded HTML small. Include voices, bass, dense mixes and treble-rich passages. Save other recordings for confirmation.

Pick the primary comparison, listening conditions, trial count and treatment of ties in advance. Use a new output directory outside Git for each block. Replace the example input paths with your own files.

```sh
python3 -B scripts/eq_lab/listen.py prepare --model ap4anc --phase abx \
  --pair A B --trials 12 --out "$HOME/eq-tests/block-01" \
  "$HOME/eq-input/voice.wav" "$HOME/eq-input/bass.wav"

python3 -B scripts/eq_lab/listen.py prepare --model ap4anc --phase preference \
  --pair A B --trials 12 --out "$HOME/eq-tests/block-02" \
  "$HOME/eq-input/voice.wav" "$HOME/eq-input/bass.wav"
```

Supported models are `pro3` and `ap4anc`. Choose two of `A B C D first latest main fit`. The last option uses the exploratory optimizer, which can return flat. Use 1–120 scored trials divisible by the number of clips. An extra unscored identical pair is hidden in each block.

- Each side uses the same padded, delay-compensated linear-phase FIR renderer, including A. It interpolates the strict 127-band projection. This models magnitude only. OEM audio effects and Bluetooth playback can differ.
- FFmpeg measures integrated loudness and true peak. Only constant attenuation is applied. Both final PCM files must measure within 0.1 LU of each other and at or below −1 dBTP. Invalid excerpts fail the block. The private key records input and final levels.
- Open only `listen.html` in a Web Audio browser on the playback device. Keep `key.json` separate. The page embeds the audio. Keep page, key and responses private. Turn PodsPaw EQ fully off, disable other EQ and normalization, and leave ANC and volume fixed. After connection or reseating, play the same material for 15 seconds before answering.
- Use a stable anonymous listener code. Save the downloaded `response-<session>.json` after each block. ABX tests discrimination. Preference permits a tie. Use new randomized blocks for a second volume, B versus C, or a separate finalist comparison with stock and historical versions. Keep exploratory and `--material held-out` recordings disjoint. Score together to detect identical PCM reused across those sets.

```sh
python3 -B scripts/eq_lab/listen.py score \
  --block "$HOME/eq-tests/block-01/key.json" "$HOME/eq-tests/response-01.json" \
  --block "$HOME/eq-tests/block-02/key.json" "$HOME/eq-tests/response-02.json"
```

Here the two downloads were renamed for convenience. Review the per-block answers and listening conditions alongside counts, preference ties, reversals, identical-pair choices and distinct listener codes. The ABX binomial tail assumes independent guesses. Repeated clips and multiple exploratory comparisons limit interpretation. Keep individual preferences separate from evidence for a shared default.

## Implementation and release checks

- [EqResponse](../app/src/main/java/com/podspaw/audio/eq/EqResponse.kt) scales preset gains by 0–150%, then adds personal tone once, applies the treble guard to the sum and bounds the response. Zero strength keeps personal tone. Ordinary off clears processing after the transition. The optional original comparison can attenuate by the estimated pink level change, clamped to −12…0 dB. Preamp only isolates the selected preamp. Temporary comparisons are never saved.
- The engine probes 127, 32 or 16 bands and computes per-session levels. The strict preamp is zero for flat or cut-only shapes and otherwise subtracts the projected positive peak plus 0.5 dB. This bounds a steady sinusoid. Programme peaks need independent checks. Smart headroom requires stereo limiter readback and remains experimental. Legacy Equalizer uses its reported centers and gain range with strict quantized attenuation. If that cannot be represented the path must bypass.
- Equalizer APO export rechecks the serialized response, including gain rounding. Effective guard, clamping or spectral tilt may require sampled GraphicEQ. Reimporting a sampled curve fits a finite PEQ and can be lossy. The editor shows the intended digital shape separately from the preamp. Hardware EQ and adaptive processing are outside the estimate.
- Model matching requires supported identity evidence. An ambiguous or unsupported automatic match holds processing off. Manual selection remains available. A passive model can explicitly reuse a saved ANC edit. Schema 1 keeps complete edited bands, imported profiles and explicit settings including smart headroom and saved presence up to ±4.5 dB. Missing coupling is inferred from the model. Restoring a factory removes that override. Changing pairs ends temporary playback even within one model.
- [The offline generator](../app/src/test/java/com/podspaw/audio/eq/pilot/) aligns supported data at 500–1,000 Hz and checks a wider anchor. It keeps devices and fixtures separate, weights by source family and treats simulated perturbations as sensitivity checks. Regions without support or with conflicting signs request zero correction. Its provisional envelope and gain budgets are engineering choices. There is no required audible contrast.
- Check the composite against the coupling limits and projected error budgets at 44.1 and 48 kHz. Inspect other windows, overlap and worst local errors. Refit with each source family held out. Each complete fold needs at least two independent comparable training families. The median primary change against flat must be negative and the worst degradation at most 0.25 dB. A passing digital check alone cannot approve a preset.
- Before activation, record independent listening confirmation on unseen material, including disagreements. Exercise global and per-player attachment, player changes, exclusions, calls, rapid toggles, route loss, reconnect, restart, ANC transitions, hardware EQ stacking, reduced layouts and legacy fallback on real devices. Record untested paths. Keep the candidate out of the factory catalog until review.
- Publish approved factory data in its own commit with stable IDs, common model base and explicit style offsets. Verify restore, undo and migration and rerun `./scripts/verify.sh --full`. Roll back by reverting the affected factory data in a new commit while preserving saved edits. Hold automatic correction off for any unresolved identity issue.
