#!/usr/bin/env python3
"""Exercise the stock G90 Hamlib backend against a receive-only CI-V simulator.

Set HAMLIB_SOURCE and HAMLIB_BUILD to a configured, host-built Hamlib.
No physical radio, Android device, or network connection is used.
"""

import os
import pty
import select
import subprocess
import tempfile
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
SOURCE = Path(
    os.environ.get("HAMLIB_SOURCE", Path.home() / ".cache/ft8yl-hamlib/source")
)
BUILD = Path(os.environ.get("HAMLIB_BUILD", "/tmp/ft8yl-hamlib-host"))


def bcd(hz):
    out = []
    for _ in range(5):
        out.append(hz % 10 | (hz // 10 % 10 << 4))
        hz //= 100
    return bytes(out)


def unbcd(data):
    value = 0
    for digit in reversed(data):
        value = value * 100 + (digit >> 4) * 10 + (digit & 15)
    return value


def run(
    probe,
    *,
    wrong_readback=False,
    wrong_selector=False,
    wrong_mode_selector=False,
    single_vfo=False,
    combined=False,
    app_mode=False,
    physical_selector=False,
    initial_vfo_b=False,
    drop_split_on_vfo=True,
    split_read=None,
):
    master, slave = pty.openpty()
    process = subprocess.Popen(
        [
            str(probe),
            os.ttyname(slave),
            *(
                ["single-vfo"]
                if single_vfo
                else ["combined"]
                if combined
                else ["app-mode"]
                if app_mode
                else [f"split-read-{split_read}"]
                if split_read
                else []
            ),
        ],
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
    )
    current, split, freqs, commands = (
        int(initial_vfo_b),
        app_mode or split_read is not None,
        [7074000, 21074000],
        [],
    )
    data_modes = [False, False]
    pending = b""
    split_queries_after_selection = 0
    deadline = time.monotonic() + 20
    try:
        while process.poll() is None and time.monotonic() < deadline:
            if not select.select([master], [], [], 0.1)[0]:
                continue
            pending += os.read(master, 4096)
            while b"\xfd" in pending:
                frame, pending = pending.split(b"\xfd", 1)
                if len(frame) < 5 or frame[:2] != b"\xfe\xfe":
                    raise AssertionError(f"invalid CI-V frame: {frame.hex()}")
                body = frame[4:]
                commands.append(body)
                command = body[0]
                response = b"\xfb"
                if command == 0x03:
                    hz = freqs[current] + (1 if wrong_readback and current == 1 else 0)
                    response = b"\x03" + bcd(hz)
                elif command == 0x07 and len(body) == 2:
                    next_vfo = body[1] & 1
                    # Model a rig that leaves split when the active VFO changes.
                    if drop_split_on_vfo and next_vfo != current:
                        split = False
                    current = next_vfo
                elif command == 0x05:
                    freqs[current] = unbcd(body[1:])
                elif command == 0x25 and len(body) >= 2:
                    selected = current ^ (body[1] & 1)
                    if len(body) == 2:
                        hz = freqs[selected] + (
                            1 if wrong_readback and selected == 1 else 0
                        )
                        selector = (
                            current
                            if physical_selector
                            else 0
                            if wrong_selector and selected == 1
                            else body[1]
                        )
                        response = bytes((0x25, selector)) + bcd(hz)
                    elif len(body) == 7:
                        freqs[selected] = unbcd(body[2:])
                elif command == 0x26 and len(body) >= 2:
                    selected = current ^ (body[1] & 1)
                    if len(body) == 2:
                        selector = (
                            current
                            if physical_selector
                            else 0
                            if wrong_mode_selector and body[1] == 1
                            else body[1]
                        )
                        if physical_selector:
                            selected = current
                        response = bytes(
                            (0x26, selector, 0x01, int(data_modes[selected]), 0x01)
                        )
                    elif len(body) == 5:
                        data_modes[selected] = body[3] == 1
                elif command == 0x0F:
                    if len(body) == 2:
                        split = body[1] == 1
                    else:
                        response = bytes((0x0F, int(split)))
                        if split_read and b"\x07\x00" in commands:
                            split_queries_after_selection += 1
                            if split_queries_after_selection == 1:
                                response = b"\xfa"
                elif command == 0x1D:
                    response = b"\x1d\x19\x00\x90"
                elif command == 0x19:
                    response = b"\x19\x00\x00\x70"
                elif command == 0x1A and len(body) >= 2 and body[1] == 0x06:
                    if len(body) == 2:
                        response = bytes((0x1A, 0x06, int(data_modes[current]), 1))
                    else:
                        data_modes[current] = body[2] == 1
                elif command == 0x04:
                    response = b"\x04\x01\x01"
                elif command == 0x1C:
                    raise AssertionError("the receive-only test attempted PTT")
                os.write(
                    master,
                    b"\xfe\xfe" + bytes((frame[3], frame[2])) + response + b"\xfd",
                )
        if process.poll() is None:
            raise AssertionError("Hamlib probe timed out")
        out, err = process.communicate()
        if split_read:
            assert process.returncode == 0, (out, err, commands)
            assert split_queries_after_selection == (2 if split_read == "retry" else 1)
        elif app_mode and initial_vfo_b:
            assert (
                process.returncode != 0 and b"app mode initialize receive VFO" in err
            ), (out, err, commands)
            assert current == 1 and split, (current, split, commands)
        elif (
            app_mode
            and physical_selector
            and os.environ.get("HAMLIB_SIM_EXPECT_FALLBACK")
        ):
            assert (
                process.returncode == 0
                and current == 0
                and split
                and data_modes == [True, True]
                and freqs == [7074000, 7073000]
            ), (out, err, commands, freqs, data_modes, split)
        elif app_mode and physical_selector:
            assert process.returncode != 0 and b"app mode select transmit VFO" in err, (
                out,
                err,
                commands,
            )
            assert current == 0 and split, (current, split, commands)
        elif app_mode:
            assert (
                process.returncode == 0
                and current == 0
                and split
                and data_modes == [True, True]
                and freqs == [7074000, 7073000]
            ), (out, err, commands, freqs, data_modes, split)
        elif combined and wrong_mode_selector:
            assert process.returncode != 0 and b"rig_set_split_freq_mode" in err, (
                out,
                err,
                commands,
            )
            assert freqs == [7074000, 7073000] and not data_modes[1], (
                freqs,
                data_modes,
                commands,
            )
        elif combined:
            assert (
                process.returncode == 0
                and freqs == [7074000, 7073000]
                and split
                and data_modes[1]
            ), (out, err, commands, freqs, data_modes, split)
        elif wrong_mode_selector and single_vfo and drop_split_on_vfo:
            # The simulated radio drops split on VFO changes; stock Hamlib may
            # suppress the requested restore because its routing cache is stale.
            assert process.returncode != 0 and b"split was not enabled" in err, (
                out,
                err,
                commands,
            )
            assert b"\x07\x01" in commands and b"\x07\x00" in commands, commands
        elif wrong_mode_selector and not single_vfo:
            assert process.returncode != 0 and b"rig_get_split_mode" in err, (
                out,
                err,
                commands,
            )
            assert b"\x26\x01" in commands, commands
        elif wrong_selector:
            # Stock Hamlib may recover by selecting the other VFO, reading it,
            # restoring the original VFO and re-enabling split.
            assert process.returncode == 0 and freqs == [7074000, 7073000] and split, (
                out,
                err,
                commands,
            )
            assert b"\x07\x01" in commands and b"\x07\x00" in commands, commands
        elif wrong_readback:
            assert process.returncode != 0 and b"wrong TX" in err, (out, err, commands)
        else:
            assert process.returncode == 0, (out, err, commands)
            assert (
                current == 0 and freqs == [7074000, 7073000] and split and data_modes[0]
            ), (
                current,
                freqs,
                split,
                data_modes,
                commands,
            )
            assert commands.count(b"\x0f\x01") >= 1, commands
    finally:
        if process.poll() is None:
            process.kill()
            process.wait()
        os.close(master)
        os.close(slave)


def main():
    with tempfile.TemporaryDirectory(prefix="ft8yl-g90-sim-") as temp:
        probe = Path(temp) / "probe"
        library = BUILD / "src/.libs"
        subprocess.run(
            [
                "cc",
                "-Wall",
                "-Wextra",
                "-Werror",
                "-I",
                str(SOURCE / "include"),
                "-I",
                str(BUILD / "include"),
                str(HERE / "probe.c"),
                "-L",
                str(library),
                f"-Wl,-rpath,{library}",
                "-lhamlib",
                "-o",
                str(probe),
            ],
            check=True,
        )
        run(probe)
        run(probe, split_read="retry")
        run(probe, split_read="strict")
        run(probe, wrong_readback=True)
        run(probe, wrong_selector=True)
        run(probe, wrong_mode_selector=True)
        run(probe, wrong_mode_selector=True, single_vfo=True)
        run(probe, wrong_mode_selector=True, single_vfo=True, drop_split_on_vfo=False)
        run(probe, combined=True, drop_split_on_vfo=False)
        run(probe, wrong_mode_selector=True, combined=True, drop_split_on_vfo=False)
        run(probe, wrong_mode_selector=True, app_mode=True, drop_split_on_vfo=False)
        run(probe, wrong_mode_selector=True, app_mode=True, drop_split_on_vfo=True)
        run(
            probe,
            wrong_selector=True,
            wrong_mode_selector=True,
            app_mode=True,
            drop_split_on_vfo=True,
        )
        run(probe, physical_selector=True, app_mode=True, drop_split_on_vfo=False)
        run(probe, physical_selector=True, app_mode=True, drop_split_on_vfo=True)
        run(
            probe,
            physical_selector=True,
            app_mode=True,
            drop_split_on_vfo=False,
            initial_vfo_b=True,
        )
    print(
        "Patched Hamlib split simulator passed (including selector and split restoration failures)"
    )


if __name__ == "__main__":
    main()
