"""Affiches Google Play de Filezz : le dossier de l'icône, avec un onglet qui avance d'une affiche à l'autre, et l'écran
de l'app glissé dedans. Python + Playwright (Chrome) + Pillow.

python3 gen.py <captures téléphone> <captures TV> <sortie> [langues séparées par des virgules]"""
import html, json, os, sys
from PIL import Image
from playwright.sync_api import sync_playwright

HERE = os.path.dirname(os.path.abspath(__file__))
MAIN = os.path.join(HERE, "..", "..", "app", "src", "main")
CAP = json.load(open(os.path.join(HERE, "captions.json"), encoding="utf-8"))
PHONE, TV, OUT = (os.path.abspath(a) for a in sys.argv[1:4])
LANGS = sys.argv[4].split(",") if len(sys.argv) > 4 else list(CAP)
F = "file://" + os.path.join(HERE, "fonts")
RES = "file://" + os.path.abspath(os.path.join(MAIN, "res", "font"))

BLUE, ORANGE, INK, ICE, PEACH = "#2B59FF", "#F26B1D", "#0F1218", "#E7EDFF", "#FFEDE2"
# Couleur du dossier -> (dos, rabat avant, encre de l'onglet)
FOLDER = {"orange": (ORANGE, "#FF8A44", INK), "blue": (BLUE, "#4E75FF", "#FFFFFF"), "ice": ("#C3D0FF", "#DCE4FF", INK), "peach": ("#FFC8A6", "#FFDCC6", INK)}
ICONS = {
    "Accueil": ["M4 10.5L12 4l8 6.5V19a1 1 0 0 1-1 1h-4.5v-6h-5v6H5a1 1 0 0 1-1-1z"],
    "Transfert": ["M2.5 9a14 14 0 0 1 19 0", "M5.5 12.5a9.5 9.5 0 0 1 13 0", "M8.5 16a5 5 0 0 1 7 0", "M12 19.5h.01"],
    "TV": ["M3 5h18v12H3z", "M8 21h8", "M12 17v4"],
    "Fichiers": ["M3 7.5A2.5 2.5 0 0 1 5.5 5h3.6a2 2 0 0 1 1.6.8l1 1.4a2 2 0 0 0 1.6.8h5.2A2.5 2.5 0 0 1 21 10.5v6a2.5 2.5 0 0 1-2.5 2.5h-13A2.5 2.5 0 0 1 3 16.5z"],
    "Connexions": ["M4 4h16a1 1 0 0 1 1 1v8a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1z", "M12 14v6", "M5 20h14"],
    "Sauvegarde": ["M4 12a8 8 0 1 0 2.4-5.7", "M4 4v4h4", "M12 16V9", "M9 12l3-3 3 3"],
    "Coffre": ["M6 11h12a1 1 0 0 1 1 1v8a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1v-8a1 1 0 0 1 1-1z", "M8 11V8a4 4 0 0 1 8 0v3"],
    "Analyse": ["M12 3a9 9 0 1 0 9 9h-9z", "M15 3.3A9 9 0 0 1 20.7 9H15z"],
    "Télécommande": ["M8 3h8a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z", "M12 10a2 2 0 1 0 0-4 2 2 0 0 0 0 4z", "M10 14h.01M14 14h.01M10 17h.01M14 17h.01"],
}
# légende, capture, fond, encre du titre, dossier, onglet (section de l'app), carte soulevée : None ou
# (« first » / « tall », agrandissement, part de l'agrandissement qui déborde vers le haut)
PHONES = [
    ("home", "1-home", BLUE, "#FFFFFF", "orange", "Accueil", ("first", 1.27, .5)),
    ("pc", "3-transfer", ICE, INK, "blue", "Transfert", ("first", 1.21, .3)),
    ("tv", "7-remote", INK, "#FFFFFF", "orange", "TV", None),
    ("select", "2-selection", ORANGE, INK, "peach", "Fichiers", None),
    ("servers", "5-connections", BLUE, "#FFFFFF", "ice", "Connexions", ("tall", 1.24, .5)),
    ("backup", "8-backup", PEACH, INK, "orange", "Sauvegarde", ("first", 1.27, .5)),
    ("vault", "6-vault", INK, "#FFFFFF", "blue", "Coffre", None),
    ("space", "4-analysis", ICE, INK, "orange", "Analyse", ("first", 1.18, .1)),
]
TVS = [
    ("tv-home", "1-home", BLUE, "#FFFFFF", "orange", "Accueil"),
    ("tv-panes", "2-dual-pane", ICE, INK, "blue", "Fichiers"),
    ("tv-send", "3-transfer", ORANGE, INK, "peach", "Transfert"),
    ("tv-pair", "4-pairing", INK, "#FFFFFF", "orange", "Télécommande"),
]

