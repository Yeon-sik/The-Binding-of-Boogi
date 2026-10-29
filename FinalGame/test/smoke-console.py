"""Read real Windows console cells; pipe decoding alone cannot verify terminal output."""
import ctypes as c
from ctypes import wintypes as w
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import time
import traceback


class Coord(c.Structure):
    _fields_ = [("x", w.SHORT), ("y", w.SHORT)]


class Rect(c.Structure):
    _fields_ = [("left", w.SHORT), ("top", w.SHORT), ("right", w.SHORT), ("bottom", w.SHORT)]


class Character(c.Union):
    _fields_ = [("unicode", w.WCHAR), ("ascii", w.CHAR)]


class Cell(c.Structure):
    _fields_ = [("character", Character), ("attributes", w.WORD)]


class Key(c.Structure):
    _fields_ = [("down", w.BOOL), ("repeat", w.WORD), ("vkey", w.WORD),
                ("scan", w.WORD), ("character", w.WCHAR), ("control", w.DWORD)]


class Event(c.Union):
    _fields_ = [("key", Key), ("padding", c.c_byte * 16)]


class Input(c.Structure):
    _fields_ = [("kind", w.WORD), ("event", Event)]


def worker(distribution):
    kernel = c.WinDLL("kernel32", use_last_error=True)
    kernel.CreateFileW.restype = w.HANDLE
    kernel.CreateFileW.argtypes = [w.LPCWSTR, w.DWORD, w.DWORD, c.c_void_p, w.DWORD, w.DWORD, w.HANDLE]
    kernel.SetConsoleScreenBufferSize.argtypes = [w.HANDLE, Coord]
    kernel.SetConsoleCursorPosition.argtypes = [w.HANDLE, Coord]
    kernel.FillConsoleOutputCharacterW.argtypes = [w.HANDLE, w.WCHAR, w.DWORD, Coord, c.POINTER(w.DWORD)]
    kernel.ReadConsoleOutputW.argtypes = [w.HANDLE, c.POINTER(Cell), Coord, Coord, c.POINTER(Rect)]
    kernel.WriteConsoleInputW.argtypes = [w.HANDLE, c.POINTER(Input), w.DWORD, c.POINTER(w.DWORD)]
    kernel.CloseHandle.argtypes = [w.HANDLE]
    output = kernel.CreateFileW("CONOUT$", 0xC0000000, 3, None, 3, 0, None)
    input_handle = kernel.CreateFileW("CONIN$", 0xC0000000, 3, None, 3, 0, None)
    assert output != w.HANDLE(-1).value and input_handle != w.HANDLE(-1).value
    assert kernel.SetConsoleScreenBufferSize(output, Coord(240, 200))

    def screen():
        cells = (Cell * (240 * 80))()
        rect = Rect(0, 0, 239, 79)
        assert kernel.ReadConsoleOutputW(output, cells, Coord(240, 80), Coord(0, 0), c.byref(rect))
        # Wide Korean characters occupy two console cells; skip trailing cells.
        return "\n".join("".join(cells[y * 240 + x].character.unicode or " "
                                  for x in range(240) if not cells[y * 240 + x].attributes & 0x200).rstrip()
                         for y in range(80)).strip()

    def quit_server():
        events = (Input * 10)()
        for i, char in enumerate("quit\r"):
            for j in (0, 1):
                event = events[i * 2 + j]
                event.kind = 1
                event.event.key.down = not j
                event.event.key.repeat = 1
                event.event.key.character = char
                event.event.key.vkey = 13 if char == "\r" else ord(char.upper())
        count = w.DWORD()
        assert kernel.WriteConsoleInputW(input_handle, events, len(events), c.byref(count))

    cases = []
    try:
        for codepage in (949, 65001):
            assert kernel.SetConsoleOutputCP(codepage) and kernel.SetConsoleCP(codepage)
            count = w.DWORD()
            assert kernel.FillConsoleOutputCharacterW(output, " ", 48000, Coord(0, 0), c.byref(count))
            assert kernel.SetConsoleCursorPosition(output, Coord(0, 0))
            env = os.environ.copy()
            env["NETWORK_GAME_DATA_DIR"] = str(distribution / "console-smoke-data" / str(codepage))
            for key in ("JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "JDK_JAVA_OPTIONS"):
                env.pop(key, None)
            with open("CONIN$", "rb", buffering=0) as source, open("CONOUT$", "wb", buffering=0) as sink:
                process = subprocess.Popen([str(distribution / "GameServer/GameServer.exe"), "--port", "0"],
                                           stdin=source, stdout=sink, stderr=sink, env=env)
            try:
                deadline = time.monotonic() + 15
                while time.monotonic() < deadline:
                    text = screen()
                    if "APPROVED_DEVICES_DIR=" in text:
                        break
                    if process.poll() is not None:
                        raise AssertionError("Server exited before startup messages")
                    time.sleep(0.1)
                else:
                    raise AssertionError("Server startup timed out")
                time.sleep(0.2)
                text = screen()
                quit_server()
                assert process.wait(timeout=8) == 0
                path = str(distribution / "GameServer/approved-devices")
                matches = {"startup": "연결 대기 중:" in text,
                           "invitation": "접속 코드는 초대한 참가자에게만 전달하세요." in text,
                           "capacity": "최대 8명 접속 가능. 종료: Ctrl+C" in text,
                           "approval": re.search(r"등록 기기 \d+개\. 미등록 기기는 접속 코드가 있어도 차단됩니다\.", text) is not None,
                           "folderGuide": "이 폴더에 .ngdevice 파일을 넣으면 승인, 빼면 해제됩니다." in text,
                           "koreanPath": path in text}
                cases.append({"initialCodepage": codepage, "finalCodepage": kernel.GetConsoleOutputCP(),
                              "checks": matches, "passed": all(matches.values()),
                              "screen": re.sub(r"JOIN_CODE=[^\n]+", "JOIN_CODE=[redacted]", text)})
            finally:
                if process.poll() is None:
                    subprocess.run(["C:/Windows/System32/taskkill.exe", "/PID", str(process.pid), "/T", "/F"],
                                   stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=10, check=True)
    finally:
        kernel.CloseHandle(input_handle)
        kernel.CloseHandle(output)
    report = {"result": "PASS" if all(case["passed"] for case in cases) else "FAIL", "cases": cases,
              "scope": "real Win32 console screen buffer; hidden isolated console; not redirected stdout"}
    (distribution / "console-smoke-result.json").write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def main():
    distribution = Path(sys.argv[1]).resolve()
    if "--worker" in sys.argv:
        try:
            worker(distribution)
        except BaseException:
            (distribution / "console-smoke-error.txt").write_text(traceback.format_exc(), encoding="utf-8")
            raise
        return
    startup = subprocess.STARTUPINFO()
    startup.dwFlags |= subprocess.STARTF_USESHOWWINDOW
    startup.wShowWindow = 0
    subprocess.run([sys.executable, __file__, str(distribution), "--worker"], startupinfo=startup,
                   creationflags=subprocess.CREATE_NEW_CONSOLE, timeout=55, check=True)
    report = json.loads((distribution / "console-smoke-result.json").read_text(encoding="utf-8"))
    for case in report["cases"]:
        print(f"CP{case['initialCodepage']}: {'PASS' if case['passed'] else 'FAIL'} {case['checks']}")
    assert report["result"] == "PASS", "Real console output is garbled; see console-smoke-result.json"
    print("PASS: actual server EXE Korean console output, path and quit on CP949 and CP65001")


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    main()
