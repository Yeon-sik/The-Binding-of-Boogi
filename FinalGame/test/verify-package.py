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
    source_root = project / "src"
    assert {source["name"] for source in metadata["sources"]} == {
        p.relative_to(source_root).as_posix() for p in source_root.rglob("*.java")
    }
    for source in metadata["sources"]:
        assert digest(source_root / source["name"]).upper() == source["sha256"].upper(), source["name"]
    archives = []
    for name in ("GameServer", "GameClient"):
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
        expected_jars = {"network-game.jar": metadata["jarSha256"].upper()}
        if name == "GameServer" and metadata.get("sqliteJdbcSha256"):
            expected_jars["sqlite-jdbc.jar"] = metadata["sqliteJdbcSha256"].upper()
        jars = {path.name: digest(path).upper() for path in (distribution / name / "app").glob("*.jar")}
        assert jars == expected_jars, "Packaged JAR files differ from build metadata"
        archives.append({"name": name + ".zip", "bytes": archive_path.stat().st_size,
                         "sha256": digest(archive_path), "verifiedFiles": len(entries)})
    report = {"result": "PASS", "sourceCount": len(metadata["sources"]),
              "jarSha256": metadata["jarSha256"], "allArchiveFilesMatch": True,
              "noServerPrivateIdentity": True, "archives": archives}
    (distribution / "archive-verification.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    main()