CSS = f"""
@font-face{{font-family:SG;src:url({RES}/spacegrotesk_bold.ttf);font-weight:700}}
@font-face{{font-family:SG;src:url({RES}/spacegrotesk_semibold.ttf);font-weight:600}}
@font-face{{font-family:CY;src:url({F}/inter-cyrillic-700-normal.woff2);font-weight:700;unicode-range:U+0301,U+0400-045F,U+0490-0491,U+04B0-04B1,U+2116}}
@font-face{{font-family:CY;src:url({F}/inter-cyrillic-600-normal.woff2);font-weight:600;unicode-range:U+0301,U+0400-045F,U+0490-0491,U+04B0-04B1,U+2116}}
@font-face{{font-family:CY;src:url({RES}/inter_bold.ttf);font-weight:700;unicode-range:U+0000-00FF,U+2000-206F}}
@font-face{{font-family:CY;src:url({RES}/inter_semibold.ttf);font-weight:600;unicode-range:U+0000-00FF,U+2000-206F}}
@font-face{{font-family:AR;src:url({F}/readex-pro-arabic-700-normal.woff2);font-weight:700;unicode-range:U+0600-06FF,U+200C-200E}}
@font-face{{font-family:AR;src:url({F}/readex-pro-arabic-600-normal.woff2);font-weight:600;unicode-range:U+0600-06FF,U+200C-200E}}
*{{margin:0;box-sizing:border-box}}
.p{{position:relative;overflow:hidden}}
.t{{font-family:SG,sans-serif;font-weight:700;letter-spacing:-.025em;line-height:1.04;text-wrap:balance}}
[lang=ru] .t{{font-family:CY;letter-spacing:-.035em;line-height:1.08}}
[lang=ar] .t{{font-family:AR,SG;letter-spacing:0;line-height:1.25}}
.l{{font-family:SG,sans-serif;font-weight:600;letter-spacing:-.01em;white-space:nowrap}}
[lang=ru] .l{{font-family:CY}} [lang=ar] .l{{font-family:AR,SG;letter-spacing:0}}
.a{{position:absolute}}
"""


def tr(lang, key):
    if lang == "fr" or key == "TV":
        return {"tr": "TV", "ru": "ТВ", "ar": "التلفاز", "es": "Tele", "nl": "Tv"}.get(lang, "TV") if key == "TV" else key
    return json.load(open(os.path.join(MAIN, "resources", "i18n", f"{lang}.json"), encoding="utf-8"))[key]


def txt(s):
    """Échappe et garde « Wi-Fi » et les noms latins d'un seul tenant, aussi en arabe."""
    out = html.escape(s)
    for w in ("Wi-Fi", "Nextcloud", "NAS", "Filezz"):
        out = out.replace(w, f'<bdi style="white-space:nowrap">{w}</bdi>')
    return out


def icon(name, size, color, w=2):
    return (f'<svg width="{size}" height="{size}" viewBox="0 0 24 24" fill="none" stroke="{color}" stroke-width="{w}" stroke-linecap="round" stroke-linejoin="round">'
            + "".join(f'<path d="{d}"/>' for d in ICONS[name]) + "</svg>")


def folder_path(w, h, tx, tw, th, r):
    """Contour du dossier de l'icône, onglet de largeur tw posé en tx (pente douce des deux côtés)."""
    s = th * .62
    left = f"M0 {th + r}Q0 {th} {r} {th}H{tx - s}C{tx - s * .35} {th} {tx - s * .45} 0 {tx + s * .5} 0" if tx > r + s else f"M0 {r}Q0 0 {r} 0"
    e = tx + tw
    right = f"H{e - s * .5}C{e + s * .45} 0 {e + s * .35} {th} {e + s} {th}H{w - r}Q{w} {th} {w} {th + r}V{h}H0Z" if e < w - r - s else f"H{w - r}Q{w} 0 {w} {r}V{h}H0Z"
    return left + right


