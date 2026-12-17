"""End-to-end checks on an isolated round Wear OS emulator, using only loopback test data."""
import argparse
import hashlib
import hmac
import http.server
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
    width=int(re.findall(r"\d+",shell("wm","size"))[-1]) if scroll else None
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
                if scroll and bounds(node)[1]>width*.84:
                    break
                return node
        if scroll:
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


def transfer(blob,legacy=False,address=False):
    tap("电脑传入")
    pin=find(r"^\d{6}$").get("text").encode("ascii")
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
            signature=hmac.digest(pin,bytes([2+int(address)])+nonce+blob,"sha256")
        conn.sendall(struct.pack(">BI",int(address),len(blob))+signature+blob)
        assert readn(conn,1)==b"\x02"

def send_fixture(name,legacy=False):
    blob=("proxies:\n  - {name: "+name+", type: http, server: 127.0.0.1, port: 19851}\n"
          "  - {name: Test-B, type: http, server: 127.0.0.1, port: 19851}\n").encode()
    transfer(blob,legacy)
    find("已保存 2",wait=32)
    tap("回到首页")
    find(name)

class Subscription(http.server.BaseHTTPRequestHandler):
    def log_message(self,*args):pass
    def do_GET(self):
        self.server.requests+=1
        payload=(b"proxies:\n  - {name: Test-C, type: http, server: 127.0.0.1, port: 19852}\n"
                 b"  - {name: Test-D, type: http, server: 127.0.0.1, port: 19852}\n")
        self.send_response(200)
        self.send_header("Content-Type","application/yaml")
        self.send_header("Content-Length",str(len(payload)))
        self.end_headers()
        self.wfile.write(payload)

def send_http():
    with http.server.HTTPServer(("127.0.0.1",0),Subscription) as site:
        site.requests=0
        threading.Thread(target=site.serve_forever,daemon=True).start()
        adb("reverse","tcp:19853","tcp:"+str(site.server_address[1]))
        try:
            transfer(b"http://127.0.0.1:19853/fixture",address=True)
            find("明文 HTTP")
            assert site.requests==0
            tap("本次允许",True)
            find("已保存 2",wait=32)
            assert site.requests==1
            tap("回到首页")
            find("Test-C")
            print("PASS cleartext subscription fetched only after confirmation")
        finally:
            adb("reverse","--remove","tcp:19853")
            site.shutdown()


class Handler(socketserver.StreamRequestHandler):
    def handle(self):
        self.connection.settimeout(5)
        if not self.rfile.readline().startswith(b"CONNECT example.test:443 "):return
        while self.rfile.readline() not in (b"\r\n",b""):pass
        self.wfile.write(b"HTTP/1.1 200 OK\r\n\r\n")
        if self.rfile.read(4)==b"ping":self.wfile.write(b"pong")


def tunnel(port=19851):
    with socketserver.TCPServer(("127.0.0.1",0),Handler) as server:
        thread=threading.Thread(target=server.serve_forever,daemon=True)
        thread.start()
        adb("reverse","tcp:"+str(port),"tcp:"+str(server.server_address[1]))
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
            adb("reverse","--remove","tcp:"+str(port))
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
        send_fixture("Test-A",legacy="1.0.0-" in legacy.name)
    version=ET.parse(ROOT/"AndroidManifest.xml").getroot().get("{http://schemas.android.com/apk/res/android}versionName")
    install(ROOT/"build"/f"Huanliu-{version}-x86_64.apk")
    if legacy:
        find("Test-A")
        print("PASS upgrade from",legacy.name,flush=True)
    else:
        tap("导入配置")
        send_fixture("Test-A")
    tap("Test-A")
    tap("收藏 Test-B")
    find("取消收藏 Test-B")
    shell("input","keyevent","4")
    tap("管理配置",scroll=True)
    tap("添加新配置",True)
    send_http()
    tap("管理配置",scroll=True)
    tap("配置库")
    tap("配置 1",True)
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
    tap("^15 分钟$")
    find("停止代理")
    tap("切换配置",scroll=True)
    tap("配置 2",scroll=True)
    tap("切换到此配置",True)
    find("正在使用 配置 2")
    tap("回到首页")
    find("Test-C")
    tunnel(19852)
    tap("节点测速",True)
    tap("测本页 2 个节点")
    find("测速结果")
    find("未连通")
    shell("input","keyevent","4")
    find("停止代理")
    tap("停止 · .*分钟后",scroll=True)
    find("取消定时")
    tap("取消定时")
    print("PASS live switch preserved timer, failed nodes are not ranked as fast")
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
