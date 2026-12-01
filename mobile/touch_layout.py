"""Add a Vesper HUD key to an Amethyst touch layout and save a new layout."""
import argparse
import json
from pathlib import Path


def add_button(layout):
    controls = layout["mControlDataList"]
    if not any(c["name"] == "Vesper" for c in controls):
        controls.append({
        "name": "Vesper", "keycodes": [344, 0, 0, 0],
        "dynamicX": "${screen_width} * 0.5 - ${width} / 2",
        "dynamicY": "${margin}", "width": 60, "height": 36,
        "displayInGame": True, "displayInMenu": False,
        "bgColor": 1291845632, "cornerRadius": 20, "opacity": 0.75,
        "strokeColor": -1, "strokeWidth": 0, "isSwipeable": False,
        "isToggle": False, "passThruEnabled": False,
    })
    if not any(c.get("name") == "Mic" or 314 in c.get("keycodes", []) for c in controls):
        controls.append({
            "name": "Mic", "keycodes": [314, 0, 0, 0],
            "dynamicX": "${screen_width} * 0.5 - ${width} / 2",
            "dynamicY": "${margin} * 2 + ${height}", "width": 60, "height": 36,
            "displayInGame": True, "displayInMenu": False, "bgColor": 1291845632,
            "cornerRadius": 20, "opacity": 0.75, "strokeColor": -1, "strokeWidth": 0,
            "isSwipeable": False, "isToggle": False, "passThruEnabled": False,
        })


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("original", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    layout = json.loads(args.original.read_text())
    add_button(layout)
    with args.output.open("x") as output:
        json.dump(layout, output, ensure_ascii=False, separators=(",", ":"))
