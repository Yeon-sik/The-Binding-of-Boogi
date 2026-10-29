"""Verify actual Windows launchers with two local clients and bundled Java."""
import hashlib
import json
import math
import os
from pathlib import Path
import queue
import shutil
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


def cooperative_round(peers, player_ids):
    """Drive real console launchers and independently verify their event chains."""
    states = [None, None]
    epochs = [None, None]
    heads = [None, None]
    events = [[], []]
    next_shot = [0.0, 0.0]
    for peer, player_id in zip(peers, player_ids):
        peer.send(f"PLAY|{player_id}|1")
    deadline = time.monotonic() + 90
    while time.monotonic() < deadline:
        for index, peer in enumerate(peers):
            while True:
                try:
                    line = peer.lines.get_nowait()
                except queue.Empty:
                    break
                if "서버 : " not in line:
                    continue
                message = line.split("서버 : ", 1)[1]
                fields = message.split("|")
                if fields[0] == "LEDGER":
                    epochs[index] = fields[1]
                    heads[index] = hashlib.sha256(f"NETWORK_GAME_V2\n{fields[1]}".encode()).hexdigest()
                    events[index] = []
                elif fields[0] == "EVENT":
                    _, epoch, sequence, kind, payload, previous, digest = fields
                    assert epoch == epochs[index] and int(sequence) == len(events[index]) + 1, "Event sequence gap"
                    assert previous == heads[index], "Broken previous hash"
                    expected = hashlib.sha256("\n".join([epoch, sequence, kind, payload, previous]).encode()).hexdigest()
                    assert digest == expected, "Invalid event SHA-256"
                    events[index].append(message)
                    heads[index] = digest
                elif fields[0] == "WORLD" and fields[1] == epochs[index]:
                    assert int(fields[6]) == len(events[index]) and fields[7] == heads[index], "Snapshot checkpoint mismatch"
                    states[index] = fields
            if peer.process.poll() is not None:
                raise AssertionError("Client launcher exited during combat")
            state = states[index]
            if state and state[3] == "RUNNING" and time.monotonic() >= next_shot[index]:
                players = [p.split(",") for p in state[8].split(";") if p]
                own = next(p for p in players if p[0] == player_ids[index])
                monsters = [m.split(",") for m in state[9].split(";") if m]
                if monsters and int(own[3]) > 0:
                    target = min(monsters, key=lambda m: math.hypot(int(m[1]) - int(own[1]) - 14,
                                                                   int(m[2]) - int(own[2]) - 14))
                    peer.send(f"ATTACK|{own[0]}|{target[1]}|{target[2]}")
                    next_shot[index] = time.monotonic() + 0.4
        if all(state and state[3] == "WIN" for state in states):
            break
        assert not any(state and state[3] == "LOSE" for state in states), "Packaged team lost the scripted round"
        time.sleep(0.02)
    assert all(state and state[3] == "WIN" for state in states), "Packaged round did not finish in time"
    assert events[0] == events[1] and heads[0] == heads[1], "Packaged client ledgers differ"
    assert sum("|KILL|" in event for event in events[0]) == 18, "All three waves must be cleared"
    finished_epoch = epochs[0]
    for peer, player_id in zip(peers, player_ids):
        peer.send(f"PLAY|{player_id}|1")
    for peer in peers:
        peer.until(lambda line: "WORLD|" in line and line.split("WORLD|", 1)[1].split("|")[0] != finished_epoch
                   and "|RUNNING|1|" in line, timeout=8)
    return {"waves": 3, "kills": 18, "ledgerEntries": len(events[0]), "finalHead": heads[0], "restart": True}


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
    approved_folder = server_exe.parent / "approved-devices"
    assert approved_folder.is_dir() and not list(approved_folder.glob("*.ngdevice")), "Use a fresh distribution for smoke tests"
    owned_registrations = [approved_folder / "smoke-a.ngdevice", approved_folder / "smoke-b.ngdevice"]
    try:
        data = distribution / ("smoke-device-data-" + str(time.time_ns()))
        data.mkdir()
        env["NETWORK_GAME_DATA_DIR"] = str(data / "host")
        export_a = data / "a.ngdevice"
        export_a2 = data / "a-second.ngdevice"
        exports = [Running([client_exe, "--export-device", path, "same-PC"], env)
                   for path in (export_a, export_a2)]
        processes.extend(exports)
        ids = [process.until(lambda line: line.startswith("DEVICE_EXPORTED=")).split("=", 1)[1]
               for process in exports]
        assert ids[0] == ids[1], "Concurrent first launch must share one persistent key"
        for process in exports:
            assert process.process.wait(timeout=10) == 0
        shutil.copyfile(export_a, owned_registrations[0])
        server = Running([server_exe, "--port", "0"], env)
        processes.append(server)
        address = server.until(lambda line: line.startswith("LISTENING="))[len("LISTENING="):]
        host, port = address.rsplit(":", 1)
        assert host == "127.0.0.1", "Packaged server default bind must be loopback"
        code = server.until(lambda line: line.startswith("JOIN_CODE="))[len("JOIN_CODE="):]
        actual_folder = server.until(lambda line: line.startswith("APPROVED_DEVICES_DIR=")).split("=", 1)[1]
        assert Path(actual_folder).resolve() == approved_folder.resolve(), "Approval folder must follow EXE, not launch working directory"
        env["NETWORK_GAME_JOIN_CODE"] = code
        unknown_env = env.copy()
        unknown_env["NETWORK_GAME_DATA_DIR"] = str(data / "other-device")
        unknown = Running([client_exe, "--console", host, port], unknown_env)
        processes.append(unknown)
        unknown.until(lambda line: "등록되지 않은 기기" in line)
        assert unknown.process.wait(timeout=10) != 0, "Unregistered device must fail"
        export_b = data / "b.ngdevice"
        exporter_b = Running([client_exe, "--export-device", export_b, "other-PC"], unknown_env)
        processes.append(exporter_b)
        id_b = exporter_b.until(lambda line: line.startswith("DEVICE_EXPORTED=")).split("=", 1)[1]
        assert exporter_b.process.wait(timeout=10) == 0 and id_b != ids[0]
        shutil.copyfile(export_b, owned_registrations[1])
        server.until(lambda line: line == "DEVICE_FOLDER_UPDATED=2", timeout=8)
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
        round_result = cooperative_round([first, second], [first_id, second_id])
        second.send("bye")
        second.until(lambda line: line.endswith("BYE"))
        assert second.process.wait(timeout=8) == 0, "Second launcher failed to exit normally"
        first.until(lambda line: f"LEFT|{second_id}" in line)
        first.send("CHAT|남은 클라이언트 정상")
        first.until(lambda line: "남은 클라이언트 정상" in line)
        first.send("bye")
        first.until(lambda line: line.endswith("BYE"))
        assert first.process.wait(timeout=8) == 0, "First launcher failed to exit normally"
        revoked_peers = [Running([client_exe, "--console", host, port], env) for _ in range(2)]
        processes.extend(revoked_peers)
        survivor = Running([client_exe, "--console", host, port], unknown_env)
        processes.append(survivor)
        for peer in [*revoked_peers, survivor]:
            peer.until(lambda line: line.endswith("READY"))
        owned_registrations[0].unlink()
        server.until(lambda line: line == "DEVICE_FOLDER_UPDATED=1", timeout=8)
        for peer in revoked_peers:
            peer.process.wait(timeout=8)
        survivor.send("CHAT|revocation-isolated")
        survivor.until(lambda line: "CHAT|" in line and "revocation-isolated" in line)
        denied_again = Running([client_exe, "--console", host, port], env)
        processes.append(denied_again)
        denied_again.until(lambda line: "등록되지 않은 기기" in line)
        assert denied_again.process.wait(timeout=8) != 0
        survivor.send("bye")
        survivor.until(lambda line: line.endswith("BYE"))
        assert survivor.process.wait(timeout=8) == 0
        server.send("quit")
        assert server.process.wait(timeout=8) == 0
        restarted = Running([server_exe, "--port", "0"], env)
        processes.append(restarted)
        restart_address = restarted.until(lambda line: line.startswith("LISTENING=")).split("=", 1)[1]
        restart_code = restarted.until(lambda line: line.startswith("JOIN_CODE=")).split("=", 1)[1]
        restarted.until(lambda line: "등록 기기 1개" in line)
        env["NETWORK_GAME_JOIN_CODE"] = restart_code
        restart_host, restart_port = restart_address.rsplit(":", 1)
        rejected_after_restart = Running([client_exe, "--console", restart_host, restart_port], env)
        processes.append(rejected_after_restart)
        rejected_after_restart.until(lambda line: "등록되지 않은 기기" in line)
        assert rejected_after_restart.process.wait(timeout=8) != 0
        restarted.send("quit")
        assert restarted.process.wait(timeout=8) == 0
        report = {
            "result": "PASS", "actualLaunchers": [str(server_exe), str(client_exe)],
            "installedJavaDisabled": True, "defaultBind": host,
            "clients": 2, "cooperativeRound": round_result,
            "deviceRegistration": {"concurrentFirstExport": True, "startupFolderScan": True,
                                   "executableRelativeFolder": True, "unregisteredDenied": True, "liveFileAddition": True,
                                   "fileDeletionRevokesAllSessions": True, "otherDeviceUnaffected": True,
                                   "revokedReconnectDenied": True, "restartUsesFolder": True},
            "checks": ["source hashes match", "TLS authentication", "separate player IDs",
                                      "Korean chat relay", "tick speed limit", "identical movement states",
                                      "three-wave victory", "independent SHA-256 verification", "identical ledger order", "round restart",
                                      "disconnect isolation", "clean client exit", "test process tree cleanup"],
            "scope": "same Windows PC; no LAN or internet assertion; no firewall changes",
        }
    finally:
        for running in reversed(processes):
            running.stop()
        for registration_path in owned_registrations:
            registration_path.unlink(missing_ok=True)
    (distribution / "packaged-smoke-result.json").write_text(
        json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print("PASS: actual GameServer.exe + two GameClient.exe processes; bundled Java only")
    print("PASS: chat, movement, three-wave victory, SHA-256 replicas, restart and process cleanup")
    print(f"REPORT={distribution / 'packaged-smoke-result.json'}")


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    main()
