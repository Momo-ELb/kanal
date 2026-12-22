#!/usr/bin/env python3
"""Lit le résultat d'une analyse SonarQube, écrit un rapport en Markdown et décide si elle passe.

Le « quality gate » par défaut de SonarQube ne juge que le code nouveau depuis l'analyse précédente ; sur un serveur
jetable il n'y en a pas, donc il passe toujours. Ce script juge tout le code. Il échoue (code 1) si :
  - un bug, une vulnérabilité ou un point de sécurité à revoir n'est pas listé dans .github/sonar-accept.txt ;
  - la couverture des tests JVM (hors écrans, testés sur émulateur) passe sous COVERAGE_MIN.
Les points de propreté (code smells) sont listés dans le rapport sans bloquer.

Usage : SONAR_HOST_URL=… SONAR_TOKEN=… python3 .github/scripts/sonar_report.py rapport.md
"""
import base64
import json
import os
import sys
import urllib.parse
import urllib.request

PROJECT = "filezz"
COVERAGE_MIN = 50.0
ACCEPT_FILE = ".github/sonar-accept.txt"
HOST = os.environ["SONAR_HOST_URL"].rstrip("/")
# Le serveur tourne sur cette machine : jamais par le proxy.
OPENER = urllib.request.build_opener(urllib.request.ProxyHandler({}))


def api(path, **params):
    req = urllib.request.Request(f"{HOST}/api/{path}?{urllib.parse.urlencode(params)}")
    token = base64.b64encode(f"{os.environ['SONAR_TOKEN']}:".encode()).decode()
    req.add_header("Authorization", f"Basic {token}")
    with OPENER.open(req, timeout=60) as resp:
        return json.load(resp)


def pages(path, key, **params):
    found, page = [], 1
    while True:
        data = api(path, ps=500, p=page, **params)
        found += data[key]
        total = data["paging"]["total"]
        if not data[key] or len(found) >= total:
            return found
        page += 1


def accepted():
    """Lignes « règle fichier # raison » ; la raison est obligatoire."""
    rules = {}
    with open(ACCEPT_FILE, encoding="utf-8") as f:
        for number, line in enumerate(f, 1):
            entry, _, reason = line.strip().partition("#")
            if not entry.strip():
                continue
            parts = entry.split()
            if len(parts) != 2 or not reason.strip():
                sys.exit(f"{ACCEPT_FILE}:{number} : attendu « règle fichier # raison »")
            rules[tuple(parts)] = reason.strip()
    return rules


def place(component):
    """« filezz:app/src/…/Remote.kt » → « Remote.kt » ; un point sur tout le projet → « projet »."""
    return component.split("/")[-1] if "/" in component else "projet"


def cell(text):
    return text.replace("|", "\\|").replace("\n", " ").replace("<", "&lt;")


def main():
    metrics = "bugs,vulnerabilities,security_hotspots,code_smells,coverage,duplicated_lines_density,ncloc"
    component = api("measures/component", component=PROJECT, metricKeys=metrics)["component"]
    measures = {m["metric"]: m["value"] for m in component["measures"]}
    issues = pages("issues/search", "issues", components=PROJECT, resolved="false")
    hotspots = pages("hotspots/search", "hotspots", project=PROJECT, status="TO_REVIEW")

    to_judge = [(i["rule"], place(i["component"]), i.get("line"), i["message"]) for i in issues if i["type"] != "CODE_SMELL"]
    to_judge += [(h["ruleKey"], place(h["component"]), h.get("line"), h["message"]) for h in hotspots]
    accept = accepted()
    blocking = [j for j in to_judge if j[:2] not in accept]
    known = [j for j in to_judge if j[:2] in accept]
    unused = set(accept) - {j[:2] for j in to_judge}
    coverage = float(measures.get("coverage", 0))

    out = ["## SonarQube", "", "| Mesure | Valeur |", "| --- | --- |"]
    out += [
        f"| Bugs, vulnérabilités et points de sécurité à traiter | {len(blocking)} |",
        f"| Déjà examinés et acceptés | {len(known)} |",
        f"| Points de propreté | {measures.get('code_smells', '0')} |",
        f"| Couverture des tests JVM, hors écrans | {coverage:.1f} % (minimum {COVERAGE_MIN:.0f} %) |",
        f"| Lignes dupliquées | {measures.get('duplicated_lines_density', '0')} % |",
        f"| Lignes de code | {measures.get('ncloc', '?')} |",
        "",
    ]
    if blocking:
        out += ["### À traiter", "", "| Règle | Endroit | Message |", "| --- | --- | --- |"]
        out += [f"| {r} | {f}:{line or ''} | {cell(m)} |" for r, f, line, m in blocking] + [""]
    if known:
        out += ["### Examinés et acceptés", "", "| Règle | Endroit | Raison |", "| --- | --- | --- |"]
        out += [f"| {r} | {f}:{line or ''} | {cell(accept[(r, f)])} |" for r, f, line, _ in known] + [""]
    if unused:
        out += ["### Exceptions devenues inutiles", ""] + [f"- {r} {f}" for r, f in sorted(unused)] + [""]
    smells = sorted((i for i in issues if i["type"] == "CODE_SMELL"), key=lambda i: (i["rule"], i["component"]))
    if smells:
        out += ["<details><summary>Points de propreté</summary>", "", "| Règle | Endroit | Message |", "| --- | --- | --- |"]
        out += [f"| {i['rule']} | {place(i['component'])}:{i.get('line', '')} | {cell(i['message'])} |" for i in smells]
        out += ["", "</details>", ""]
    report = "\n".join(out)
    with open(sys.argv[1], "w", encoding="utf-8") as f:
        f.write(report)
    print(report)

    if blocking:
        print(f"::error::SonarQube : {len(blocking)} point(s) à corriger, ou à justifier dans {ACCEPT_FILE}")
    if coverage < COVERAGE_MIN:
        print(f"::error::SonarQube : couverture {coverage:.1f} % sous le minimum de {COVERAGE_MIN:.0f} %")
    return 1 if blocking or coverage < COVERAGE_MIN else 0


if __name__ == "__main__":
    sys.exit(main())
