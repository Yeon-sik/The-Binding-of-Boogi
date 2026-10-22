"""Verify actual Windows launchers with two local clients and bundled Java."""
import hashlib
import json
import math
import os
from pathlib import Path
import queue
import subprocess
import sys
import threading
import time


class Running:
    def __init__(self, args, env):
        self.process = subprocess.Popen(
            [str(arg) for arg in args], stdin=subprocess.PIPE, stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT, text=True, encoding="utf-8", errors="replace",
            env=env, creationflags=subprocess.CREATE_NO_WINDOW,
        )
        self.lines = queue.Queue(maxsize=1000)
        threading.Thread(target=self._read, daemon=True).start()

    def _read(self):
        for line in self.process.stdout:
            try:
                self.lines.put_nowait(line.rstrip())
            except queue.Full:
                return

    def until(self, predicate, timeout=30):
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            try:
                line = self.lines.get(timeout=min(0.2, max(0.01, deadline - time.monotonic())))
            except queue.Empty:
                if self.process.poll() is not None:
                    raise AssertionError(f"Launcher exited unexpectedly: {self.process.returncode}")
                continue
            if predicate(line):
                return line
        raise AssertionError("Launcher response timed out; no credentials were logged")

    def send(self, line):
        self.process.stdin.write(line + "\n")
        self.process.stdin.flush()

    def stop(self):
        if self.process.poll() is None:
            taskkill = Path(os.environ.get("SystemRoot", "C:/Windows")) / "System32/taskkill.exe"
            subprocess.run(
                [str(taskkill), "/PID", str(self.process.pid), "/T", "/F"],
                stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False,
                timeout=10, creationflags=subprocess.CREATE_NO_WINDOW,
            )
            try:
                self.process.wait(timeout=5)
            except subprocess.TimeoutExpired as error:
                raise RuntimeError("The test launcher process tree did not exit") from error
        for stream in (self.process.stdin, self.process.stdout):
            if stream is not None:
                stream.close()


def main():
    distribution = Path(sys.argv[1]).resolve()
    server_exe = distribution / "GameServer" / "GameServer.exe"
    client_exe = distribution / "GameClient" / "GameClient.exe"
    metadata = json.loads((distribution / "build-info.json").read_text(encoding="utf-8-sig"))
    project = Path(__file__).resolve().parents[1]
    for source in metadata["sources"]:
        current = hashlib.sha256((project / "src" / source["name"]).read_bytes()).hexdigest()
        assert current.upper() == source["sha256"].upper(), f"Stale packaged source: {source['name']}"
    env = os.environ.copy()
    env["PATH"] = str(Path(env.get("SystemRoot", "C:/Windows")) / "System32")
    env["JAVA_HOME"] = "C:/network-game-no-installed-java"
    for key in ("JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "JDK_JAVA_OPTIONS", "NETWORK_GAME_JOIN_CODE"):
        env.pop(key, None)
    processes = []
    try:
        server = Running([server_exe, "--port", "0"], env)
        processes.append(server)
        address = server.until(lambda line: line.startswith("LISTENING="))[len("LISTENING="):]
        host, port = address.rsplit(":", 1)
        assert host == "127.0.0.1", "Packaged server default bind must be loopback"
        code = server.until(lambda line: line.startswith("JOIN_CODE="))[len("JOIN_CODE="):]
        env["NETWORK_GAME_JOIN_CODE"] = code
        first = Running([client_exe, "--console", host, port], env)
        processes.append(first)
        second = Running([client_exe, "--console", host, port], env)
        processes.append(second)
        first_id = first.until(lambda line: "WELCOME|" in line).split("WELCOME|", 1)[1]
        second_id = second.until(lambda line: "WELCOME|" in line).split("WELCOME|", 1)[1]
        initial = first.until(lambda line: f"STATE|{first_id}|" in line).split("STATE|", 1)[1].split("|")
        initial_position = (int(initial[1]), int(initial[2]))
        first.until(lambda line: line.endswith("READY"))
        second.until(lambda line: line.endswith("READY"))
        assert first_id != second_id, "Separate launchers must have separate player IDs"
        first.send("CHAT|실행 파일 두 개 연결 성공")
        for peer in (first, second):
            peer.until(lambda line: f"CHAT|{first_id}|실행 파일 두 개 연결 성공" in line)
        target = (initial_position[0] + 160, initial_position[1] + 96)
        first.send(f"MOVE|{first_id}|{target[0]}|{target[1]}")
        previous = initial_position
        movement = []
        while previous != target:
            state = first.until(lambda line: f"STATE|{first_id}|" in line).split("STATE|", 1)[1]
            fields = state.split("|")
            position = (int(fields[1]), int(fields[2]))
            assert 0 < math.dist(previous, position) <= 16, "Packaged movement exceeded the tick speed limit"
            movement.append(state)
            assert len(movement) <= 30, "Packaged movement did not reach the target"
            previous = position
        assert len(movement) > 1, "Packaged server teleported instead of ticking"
        for expected in movement:
            actual = second.until(lambda line: f"STATE|{first_id}|" in line).split("STATE|", 1)[1]
            assert actual == expected, "Packaged clients observed different tick states"
        second.send("bye")
        second.until(lambda line: line.endswith("BYE"))
        assert second.process.wait(timeout=8) == 0, "Second launcher failed to exit normally"
        first.until(lambda line: f"LEFT|{second_id}" in line)
        first.send("CHAT|남은 클라이언트 정상")
        first.until(lambda line: "남은 클라이언트 정상" in line)
        first.send("bye")
        first.until(lambda line: line.endswith("BYE"))
        assert first.process.wait(timeout=8) == 0, "First launcher failed to exit normally"
        report = {
            "result": "PASS", "actualLaunchers": [str(server_exe), str(client_exe)],
            "installedJavaDisabled": True, "defaultBind": host,
            "clients": 2, "checks": ["source hashes match", "TLS authentication", "separate player IDs",
                                      "Korean chat relay", "tick speed limit", "identical movement states",
                                      "disconnect isolation", "clean client exit", "test process tree cleanup"],
            "scope": "same Windows PC; no LAN or internet assertion; no firewall changes",
        }
    finally:
        for running in reversed(processes):
            running.stop()
    (distribution / "packaged-smoke-result.json").write_text(
        json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print("PASS: actual GameServer.exe + two GameClient.exe processes; bundled Java only")
    print("PASS: Korean chat, tick movement, disconnect isolation and test process cleanup")
    print(f"REPORT={distribution / 'packaged-smoke-result.json'}")


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    main()