def cards(path):
    """Cartes blanches de l'écran, de haut en bas : (y0, y1). Repérées à 26 dp du bord, où rien n'est écrit."""
    im = Image.open(path).convert("RGB")
    x = round(im.width * 26 / 411.4)
    col = [im.getpixel((x, y)) for y in range(im.height)]
    out, start = [], None
    for y, c in enumerate(col + [(0, 0, 0)]):
        white = min(c) >= 254
        if white and start is None: start = y
        if not white and start is not None:
            if y - start > 150: out.append((start, y))
            start = None
    # le coin arrondi retire quelques pixels à ces 26 dp : on va chercher le bord de la carte au milieu
    mid, res = im.width // 2, []
    for a, b in out:
        while a > 0 and min(im.getpixel((mid, a - 1))) >= 254: a -= 1
        while b < im.height and min(im.getpixel((mid, b))) >= 254: b += 1
        res.append((a, b))
    return res


def lifted(src, lift, px, py, scale, tmp, W):
    """Carte découpée dans la capture, agrandie sur place : elle dépasse du téléphone. Rien n'est redessiné."""
    which, zoom, up = lift
    im = Image.open(src).convert("RGB")
    cs = [c for c in cards(src) if c[1] < im.height * .86]
    if not cs: return ""
    c = max(cs, key=lambda c: c[1] - c[0]) if which == "tall" else cs[0]
    x0 = round(im.width * 20 / 411.4) + 2
    x1 = im.width - x0
    crop = im.crop((x0, c[0], x1, c[1]))
    crop.save(tmp)
    k = scale * zoom
    w, h = (x1 - x0) * k, (c[1] - c[0]) * k
    top = py + c[0] * scale - (c[1] - c[0]) * scale * (zoom - 1) * up
    r = im.width * 20 / 411.4 * k
    return (f'<img class="a" src="file://{tmp}" style="left:{(W - w) / 2:.1f}px;top:{top:.1f}px;width:{w:.1f}px;height:{h:.1f}px;border-radius:{r:.1f}px;'
            f'box-shadow:0 34px 70px rgba(15,18,24,.30),0 6px 16px rgba(15,18,24,.12)">')


def device(src, x, y, w, frame, pad=14, radius=66):
    im = Image.open(src)
    h = w * im.height / im.width
    return (f'<div class="a" style="left:{x - pad}px;top:{y - pad}px;width:{w + 2 * pad}px;height:{h + 2 * pad:.1f}px;border-radius:{radius}px;background:{frame};box-shadow:0 0 0 2px rgba(255,255,255,.10) inset,0 26px 70px rgba(15,18,24,.34)">'
            f'<img src="file://{src}" style="display:block;margin:{pad}px;width:{w}px;height:{h:.1f}px;border-radius:{radius - pad}px"></div>')


def tab(lang, key, color, x, y, w, h, size, rtl, W):
    side = f"right:{W - x - w}px" if rtl else f"left:{x}px"
    return (f'<div class="a l" style="{side};top:{y}px;width:{w}px;height:{h}px;display:flex;align-items:center;justify-content:center;gap:{size * .34:.0f}px;font-size:{size}px;color:{color}">'
            f'{icon(key, round(size * 1.12), color, 2.1)}<span>{html.escape(tr(lang, key))}</span></div>')


def page(lang, w, h, body):
    d = "rtl" if lang == "ar" else "ltr"
    # Le titre se réduit jusqu'à tenir dans sa boîte ; la largeur des mots de l'onglet règle celle de l'onglet (voir tabw).
    fit = ("document.fonts.ready.then(()=>{document.querySelectorAll('[data-max]').forEach(e=>{let s=parseFloat(getComputedStyle(e).fontSize);"
           "while((e.scrollHeight>+e.dataset.max||e.scrollWidth>e.clientWidth+1)&&s>30){s-=2;e.style.fontSize=s+'px'}});document.body.dataset.ok=1})")
    return (f'<!doctype html><html lang="{lang}" dir="{d}"><meta charset="utf-8"><style>{CSS}</style><body>'
            f'<div class="p" style="width:{w}px;height:{h}px">{body}</div><script>{fit}</script></body></html>')


def tabw(lang, key, size):
    """Largeur de l'onglet d'après le mot (approximation large, le texte est centré)."""
    s = tr(lang, key)
    return round(size * (1.12 + .34) + len(s) * size * (.62 if lang == "ru" else .56) + size * 2.6)


