import base64
import json
import os
import signal
import subprocess

signal.alarm(20)
with subprocess.Popen(["perl", "guest/uml/supervisor.pl"], stdin=subprocess.PIPE, stdout=subprocess.PIPE) as proc:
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
