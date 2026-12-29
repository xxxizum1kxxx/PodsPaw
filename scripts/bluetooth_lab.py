"""Local interactive accessory for Bluetooth smoke tests on a disposable AVD.

Use Python 3.12 and bumble==0.0.236. See docs/bluetooth.md for the lab procedure.
All addresses and payloads are synthetic. No Android device commands run here.
"""

import argparse
import asyncio
import http.client
import json
import sys
import time

from bumble import a2dp, avdtp, hci, l2cap
from bumble.device import AdvertisingType, Device, DeviceConfiguration
from bumble.transport import open_transport

START = time.monotonic()
HEADER = bytes.fromhex("04 00 04 00")
INFO = HEADER + bytes.fromhex("1d 00 00") + b"lab\0AirPods Lab\0A3065\0Apple Inc.\0"
NAME = "AirPods Pro 3 Lab"
HELP = """One command per line
  Broadcast         open  shut  quiet
  Next reader       inside  silent  wearfirst  noposition  protwo  max
  Current reader    inside  single  right  both  battery  split  disconnect
  Mode response     modequiet (default)  modeecho  modeconflict
  Android music     releaseaudio
  Stop              quit"""


def log(*args):
    print(f"{time.monotonic() - START:7.3f}", *args, flush=True)


def check_emulator(avd, port):
    # No system proxy, redirects, remote hosts or arbitrary Bluetooth transports.
    if not avd.startswith("pp_bt_") or not 1024 <= port <= 65535:
        raise SystemExit("Use a pp_bt_ test AVD and its netsimd HTTP port")
    client = http.client.HTTPConnection("127.0.0.1", port, timeout=4)
    try:
        client.request("GET", "/v1/devices")
        response = client.getresponse()
        if response.status != 200:
            raise SystemExit("Expected the emulator's netsimd HTTP endpoint")
        devices = json.loads(response.read(65536))["devices"]
        if len(devices) != 1 or devices[0]["name"] != avd:
            raise SystemExit("Expected the named disposable emulator alone")
    finally:
        client.close()


def battery(left=63, right=98, case=84):
    return HEADER + bytes([4, 0, 3, 2, 1, right, 1, 1, 4, 1, left, 1, 1, 8, 1, case, 2, 1])


def position(right, left):
    # The first battery entry identifies the right bud as primary.
    return HEADER + bytes([6, 0, right, left])


def setting(command, value):
    return HEADER + bytes([9, 0, command, value, 0, 0, 0])


POSITIONS = {
    "inside": position(2, 2),
    "single": position(2, 0),
    "right": position(0, 2),
    "both": position(0, 0),
}
MODE_RESPONSES = ("modequiet", "modeecho", "modeconflict")


def responses(mode):
    if mode == "silent":
        return []
    if mode == "max":
        return [
            INFO.replace(b"A3065", b"A3454"),
            HEADER + bytes([4, 0, 1, 1, 1, 76, 2, 1]),
            setting(0x0D, 3),
        ]
    reports = [battery()]
    if mode == "wearfirst":
        reports.insert(0, POSITIONS["single"])
    elif mode != "noposition":
        reports.append(POSITIONS["inside"])
    reports.append(INFO.replace(b"A3065", b"A3047") if mode == "protwo" else INFO)
    reports.extend([setting(0x1B, 2), setting(0x0D, 4 if mode == "wearfirst" else 3)])
    return reports


