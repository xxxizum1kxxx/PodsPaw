"""Navigation & general actions."""
import math

from geom import *
from knock import around, band, cut, fill_region
from registry import F, FS, S, icon
from shapely.geometry import Polygon, box
from shapely.ops import unary_union


# ---------------------------------------------------------------- home

def _home_path():
    # one continuous line: bottom edge -> walls -> roof -> door notch
    pts = [
        (14.25, 20.0),  # door right foot
        (20.0, 20.0),
        (20.0, 10.2),
        (12.0, 3.7),
        (4.0, 10.2),
        (4.0, 20.0),
        (9.75, 20.0),  # door left foot
    ]
    radii = [0, 2.6, 1.7, 2.3, 1.7, 2.6, 0]
    p = rounded_polyline(pts, radii)
    # door arch back to the start
    p += [L(9.75, 16.4)]
    p += arc_cmds(12.0, 16.4, 2.25, 180, 360, move=False)
    p += [L(14.25, 20.0), Z]
    return p


@icon("home", "nav", "主页", replaces=["Icons.Filled.Home"])
def _():
    return [S(_home_path())]


@icon("home_filled", "nav", "主页（选中）", replaces=["Icons.Filled.Home"])
def _():
    return [FS(_home_path())]


# ---------------------------------------------------------------- library (a record sleeve in front of the stack)

FRONT = (7.75, 3.75, 12.5, 12.5)


def _library_back():
    back = squircle(3.75, 7.75, 12.5, 12.5, r=3.3, s=0.6)
    region = unary_union([box(-5, -5, 30, 9.9), box(14.1, -5, 30, 30)])
    return cut(back, region)


@icon("library", "nav", "资料库", replaces=["Icons.Filled.LibraryMusic", "Icons.Rounded.LibraryMusic"])
def _():
    x, y, w, h = FRONT
    return [
        S(squircle(x, y, w, h, r=3.3, s=0.6)),
        S(circle(x + w / 2, y + h / 2, 2.9)),
        S(_library_back()),
    ]


@icon("library_filled", "nav", "资料库（选中）", replaces=["Icons.Filled.LibraryMusic"])
def _():
    x, y, w, h = FRONT
    cx, cy = x + w / 2, y + h / 2
    body = squircle(x - 0.75, y - 0.75, w + 1.5, h + 1.5, r=4.05, s=0.6)
    return [
        F(body + circle(cx, cy, 3.65, ccw=True) + circle(cx, cy, 1.05), rule="evenodd"),
        S(_library_back()),
    ]


# ---------------------------------------------------------------- search

@icon("search", "nav", "搜索", replaces=["Icons.Rounded.Search", "Icons.Filled.Search"])
def _():
    cx = cy = 10.6
    r = 6.1
    a = pt_on(cx, cy, r, 45)
    return [S(circle(cx, cy, r)), S(line(a[0], a[1], 19.5, 19.5))]


# ---------------------------------------------------------------- settings (8 soft teeth)

def _gear(rm=7.4, amp=1.08, k=2.1, teeth=8, n=12):
    pts = []
    total = teeth * n
    for i in range(total):
        th = 2 * math.pi * i / total - math.pi / 2 + math.pi / teeth
        g = math.tanh(k * math.cos(teeth * th)) / math.tanh(k)
        r = rm + amp * g
        pts.append((12 + r * math.cos(th), 12 + r * math.sin(th)))
    return smooth_closed(pts)


@icon("settings", "nav", "设置", replaces=["Icons.Filled.Settings"])
def _():
    return [S(_gear()), S(circle(12, 12, 2.7))]


# ---------------------------------------------------------------- arrows & chevrons

@icon("back", "nav", "返回", replaces=["Icons.AutoMirrored.Filled.ArrowBack", "Icons.AutoMirrored.Rounded.ArrowBack"])
def _():
    return [S(line(19.5, 12, 4.75, 12)), S(polyline([(10.6, 6.15), (4.75, 12), (10.6, 17.85)]))]


@icon("close", "nav", "关闭 / 清除", replaces=["Icons.Rounded.Close", "Icons.Filled.Clear"])
def _():
    return [S(line(6.25, 6.25, 17.75, 17.75)), S(line(17.75, 6.25, 6.25, 17.75))]


