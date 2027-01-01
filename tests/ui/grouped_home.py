"""Smoke-test the MyHooks settings and app picker in an Android emulator."""
import re
import subprocess
import sys
import xml.etree.ElementTree as ET


def adb(*args):
    return subprocess.check_output(["adb", *args], text=True)


def screen():
    adb("shell", "uiautomator", "dump", "/data/local/tmp/myhooks-window.xml")
    return ET.fromstring(adb("shell", "cat", "/data/local/tmp/myhooks-window.xml"))


def bounds(node):
    left, top, right, bottom = map(int, re.findall(r"\d+", node.attrib["bounds"]))
    return left, top, right, bottom


def find_text(root, label):
    return next((n for n in root.iter("node") if n.get("text") == label), None)


def tap(node):
    left, top, right, bottom = bounds(node)
    adb("shell", "input", "tap", str((left + right) // 2), str((top + bottom) // 2))


def wait_node(predicate):
    for _ in range(5):
        root = screen()
        node = next((n for n in root.iter("node") if predicate(n)), None)
        if node is not None:
            return node
    raise AssertionError(ET.tostring(root, encoding="unicode"))


def control(name):
    return wait_node(lambda n: n.get("resource-id") == "moe.frisk.myhooks:id/" + name)


def verify_app_picker():
    pkg = "moe.frisk.myhooks"

    def is_app(n):
        return n.get("checkable") == "true" and n.get("content-desc", "").endswith(pkg)

    tap(wait_node(lambda n: n.get("text") == "应用高刷与画质增强"))
    tap(control("app_search"))
    adb("shell", "input", "text", pkg)
    app = wait_node(is_app)
    was_selected = app.get("checked") == "true"
    if not was_selected:
        tap(app)
    tap(control("selected_apps_tab"))
    tap(wait_node(lambda n: is_app(n) and n.get("checked") == "true"))
    control("empty_list")
    tap(control("all_apps_tab"))
    app = wait_node(lambda n: is_app(n) and n.get("checked") == "false")
    if was_selected:
        tap(app)
    tap(control("clear_search"))
    assert control("app_search").get("text") != pkg
    tap(control("back"))
    wait_node(lambda n: n.get("text") == "MyHooks")


adb("install", "-r", sys.argv[1])
adb("shell", "wm", "size", "1080x2400")
adb("shell", "wm", "density", "320")
adb("shell", "am", "start", "-W", "-n", "moe.frisk.myhooks/.MainActivity")
root = screen()
assert find_text(root, "MyHooks") is not None
assert find_text(root, "System") is not None
assert find_text(root, "Apps") is not None
verify_app_picker()
root = screen()


def find_scroll(tree):
    scroll_view = next((n for n in tree.iter("node")
                        if n.get("class") == "android.widget.ScrollView" and n.get("scrollable") == "true"), None)
    if scroll_view is not None:
        return scroll_view
    return next(n for n in tree.iter("node") if n.get("scrollable") == "true")


def swipe_vertical(tree, down=True):
    left, top, right, bottom = bounds(find_scroll(tree))
    x = str((left + right) // 2)
    low = str(bottom - 200)
    mid = str((top + bottom) // 2)
    if down:
        adb("shell", "input", "swipe", x, low, x, mid, "400")
    else:
        adb("shell", "input", "swipe", x, mid, x, low, "400")


tap(wait_node(lambda n: n.get("text") == "Apps"))
root = screen()

saw_youtube = False
saw_unreal = False
for attempt in range(6):
    youtube = find_text(root, "YouTube")
    if youtube is not None and not saw_youtube:
        assert any(n.get("content-desc") == "YouTube" and n.get("checkable") == "true" for n in root.iter("node"))
        tap(youtube)
        for title in ("长按保存图片", "Shorts 相对滑动进度条", "分享完整链接"):
            wait_node(lambda n: n.get("content-desc") == title and n.get("checkable") == "true")
        tap(wait_node(lambda n: n.get("resource-id") == "android:id/button1"))
        wait_node(lambda n: n.get("text") == "MyHooks")
        root = screen()
        saw_youtube = True
    unreal = find_text(root, "Unreal 引擎画质控制")
    if unreal is not None and not saw_unreal:
        tap(unreal)
        for game in ("Fortnite", "怪物猎人：旅人"):
            tap(wait_node(lambda n: n.get("text") == game))
            wait_node(lambda n: n.get("content-desc") == game + "：启用画质控制")
            current = wait_node(lambda n: n.get("content-desc", "").startswith("自定义目标帧率"))
            tap(current)
            wait_node(lambda n: n.get("text") == "自定义目标帧率")
            tap(wait_node(lambda n: n.get("resource-id") == "android:id/button2"))
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        wait_node(lambda n: n.get("text") == "MyHooks")
        root = screen()
        saw_unreal = True
    if saw_youtube and saw_unreal:
        break
    print([(n.get("class"), n.get("text"), n.get("content-desc"), n.get("bounds"))
           for n in root.iter("node") if n.get("text") or n.get("content-desc")], flush=True)
    swipe_vertical(root, down=True)
    root = screen()
assert saw_youtube, "Missing YouTube master switch"
assert saw_unreal, "Missing Unreal game settings"
for attempt in range(6):
    rdp = find_text(root, "RDP")
    if rdp is not None:
        break
    swipe_vertical(root, down=False)
    root = screen()
assert rdp is not None
master = next(n for n in root.iter("node") if n.get("content-desc") == "RDP" and n.get("checkable") == "true")
assert find_text(root, "三指呼出隐藏的悬浮栏，长按音量减切换键盘，横屏可使用刘海区域。") is not None
tap(rdp)
titles = ("会话控件增强", "横屏使用刘海区域")


def switch(title):
    return wait_node(lambda n: n.get("checkable") == "true" and n.get("content-desc") == title)


controls, cutout = [switch(title) for title in titles]
initial = controls.get("checked")
tap(controls)
try:
    assert switch(titles[0]).get("checked") != initial
    assert switch(titles[1]).get("checked") == cutout.get("checked")
finally:
    if switch(titles[0]).get("checked") != initial:
        tap(switch(titles[0]))
assert switch(titles[1]).get("checked") == cutout.get("checked")
tap(wait_node(lambda n: n.get("resource-id") == "android:id/button1"))
wait_node(lambda n: n.get("text") == "MyHooks")
assert find_text(screen(), titles[0]) is None
tap(switch("RDP"))
try:
    assert switch("RDP").get("checked") != master.get("checked")
    tap(find_text(screen(), "RDP"))
    assert switch(titles[0]).get("checked") == initial
    assert switch(titles[1]).get("checked") == cutout.get("checked")
finally:
    if find_text(screen(), titles[0]) is not None:
        tap(wait_node(lambda n: n.get("resource-id") == "android:id/button1"))
    if switch("RDP").get("checked") != master.get("checked"):
        tap(switch("RDP"))
print("Grouped home, RDP master switch, dialog and independent switches verified")