class Accessory:
    def __init__(self, device):
        self.device = device
        self.channel = None
        self.music = None
        self.sequence = 0
        self.mode = "inside"
        self.advertising = False

    def profile(self, server):
        log("music profile request")
        self.music = server
        sbc = a2dp.SbcMediaCodecInformation
        caps = sbc(
            sbc.SamplingFrequency(3),
            sbc.ChannelMode(15),
            sbc.BlockLength(15),
            sbc.Subbands(3),
            sbc.AllocationMethod(3),
            2,
            53,
        )
        sink = server.add_sink(
            avdtp.MediaCodecCapabilities(avdtp.MediaType.AUDIO, a2dp.CodecType.SBC, caps)
        )
        for event in ("configuration", "open", "close", "start", "suspend"):
            sink.on(event, lambda *_, name=event: log("audio", name))

        def closed(*_):
            if self.music is server:
                self.music = None
            log("profile disconnected")

        server.on(server.EVENT_CLOSE, closed)

    def on_channel(self, channel):
        self.sequence += 1
        sequence = self.sequence
        self.channel = channel
        self.mode_response = "modequiet"
        log("channel", sequence)
        reply_task = None

        def close(*_):
            log("closed", sequence)
            if reply_task is not None:
                reply_task.cancel()
            if self.channel is channel:
                self.channel = None

        def receive(data):
            nonlocal reply_task
            if data.startswith(HEADER) and len(data) >= 5:
                log("recv", sequence, f"{data[4]:02x}", "len", len(data))
                if data[4] == 9 and len(data) == 11:
                    log("control", data[6], data[7])
                    if (
                        self.channel is channel
                        and data[6] == 0x0D
                        and 1 <= data[7] <= 4
                        and self.mode_response != "modequiet"
                    ):
                        value = data[7]
                        if self.mode_response == "modeconflict":
                            value = 3 if value != 3 else 4
                        channel.write(setting(0x0D, value))
                        log("mode reply", value)
            if reply_task is None:
                reply_task = asyncio.create_task(self.reply(channel, self.mode))

        channel.on(channel.EVENT_CLOSE, close)
        channel.sink = receive

    async def reply(self, channel, mode):
        await asyncio.sleep(0.12)
        for message in responses(mode):
            if channel is not self.channel:
                return
            channel.write(message)
            log("sent", message[4])
            await asyncio.sleep(0.08)

    async def command(self, action):
        log("step", action)
        if action in ("open", "shut", "quiet"):
            if self.advertising:
                await self.device.stop_advertising()
                self.advertising = False
            if action != "quiet":
                prefix = bytes.fromhex("1e ff 4c 00 07 19 01 27 20 40 6a 38")
                await self.device.start_advertising(
                    advertising_type=AdvertisingType.UNDIRECTED,
                    advertising_data=prefix + bytes([8 if action == "shut" else 0]) + bytes(18),
                    advertising_interval_min=230,
                    advertising_interval_max=230,
                    own_address_type=hci.OwnAddressType.PUBLIC,
                    scan_response_data=b"",
                )
                self.advertising = True
        elif action == "releaseaudio":
            if self.music is not None:
                await self.music.l2cap_channel.disconnect()
            else:
                log("No music connection")
        elif action in ("silent", "wearfirst", "noposition", "protwo", "max"):
            self.mode = action
        elif action == "inside":
            self.mode = "inside"
            if self.channel is not None:
                self.channel.write(POSITIONS[action])
        elif action not in (*POSITIONS, *MODE_RESPONSES, "battery", "split", "disconnect"):
            log(HELP)
        elif (channel := self.channel) is None:
            log("No current data reader")
        elif action == "disconnect":
            await channel.disconnect()
        elif action in MODE_RESPONSES:
            self.mode_response = action
        elif action == "battery":
            channel.write(battery(66, 96, 85))
        elif action == "split":
            report = battery(61, 99, 87)
            channel.write(report[:10])
            await asyncio.sleep(0.1)
            if channel is self.channel:
                channel.write(report[10:] + POSITIONS["inside"])
        else:
            channel.write(POSITIONS[action])

    async def run(self, music):
        self.device.create_l2cap_server(
            l2cap.ClassicChannelSpec(
                psm=0x1001, mode=l2cap.TransmissionMode.ENHANCED_RETRANSMISSION, fcs_enabled=True
            ),
            self.on_channel,
        )
        if music:
            self.device.sdp_service_records = {
                0x10002: a2dp.make_audio_sink_service_sdp_records(0x10002)
            }
            listener = avdtp.Listener.for_device(self.device)
            listener.on(listener.EVENT_CONNECTION, self.profile)
        await self.device.power_on()
        await self.device.set_discoverable(True)
        await self.device.set_connectable(True)
        log("Virtual accessory ready", self.device.public_address)
        print(HELP, flush=True)
        reader = asyncio.StreamReader()
        transport, _ = await asyncio.get_running_loop().connect_read_pipe(
            lambda: asyncio.StreamReaderProtocol(reader), sys.stdin
        )
        try:
            while line := await reader.readline():
                action = line.decode().strip()
                if action == "quit":
                    break
                await self.command(action)
        finally:
            transport.close()
            if self.advertising:
                await self.device.stop_advertising()


async def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--avd", required=True)
    parser.add_argument("--http-port", required=True, type=int)
    parser.add_argument("--no-music", action="store_true")
    args = parser.parse_args()
    check_emulator(args.avd, args.http_port)
    async with await open_transport("tcp-client:127.0.0.1:6402") as connection:
        config = DeviceConfiguration(
            name=NAME,
            address=hci.Address("F2:00:00:00:00:24"),
            classic_enabled=True,
            le_enabled=True,
            class_of_device=0x240418,
        )
        device = Device.from_config_with_hci(config, connection.source, connection.sink)
        async with asyncio.timeout(1200):
            await Accessory(device).run(music=not args.no_music)


if __name__ == "__main__":
    try:
        asyncio.run(main())
    except (KeyboardInterrupt, TimeoutError):
        log("Lab stopped")