def _chev_down():
    return polyline([(7.5, 9.9), (12, 14.4), (16.5, 9.9)])


@icon("chevron_down", "nav", "展开", replaces=["Icons.Rounded.KeyboardArrowDown", "Icons.Filled.KeyboardArrowDown", "Icons.Rounded.ExpandMore"])
def _():
    return [S(_chev_down())]


@icon("chevron_up", "nav", "收起", replaces=["Icons.Filled.KeyboardArrowUp"])
def _():
    return [S(mirror_y(_chev_down()))]


@icon("chevron_right", "nav", "进入", replaces=["Icons.Rounded.ChevronRight", "Icons.AutoMirrored.Rounded.KeyboardArrowRight"])
def _():
    return [S(rotate(_chev_down(), -90))]


@icon("chevron_left", "nav", "后退一级")
def _():
    return [S(rotate(_chev_down(), 90))]


@icon("unfold_more", "nav", "展开控件", replaces=["Icons.Rounded.UnfoldMore"])
def _():
    return [S(polyline([(8, 9.1), (12, 5.1), (16, 9.1)])), S(polyline([(8, 14.9), (12, 18.9), (16, 14.9)]))]


@icon("unfold_less", "nav", "收起控件", replaces=["Icons.Rounded.UnfoldLess"])
def _():
    return [S(polyline([(8, 4.9), (12, 8.9), (16, 4.9)])), S(polyline([(8, 19.1), (12, 15.1), (16, 19.1)]))]


@icon("more_vertical", "nav", "更多（竖）", replaces=["Icons.Rounded.MoreVert", "Icons.Filled.MoreVert"])
def _():
    return [F(join(circle(12, 6, 1.4), circle(12, 12, 1.4), circle(12, 18, 1.4)))]


@icon("more_horizontal", "nav", "更多（横）")
def _():
    return [F(join(circle(6, 12, 1.4), circle(12, 12, 1.4), circle(18, 12, 1.4)))]


@icon("add", "nav", "添加", replaces=["Icons.Rounded.Add", "Icons.Filled.Add"])
def _():
    return [S(line(12, 5, 12, 19)), S(line(5, 12, 19, 12))]


@icon("check", "nav", "确认 / 已选", replaces=["Icons.Rounded.Check", "Icons.Filled.Check"])
def _():
    return [S(polyline([(5.75, 12.4), (9.55, 16.2), (18.25, 7.5)]))]


@icon("drag_handle", "nav", "拖动手柄", replaces=["Icons.Filled.DragHandle"])
def _():
    return [S(line(5, 9.5, 19, 9.5)), S(line(5, 14.5, 19, 14.5))]


# ---------------------------------------------------------------- edit / delete / share / refresh / launch

OPEN_GAP = 3.95  # cast's wave spacing: how far a container stops short of what leaves it

def _pencil(tip=(4.4, 19.6), length=18.5, width=4.3, cone=4.1, eraser=3.4):
    ux, uy = 1 / math.sqrt(2), -1 / math.sqrt(2)  # along the pencil, towards top-right
    nx, ny = 1 / math.sqrt(2), 1 / math.sqrt(2)   # across the pencil
    tx, ty = tip
    bx, by = tx + ux * cone, ty + uy * cone
    ex, ey = tx + ux * (length - width / 2), ty + uy * (length - width / 2)
    hw = width / 2
    b1 = (bx + nx * hw, by + ny * hw)
    b2 = (bx - nx * hw, by - ny * hw)
    e1 = (ex + nx * hw, ey + ny * hw)
    e2 = (ex - nx * hw, ey - ny * hw)
    ang = math.degrees(math.atan2(ny, nx))  # direction of +n
    body = rounded_polyline([(tx, ty), b1, e1], [0, 0.9, 0])
    # rounded end cap from e1 around to e2
    body += arc_cmds(ex, ey, hw, ang, ang - 180, move=False)
    tail = rounded_polyline([e2, b2, (tx, ty)], [0, 0.9, 0])
    body += tail[1:]
    body += [Z]
    # soften the very tip with a tiny fillet by pulling the join (stroke join already rounds it)
    k = length - width / 2 - eraser
    kx, ky = tx + ux * k, ty + uy * k
    er = line(kx + nx * hw, ky + ny * hw, kx - nx * hw, ky - ny * hw)
    return body, er


