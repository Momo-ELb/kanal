"""Visuels Google Play de Filezz : captures cadrées avec légende (1080×1920), bannière 1024×500 par langue, bannière TV.
python3 gen.py <dossier des captures brutes téléphone> <dossier des captures TV> <sortie>"""
import html, json, os, sys

HERE = os.path.dirname(os.path.abspath(__file__))
CAP = json.load(open(os.path.join(HERE, "captions.json"), encoding="utf-8"))
PHONE, TV, OUT = sys.argv[1], sys.argv[2], sys.argv[3]
F = "file://" + os.path.join(HERE, "fonts")
RES = "file://" + os.path.abspath(os.path.join(HERE, "..", "..", "app", "src", "main", "res", "font"))
FONTS = f"""
@font-face{{font-family:SG;src:url({RES}/spacegrotesk_bold.ttf);font-weight:700}}
@font-face{{font-family:IN;src:url({RES}/inter_bold.ttf);font-weight:700}}
@font-face{{font-family:IN;src:url({RES}/inter_semibold.ttf);font-weight:600}}
@font-face{{font-family:AR;src:url({F}/noto-sans-arabic-arabic-700-normal.woff2);font-weight:700}}
@font-face{{font-family:AR;src:url({F}/noto-sans-arabic-arabic-600-normal.woff2);font-weight:600}}
*{{margin:0;box-sizing:border-box}}body{{width:var(--w);height:var(--h);overflow:hidden}}
.t{{font-family:SG,IN,AR,sans-serif;font-weight:700;letter-spacing:-.02em}}
[dir=rtl] .t{{font-family:AR,SG,sans-serif;letter-spacing:0}}
"""
LOGO = ('<svg viewBox="0 0 108 108" width="100%" height="100%"><rect width="108" height="108" rx="26" fill="#E7EDFF"/>'
        '<g transform="translate(23.4 23.4) scale(2.55)"><g transform="translate(-2.2 -2.6)"><path d="M3 7.5A2.5 2.5 0 0 1 5.5 5h3.6a2 2 0 0 1 1.6.8l1 1.4a2 2 0 0 0 1.6.8h5.2A2.5 2.5 0 0 1 21 10.5v6a2.5 2.5 0 0 1-2.5 2.5h-13A2.5 2.5 0 0 1 3 16.5z" fill="#2B59FF"/></g>'
        '<g transform="translate(1.6 1.4)"><path d="M3 7.5A2.5 2.5 0 0 1 5.5 5h3.6a2 2 0 0 1 1.6.8l1 1.4a2 2 0 0 0 1.6.8h5.2A2.5 2.5 0 0 1 21 10.5v6a2.5 2.5 0 0 1-2.5 2.5h-13A2.5 2.5 0 0 1 3 16.5z" fill="#F26B1D" stroke="#E7EDFF" stroke-width="1.2"/>'
        '<path d="M9.5 16.6v-5.2M7.7 13.1l1.8-1.8 1.8 1.8M14.5 11.4v5.2M12.7 14.9l1.8 1.8 1.8-1.8" fill="none" stroke="#fff" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"/></g></g></svg>')
# fond, encre de la légende, par capture
THEMES = {"1-home": ("#2B59FF", "#FFFFFF"), "2-explorer": ("#E7EDFF", "#0F1218"), "3-transfer": ("#F26B1D", "#FFFFFF"),
          "4-analysis": ("#E7EDFF", "#0F1218"), "5-connections": ("#2B59FF", "#FFFFFF"), "6-dark": ("#0F1218", "#FFFFFF")}
jobs = []

def txt(s):
    """Échappe le texte et garde « Wi-Fi » (et les noms latins) d'un seul tenant, aussi en arabe."""
    out = html.escape(s)
    for w in ("Wi-Fi", "Nextcloud", "NAS", "Filezz"):
        out = out.replace(w, f'<bdi style="white-space:nowrap">{w}</bdi>')
    return out

def page(name, w, h, body, lang):
    d = "rtl" if lang == "ar" else "ltr"
    doc = (f'<!doctype html><html lang="{lang}" dir="{d}"><meta charset="utf-8"><style>:root{{--w:{w}px;--h:{h}px}}{FONTS}</style>'
           f'<body>{body}</body></html>')
    p = os.path.join(OUT, "_html", f"{name}.html")
    os.makedirs(os.path.dirname(p), exist_ok=True)
    open(p, "w", encoding="utf-8").write(doc)
    jobs.append({"html": p, "png": os.path.join(OUT, f"{name}.png"), "w": w, "h": h})

for lang, cap in CAP.items():
    for shot, (bg, ink) in THEMES.items():
        src = os.path.join(PHONE, lang, f"{shot}.png")
        if not os.path.exists(src): continue
        frame = "#2A2F3A" if bg == "#0F1218" else "#0F1218"
        body = (f'<div style="width:1080px;height:1920px;background:{bg};position:relative;overflow:hidden">'
                f'<h1 class="t" style="position:absolute;top:118px;left:90px;right:90px;text-align:center;color:{ink};font-size:76px;line-height:1.08">{txt(cap[shot])}</h1>'
                f'<div style="position:absolute;left:110px;top:430px;width:860px;border-radius:64px;padding:14px;background:{frame};box-shadow:0 30px 80px rgba(15,18,24,.28)">'
                f'<img src="file://{src}" style="display:block;width:832px;border-radius:52px"></div></div>')
        page(f"phone/{lang}/{shot}", 1080, 1920, body, lang)
    for shot in ("1-home", "2-dual-pane", "3-transfer"):
        src = os.path.join(TV, lang, f"{shot}.png")
        if not os.path.exists(src): continue
        os.makedirs(os.path.join(OUT, "tv", lang), exist_ok=True)
        jobs.append({"copy": src, "png": os.path.join(OUT, "tv", lang, f"{shot}.png")})
    # bannière 1024 × 500
    body = (f'<div style="width:1024px;height:500px;background:#2B59FF;display:flex;align-items:center;gap:56px;padding:0 84px">'
            f'<div style="width:220px;height:220px;flex:none;filter:drop-shadow(0 18px 40px rgba(15,18,24,.25))">{LOGO}</div>'
            f'<div><div class="t" dir="ltr" style="font-size:112px;line-height:1;color:#fff">File<span style="color:#FFB27F">zz</span></div>'
            f'<div class="t" style="margin-top:22px;font-size:40px;line-height:1.15;color:#fff;font-weight:700;max-width:560px">{txt(cap["tag"])}</div></div></div>')
    page(f"feature/{lang}", 1024, 500, body, lang)

# bannière TV 1280 × 720 (sans texte traduit)
body = (f'<div style="width:1280px;height:720px;background:#E7EDFF;display:flex;align-items:center;justify-content:center;gap:52px">'
        f'<div style="width:300px;height:300px">{LOGO}</div>'
        f'<div class="t" style="font-size:180px;line-height:1;color:#0F1218">File<span style="color:#F26B1D">zz</span></div></div>')
page("tv-banner", 1280, 720, body, "fr")
# icône 512 × 512 (Google Play arrondit lui-même les angles)
ICON_SVG = LOGO.replace('rx="26" ', "")
page("icon-512", 512, 512, '<div style="width:512px;height:512px">' + ICON_SVG + '</div>', "fr")
json.dump(jobs, open(os.path.join(OUT, "_jobs.json"), "w"))
print(len(jobs), "visuels")
