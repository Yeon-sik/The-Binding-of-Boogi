import json
from collections import Counter
from pathlib import Path

from PIL import Image


def expand_side_joins(rows, atlas):
    size = atlas["tileSize"]
    vertical_tiles = ("tile", "joinedAbove", "joinedBelow", "joinedAboveAndBelow")
    for mask in range(4, 16):
        columns = []
        for style in atlas["wallBlocks"]:
            column, row = style[vertical_tiles[mask & 3]]
            start = column * size
            brick = [line[start:start + size] for line in rows[row * size:(row + 1) * size]]
            tile = []
            for line in brick:
                # Both touching edges use the same interior shade for this stone row.
                seam = Counter(line[8:-8]).most_common(1)[0][0]
                joined = line
                if mask & 4:
                    joined = seam + line[5:9][::-1] + joined[5:]
                if mask & 8:
                    joined = joined[:-5] + line[-9:-5][::-1] + seam
                tile.append(joined)
            columns.append(tile)
        blank = "." * (size * (atlas["columns"] - len(columns)))
        rows.extend("".join(parts) + blank for parts in zip(*columns, strict=True))


def export(folder):
    atlas = json.loads((folder / "atlas.json").read_text(encoding="utf-8"))
    size = atlas["tileSize"]
    width, height = atlas["columns"] * size, atlas["rows"] * size
    rows = (folder / atlas["source"]).read_text(encoding="ascii").splitlines()
    source_height = atlas.get("sourceRows", atlas["rows"]) * size
    if len(rows) != source_height or any(len(row) != width for row in rows):
        raise ValueError(f"The room tile grid must measure {width} by {source_height} pixels.")
    if source_height != height:
        expand_side_joins(rows, atlas)
    if len(rows) != height:
        raise ValueError("The generated wall variants do not match the atlas dimensions.")

    palette = {symbol: tuple(bytes.fromhex(color[1:])) + (255,)
               for symbol, color in atlas["palette"].items()}
    palette["."] = (0, 0, 0, 0)
    image = Image.new("RGBA", (width, height))
    try:
        image.putdata([palette[symbol] for row in rows for symbol in row])
    except KeyError as error:
        raise ValueError(f"Unknown room tile palette symbol {error.args[0]!r}.") from error
    image.save(folder / atlas["sheet"])


if __name__ == "__main__":
    export(Path(__file__).resolve().parent)