@icon("edit", "nav", "编辑", replaces=["Icons.Filled.Edit"])
def _():
    body, er = _pencil()
    return [S(body), S(er)]


def _bin():
    lid = line(4.5, 6.6, 19.5, 6.6)
    handle = rounded_polyline([(9.35, 6.6), (9.35, 4.0), (14.65, 4.0), (14.65, 6.6)], [0, 1.1, 1.1, 0])
    body = rounded_polyline([(6.1, 6.6), (6.95, 20.0), (17.05, 20.0), (17.9, 6.6)], [0, 2.4, 2.4, 0])
    return [S(lid), S(handle), S(body)]


@icon("delete", "nav", "删除", replaces=["Icons.Rounded.Delete", "Icons.Filled.Delete"])
def _():
    return _bin() + [S(line(10.1, 10.4, 10.1, 16.2)), S(line(13.9, 10.4, 13.9, 16.2))]


@icon("share", "nav", "分享", replaces=["Icons.Rounded.IosShare"])
def _():
    tray = squircle(4.75, 9.4, 14.5, 10.85, r=3.3, s=0.6)
    # The opening rule shared with launch and cast: one side opens wide past its corner,
    # the other junction only opens by the cast waves' spacing (3.95 centre to centre).
    tray = cut(tray, unary_union([box(0, 5, 12 + OPEN_GAP, 12.6), box(12 + OPEN_GAP, 5, 21, 9.95)]))
    return [S(tray), S(line(12, 14.6, 12, 3.75)), S(polyline([(8.4, 7.35), (12, 3.75), (15.6, 7.35)]))]


# Drawn like replay, mirrored: a clockwise loop from 3 o'clock round to the top, a short
# straight tail, then a symmetric chevron pointing right (12-04: the old square corner head
# read as a bracket and blurred at 18-20 px).
REFRESH = dict(cx=12.0, cy=12.5, r=6.75)


@icon("refresh", "nav", "刷新 / 重新扫描", replaces=["Icons.Rounded.Refresh"])
def _():
    g = REFRESH
    loop = arc(g["cx"], g["cy"], g["r"], 0, 270) + [L(15.4, 5.75)]
    return [S(loop), S(polyline([(13, 3.35), (15.4, 5.75), (13, 8.15)]))]


@icon("undo", "nav", "撤销", replaces=["Icons.AutoMirrored.Rounded.Undo"])
def _():
    # tail -> round the right side, counter-clockwise -> along the top into a 9 x 4.5 chevron head
    hook = [M(8.75, 19.15), L(14.5, 19.15)] + arc_cmds(14.5, 14.25, 4.9, 90, -90, move=False) + [L(4.75, 9.35)]
    return [S(hook), S(polyline([(9.25, 4.85), (4.75, 9.35), (9.25, 13.85)]))]


def _corner_arrow(x0, y0, x1, y1, head=4.6):
    """A diagonal from (x0, y0) to (x1, y1) ending in launch's square corner head."""
    sx = 1 if x1 > x0 else -1
    sy = 1 if y1 > y0 else -1
    return [S(line(x0, y0, x1, y1)), S(polyline([(x1 - sx * head, y1), (x1, y1), (x1, y1 - sy * head)]))]


@icon("open_in_full", "nav", "展开到全屏", replaces=["Icons.Rounded.OpenInFull"])
def _():
    # two diagonals leaving the centre for the far corners
    return _corner_arrow(13.6, 10.4, 19.25, 4.75) + _corner_arrow(10.4, 13.6, 4.75, 19.25)


@icon("close_fullscreen", "nav", "退出全屏", replaces=["Icons.Rounded.CloseFullscreen"])
def _():
    # the same diagonals, heads turned in toward the centre
    return _corner_arrow(19.25, 4.75, 13.6, 10.4) + _corner_arrow(4.75, 19.25, 10.4, 13.6)


@icon("launch", "nav", "在外部打开", replaces=["Icons.Filled.Launch"])
def _():
    boxp = squircle(4.5, 4.5, 15, 15, r=3.7, s=0.6)
    # top edge and top-left corner open wide; the right wall stops a wave spacing below the head
    boxp = cut(boxp, unary_union([box(-1, -1, 30, 7.0), box(-1, -1, 7.5, 8.6), box(16.5, -1, 30, 10.1 + OPEN_GAP)]))
    return [S(boxp), S(line(12.1, 11.9, 19.4, 4.6)), S(polyline([(13.9, 4.6), (19.4, 4.6), (19.4, 10.1)]))]


