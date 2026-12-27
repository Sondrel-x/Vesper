"""Write guards from run_local.py at ecb4147."""
import os
import stat
from pathlib import Path


def linked(path):
    """A symbolic link, a junction (any reparse point), or a file that has a second name elsewhere."""
    try: s = os.lstat(path)
    except FileNotFoundError: return False
    return (stat.S_ISLNK(s.st_mode) or bool(getattr(s, "st_file_attributes", 0) & stat.FILE_ATTRIBUTE_REPARSE_POINT)
            or stat.S_ISREG(s.st_mode) and s.st_nlink > 1)


def first_link(folder):
    """The first link in a folder, itself included, or None. No link is followed. What cannot be read raises OSError."""
    todo = [str(folder)]
    while todo:
        path = todo.pop()
        if linked(path): return path
        if os.path.isdir(path):
            with os.scandir(path) as entries: todo += [e.path for e in entries]
    return None


def link_above(path):
    """The first link among a path and the folders above it, up to the user's own folder (or the drive, if it is not in there), or None."""
    path = Path(os.path.abspath(path))
    for place in (path, *path.parents):
        if place == Path.home(): break
        if linked(place): return place
    return None


def refuse_links(*places, inside=False):
    """For places that are about to be written to: a link would lead the writing somewhere else, maybe into a real profile. A place that is not
    there yet is fine. inside: nothing below them may be a link either."""
    for place in places:
        link = link_above(place) or (first_link(place) if inside else None)
        if link: raise SystemExit(f"Stopped before writing to {place}: {link} is a link, which could lead to other files")


if __name__ == "__main__":
    import sys
    refuse_links(Path(sys.argv[1]))
