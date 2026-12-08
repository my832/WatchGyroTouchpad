"""
Windows 零依赖 Wi-Fi 陀螺仪鼠标 & 蓝牙遥控级全功能接收端
支持：鼠标移动、左/右键、左键双击、左键按住拖拽、中键、滚轮、媒体音量控制、PPT翻页、快捷键、中英文文本直接输入
直接双击「启动电脑鼠标接收端.bat」或运行：python WatchMouseReceiver.py
"""

import ctypes
from ctypes import wintypes
import socket
import struct
import time

PORT = 25800

MOUSEEVENTF_MOVE = 0x0001
MOUSEEVENTF_LEFTDOWN = 0x0002
MOUSEEVENTF_LEFTUP = 0x0004
MOUSEEVENTF_RIGHTDOWN = 0x0008
MOUSEEVENTF_RIGHTUP = 0x0010
MOUSEEVENTF_MIDDLEDOWN = 0x0020
MOUSEEVENTF_MIDDLEUP = 0x0040
MOUSEEVENTF_WHEEL = 0x0800

KEYEVENTF_KEYUP = 0x0002
KEYEVENTF_UNICODE = 0x0004
INPUT_KEYBOARD = 1

VK_CONTROL = 0x11
VK_MENU = 0x12      # Alt
VK_SHIFT = 0x10
VK_LWIN = 0x5B

user32 = ctypes.windll.user32
try:
    user32.SetProcessDPIAware()
except Exception:
    pass


# Windows SendInput 结构体，用于原生免依赖输入中英文 Unicode 文本
ULONG_PTR = ctypes.c_ulonglong if ctypes.sizeof(ctypes.c_void_p) == 8 else ctypes.c_ulong


class KEYBDINPUT(ctypes.Structure):
    _fields_ = [
        ("wVk", wintypes.WORD),
        ("wScan", wintypes.WORD),
        ("dwFlags", wintypes.DWORD),
        ("time", wintypes.DWORD),
        ("dwExtraInfo", ULONG_PTR),
    ]


class MOUSEINPUT(ctypes.Structure):
    _fields_ = [
        ("dx", wintypes.LONG),
        ("dy", wintypes.LONG),
        ("mouseData", wintypes.DWORD),
        ("dwFlags", wintypes.DWORD),
        ("time", wintypes.DWORD),
        ("dwExtraInfo", ULONG_PTR),
    ]


class HARDWAREINPUT(ctypes.Structure):
    _fields_ = [
        ("uMsg", wintypes.DWORD),
        ("wParamL", wintypes.WORD),
        ("wParamH", wintypes.WORD),
    ]


class _INPUT_UNION(ctypes.Union):
    _fields_ = [("mi", MOUSEINPUT), ("ki", KEYBDINPUT), ("hi", HARDWAREINPUT)]


class INPUT(ctypes.Structure):
    _fields_ = [("type", wintypes.DWORD), ("union", _INPUT_UNION)]


def send_unicode_text(text: str) -> None:
    inputs = []
    for ch in text:
        code = ord(ch)
        if code == 0x0A:  # \n -> Enter
            user32.keybd_event(0x0D, 0, 0, 0)
            user32.keybd_event(0x0D, 0, KEYEVENTF_KEYUP, 0)
            continue
        down = INPUT(type=INPUT_KEYBOARD)
        down.union.ki = KEYBDINPUT(0, code, KEYEVENTF_UNICODE, 0, 0)
        up = INPUT(type=INPUT_KEYBOARD)
        up.union.ki = KEYBDINPUT(0, code, KEYEVENTF_UNICODE | KEYEVENTF_KEYUP, 0, 0)
        inputs.append(down)
        inputs.append(up)
    if inputs:
        arr = (INPUT * len(inputs))(*inputs)
        user32.SendInput(len(inputs), arr, ctypes.sizeof(INPUT))


def send_vk_combo(vk: int, mod_mask: int) -> None:
    mods = []
    if mod_mask & 1:
        mods.append(VK_CONTROL)
    if mod_mask & 2:
        mods.append(VK_MENU)
    if mod_mask & 4:
        mods.append(VK_SHIFT)
    if mod_mask & 8:
        mods.append(VK_LWIN)

    for m in mods:
        user32.keybd_event(m, 0, 0, 0)
    user32.keybd_event(vk, 0, 0, 0)
    user32.keybd_event(vk, 0, KEYEVENTF_KEYUP, 0)
    for m in reversed(mods):
        user32.keybd_event(m, 0, KEYEVENTF_KEYUP, 0)


