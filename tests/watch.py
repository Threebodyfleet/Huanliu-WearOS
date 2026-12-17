"""End-to-end checks on an isolated round Wear OS emulator, using only loopback test data."""
import argparse
import hashlib
import hmac
import os
from pathlib import Path
import re
import secrets
import socket
import socketserver
import struct
import subprocess
import threading
import time
import xml.etree.ElementTree as ET
from contextlib import contextmanager

ROOT = Path(__file__).resolve().parents[1]
ADB = os.environ.get("ADB", "adb")
SERIAL = os.environ.get("ANDROID_SERIAL", "emulator-5554")
PKG = "cn.huanliu.watch"


def adb(*args, timeout=45):
    return subprocess.check_output([ADB, "-s", SERIAL, *map(str, args)], timeout=timeout).decode("utf-8", "replace").strip()


def shell(*args):
    return adb("shell", *args)


def check_device():
    if not re.fullmatch(r"emulator-\d+", SERIAL) or shell("getprop", "ro.kernel.qemu") != "1":
        raise RuntimeError("Requires an isolated Android emulator")
    if "x86_64" not in shell("getprop","ro.product.cpu.abilist"):
        raise RuntimeError("This test requires an x86_64 emulator")


def bounds(node):
    x,y,r,b = map(int,re.findall(r"-?\d+",node.attrib["bounds"]))
    return (x+r)//2,(y+b)//2


def tree():
    xml = adb("exec-out","uiautomator","dump","/dev/tty",timeout=20)
    return ET.fromstring(xml[xml.index("<?xml"):xml.index("</hierarchy>")+12])


def find(pattern,scroll=False,wait=30):
    until=time.monotonic()+wait
    packages=set()
    while time.monotonic()<until:
        try:
            nodes=tree()
        except (ValueError,ET.ParseError):
            time.sleep(.35)
            continue
        for node in nodes.iter("node"):
            packages.add(node.get("package",""))
            if any(re.search(pattern,node.get(k,"")) for k in ("text","content-desc")):
                return node
        if scroll:
            width=int(re.findall(r"\d+",shell("wm","size"))[-1])
            shell("input","swipe",width//2,int(width*.77),width//2,int(width*.42),450)
        time.sleep(.35)
    raise AssertionError(f"Could not find UI element matching {pattern}. Visible packages {sorted(packages)}")


def tap(pattern,scroll=False):
    node=find(pattern,scroll)
    shell("input","tap",*bounds(node))
    time.sleep(.45)


@contextmanager
def forward(port):
    local=adb("forward","tcp:0","tcp:"+str(port))
    try:
        yield ("127.0.0.1",int(local))
    finally:
        adb("forward","--remove","tcp:"+local)


def readn(sock,n):
    b=b""
    while len(b)<n:
        more=sock.recv(n-len(b))
        if not more:raise EOFError("socket closed early")
        b+=more
    return b


def send_fixture(name,legacy=False):
    tap("电脑传入")
    pin=find(r"^\d{6}$").get("text").encode("ascii")
    blob=("proxies:\n  - {name: "+name+", type: http, server: 127.0.0.1, port: 19851}\n"
          "  - {name: Test-B, type: http, server: 127.0.0.1, port: 19851}\n").encode()
    with forward(18439) as endpoint, socket.create_connection(endpoint,6) as conn:
        if legacy:
            conn.sendall(pin)
            assert readn(conn,1)==b"\x01"
            signature=b""
        else:
            nonce=secrets.token_bytes(16)
            conn.sendall(b"HL11"+nonce)
            nonce+=readn(conn,16)
            assert hmac.compare_digest(readn(conn,32),hmac.digest(pin,b"\x01"+nonce,"sha256"))
            signature=hmac.digest(pin,b"\x02"+nonce+blob,"sha256")
        conn.sendall(struct.pack(">BI",0,len(blob))+signature+blob)
        assert readn(conn,1)==b"\x02"
    find("已保存 2",wait=32)
    tap("回到首页")
    find(name)


class Handler(socketserver.StreamRequestHandler):
    def handle(self):
        self.connection.settimeout(5)
        if not self.rfile.readline().startswith(b"CONNECT example.test:443 "):return
        while self.rfile.readline() not in (b"\r\n",b""):pass
        self.wfile.write(b"HTTP/1.1 200 OK\r\n\r\n")
        if self.rfile.read(4)==b"ping":self.wfile.write(b"pong")


def tunnel():
    with socketserver.TCPServer(("127.0.0.1",0),Handler) as server:
        thread=threading.Thread(target=server.serve_forever,daemon=True)
        thread.start()
        adb("reverse","tcp:19851","tcp:"+str(server.server_address[1]))
        try:
            with forward(17890) as endpoint,socket.create_connection(endpoint,8) as sock:
                sock.sendall(b"CONNECT example.test:443 HTTP/1.1\r\nHost: example.test:443\r\n\r\n")
                with sock.makefile("rb") as r:
                    assert b"200" in r.readline()
                    while r.readline() not in (b"\r\n",b""):pass
                    sock.sendall(b"ping")
                    assert r.read(4)==b"pong"
            print("PASS watch to independent upstream via HTTP CONNECT",flush=True)
        finally:
            adb("reverse","--remove","tcp:19851")
            server.shutdown()


def install(apk):
    assert "Success" in adb("install","--no-incremental","-r",str(apk),timeout=140)
    shell("pm","grant",PKG,"android.permission.POST_NOTIFICATIONS")
    shell("input","keyevent","KEYCODE_WAKEUP")
    for attempt in range(3):
        shell("am","start","-W","-n",PKG+"/.Home")
        try:
            find("导入配置|启动代理",wait=15)
            return
        except AssertionError:
            if attempt==2:raise
            time.sleep(2)


def run(legacy=None):
    check_device()
    if ("package:"+PKG) in shell("pm","list","packages",PKG).splitlines():
        raise RuntimeError("Use a fresh emulator with no installed Huanliu profiles")
    shell("input","keyevent","KEYCODE_WAKEUP")
    if legacy:
        install(legacy)
        tap("导入配置")
        send_fixture("Test-A",legacy=True)
    install(next((ROOT/"build").glob("Huanliu-*-x86_64.apk")))
    if legacy:
        find("Test-A")
        print("PASS upgrade from 1.0",flush=True)
    else:
        tap("导入配置")
        send_fixture("Test-A")
    tap("Test-A")
    tap("收藏 Test-B")
    find("取消收藏 Test-B")
    shell("input","keyevent","4")
    tap("管理配置",scroll=True)
    tap("添加新配置")
    send_fixture("Test-C")
    tap("管理配置",scroll=True)
    tap("配置库")
    tap("配置 1")
    tap("切换到此配置")
    tap("回到首页")
    tap("Test-A")
    find("取消收藏 Test-B")
    print("PASS separate encrypted profiles and stored favourites",flush=True)
    shell("input","keyevent","4")
    tap("启动代理")
    find("停止代理",wait=32)
    tunnel()
    tap("定时停止",scroll=True)
    tap("^1 分钟$")
    find("停止代理")
    time.sleep(62)
    shell("input","keyevent","KEYCODE_WAKEUP")
    shell("am","start","-W","-n",PKG+"/.Home")
    find("启动代理",wait=25)
    assert "libmihomo.so" not in shell("ps","-A"), "proxy process still running"
    print("PASS scheduled stop",flush=True)


if __name__=="__main__":
    flags=argparse.ArgumentParser()
    flags.add_argument("--upgrade-from",type=Path)
    run(flags.parse_args().upgrade_from)
