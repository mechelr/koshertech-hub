#!/usr/bin/env python3
"""Boot-loop guard for KosherTech OS.

Android refuses to start (system_server crashes, the phone restarts forever) when an app in
priv-app asks for a privileged framework permission that is not on an allowlist
(privapp-permissions XML) in the SAME partition as the app. This script finds every such gap.

usage: check_privapp.py AAPT2 SYSTEM_ROOT SYSTEM_EXT_ROOT PRODUCT_ROOT STRICT_PKGS_FILE

STRICT_PKGS_FILE lists the package names we added (KosherTech apps, Google apps). A gap in one
of those fails the build. Gaps in the base system's own apps are only reported: those are
signed with the platform key and get their permissions by signature, not by the allowlist.
"""
import glob
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

PRIVILEGED = 0x10

aapt2, sys_root, ext_root, prod_root, strict_file = sys.argv[1:6]
strict = {l.strip() for l in open(strict_file) if l.strip()}
parts = {"system": sys_root, "system_ext": ext_root, "product": prod_root}


def run(*args):
    return subprocess.run(args, capture_output=True, text=True).stdout


# 1. Privileged permissions defined by the framework
fw = os.path.join(sys_root, "framework", "framework-res.apk")
tree = run(aapt2, "dump", "xmltree", "--file", "AndroidManifest.xml", fw)
privileged = set()
cur = None
for line in tree.splitlines():
    s = line.strip()
    if s.startswith("E: "):
        cur = {"tag": s[3:].split()[0]}
        continue
    if cur is None or cur["tag"] != "permission":
        continue
    m = re.search(r':name\(0x01010003\)="([^"]+)"', s)
    if m:
        cur["name"] = m.group(1)
    m = re.search(r':protectionLevel\(0x01010009\)=(?:\(type 0x[0-9a-f]+\))?(0x[0-9a-f]+)', s)
    if m:
        cur["level"] = int(m.group(1), 16)
    if "name" in cur and "level" in cur and not cur.get("done"):
        cur["done"] = True
        if cur["level"] & PRIVILEGED:
            privileged.add(cur["name"])
if len(privileged) < 50:
    sys.exit(f"FAIL: only found {len(privileged)} privileged permissions in framework-res; parser broken")
print(f"Framework privileged permissions: {len(privileged)}")

# 2. Allowlists per partition
allow = {p: {} for p in parts}
for p, root in parts.items():
    for x in glob.glob(os.path.join(root, "etc", "permissions", "*.xml")):
        try:
            r = ET.parse(x).getroot()
        except ET.ParseError as e:
            sys.exit(f"FAIL: broken XML {x}: {e}")
        for pp in r.iter("privapp-permissions"):
            pkg = pp.get("package")
            s = allow[p].setdefault(pkg, set())
            for el in pp:
                if el.tag in ("permission", "deny-permission") and el.get("name"):
                    s.add(el.get("name"))

# 3. Every priv-app
failures, warnings, checked = [], [], 0
for p, root in parts.items():
    for apk in sorted(glob.glob(os.path.join(root, "priv-app", "*", "*.apk"))):
        pkg = run(aapt2, "dump", "packagename", apk).strip()
        if not pkg:
            warnings.append(f"{apk}: could not read package name")
            continue
        perms = set(re.findall(r"name='([^']+)'", run(aapt2, "dump", "permissions", apk)))
        need = sorted(perms & privileged)
        have = allow[p].get(pkg, set())
        missing = [n for n in need if n not in have]
        checked += 1
        if missing:
            msg = f"[{p}] {pkg}: not allowlisted: {', '.join(missing)}"
            (failures if pkg in strict else warnings).append(msg)
        elif pkg in strict:
            print(f"OK [{p}] {pkg} ({len(need)} privileged permissions, all allowlisted)")

print(f"Checked {checked} privileged apps")
for w in warnings:
    print("note (base app, platform-signed):", w)
missing_strict = strict - {run(aapt2, "dump", "packagename", a).strip()
                           for r in parts.values() for a in glob.glob(os.path.join(r, "priv-app", "*", "*.apk"))}
for m in sorted(missing_strict):
    print(f"note: {m} is not a priv-app (fine if it lives in app/)")
if failures:
    for f in failures:
        print("FAIL:", f)
    sys.exit("Boot-loop risk found: fix the allowlists above")
print("PASS: no missing privileged-permission allowlists")
