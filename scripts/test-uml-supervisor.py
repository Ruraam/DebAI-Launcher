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
    send("req", "c", script=encoded("trap '' TERM; echo $$; exec sleep 60"))
    pid = int(base64.b64decode(read()["data"]))
    send("quit", "q")
    assert read()["t"] == "bye"
    assert proc.wait(timeout=4) == 0
    assert not os.path.exists(f"/proc/{pid}")
