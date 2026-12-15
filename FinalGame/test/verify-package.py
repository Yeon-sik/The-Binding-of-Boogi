"""Check distributable archives against tested app folders and source metadata."""
import hashlib
import json
from pathlib import Path
import sys
import zipfile


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def main():
    distribution = Path(sys.argv[1]).resolve()
    project = Path(__file__).resolve().parents[1]
    metadata = json.loads((distribution / "build-info.json").read_text(encoding="utf-8-sig"))
    sources = {path.name: path for path in (project / "src/main/java").rglob("*.java")}
    assert {source["name"] for source in metadata["sources"]} == set(sources)
    for source in metadata["sources"]:
        assert digest(sources[source["name"]]).upper() == source["sha256"].upper(), source["name"]
    archives = []
    names = ("GameServer", "GameClient") if metadata["jarSha256"] else ("GameClient",)
    for name in names:
        archive_path = distribution / (name + ".zip")
        expected_files = {p.relative_to(distribution).as_posix(): p for p in (distribution / name).rglob("*") if p.is_file()}
        with zipfile.ZipFile(archive_path) as archive:
            entries = [entry for entry in archive.infolist() if not entry.is_dir()]
            normalized = [entry.filename.replace("\\", "/") for entry in entries]
            assert len(set(normalized)) == len(normalized), "Duplicate archive paths"
            assert set(normalized) == set(expected_files), "Archive file set differs from tested folder"
            for entry, path in zip(entries, normalized):
                assert Path(path).name not in {"server.password", "identity.lock"}
                assert not Path(path).name.startswith("accounts.db"), "Account database leaked into archive"
                assert not path.endswith((".p12", ".pfx")), "Server private identity leaked into archive"
                with archive.open(entry) as stream:
                    assert hashlib.file_digest(stream, "sha256").hexdigest() == digest(expected_files[path]), path
        game_hash = metadata.get("clientJarSha256") if name == "GameClient" else None
        expected_jars = {"network-game.jar": (game_hash or metadata["jarSha256"]).upper()}
        launcher = None
        if name == "GameClient" and metadata.get("launcherJarSha256"):
            launcher = metadata.get("launcherJar", "dev-launcher.jar")
        if launcher:
            expected_jars = {"client-base/network-game.jar": metadata["clientJarSha256"].upper(),
                             launcher: metadata["launcherJarSha256"].upper()}
        if name == "GameServer" and metadata.get("sqliteJdbcSha256"):
            expected_jars["sqlite-jdbc.jar"] = metadata["sqliteJdbcSha256"].upper()
        app = distribution / name / "app"
        jars = {path.relative_to(app).as_posix(): digest(path).upper() for path in app.rglob("*.jar")}
        assert jars == expected_jars, "Packaged JAR files differ from build metadata"
        if launcher == "release-launcher.jar":
            config = (app / "GameClient.cfg").read_text(encoding="utf-8")
            assert "app.mainclass=ReleaseClientLauncher" in config.splitlines()
            with zipfile.ZipFile(app / launcher) as launcher_jar:
                assert "ReleaseClientLauncher.class" in launcher_jar.namelist()
                expected_hash = launcher_jar.read("release-client.sha256").decode("ascii").strip()
                assert expected_hash == game_hash.lower(), "Embedded verification hash differs from packaged game"
        if name == "GameClient" and metadata.get("clientJarSha256"):
            client_name = "client-base/network-game.jar" if launcher else "network-game.jar"
            with zipfile.ZipFile(app / client_name) as client_jar:
                classes = set(client_jar.namelist())
                assert "GameClient.class" in classes
                assert not any(path.split("$")[0].removesuffix(".class") in {
                    "GameServer", "RoomService", "RoomRuntime", "SqliteUserStore", "SqliteMatchStore", "AuthService"
                } for path in classes), "Server-only classes leaked into client JAR"
        archives.append({"name": name + ".zip", "bytes": archive_path.stat().st_size,
                         "sha256": digest(archive_path), "verifiedFiles": len(entries)})
    report = {"result": "PASS", "sourceCount": len(metadata["sources"]),
              "jarSha256": metadata["jarSha256"], "allArchiveFilesMatch": True,
              "noServerPrivateIdentity": True, "archives": archives}
    (distribution / "archive-verification.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    main()
