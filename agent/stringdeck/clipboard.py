"""Clipboard sync: notice new text copied on the PC, and put text from the phone on the PC's clipboard.

Text that password managers mark as private (the formats Windows' own clipboard history respects)
is never sent to the phone.
"""
import ctypes
import time

import win32clipboard as wcb

user32 = ctypes.windll.user32
MAX_TEXT = 32_000

_EXCLUDE = wcb.RegisterClipboardFormat("ExcludeClipboardContentFromMonitorProcessing")
_HISTORY_OK = wcb.RegisterClipboardFormat("CanIncludeInClipboardHistory")


def sequence() -> int:
    return user32.GetClipboardSequenceNumber()


def _open() -> bool:
    for _ in range(10):  # another app may hold the clipboard for a moment
        try:
            wcb.OpenClipboard()
            return True
        except Exception:
            time.sleep(0.03)
    return False


def _close():
    try:
        wcb.CloseClipboard()
    except Exception:  # Windows already took it back
        pass


def read_text():
    """The clipboard's text, or None if it holds no text, too much, or something marked private."""
    if not _open():
        return None
    try:
        if wcb.IsClipboardFormatAvailable(_EXCLUDE):
            return None
        if wcb.IsClipboardFormatAvailable(_HISTORY_OK):
            try:
                flag = wcb.GetClipboardData(_HISTORY_OK)
                if isinstance(flag, (bytes, bytearray)) and flag[:4] == b"\x00\x00\x00\x00":
                    return None
            except Exception:
                return None
        if not wcb.IsClipboardFormatAvailable(wcb.CF_UNICODETEXT):
            return None
        text = wcb.GetClipboardData(wcb.CF_UNICODETEXT)
        if not text or not text.strip() or len(text) > MAX_TEXT:
            return None
        return text
    except Exception:
        return None
    finally:
        _close()


def write_text(text: str) -> None:
    if not _open():
        raise RuntimeError("The PC's clipboard is busy, try again")
    try:
        wcb.EmptyClipboard()
        wcb.SetClipboardData(wcb.CF_UNICODETEXT, text)
    finally:
        _close()
