from pathlib import Path
from runpy import run_path


if __name__ == "__main__":
    folder = Path(__file__).resolve().parent
    run_path(str(folder.parents[2] / "export-slam-patterns.py"))["export"](folder / "atlas.json")