def phone(lang, i, spec, tmp):
    cap, shot, bg, ink, fold, key, lift = spec
    W, H, rtl = 1080, 1920, lang == "ar"
    src = f"{PHONE}/{lang}/{shot}.png"
    back, front, tink = FOLDER[fold]
    fy, th, size = 446, 92, 40
    tw = min(tabw(lang, key, size), 640)
    x0, x1 = 40, W - 40 - tw
    tx = round(x0 + (x1 - x0) * i / 7)
    if tx < 130: tx = 0
    if tx + tw > W - 130: tx = W - tw
    if rtl: tx = W - tw - tx
    frame = "#2B313D" if bg == INK else INK
    body = f'<div class="a" style="inset:0;background:{bg}"></div>'
    body += f'<h1 class="a t" data-max="300" style="left:76px;right:76px;top:92px;font-size:100px;color:{ink}">{txt(CAP[lang][cap])}</h1>'
    body += (f'<svg class="a" style="left:0;top:{fy}px" width="{W}" height="{H - fy}"><path d="{folder_path(W, H - fy, tx, tw, th, 56)}" fill="{back}"/></svg>')
    body += tab(lang, key, tink, tx, fy + 4, tw, th, size, rtl, W)
    if cap == "tv":
        # La TV, son vrai écran, et le téléphone en télécommande devant.
        t = f"{TV}/{lang}/2-dual-pane.png"
        tvw = 968; tvh = tvw * 9 / 16; tvx = (W - tvw) / 2; tvy = fy + th + 52
        body += (f'<div class="a" style="left:{tvx - 14}px;top:{tvy - 14}px;width:{tvw + 28}px;height:{tvh + 28}px;border-radius:26px;background:{INK};box-shadow:0 30px 70px rgba(15,18,24,.36)">'
                 f'<img src="file://{t}" style="display:block;margin:14px;width:{tvw}px;height:{tvh}px;border-radius:14px"></div>')
        body += f'<div class="a" style="left:{W / 2 - 70}px;top:{tvy + tvh + 14}px;width:140px;height:34px;background:{INK}"></div><div class="a" style="left:{W / 2 - 230}px;top:{tvy + tvh + 46}px;width:460px;height:16px;border-radius:8px;background:{INK}"></div>'
        pw = 560
        body += device(src, (W - pw) / 2, tvy + tvh - 60, pw, INK, 12, 54)
    else:
        pw = 772; py = fy + th + 66; px = (W - pw) / 2; k = pw / Image.open(src).width
        body += device(src, px, py, pw, frame)
        if lift: body += lifted(src, lift, px, py, k, tmp, W)
    pocket = 128
    body += (f'<div class="a" style="left:0;right:0;bottom:0;height:{pocket}px;background:{front};border-radius:56px 56px 0 0;box-shadow:0 -16px 44px rgba(15,18,24,.22)"></div>')
    return page(lang, W, H, body)


def tvposter(lang, i, spec, tmp):
    cap, shot, bg, ink, fold, key = spec
    W, H, rtl = 1920, 1080, lang == "ar"
    back, front, tink = FOLDER[fold]
    fy, th, size = 196, 84, 38
    tw = min(tabw(lang, key, size), 700)
    tx = [0, 470, W - 470 - tw, W - tw][i]
    if rtl: tx = W - tw - tx
    sw = 1330; sh = sw * 9 / 16; sx = (W - sw) / 2; sy = fy + th + 40
    body = f'<div class="a" style="inset:0;background:{bg}"></div>'
    body += f'<h1 class="a t" data-max="112" style="left:80px;right:80px;top:56px;font-size:88px;text-align:center;color:{ink}">{txt(CAP[lang][cap])}</h1>'
    body += f'<svg class="a" style="left:0;top:{fy}px" width="{W}" height="{H - fy}"><path d="{folder_path(W, H - fy, tx, tw, th, 56)}" fill="{back}"/></svg>'
    body += tab(lang, key, tink, tx, fy + 4, tw, th, size, rtl, W)
    body += (f'<div class="a" style="left:{sx - 16}px;top:{sy - 16}px;width:{sw + 32}px;height:{sh + 32}px;border-radius:30px;background:{INK};box-shadow:0 34px 80px rgba(15,18,24,.36)">'
             f'<img src="file://{TV}/{lang}/{shot}.png" style="display:block;margin:16px;width:{sw}px;height:{sh}px;border-radius:16px"></div>')
    body += f'<div class="a" style="left:0;right:0;bottom:0;height:40px;background:{front};border-radius:40px 40px 0 0;box-shadow:0 -12px 34px rgba(15,18,24,.22)"></div>'
    return page(lang, W, H, body)


