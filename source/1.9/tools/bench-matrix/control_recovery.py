"""Retire legacy startup entries without changing any Control pause."""
import sys


def cleanup(machine):
    import winreg
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER,
                            r"Software\Microsoft\Windows\CurrentVersion\Run",
                            0, winreg.KEY_SET_VALUE) as key:
            winreg.DeleteValue(key, "VesperBenchResume-" + machine)
    except FileNotFoundError:
        pass


if __name__ == "__main__" and sys.argv[1:] in (["desktop"], ["laptop"]):
    cleanup(sys.argv[1])
