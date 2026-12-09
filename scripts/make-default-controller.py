import json, copy, uuid, os

SRC = "/data/local/tmp/sukisu-dev/HUI/manager/FCL/src/main/assets/controllers/00000000.json"
OUT = "/data/local/tmp/layout-00000000.json"

with open(SRC, encoding="utf-8") as f:
    data = json.load(f)

groups = data.get("viewGroups") or []
if not groups:
    groups = [{"id": str(uuid.uuid4()), "name": "Default", "visibility": "VISIBLE",
               "viewData": {"buttonList": [], "directionList": []}}]
    data["viewGroups"] = groups

g = groups[0]
vd = g["viewData"]
buttons = vd.setdefault("buttonList", [])

# 拿现有的第一个按钮当骨架，保证字段完整
if not buttons:
    raise SystemExit("模板里没有可复用的按钮骨架")

tmpl = buttons[0]

def make(text, keycode, x, y, size=140):
    b = copy.deepcopy(tmpl)
    b["id"] = str(uuid.uuid4())
    b["text"] = text
    b["style"] = "Default"
    bi = b["baseInfo"]
    bi["visibilityType"] = "ALWAYS"
    bi["xPosition"] = x
    bi["yPosition"] = y
    bi["sizeType"] = "PERCENTAGE"
    bi["absoluteWidth"] = 50
    bi["absoluteHeight"] = 50
    bi["percentageWidth"] = {"reference": "SCREEN_HEIGHT", "size": size}
    bi["percentageHeight"] = {"reference": "SCREEN_HEIGHT", "size": size}
    ev = b["event"]
    ev["pointerFollow"] = False
    ev["Movable"] = False
    for k in ("pressEvent", "longPressEvent", "clickEvent"):
        e = ev.get(k)
        if not e:
            continue
        e["autoKeep"] = False
        e["autoClick"] = False
        e["openMenu"] = False
        e["switchTouchMode"] = False
        e["input"] = False
        e["quickInput"] = False
        e["outputText"] = ""
        e["outputKeycodes"] = []
        e["bindViewGroup"] = []
    # 只有 pressEvent 真正注入按键
    ev["pressEvent"]["outputKeycodes"] = [keycode]
    return b

# Android KeyEvent keycode：W51 A29 S47 D32 SPACE62 SHIFT59 E33 ESC111
layout = [
    ("W", 51,  130, 640, 150),
    ("A", 29,   60, 720, 150),
    ("S", 47,  130, 800, 150),
    ("D", 32,  200, 720, 150),
    ("跳", 62, 830, 780, 165),
    ("潜", 59, 930, 660, 150),
    ("背", 33, 930, 150, 140),
    ("菜单", 111, 60, 150, 130),
]

vd["buttonList"] = [make(*item) for item in layout]

# 视角摇杆：若已有 direction 就沿用，没有则跳过（不臆造字段）
dirs = vd.setdefault("directionList", [])
if dirs:
    d = dirs[0]
    d["baseInfo"]["visibilityType"] = "ALWAYS"
    d["baseInfo"]["xPosition"] = 780
    d["baseInfo"]["yPosition"] = 420

data["name"] = "HCL 默认触控布局"
data["author"] = "青羽 (Huijui)"

os.makedirs(os.path.dirname(OUT), exist_ok=True)
with open(OUT, "w", encoding="utf-8") as f:
    json.dump(data, f, ensure_ascii=False, indent=2)

print("buttons:", len(vd["buttonList"]), "directions:", len(dirs))
print("keys:", [b["event"]["pressEvent"]["outputKeycodes"] for b in vd["buttonList"]])
