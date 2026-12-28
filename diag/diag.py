#!/usr/bin/env python3
"""Diagnostic temporaire : l'APK publié affiche-t-il un code d'appairage ? Pilote l'app par adb + uiautomator."""
import re, subprocess, sys, time, os
import xml.etree.ElementTree as ET
OUT = sys.argv[1]; os.makedirs(OUT, exist_ok=True)
PKG = "be.elbejjati.filezz.app"
def adb(*a, t=60):
    try:
        return subprocess.run(["adb", *a], capture_output=True, timeout=t).stdout.decode("utf-8", "replace")
    except subprocess.TimeoutExpired:
        return ""
def sh(c, t=60): return adb("shell", c, t=t)
def nodes():
    for _ in range(4):
        sh("rm -f /sdcard/ui.xml; uiautomator dump /sdcard/ui.xml", 40)
        x = adb("exec-out", "cat", "/sdcard/ui.xml")
        if x.strip().startswith("<?xml"):
            try: return list(ET.fromstring(x).iter("node"))
            except ET.ParseError: pass
        time.sleep(1)
    return []
def texts(ns): return [n.get("text") or n.get("content-desc") for n in ns if (n.get("text") or n.get("content-desc"))]
def shot(name):
    with open(f"{OUT}/{name}.png", "wb") as f:
        f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
def tap(label, scroll=6):
    for i in range(scroll + 1):
        for n in nodes():
            if label in ((n.get("text") or ""), (n.get("content-desc") or "")):
                x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
                if y2 - y1 > 8:
                    sh(f"input tap {(x1+x2)//2} {(y1+y2)//2}"); return True
        w, h = map(int, re.findall(r"(\d+)x(\d+)", sh("wm size"))[-1])
        sh(f"input swipe {w//2} {int(h*.75)} {w//2} {int(h*.35)} 400"); time.sleep(1)
    print("  !! introuvable :", label, texts(nodes())[:40]); return False
def scenario(name, before=None, start_first=False):
    print(f"== {name}", flush=True)
    sh(f"am force-stop {PKG}"); adb("logcat", "-c")
    if before: before()
    sh(f"am start -W -n {PKG}/.MainActivity"); time.sleep(6)
    tap("Transfert"); time.sleep(2)
    if start_first:
        tap("Démarrer le serveur"); time.sleep(3)
        if tap("Allow", 0): time.sleep(1)
        time.sleep(8); shot(f"{name}-serveur"); print("  serveur :", texts(nodes())[:25], flush=True)
    tap("Appairer un appareil")
    t0 = time.time()
    for wait in (3, 12, 35):
        time.sleep(max(0, wait - (time.time() - t0)))
        ns = nodes(); tt = texts(ns)
        code = [x for x in tt if "Code d" in x]
        print(f"  à {wait:2d} s : {'CODE ' + code[0] if code else 'PAS DE CODE'} | {tt[:14]}", flush=True)
        shot(f"{name}-{wait}s")
    log = adb("logcat", "-d", "-v", "time")
    open(f"{OUT}/{name}.log", "w").write(log)
    for l in [l for l in log.splitlines() if re.search(r"FilezzServer|FilezzLink|AndroidRuntime|ForegroundService.*filezz|FATAL", l)][:40]: print("   ", l)
sh("settings put global device_name 'Appareil de test'")
print(sh("getprop ro.build.version.sdk").strip(), sh("getprop ro.product.model").strip())
sh(f"pm grant {PKG} android.permission.READ_EXTERNAL_STORAGE"); sh(f"pm grant {PKG} android.permission.WRITE_EXTERNAL_STORAGE")
sh(f"appops set {PKG} MANAGE_EXTERNAL_STORAGE allow")
sh(f"cmd locale set-app-locales {PKG} --locales fr-FR")
scenario("1-direct")
scenario("2-serveur-dabord", start_first=True)
def busy(port):
    def f():
        subprocess.Popen(["adb", "shell", f"toybox nc -L -p {port} cat || toybox nc -l -p {port}"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        time.sleep(2); print("  port", port, ":", sh(f"cat /proc/net/tcp /proc/net/tcp6 2>/dev/null | grep -i ':{port:04X} ' | head -2").strip())
    return f
scenario("3-port-ftp-pris", before=busy(2121))
