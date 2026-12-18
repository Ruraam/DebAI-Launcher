import base64
import json
import os
import signal
import subprocess

signal.alarm(25)
previous = signal.signal(signal.SIGINT, signal.SIG_IGN)
with subprocess.Popen(["perl", "guest/uml/supervisor.pl"], stdin=subprocess.PIPE, stdout=subprocess.PIPE) as proc:
    signal.signal(signal.SIGINT, previous)

    def send(t, id, **fields):
        frame = json.dumps(dict(t=t, id=id, **fields)).encode()
        proc.stdin.write(b"@@" + base64.b64encode(frame) + b"\n")
        proc.stdin.flush()

    def read():
        line = proc.stdout.readline()
        assert line.startswith(b"@@"), line
        return json.loads(base64.b64decode(line[2:]))

    def encoded(text):
        return base64.b64encode(text.encode()).decode()

    assert read() == {"t": "hello", "v": 1}
    def serial(t, id, **fields):
        payload = base64.b64encode(json.dumps(dict(t=t, id=id, **fields)).encode())
        for start in range(0, len(payload), 1536):
            tag = b"@!" if start + 1536 >= len(payload) else b"@+"
            proc.stdin.write(tag + payload[start:start + 1536] + b"\n")
            proc.stdin.flush()
            assert proc.stdout.readline() == b"@OK\n"

    serial("req", "setup", script=encoded("#" + "x" * 12000 + "\necho configured"))
    assert read()["data"] == encoded("configured\n")
    assert read()["exit"] == 0
    serial("req", "pipe", script=encoded("read -r value; test \"$value\" = fixture"))
    serial("ptin", "pipe", data=encoded("fixture\n"))
    assert read() == {"t": "end", "id": "pipe", "exit": 0}
    serial("ping", "after")
    assert read()["t"] == "pong"
    serial("pty", "interactive", script=encoded("export PS1=B12prompt; exec /bin/bash --noprofile --norc -i"))
    def until(marker):
        data = b""
        while marker not in data:
            frame = read()
            assert frame["t"] == "out"
            data += base64.b64decode(frame["data"])
        return data

    until(b"B12prompt")
    serial("ptin", "interactive", data=encoded("printf 'B12_%s\\n' OK; exit\n"))
    until(b"B12_OK")
    while read()["t"] != "end":
        pass
    send("req", "e", script=encoded("echo out; echo err >&2; exit 7"))
    frames = [read() for _ in range(3)]
    assert frames[-1]["exit"] == 7
    assert {f["t"]: f["data"] for f in frames[:2]} == {"out": encoded("out\n"), "err": encoded("err\n")}
    for id in ("a", "b"):
        send("pty", id, script=encoded("stty size; exec cat"), rows="31", cols="91")
        f = read()
        assert f["id"] == id and b"31 91" in base64.b64decode(f["data"])
    send("ptclose", "a")
    assert read()["t"] == "end"
    send("pty", "raw", script=encoded("stty raw -echo; echo ready; head -c 131072; stty size"))
    ready = b""
    while not ready.endswith(b"\n"):
        ready += base64.b64decode(read()["data"])
    assert ready == b"ready\n"
    send("pwin", "raw", rows="24", cols="80")
    payload = "déjà vu! " * 12000
    data = payload.encode()[:131072]
    send("ptin", "raw", data=base64.b64encode(data).decode())
    received = bytearray()
    while True:
        f = read()
        assert f["id"] == "raw"
        if f["t"] == "end":
            assert f["exit"] == 0
            break
        received.extend(base64.b64decode(f["data"]))
    assert received == data + b"24 80\n", (len(received), received[-16:])
    send("pty", "interrupt", script=encoded("stty -echo; echo SIGNAL_READY; exec sleep 30"))
    until(b"SIGNAL_READY")
    send("ptin", "interrupt", data=encoded("\x03"))
    interrupted = read()
    assert interrupted["t"] == "end" and interrupted["exit"] == -signal.SIGINT, interrupted
    send("req", "c", script=encoded("trap '' TERM; echo $$; exec sleep 60"))
    pid = int(base64.b64decode(read()["data"]))
    send("req", "cancel", script=encoded("echo $$; exec sleep 60"))
    cancelled = int(base64.b64decode(read()["data"]))
    send("kill", "cancel")
    end = read()
    assert end["t"] == "end" and end["id"] == "cancel"
    assert not os.path.exists(f"/proc/{cancelled}")
    send("pty", "second", script=encoded("echo $$; exec cat"))
    terminal = int(base64.b64decode(read()["data"]))
    send("quit", "q")
    assert read()["t"] == "bye"
    assert proc.wait(timeout=4) == 0
    assert not os.path.exists(f"/proc/{pid}")
    assert not os.path.exists(f"/proc/{terminal}")
