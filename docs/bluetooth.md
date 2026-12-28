# AirPods Bluetooth behavior and verification

This audit covers the existing Bluetooth paths in PodsPaw, starting at [826e443](https://github.com/xxxizum1kxxx/PodsPaw/tree/826e443). Implementation and regression tests live on `fix/airpods-bluetooth-lifecycle`. The primary reference is a Pixel 10 Pro with AirPods Pro 3. Hardware observations below came from earlier builds. The new branch has been exercised on the host. The screen-off phone inspection used the previously installed app, with no AirPods available.

Start with the [event order](#common-event-order) or the [next device run](#verification-and-next-device-run). The [Pro 3 rules](#four-isolated-pro-3-rules), [battery policy](#case-battery-and-side-assignment), [command coverage](#existing-command-coverage), [Pixel limits](#pixel-and-android-boundaries) and [earlier observations](#evidence-from-earlier-builds) explain the decisions behind them.

## What the app can conclude

| Observation | What the app may do | What still needs evidence |
| --- | --- | --- |
| A paired device matches a nearby Bluetooth Low Energy (BLE) advertisement | Show recent measurements under the visibility rules below. Consider a bounded data read. | A usable two-way connection, wearing, or Android audio |
| The selected device sends a valid answer over Apple's accessory channel (AACP) | End the first-reply deadline. Publish data if eligible. | Permission to control audio or confirmation of a particular change |
| Android reports its music connection (A2DP) or calls connection (HFP) | Record each separately, including connections initiated by Android or the headset. | Which output will carry music. Calls alone cannot enable music actions. |
| Current data, music and usable position agree | Enable applicable controls for this device and session. A confirmed Max has no earbud removal requirement. | Each setting's own product, wear and reply conditions |
| A single selected output matches the device | Allow eligible media actions subject to playback, volume and call checks. | Audible sound, the active app's own routing decisions, or acoustic effect |

The dashboard can have data before the direct reader replies. The controls, automatic equalizer (EQ), notification actions, widgets and media keys each check the evidence they need. A presentation label, an old tap or a stored percentage cannot supply missing evidence.

### Common event order

1. **Select a target.** Resolve the paired product using the preferred address, an unambiguous candidate or a current music connection. Check pairing and identity again when opening a connection. A matching name alone cannot combine two devices' readings. A Bluetooth Low Energy link event cannot retire the classic data reader. An Android device-presence or service discovery event can trigger a check without granting audio intent.
2. **Open with both buds inside.** Observe the target, show eligible battery data and try the data channel. Accept Android connecting music early. Even an explicit button cannot override a confirmed in-case position. A silent reader can veto an audio request before the dashboard receives the position. Do not start playback, apply EQ or change volume on this evidence.
3. **Unknown lid.** Show useful current results in the foreground. In the background keep a silent answer private until there is a fresh reliable opening, a verified outside position or explicit use. Publish the existing result when eligible. Preserve original sample times. Missing advertisements make the lid unknown.
4. **Remove or wear.** A current direct report of at least one bud outside can qualify for automatic music. While position is unknown, accept only reliable recent wear or an explicit Connect button. Opening the app, returning from settings, completing onboarding, restoring permissions or tapping the tile alone grants no manual window. A button in the panel does. Scope it to the displayed target for less than 10 seconds from the tap.
5. **Change output.** Retain the system's connections. Revoke media actions when output is uncertain or changes. After Android releases a used music connection, repeated outside reports cannot take it back. A deliberate reconnect or a new use cycle can start another attempt.
6. **Return and close.** A reliable closed lid with both buds inside, or with unknown position and both charging, can dismiss the case unless wear contradicts it. One ear still in use takes priority. A fresh reopening can rearm reads even while the preceding reader remains active. A temporary visual standby has no such authority.
7. **Disconnect.** End the app's data work, invalidate queued actions and leave Android's audio alone. An explicit disconnect suppresses automatic work for this target during the service lifetime, including a radio restart. Observe a new close and open or a new button action before resuming. Disabling automatic connection stops observation. It cannot prevent Android from connecting on its own. A service restart loses in-memory suppression.

Implementation entry points include [PodsService](../app/src/main/java/com/podspaw/service/PodsService.kt), [BluetoothSession](../app/src/main/java/com/podspaw/protocol/BluetoothSession.kt), [the direct reader](../app/src/main/java/com/podspaw/protocol/BluetoothAacpClient.kt) and [the display and control state](../app/src/main/java/com/podspaw/data/PodsState.kt).

### Time and retry boundaries

These are local policies and measured examples. Neither Apple nor Android guarantees these latencies. Use elapsed time since boot, including sleep, for scan age, user intent and link deadlines. A delayed callback must still pass the current device, session and time checks.

| Event | Bound and action |
| --- | --- |
| Advertising record | Require a complete 25-byte payload following `07 19`. Ignore later records. Match the selected target before moving its time cursor. Drop duplicate, older, future or invalid timestamps. Sort batched results. |
| Scan freshness | Through 3.5 s, evaluate the live evidence. Beyond 3.5 s through 10 s, keep useful battery only. Drop older results. A fresh open used for background publication must still be younger than 3.5 s. |
| Late recovery | At most one silent foreground retry per eligible burst. A gap greater than 12 s can start another burst. Reject after closure, suppression, replacement or successful direct connection. A second check before dispatch protects the retry budget. |
| Wear from a scan | Require available, noncharging worn buds with nonzero charge and no contradictory flags. Both can corroborate each other. Initial single-side evidence needs two distinct samples on that side, 50–1,500 ms apart and fresh at delivery. A side swap needs new corroboration. This can request music only. |
| Direct attempt | One transport attempt per dispatch. The first valid answer must arrive before 8 s including connection setup. No tight reconnect loop. New supporting observations can release up to two retries after gaps of at least 750 ms and 2.5 s. A new opening or separate Android event is evaluated on its merits. |
| Idle work | Recheck at 15 s. Keep an active foreground data view, a pending read, fresh signals, confirmed use, manual intent and system audio in their applicable paths. Releasing a reader does not mean the lid closed. |
| App music request | At most two attempts in one budget. Recheck after 4 s, query around 6.5 s and indicate unavailable at about 8 s if necessary. A late direct removal can use a reserved retry. Recheck the same target, intent, current position and Android state before submission. A proxy callback has less than 1.5 s of authority. |
| Android already trying | If Android started first, passively observe the original window of up to 25 s. Recheck around 6.5 s and 23.5 s when still eligible. Sleep, duplicate notifications and a late timer cannot extend it or authorize an active request. A confirmed failed attempt and loss of an established route are separate events. |

See [proximity decisions](../app/src/main/java/com/podspaw/protocol/ProximityConnectionPolicy.kt), [scan timing](../app/src/main/java/com/podspaw/protocol/ProximityScanPolicy.kt), [read dispatch](../app/src/main/java/com/podspaw/service/BluetoothReadPolicy.kt), [profile lookups](../app/src/main/java/com/podspaw/service/ProfileQueries.kt) and [the passive wait](../app/src/main/java/com/podspaw/service/SystemMusicWait.kt).

## Product evidence and Pro 3 exceptions

The [model policy](../app/src/main/java/com/podspaw/protocol/ModelEvidence.kt) is independent of the address and connection checks. A weak hint can change the displayed product, available generic choices and EQ selection. It cannot prove a pairing. The [catalog](../app/src/main/java/com/podspaw/protocol/AirPodsModels.kt) contains 14 profiles. The regression matrix covers all of them. Physical compatibility remains dependent on firmware, phone and accessory.

| Source | Allowed use | Expiry or veto |
| --- | --- | --- |
| Nickname, display cache or fallback | Provisional presentation and generic capability filtering | Superseded by better information. A default Pro 2 label is possible. |
| Matched fresh advertisement | Family hint, battery and normal read policy | A delayed measurement cannot identify the model. No product timing or exclusive writes. |
| Direct model from this continuously monitored pairing | Product timing and form factor for the same address | Memory only. Lose this authority on unpair, monitoring teardown or conflicting evidence. |
| Recognized report on this reader | Current product, timing and eligible exclusive controls | Requires the active device, current control session, matching capabilities and a user action. |
| Unrecognized number or conflicting products | Preserve useful generic readings. Revoke exclusive writes and timing. | Different part numbers from one product agree. Two different recognized products on one reader remain a conflict even across an intervening unknown number. |

The per-address display caches for model, stereo mode and Allow Off each hold at most 16 pairs. Unpairing removes that device's observations and cached preferences. Ordinary disconnection does not erase the presentation history. The old global Allow Off choice migrates once to the last known valid address if available. This is a best effort association and never sends a setting. Re-pairing while the app is completely absent cannot be reconstructed from the same address alone.

[Apple's identification table](https://support.apple.com/en-us/109525) lists A3063, A3064 and A3065 for Pro 3. The historical device reported A3065. The local `0x2720` broadcast hint is absent from the pinned [LibrePods Android scanner](https://github.com/librepods-org/librepods/blob/89356c08cea3db0b6b54792d9329d09a87cc85fa/android/app/src/main/java/me/kavishdevar/librepods/bluetooth/BLEManager.kt#L88-L99). Treat it as a hint. Two further cases use published observations beyond that snapshot.

- The [AirPods 5 change](https://github.com/librepods-org/librepods/pull/788) maps `0x3020` and `0x3620` to the same family. Neither identifies the wireless charging case. A direct A3439, A3440 or A3441 report can select the corresponding existing profile. Independent case advertising described in [LibrePods #859](https://github.com/librepods-org/librepods/pull/859) remains outside this receiver.
- A3454 identifies Max 2. [LibrePods #894](https://github.com/librepods-org/librepods/pull/894) reports `0x2D20` on Linux. Keep the existing Max control set and family EQ mapping, with no claim of a separate acoustic calibration. The [Linux battery reader](https://github.com/librepods-org/librepods/blob/89356c08cea3db0b6b54792d9329d09a87cc85fa/linux/battery.hpp#L157-L190) uses one available level with its corresponding charging bit. A Max advertisement can narrow the display to a single live level and discard earbud and lid flags. A current device report is still required for crown writes.

### Four isolated Pro 3 rules

Only [Pro 3 timing](../app/src/main/java/com/podspaw/protocol/quirks/AirPodsPro3Quirks.kt) and [the standby hint](../app/src/main/java/com/podspaw/protocol/quirks/Pro3CaseStandby.kt) contain these recommendations. They own no Android API, socket, retry counter or command. Common policies perform and recheck all actions. The timings retain the previous working assumptions on the reference pair. Other products use the common paths.

| Trigger | Recommendation | Limit |
| --- | --- | --- |
| Return to the foreground | Prefer the registered scanner when it can recognize this target. | Keep the common fallback on first use or unavailable scanning. A failed registration can release one deferred foreground check. Existing Android audio is checked separately. |
| Lid unknown before the first read | Allow about 2 s for both charging or about 6 s for possible removal, measured from the initial relevant sample. | Repeated samples cannot postpone the original wait indefinitely. The latest supporting sample must still be fresh, so a lone 6-second-old sample cannot start a read. |
| Reliable wear before the first probe | Give music around 1.5 s to start. | A real link can bypass the wait. This is independent of the 1.5 s wear lifetime. It adds no extra music attempt. |
| Apparently quiet case | A pair of direct both-inside reports 50–600 ms apart, after at least 1 s of quiet and a shared charging report 1–30 s old, can suggest standby for up to 5 s. | Require one report with both available charging buds. Two separate messages in one millisecond do not count. New battery, use or an overlapping open hint invalidates the pair. Never synthesize a close, consume a retry, release audio or start playback on the hint or its expiry. |

A useful negative control is to play the same trace twice, changing just the temporary standby suggestion. After reader loss both runs must admit the same normal and delayed recovery reads. A confirmed close must block those reads until there is a new reason to resume. See [CaseReadIsolationTest](../app/src/test/java/com/podspaw/CaseReadIsolationTest.kt), [Pro3CaseStandbyTest](../app/src/test/java/com/podspaw/Pro3CaseStandbyTest.kt) and [ProximityConnectionPolicyTest](../app/src/test/java/com/podspaw/ProximityConnectionPolicyTest.kt).

## Case, battery and side assignment

[BatteryReadingMerger](../app/src/main/java/com/podspaw/data/BatteryReadingMerger.kt) maintains separate samples for each component and source. A genuine zero is valid. Missing components, a disconnected status carrying a number and an out-of-range reading are different inputs. A loss on one source need not hide another live source.

- Prefer a fresh direct reading unless precise BLE is more than 3 seconds newer. Prefer either over coarse BLE. Exact timestamps favor the more precise source for case history. A coarse value is approximate even at 100%.
- The case is current for less than 30 seconds from sampling when a live source is present. Loss of the source or case standby can fade it sooner. History cannot indicate active charging or cause a new low-battery alert. At 300 seconds from the original sample display a dash. Bud samples expire after 300 seconds unless lost sooner. Cached case data, delayed publication and refreshing a surface cannot restart that clock. Earlier dismissal, full teardown and process loss can remove history.
- A newer coarse observation can succeed an older high-resolution one in history. A newly transmitted identical number might be genuine or cached in the earbuds. A real change while the case charges separately would distinguish them. The [Linux implementation](https://github.com/librepods-org/librepods/blob/89356c08cea3db0b6b54792d9329d09a87cc85fa/linux/battery.hpp#L189-L216) restricts some case updates to an in-case transmitter. Retain the existing Android behavior pending that comparison.
- [LibrePods Android](https://github.com/librepods-org/librepods/blob/89356c08cea3db0b6b54792d9329d09a87cc85fa/android/app/src/main/java/me/kavishdevar/librepods/bluetooth/BLEManager.kt#L441-L480) and [Linux](https://github.com/librepods-org/librepods/blob/89356c08cea3db0b6b54792d9329d09a87cc85fa/linux/ble/blemanager.cpp#L166-L196) differ on the single-side wear flags. Keep the Android interpretation. Retain its coarse `0xA–0xE` range as approximate 100% with `0xF` unavailable. The meaning of `0xB–0xE` remains uncertain.
- Direct positions use 0 for worn, 1 for outside, 2 for in case and 3 for missing. An in-case side with the other missing can retain a previous outside display. This alone cannot authorize another music request. [EarSideResolver](../app/src/main/java/com/podspaw/protocol/EarSideResolver.kt) can correct the first position when the primary bud arrives late. A possible later swap has a 180 ms window. If unresolved, discard side certainty. A correction must preserve the wear count and avoid a second media action.

## Wire handling and controls

Use [LibrePods at 89356c0](https://github.com/librepods-org/librepods/tree/89356c08cea3db0b6b54792d9329d09a87cc85fa) as a reproducible implementation reference. Its [control notes](https://github.com/librepods-org/librepods/blob/89356c08cea3db0b6b54792d9329d09a87cc85fa/docs/control_commands.md) and [Android implementation](https://github.com/librepods-org/librepods/blob/89356c08cea3db0b6b54792d9329d09a87cc85fa/android/app/src/main/java/me/kavishdevar/librepods/bluetooth/AACPManager.kt) sometimes differ. An open upstream change is an observation to test. A byte match cannot establish firmware behavior.

1. Attach a writer to one reader and queue the handshake. Start reading immediately. [Subscribe](../app/src/main/java/com/podspaw/protocol/AacpInitialization.kt) to features, notifications, hardware EQ capability and proximity information at 200 ms intervals. After 2.5 s, repeat the feature and notification steps with 150 ms spacing and ask for any missing proximity information. No personal setting is replayed at startup.
2. [Frame incoming records](../app/src/main/java/com/podspaw/protocol/AacpStreamFramer.kt) using known lengths, counts and transport boundaries. Test combined and split reads, truncated fields, repeated headers, embedded header-like bytes and malformed counts. Control values must be recognized and in range. Variable-length metadata and unknown records still depend on transport boundaries. Arbitrary fragmentation of those messages and arbitrary unknown binary formats are unresolved.
3. Confirm a reader with at least one available battery, a known position on either side, an accepted control value or a valid model report. Handshake acknowledgments, an unknown command, sensor events and proximity setup cannot establish control readiness.
4. Device information can have a varying prefix. Preserve empty fields and require a unique five-character A-number next to the documented manufacturer field. See the [published sample](https://github.com/librepods-org/librepods/blob/89356c08cea3db0b6b54792d9329d09a87cc85fa/docs/AAP%20Definitions.md#L162-L186) and [Pixel framing report](https://github.com/librepods-org/librepods/pull/797). Unrecognized but well-formed product numbers reach the evidence policy. A different vendor string or a new number format will currently leave identity unresolved.

### What a write means

[The queue](../app/src/main/java/com/podspaw/protocol/AacpPacketWriter.kt) serializes 64 waiting packets and discards the oldest on overflow. Check the reader again after eligibility validation. Never hold a repository lock during socket I/O. Once a write begins, replacing a session cannot recall any bytes already sent.

| Result | Ordinary hardware setting |
| --- | --- |
| User edits a value | Show that selection. Validate the model, active controls and reader when submitting and again when writing. |
| Rejected or definitely unsent | Restore only the affected edit if it still owns the field. Retain newer edits and earlier viable selections. |
| Exception after writing starts | Delivery is uncertain. Avoid claiming success, rolling back as a known loss or resending. |
| Local write and flush complete | Keep the selection quietly. Do not show a pending message, revert on a timer or resend. |
| Valid device report | Reconcile against the same device and reader. An older reply cannot acknowledge a later edit still waiting in the queue. No per-click identifier exists to distinguish every late echo. |

See [HardwareWrites](../app/src/main/java/com/podspaw/data/HardwareWrites.kt) and [HardwareSettings](../app/src/main/java/com/podspaw/data/HardwareSettings.kt). A control-session change invalidates outstanding slider gestures, pending user interface actions and unstarted packets. Simulated devices cannot take over a real radio, call, playback session or alias.

### Existing command coverage

The outer control opcode is `09`. All numbers below are hexadecimal identifiers within that message. [ControlReport](../app/src/main/java/com/podspaw/protocol/ControlReport.kt) accepts 20 of the 33 named identifiers. Eighteen use the ordinary edit policy. Mode and one-bud permission use separate [listening rules](../app/src/main/java/com/podspaw/data/ListeningPolicy.kt).

| IDs | Meaning and restrictions |
| --- | --- |
| `0D 1B` | Listening mode and single-ear noise cancellation permission. Hold matching or unsolicited changes for a 150 ms settling window. Keep a conflicting report for the 2 s deadline. No reply cannot confirm permission. |
| `34 1A` | Allow Off and the stem cycle. Filter an edit to the product's allowed low four bits and require at least two modes. Off needs a locally completed Allow Off write before the mode packet. These remain two separate device operations. |
| `28 26 2E` | Conversation awareness, personalized volume and adaptive strength. Strength is encoded as 100 minus the displayed value. A conversation event and the setting are separate. |
| `17 18 23 25 1F` | Press speed, hold duration, swipe interval, volume swipe and chime volume. The interval uses 1–3. Chime includes a trailing `50`. Physical hold-time direction still needs measurement. |
| `01 24 1C` | Microphone, call actions and Max crown direction. Answer stays fixed and mute/end are complementary. The call combination uses two bytes. A crown write requires a current Max report. |
| `35 3B 0A 20` | Sleep detection, optimized charging, hardware ear detection and automatic device connection. Phone preferences remain independent. Changing one offline does not queue a device write for later. |
| `37` | Existing workplace protection setting. Require a current confirmed Pro 3. A report cannot verify actual protective performance. |
| `05 12 14 15 16 1E 27 29 31 32 36 38 39` | No state handler. They cannot confirm a reader or update settings. |

With single-ear cancellation disabled, a single worn bud offers transparency only, including when the other bud is missing. While permission is unknown or changing, keep the restriction. Two worn buds restore supported choices. Both known outside with neither worn still blocks noise cancellation. Keep raw reports for reconciliation and avoid writing a forced transparency command. During initial synchronization the dashboard may use the same device's previous supported stereo mode or transparency. A displayed fallback cannot authorize a change.

Separate messages include stem events (`19`), rename (`1A`, up to 32 UTF-8 bytes), hardware EQ (`63`), conversation activity (`4B`) and head motion (`17`). The Android alias follows a completed local name write when still eligible. Apple storage, the Android alias and the app's current label can differ. The phone's EQ engine is independent of the three-band hardware command.

## Pixel and Android boundaries

Read-only ADB snapshots showed a Pixel 10 Pro on Android 17, API 37, powered with the display dozing. Neither light nor deep device idle was active at the snapshots. Bluetooth was on and the service reported zero Bluetooth crashes. The previously installed debug build targeted API 36. Connect, scan and notifications were granted. One companion association had presence observation enabled. Automatic connection and live status were on, persistent silent standby was off and no PodsPaw service was running at the sampled times.

The installed package's cumulative scan counters recorded seven scans, about 3 h 4 min 39 s of actual scan time, about 9 min 36 s in the background and 7,071 results including 171 in the background. This history spans earlier use and updates. The snapshots do not measure energy, current scanning duty or any improvement from this branch. No settings, association, permissions, standby exemptions or installed packages were changed on the phone.

| Path | Implementation and limits |
| --- | --- |
| Nearby discovery | Register a manufacturer-filtered scan only for an eligible target with observation enabled. One foreground visit can boost scanning for at most 60 s, with at least 35 s between starts. Return to balanced scanning in the background. On 36.1+ use the public [passive scan type](https://developer.android.com/reference/android/bluetooth/le/ScanSettings.Builder#setScanType(int)) when available to avoid waiting for a scan response. Fall back on unsupported registration. It cannot keep a killed process alive. |
| Platform scan timeout | The inspected phone reported 300,000 ms. [AOSP scan management](https://android.googlesource.com/platform/packages/modules/Bluetooth/+/refs/heads/main/android/app/src/com/android/bluetooth/le_scan/ScanManager.java#1555) can reduce filtered scan duty. Exact Pixel behavior depends on the module, screen and power state. Avoid repeatedly restarting scans to defeat the timeout. |
| Companion wake | Use the [association and presence APIs](https://developer.android.com/reference/android/companion/CompanionDeviceManager) and [typed event](https://developer.android.com/reference/android/companion/DevicePresenceEvent) on API 36+, with earlier callbacks on 31–35. Check pairing, address and association. Nearby presence alone allows observation and passive checks. A real Bluetooth connection can justify a silent read. Losing presence alone does not disconnect audio. |
| Service lifetime | Preserve background origin on fallback. Promote a required connected-device service before lengthy setup. Honor [background start limits](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start). Bound temporary status and avoid restart loops after denial. The phone can delay or decline wake-ups. |
| Music | Prefer [BluetoothDevice.connect()](https://developer.android.com/reference/android/bluetooth/BluetoothDevice#connect()) on API 37 with pairing, permission and companion association. The call can request all enabled and supported profiles, including calls. It is asynchronous. A successful return records a request. Verify the profile separately. No private fallback after rejection or an uncertain result. Earlier releases retain a limited compatibility path. |
| Media output | On API 33+ [query the expected media devices](https://developer.android.com/reference/android/media/AudioManager#getAudioDevicesForAttributes(android.media.AudioAttributes)). On 31–32 require a selected Bluetooth output and one matching music endpoint. Observe passive route changes even when both devices remain connected. Multiple, redacted or ambiguous outputs block automation. A route can still change immediately after the final check. |
| Accessory data | The public [socket settings](https://developer.android.com/reference/android/bluetooth/BluetoothSocketSettings.Builder#setL2capPsm(int)) cover a low-energy channel range of 128–255. Apple's classic data channel uses `0x1001`. Keep the existing [compatibility factory](../app/src/main/java/com/podspaw/protocol/ClassicL2capSocketFactory.kt). Firmware or Android changes can break it independently of audio. |

The app still compiles and targets API 36 with a minimum of 31. Newer public APIs unavailable at compile time use guarded lookups. This pass adds no Shizuku dependency, root path or Xposed integration. Granting more privileges cannot recover measurements the accessory never sent. Proximity identity preferences are excluded from Android backup and transfer. The observer does not require Bluetooth advertising permission. Diagnostics hide device addresses in the app log, limit the ring to 200 lines and gate protocol metadata. Android system logs may still contain private data. Keep raw captures local.

### Media, calls and system controls

- [Media ownership](../app/src/main/java/com/podspaw/service/MediaOutputMonitor.kt) is checked again before playback keys and volume steps. The first reliable wear count establishes a baseline. Removal and speech can share one pause. Resume only a pause requested by the app when the reasons have cleared. A manual playback change can supersede it. Avoid restoring an old volume over manual adjustment or onto another output. Calls and non-normal audio modes interrupt automation.
- Treat speech events 1 and 2 as start, and 3, 6, 8 and 9 as end under the existing local policy. Only 8 and 9 appeared in the reviewed speech-end records. The accessory, phone and media app can each change playback independently.
- The [gesture controller](../app/src/main/java/com/podspaw/service/HeadGestureCallController.kt) separates test and ringing windows. Recheck permission, device, wear, call profile and call state. Reject waiting or ambiguous cellular calls. An alternate tracking start can fall back after 1 s with no sensor sample. Stale movement cannot authorize a new call. Carrier behavior, multi-SIM changes, actual answering and gesture accuracy need physical testing.
- Notification and widget actions carry control-session identity. Recheck the same device, current mode and permission. Keep battery history, single-headset presentation and low-battery rearming consistent across eligible surfaces. A launcher may cache the last rendered widget while the app cannot run.

## Evidence from earlier builds

These observations summarize private logs without identifiers. [PixelTrace](../app/src/test/java/com/podspaw/PixelTrace.kt) records decoded relative inputs for [replay](../app/src/test/java/com/podspaw/PixelReplayTest.kt). Other timings below are log observations or user observations, not results of a live run on this branch.

| Earlier version or sample | Observation | Consequence for interpretation |
| --- | --- | --- |
| `0f8448f` | The first run included a failed manual tap before opening. Both audio profiles disconnected and the next base link appeared 15.416 s later. A later reconnection followed a 97.865 s gap and Android accepted peer-initiated audio. Seven of 31 direct battery reports had no usable case reading. | Continuous audio can be ruled out for that interval. Retained system intent or an indirect effect of reading data cannot be isolated. Ignore the number in an unavailable case entry. |
| `a609f80` | Direct battery 100/100/83. Dashboard state followed 129 ms later and the first removal report arrived 4.366 s after the battery report. The app requested music 98 ms after removal. Android reported music another 249 ms later and selected output 328 ms after that. | Track data, removal, request, profile and output independently. |
| `adbf67b`, `c628764` | Delayed scans arrived 5.490 s and 5.016 s late. A released target prevented recovery in the latter. One 83% case sample disappeared 300.008 s after observation. | Keep one late battery opportunity and the original case clock. |
| `872b356` | Direct data arrived 1.138 s after the base link, before a scan delayed by 5.100 s. The user saw a connected data state while both buds stayed inside. | This success cannot prove recovery using only a late advertisement. |
| `f1b0c3f` | Intervals from observed system connection to dashboard state were 842, 976 and 766 ms. | No physical lid timestamp or first displayed frame was measured. |
| `0349a77` | BLE reported 81% case charge 4.567 s before direct data. The product label preceded the A3065 report by about 20 s. System disconnection followed the last close display by 4.152 s. | Avoid inferring product authority or a dead radio from a label. |
| `73e0c53`, `f52f1f4` | An adaptive reply took 1.724 s and was later corrected. In the later build, one-sided use preceded two transparency reports by 2.260 and 2.151 s. The user confirmed single-ear blocking and stereo adaptive operation. In one opening, dashboard data preceded direct confirmation by 5.449 s. | Keep the single-ear policy separate from the raw report. No acoustic transition time can be inferred. |
| Side and standby replays | Across ten reviewed starts, battery preceded position by 14–128 ms. A later primary change took 93 ms. Six of nine selected clips matched the standby pattern, with three gaps of 476, 158 and 117 ms. | Initial position before battery is a synthetic counterexample. The clips lack independently timed physical closures, so the match count cannot estimate accuracy. |

The older cold-start fixture containing 15.097 s and about 20.24 s of system waiting has no independently located raw capture in this review. Treat it as a test scenario.

## Verification and next device run

Use `./scripts/verify.sh --fast` for unit tests and guardrails after each change, `./scripts/verify.sh` for Android Lint and `./scripts/verify.sh --full` for debug and R8 release builds. Run them serially. Inspect the affected Compose previews separately. These checks do not exercise Android Bluetooth firmware, a live accessory, system permission prompts, actual media playback or call handling.

| Priority | Exercise | Pass condition |
| --- | --- | --- |
| 1 | Leave both buds inside. Start with no previous tap, let the phone settle for at least 25 s on the home screen, open for 20 s, close and reopen within 5 s. Repeat once with the screen off. | Foreground shows available data. Separate fresh scan from direct reply. No app music submission while inside. A temporary standby cannot block the second read. A background unknown lid causes no unsolicited live card. |
| 1 | Repeat after one failed explicit connection. Wait beyond the manual window. Remove one bud, then the other. Return one at a time. | Identify who requested audio, for which device, and whether the app observed Android already trying. No repeated takeover or playback inside. |
| 1 | Capture a case opening with only a delayed scan and no earlier valid direct reply. Then repeat with verified closure, a different target or the app in the background. | One eligible silent recovery in the first run, none from delayed input in the controls. No synthetic lid, wearing or playback. |
| 1 | Use unequal left and right levels. Compare left alone and right alone, then switch sides. Leave one charging and take both out. Separately charge the case through a visible percentage change. | Compare each source with observed sides, charge flags and actual case change. Verify dimming and expiry on the dashboard, panel, notification and widget when present. No charging indicator or new low alert from history. |
| 1 | Turn off one-bud noise cancellation. Wear one, then two, then one. Use the home screen, panel, system controls and stem. | Single-ear display stays at transparency. Both ears can select supported modes. No forced write, pending label or blank stereo mode. Record firmware responses separately from perceived sound. |
| 2 | Change output to the speaker and a second paired device with the original connection still up. Overlap speech, removal and manual volume adjustment. | No foreign pause, resume, volume restoration, EQ or automatic route takeover. Manual changes win. |
| 2 | Change a normal setting twice, interrupt the connection, switch to a same-name pair, then reconnect. Exercise stale notification and widget actions. | No stale write or old failure affects the new reader. An unacknowledged completed write stays selected until corrected by a valid report. |
| 2 | Check background wake, permission restoration, radio restart, app restart and a real device-idle interval. Separately exercise gestures with a controlled test call. | Passive entry points cannot act like Connect. No repeated promotion after denial. No call action from a previous test or a different device. |

For each run, record the build, relative physical action time, foreground state, selected-device alias, reader generation, original scan age, accepted information source, position, app music submissions, Android profile and route, control write outcome and any device correction. Correlate the timestamps before drawing conclusions. Do not publish raw device identifiers, names, phone numbers or pairing material.