# ---------------------------------------------------------------- info / error / visibility

@icon("info", "nav", "信息", replaces=["Icons.Rounded.Info"])
def _():
    return [S(circle(12, 12, 8.5)), S(line(12, 11.2, 12, 16.2)), F(circle(12, 8.1, 0.95))]


@icon("error", "nav", "错误", replaces=["Icons.Rounded.ErrorOutline", "Icons.Filled.ErrorOutline"])
def _():
    return [S(circle(12, 12, 8.5)), S(line(12, 7.6, 12, 12.6)), F(circle(12, 15.95, 0.95))]


@icon("error_filled", "nav", "错误（实心）", replaces=["Icons.Rounded.Error"])
def _():
    d = circle(12, 12, 9.25) + capsule(12, 7.6, 12, 12.6, 0.8) + circle(12, 15.95, 1.0)
    return [F(d, rule="evenodd")]


def _eye():
    return [
        M(2.9, 12),
        C(4.9, 8.15, 8.15, 5.9, 12, 5.9),
        C(15.85, 5.9, 19.1, 8.15, 21.1, 12),
        C(19.1, 15.85, 15.85, 18.1, 12, 18.1),
        C(8.15, 18.1, 4.9, 15.85, 2.9, 12),
        Z,
    ]


@icon("visibility", "nav", "显示", replaces=["Icons.Rounded.Visibility"])
def _():
    return [S(_eye()), S(circle(12, 12, 3.1))]


@icon("visibility_off", "nav", "隐藏", replaces=["Icons.Rounded.VisibilityOff"])
def _():
    slash = (4.6, 3.9, 19.4, 20.1)
    gap = band(*slash, 0.75 + 1.1, extend=0.0)
    eye = cut(_eye(), gap)
    pupil = cut(circle(12, 12, 3.1), gap)
    return [S(eye), S(pupil), S(line(*slash))]


@icon("code", "nav", "代码 / 开发者", replaces=["Icons.Rounded.Code"])
def _():
    return [S(polyline([(8.1, 7.6), (3.75, 12), (8.1, 16.4)])), S(polyline([(15.9, 7.6), (20.25, 12), (15.9, 16.4)])), S(line(13.4, 5.6, 10.6, 18.4))]


@icon("send", "nav", "发送", replaces=["Icons.AutoMirrored.Rounded.Send"])
def _():
    plane = rounded_poly([(4.3, 4.9), (20.6, 12.0), (4.3, 19.1), (6.95, 12.0)], [1.4, 1.3, 1.4, 0.6])
    return [S(plane), S(line(6.95, 12.0, 11.6, 12.0))]


# ---------------------------------------------------------------- from the Paw apps


@icon("menu", "nav", "菜单", replaces=["Icons.Rounded.Menu"])
def _():
    return [S(line(5, 7.5, 19, 7.5)), S(line(5, 12, 19, 12)), S(line(5, 16.5, 13, 16.5))]


@icon("up", "nav", "置顶 / 回到顶部", replaces=["Icons.Rounded.ArrowUpward"])
def _():
    return [S(line(12, 19.5, 12, 4.75)), S(polyline([(6.15, 10.6), (12, 4.75), (17.85, 10.6)]))]


@icon("north_west", "nav", "填入（左上箭头）", replaces=["Icons.Rounded.NorthWest"])
def _():
    return [S(line(17.5, 17.5, 7, 7)), S(polyline([(7, 15), (7, 7), (15, 7)]))]


@icon("delete_sweep", "nav", "清空", replaces=["Icons.Rounded.DeleteSweep"])
def _():
    return _bin() + [S(line(9.6, 12.6, 14.4, 12.6))]


@icon("block", "nav", "拉黑 / 屏蔽", replaces=["Icons.Rounded.Block"])
def _():
    return [S(circle(12, 12, 8.5)), S(line(*pt_on(12, 12, 8.5, 225), *pt_on(12, 12, 8.5, 45)))]


