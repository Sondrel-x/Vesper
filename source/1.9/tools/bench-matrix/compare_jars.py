"""Compare uncompressed JAR entries, ignoring ZIP metadata and order."""
import argparse
import hashlib
import zipfile


def entries(path):
    result = {}
    with zipfile.ZipFile(path) as jar:
        for item in jar.infolist():
            if item.filename in result:
                raise ValueError(f"duplicate entry {item.filename}")
            result[item.filename] = hashlib.sha256(jar.read(item)).digest()
    if not result:
        raise ValueError("empty archive")
    return result


def differences(first, second):
    a, b = entries(first), entries(second)
    return sorted(k for k in a.keys() | b.keys() if a.get(k) != b.get(k))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("frozen")
    parser.add_argument("gate")
    args = parser.parse_args()
    changed = differences(args.frozen, args.gate)
    if changed:
        raise SystemExit("Missing or changed entries: " + ", ".join(changed))
    print("All entry names and contents match")
