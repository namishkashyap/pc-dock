"""Static facts about this PC for the phone's PCs page: model, Windows version, memory, network card."""
import socket
import sys
import winreg

import psutil


def _reg(path: str, name: str):
    try:
        with winreg.OpenKey(winreg.HKEY_LOCAL_MACHINE, path) as k:
            return str(winreg.QueryValueEx(k, name)[0]).strip()
    except OSError:
        return None


def windows_name() -> str:
    build = sys.getwindowsversion().build
    name = "Windows 11" if build >= 22000 else "Windows 10"
    version = _reg(r"SOFTWARE\Microsoft\Windows NT\CurrentVersion", "DisplayVersion")
    return f"{name} {version}" if version else name


def model() -> str:
    maker = _reg(r"HARDWARE\DESCRIPTION\System\BIOS", "SystemManufacturer") or ""
    product = _reg(r"HARDWARE\DESCRIPTION\System\BIOS", "SystemProductName") or ""
    short = {"micro-star": "MSI", "asustek": "ASUS", "hewlett": "HP", "dell": "Dell", "lenovo": "Lenovo",
             "acer": "Acer", "gigabyte": "Gigabyte", "microsoft": "Microsoft", "samsung": "Samsung", "razer": "Razer"}
    maker = next((v for k, v in short.items() if maker.lower().startswith(k)), maker)
    junk = ("to be filled", "system product name", "default string", "system manufacturer")
    parts = [p for p in (maker, product) if p and not any(j in p.lower() for j in junk)]
    if len(parts) == 2 and parts[1].lower().startswith(parts[0].split()[0].lower()):
        parts = parts[1:]
    return " ".join(parts)


def primary_ip():
    """The address this PC uses to reach the network (no packet is actually sent)."""
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("10.255.255.255", 1))
        ip = s.getsockname()[0]
        s.close()
        return ip
    except OSError:
        return None


def mac_for(ip: str):
    """MAC address of the network card that has this IP, as AA:BB:CC:DD:EE:FF (for Wake-on-LAN)."""
    if not ip:
        return None
    for addrs in psutil.net_if_addrs().values():
        if any(a.family == socket.AF_INET and a.address == ip for a in addrs):
            for a in addrs:
                if a.family == psutil.AF_LINK and a.address and len(a.address.replace("-", "").replace(":", "")) == 12:
                    return a.address.replace("-", ":").upper()
    return None


def details() -> dict:
    ip = primary_ip()
    return {
        "model": model(),
        "os": windows_name(),
        "ram": round(psutil.virtual_memory().total / 2**30, 1),
        "ip": ip,
        "mac": mac_for(ip),
    }