@icon("check_box", "nav", "多选", replaces=["Icons.Rounded.CheckBox"])
def _():
    return [S(squircle(4, 4, 16, 16, r=4.0, s=0.6)), S(polyline([(8.5, 12.3), (10.9, 14.7), (15.5, 9.5)]))]


@icon("check_circle", "nav", "认证 / 已完成", replaces=["Icons.Rounded.CheckCircle"])
def _():
    return [S(circle(12, 12, 8.5)), S(polyline([(8.5, 12.2), (10.9, 14.5), (15.5, 9.8)]))]


@icon("link", "nav", "链接", replaces=["Icons.Rounded.Link"])
def _():
    return [
        S(parse_d("M10.25 7.75 L8 7.75 C5.653 7.75 3.75 9.653 3.75 12 C3.75 14.347 5.653 16.25 8 16.25 L10.25 16.25")),
        S(parse_d("M13.75 7.75 L16 7.75 C18.347 7.75 20.25 9.653 20.25 12 C20.25 14.347 18.347 16.25 16 16.25 L13.75 16.25")),
        S(line(8.75, 12, 15.25, 12)),
    ]


@icon("logout", "nav", "退出登录", replaces=["Icons.AutoMirrored.Rounded.Logout"])
def _():
    # a door frame open on the right: a container cut short of its right side
    frame = cut(squircle_box(4.75, 4.25, 16, 19.75, 3.8), box(10.25, -1, 30, 30))
    return [S(frame), S(line(10.25, 12, 19.75, 12)), S(polyline([(16.25, 8.5), (19.75, 12), (16.25, 15.5)]))]


@icon("lock", "nav", "隐私 / 锁", replaces=["Icons.Rounded.Lock"])
def _():
    shackle = [M(8.25, 10), L(8.25, 7.75)] + arc_cmds(12, 7.75, 3.75, 180, 360, move=False) + [L(15.75, 10)]
    return [S(squircle_box(5.25, 10, 18.75, 20.25, 4.1)), S(shackle), S(line(12, 14.15, 12, 16.1))]


@icon("bell", "nav", "通知", replaces=["Icons.Rounded.Notifications"])
def _():
    dome = [M(6.25, 16.75), L(6.25, 10.6)] + arc_cmds(12, 10.6, 5.75, 180, 360, move=False) + [L(17.75, 16.75)]
    clapper = parse_d("M10.1 19.55 C10.5 20.15 11.2 20.5 12 20.5 C12.8 20.5 13.5 20.15 13.9 19.55")
    return [S(dome), S(line(4.75, 16.75, 19.25, 16.75)), S(line(12, 3.25, 12, 4.85)), S(clapper)]


@icon("history", "nav", "历史记录", replaces=["Icons.Rounded.History"])
def _():
    # a clock face that winds back into an arrowhead at about ten o'clock
    face = arc(12.5, 12, 7.75, 180, -150.3)
    return [S(face), S(polyline([(5.35, 4.85), (5.8, 8.18), (9.1, 7.65)])), S(polyline([(12.4, 8.4), (12.4, 12.35), (15, 13.95)]))]


@icon("qr", "nav", "二维码", replaces=["Icons.Rounded.QrCode"])
def _():
    finders = [S(squircle_box(x, y, x + 6.5, y + 6.5, 2.5)) for x, y in ((3.75, 3.75), (13.75, 3.75), (3.75, 13.75))]
    dots = [(7, 7), (17, 7), (7, 17), (14.6, 14.6), (19.4, 14.6), (17, 17), (14.6, 19.4), (19.4, 19.4)]
    return finders + [F(join(*(circle(x, y, 0.95) for x, y in dots)))]


def _pin_body():
    return [M(10, 4.5), L(10, 10), L(7, 13.5), L(17, 13.5), L(14, 10), L(14, 4.5)]


@icon("pin", "nav", "置顶 / 固定", replaces=["Icons.Rounded.PushPin"])
def _():
    return [S(line(9, 4.5, 15, 4.5)), S(_pin_body()), S(line(12, 13.5, 12, 19.5))]


@icon("pin_filled", "nav", "已置顶", replaces=["Icons.Filled.PushPin"])
def _():
    return [S(line(9, 4.5, 15, 4.5)), FS(_pin_body() + [Z]), S(line(12, 13.5, 12, 19.5))]
