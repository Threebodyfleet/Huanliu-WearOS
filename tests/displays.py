"""Optional screen sweep on a disposable emulator after tests/watch.py."""
import time
from watch import PKG, check_device, shell, find, bounds, tree

SIZES=[(396,330,"1.3"),(432,340,"1"),(438,340,"1"),(450,320,"1.15"),(480,340,"1"),(498,340,"1.15")]

def check_screens():
    check_device()
    assert "Override" not in shell("wm","size")+shell("wm","density"), "Requires default emulator resolution"
    assert shell("settings","get","global","http_proxy") in ("null",":0")
    previous=shell("settings","get","system","font_scale")
    try:
        for size,density,font in SIZES:
            shell("wm","size",f"{size}x{size}")
            shell("wm","density",str(density))
            shell("settings","put","system","font_scale",font)
            time.sleep(1.2)
            shell("am","start","-W","-n",PKG+"/.Home")
            shell("input","keyevent","KEYCODE_WAKEUP")
            # Return to the top if the preceding watch test scrolled.
            shell("input","swipe",size//2,size//4,size//2,size*4//5,210)
            time.sleep(.45)
            x,y=bounds(find("启动代理"))
            assert abs(x-size/2)<size*.10 and 0<y<size*.80
            assert any("Test-" in n.get("text","") for n in tree().iter("node"))
            for _ in range(3):
                shell("input","rotaryencoder","scroll","--axis","SCROLL,-2")
            if not any("管理配置" in n.get("text","") or "选择节点" in n.get("text","")
                       for n in tree().iter("node")):
                raise AssertionError(f"Rotary scrolling did not reveal actions at {size}")
            print("PASS round display and rotary input",size,density,font,flush=True)
    finally:
        shell("wm","size","reset")
        shell("wm","density","reset")
        if previous=="null":shell("settings","delete","system","font_scale")
        else:shell("settings","put","system","font_scale",previous)

if __name__=="__main__":
    check_screens()
