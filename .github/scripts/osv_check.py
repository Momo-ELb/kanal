#!/usr/bin/env python3
"""Vérifie les dépendances Gradle contre la base OSV (https://osv.dev), sans clé ni réglage du dépôt.

Entrée : les fichiers JSON produits par gradle/actions/dependency-submission (format « dependency snapshot »
de GitHub, un `package_url` par dépendance résolue). Sortie : la liste des vulnérabilités connues ; le script
échoue (code 1) dès qu'une dépendance en a une, sauf identifiants listés dans .github/osv-ignore.txt
(un identifiant OSV/GHSA/CVE par ligne, avec la raison en commentaire).

Usage : python3 .github/scripts/osv_check.py dependency-graph-reports/*.json
"""
import glob
import json
import os
import sys
import urllib.request

OSV_BATCH = "https://api.osv.dev/v1/querybatch"


def purls(paths):
    found = set()
    for path in paths:
        with open(path, encoding="utf-8") as f:
            snapshot = json.load(f)
        for manifest in snapshot.get("manifests", {}).values():
            for entry in manifest.get("resolved", {}).values():
                purl = entry.get("package_url")
                if purl and purl.startswith("pkg:maven/"):
                    found.add(purl.split("?")[0])
    return sorted(found)


def query(batch):
    body = json.dumps({"queries": [{"package": {"purl": p}} for p in batch]}).encode()
    req = urllib.request.Request(OSV_BATCH, data=body, headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=60) as resp:
        return json.load(resp)["results"]


def ignored():
    path = os.path.join(os.path.dirname(__file__), "..", "osv-ignore.txt")
    if not os.path.exists(path):
        return set()
    with open(path, encoding="utf-8") as f:
        return {line.split("#")[0].strip() for line in f if line.split("#")[0].strip()}


def main(argv):
    paths = [p for arg in argv for p in glob.glob(arg)]
    if not paths:
        sys.exit("::error::Aucun fichier de graphe de dépendances (dependency-graph-reports/*.json).")
    packages = purls(paths)
    print(f"{len(packages)} dépendances Maven résolues dans {len(paths)} fichier(s).")
    skip = ignored()
    findings = []
    for i in range(0, len(packages), 500):  # limite de l'API : 1000 requêtes par lot
        batch = packages[i:i + 500]
        for purl, result in zip(batch, query(batch)):
            for vuln in result.get("vulns", []):
                ids = {vuln["id"], *vuln.get("aliases", [])}
                if ids & skip:
                    print(f"ignoré : {purl} {vuln['id']}")
                    continue
                findings.append((purl, vuln["id"]))
    if findings:
        for purl, vid in findings:
            print(f"::error::{purl} : {vid} (https://osv.dev/vulnerability/{vid})")
        sys.exit(f"{len(findings)} vulnérabilité(s) connue(s) dans les dépendances.")
    print("Aucune vulnérabilité connue dans les dépendances (OSV).")


if __name__ == "__main__":
    main(sys.argv[1:])