def get_local_ips() -> list[str]:
    ips: list[str] = []
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("8.8.8.8", 80))
        ip = s.getsockname()[0]
        s.close()
        if ip and ip not in ips:
            ips.append(ip)
    except Exception:
        pass
    try:
        for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            ip = info[4][0]
            if not ip.startswith("127.") and ip not in ips:
                ips.append(ip)
    except Exception:
        pass
    return ips or ["127.0.0.1"]


def main() -> None:
    hostname = socket.gethostname()
    local_ips = get_local_ips()

    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
    sock.bind(("0.0.0.0", PORT))

    print("==================================================")
    print("  手表 / 手机 陀螺仪鼠标 & 遥控接收端已启动 (v3.0)")
    print(f"  本机名称: {hostname}")
    print(f"  本机 IP : {', '.join(local_ips)}")
    print(f"  监听端口: UDP {PORT}（支持手表/手机自动发现，无需手输IP）")
    print("  按 Ctrl+C 退出")
    print("==================================================")

    last_client = None

    while True:
        data, addr = sock.recvfrom(1024)
        if not data:
            continue

        if data.startswith(b"DISCOVER") or data.startswith(b"PING"):
            reply = f"HELLO:{hostname}".encode("utf-8")
            sock.sendto(reply, addr)
            if last_client != addr[0]:
                last_client = addr[0]
                print(f"[已握手] 发现设备: {addr[0]}:{addr[1]}")
            continue

        pkt_type = data[0]

        if pkt_type == 11 and len(data) >= 2:  # Unicode Text
            text = data[1:].decode("utf-8", errors="ignore")
            if text:
                send_unicode_text(text)
                print(f"[文本输入] {text}")
            continue

        if len(data) < 3:
            continue

        if pkt_type == 1:  # Move
            _, dx, dy = struct.unpack("Bbb", data[:3])
            user32.mouse_event(MOUSEEVENTF_MOVE, dx, dy, 0, 0)
        elif pkt_type == 2:  # Left Click
            user32.mouse_event(MOUSEEVENTF_LEFTDOWN, 0, 0, 0, 0)
            user32.mouse_event(MOUSEEVENTF_LEFTUP, 0, 0, 0, 0)
        elif pkt_type == 3:  # Right Click
            user32.mouse_event(MOUSEEVENTF_RIGHTDOWN, 0, 0, 0, 0)
            user32.mouse_event(MOUSEEVENTF_RIGHTUP, 0, 0, 0, 0)
        elif pkt_type == 4:  # Double Left Click
            user32.mouse_event(MOUSEEVENTF_LEFTDOWN, 0, 0, 0, 0)
            user32.mouse_event(MOUSEEVENTF_LEFTUP, 0, 0, 0, 0)
            time.sleep(0.05)
            user32.mouse_event(MOUSEEVENTF_LEFTDOWN, 0, 0, 0, 0)
            user32.mouse_event(MOUSEEVENTF_LEFTUP, 0, 0, 0, 0)
        elif pkt_type == 5:  # Scroll wheel
            _, _, wheel = struct.unpack("Bbb", data[:3])
            user32.mouse_event(MOUSEEVENTF_WHEEL, 0, 0, wheel * 120, 0)
        elif pkt_type == 6:  # Left Down (drag start)
            user32.mouse_event(MOUSEEVENTF_LEFTDOWN, 0, 0, 0, 0)
        elif pkt_type == 7:  # Left Up (drag end)
            user32.mouse_event(MOUSEEVENTF_LEFTUP, 0, 0, 0, 0)
        elif pkt_type == 8:  # Middle Click
            user32.mouse_event(MOUSEEVENTF_MIDDLEDOWN, 0, 0, 0, 0)
            user32.mouse_event(MOUSEEVENTF_MIDDLEUP, 0, 0, 0, 0)
        elif pkt_type == 10:  # Virtual Key + Modifier
            vk = data[1]
            mod = data[2]
            send_vk_combo(vk, mod)
        elif pkt_type == 12:  # Key Down (Gamepad / Hold)
            vk = data[1]
            user32.keybd_event(vk, 0, 0, 0)
        elif pkt_type == 13:  # Key Up (Gamepad / Release)
            vk = data[1]
            user32.keybd_event(vk, 0, KEYEVENTF_KEYUP, 0)


if __name__ == "__main__":
    main()