def feature(lang):
    """Bannière 1024 × 500 : l'icône en grand, ses fichiers qui sortent du dossier."""
    W, H = 1024, 500
    P = "file://" + os.path.join(HERE, "photos")
    d = "rtl" if lang == "ar" else "ltr"
    def ph(name, x, y, w, rot):
        return (f'<img class="a" src="{P}/{name}.jpg" style="left:{x}px;top:{y}px;width:{w}px;height:{w * .75:.0f}px;border-radius:16px;border:7px solid #fff;transform:rotate({rot}deg);box-shadow:0 14px 34px rgba(15,18,24,.30)">')
    scr = f"{PHONE}/{lang}/1-home.png"
    fw, fh = 470, 330
    body = f'<div class="a" style="inset:0;background:{BLUE}"></div>'
    body += '<div class="a" dir="ltr" style="left:0;top:0;width:1024px;height:500px">'
    body += f'<svg class="a" style="left:492px;top:108px" width="{fw}" height="470"><path d="{folder_path(fw, 470, 0, 190, 52, 40)}" fill="#1A3FCC"/></svg>'
    body += ph("IMG_20261208_121733", 520, 84, 196, -9) + ph("IMG_20261212_163044", 806, 96, 186, 10)
    body += device(scr, 676, 46, 172, INK, 8, 30)
    body += f'<svg class="a" style="left:532px;top:258px;filter:drop-shadow(0 -10px 24px rgba(15,18,24,.24))" width="{fw}" height="{fh}"><path d="{folder_path(fw, fh, 0, 196, 46, 40)}" fill="{ORANGE}"/></svg>'
    body += ('<svg class="a" style="left:682px;top:318px" width="170" height="170" viewBox="6.4 8.6 11.4 11.4" fill="none" stroke="#fff" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round">'
             '<path d="M9.5 16.6v-5.2M7.7 13.1l1.8-1.8 1.8 1.8M14.5 11.4v5.2M12.7 14.9l1.8 1.8 1.8-1.8"/></svg></div>')
    body += (f'<div class="a" dir="{d}" style="left:64px;top:0;width:400px;height:500px;display:flex;flex-direction:column;justify-content:center">'
             f'<div dir="ltr" style="font-family:SG;font-weight:700;font-size:116px;line-height:1;letter-spacing:-.045em;color:#fff;text-align:{"right" if lang == "ar" else "left"}">File<span style="color:#FFB27F">zz</span></div>'
             f'<div class="t" data-max="150" style="margin-top:20px;font-size:40px;line-height:1.16;color:#fff">{txt(CAP[lang]["tag"])}</div></div>')
    return page(lang, W, H, body)


def main():
    jobs = []
    os.makedirs(f"{OUT}/_html", exist_ok=True)
    for lang in LANGS:
        def add(kind, name, doc, w, h):
            p = f"{OUT}/_html/{kind}-{lang}-{name}.html"
            open(p, "w", encoding="utf-8").write(doc)
            jobs.append((p, f"{OUT}/{kind}/{lang}/{name}.png", w, h))
        for i, s in enumerate(PHONES):
            n = f"filezz_{lang}_telephone_{i + 1}_{s[0]}"
            add("phone", n, phone(lang, i, s, f"{OUT}/_html/{n}-carte.png"), 1080, 1920)
        for i, s in enumerate(TVS):
            add("tv", f"filezz_{lang}_tv_{i + 1}_{s[0][3:]}", tvposter(lang, i, s, None), 1920, 1080)
        add("feature", f"filezz_{lang}_banniere", feature(lang), 1024, 500)
    with sync_playwright() as pw:
        b = pw.chromium.launch(executable_path=os.environ.get("CHROME", "/usr/bin/google-chrome"), args=["--no-sandbox"])
        pg = b.new_page()
        for src, png, w, h in jobs:
            os.makedirs(os.path.dirname(png), exist_ok=True)
            pg.set_viewport_size({"width": w, "height": h})
            pg.goto("file://" + src)
            pg.wait_for_selector("body[data-ok]", state="attached")
            pg.screenshot(path=png, clip={"x": 0, "y": 0, "width": w, "height": h})
        b.close()
    print(len(jobs), "visuels")


main()
