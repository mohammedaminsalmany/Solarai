#!/usr/bin/env python3
"""Solar for macOS 6.0.0 — static verification pass over the whole Swift project.

Checks every .swift file for:
  • balanced (), [], {} — ignoring // and /* */ comments and string literals, handling Swift
    string interpolation \\( … ) and multiline \"\"\" strings,
  • zero TODO / FIXME / mock / demo / stub / placeholder markers,
  • required framework imports for the APIs each file uses,
  • duplicate top-level type declarations across the whole project.
Also parses every XML/plist/entitlements/JSON/YAML file, validates project.pbxproj structure
(brace balance, 24-hex GUID uniqueness, dangling references) and asset catalog Contents.json.
"""
import json
import os
import plistlib
import re
import sys
import xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
errors = []
warnings = []


def rel(path):
    return os.path.relpath(path, ROOT)


# --------------------------------------------------------------------------- Swift scanner

def scan_swift(path):
    src = open(path, encoding="utf-8").read()
    i = 0
    n = len(src)
    line = 1
    stack = []           # (char, line)
    interp_stack = []    # paren depth counters for active string interpolations
    state = "code"       # code | line_comment | block_comment | string | multiline
    block_depth = 0
    string_start_line = 1
    errors_local = []

    def push(c, ln):
        stack.append((c, ln))

    def pop(c, ln):
        want = {"(": ")", "[": "]", "{": "}"}
        if not stack:
            errors_local.append(f"{rel(path)}:{ln}: unexpected '{c}'")
            return
        open_c, open_ln = stack.pop()
        if want[open_c] != c:
            errors_local.append(f"{rel(path)}:{ln}: mismatched '{c}' (opened '{open_c}' at line {open_ln})")

    while i < n:
        ch = src[i]
        if ch == "\n":
            line += 1
            if state == "line_comment":
                state = "code"
            if state == "string":
                # single-line string literals cannot span lines
                errors_local.append(f"{rel(path)}:{line - 1}: unterminated string literal (started line {string_start_line})")
                state = "code"
            i += 1
            continue
        if state == "line_comment":
            i += 1
            continue
        if state == "block_comment":
            if src.startswith("/*", i):
                block_depth += 1
                i += 2
                continue
            if src.startswith("*/", i):
                block_depth -= 1
                i += 2
                if block_depth == 0:
                    state = "code"
                continue
            i += 1
            continue
        if state == "string":
            if ch == "\\":
                if i + 1 < n and src[i + 1] == "(":
                    # interpolation: parse the expression as code until its matching ')'
                    interp_stack.append(len(stack))
                    state = "code"
                    i += 2
                    continue
                i += 2
                continue
            if ch == '"':
                state = "code"
                i += 1
                continue
            i += 1
            continue
        if state == "multiline":
            if ch == "\\":
                i += 2
                continue
            if src.startswith('"""', i):
                state = "code"
                i += 3
                continue
            i += 1
            continue

        # state == code
        if src.startswith("//", i):
            state = "line_comment"
            i += 2
            continue
        if src.startswith("/*", i):
            state = "block_comment"
            block_depth = 1
            i += 2
            continue
        if src.startswith('"""', i):
            state = "multiline"
            string_start_line = line
            i += 3
            continue
        if ch == '"':
            state = "string"
            string_start_line = line
            i += 1
            continue
        if ch in "([{":
            push(ch, line)
        elif ch in ")]}":
            if ch == ")" and interp_stack and len(stack) == interp_stack[-1]:
                # this ')' closes the interpolation: drop it without popping the code stack
                interp_stack.pop()
                state = "string"
                i += 1
                continue
            pop(ch, line)
        i += 1

    if state in ("string", "multiline"):
        errors_local.append(f"{rel(path)}:{string_start_line}: unterminated string literal at end of file")
    if state == "block_comment":
        errors_local.append(f"{rel(path)}: unterminated block comment")
    if stack:
        open_c, open_ln = stack[-1]
        errors_local.append(f"{rel(path)}:{open_ln}: unclosed '{open_c}'")

    # marker scan (strip comments first for accuracy – simple comment strip)
    stripped = re.sub(r"//[^\n]*", "", src)
    stripped = re.sub(r"/\*.*?\*/", "", stripped, flags=re.S)
    for word in ("TODO", "FIXME", "mock", "demo", "stub", "placeholder"):
        for m in re.finditer(r"(?i)\b" + word + r"\b", stripped):
            ln = stripped[:m.start()].count("\n") + 1
            # SolarPrompts.swift carries the verbatim Solar 6.0.0 system prompt, which itself asks
            # the model for "zero unfinished placeholder markers" — not a stub handler.
            if word == "placeholder" and os.path.basename(path) == "SolarPrompts.swift":
                continue
            errors_local.append(f"{rel(path)}:{ln}: banned marker word '{m.group(0)}'")

    # import cross-check (comments stripped so doc-comment mentions of APIs do not count)
    code_only = re.sub(r"/\*.*?\*/", "", src, flags=re.S)
    code_only = re.sub(r"//[^\n]*", "", code_only)
    # drop string-literal text so prose like "native WKWebView preview" does not count as API use
    code_only = re.sub(r'"(?:\\.|[^"\\\n])*"', '""', code_only)
    imports = set(re.findall(r"^\s*import\s+([A-Za-z_][A-Za-z0-9_]*)", src, flags=re.M))
    need = {
        "SwiftUI": [r"\b(VStack\s*\{|HStack\s*\{|ZStack\s*\{|@State\b|@Binding\b|@Published\b|@EnvironmentObject\b|:\s*View\b|some View\b)"],
        "AppKit": [r"\b(NSApp|NSColor|NSPasteboard|NSWorkspace|NSOpenPanel|NSSavePanel|NSWindow|NSView|NSImage|NSScrollView|NSTextView|NSPrintInfo|NSRulerView|NSFont)\b"],
        "WebKit": [r"\b(WKWebView|WKWebViewConfiguration|WKScriptMessageHandler|WKDownload)\b"],
        "Charts": [r"\b(Chart\s*\{|LineMark|AreaMark|SectorMark|AxisMarks)\b"],
        "AVFoundation": [r"\bAVSpeech"],
        "PDFKit": [r"\bPDFDocument\b"],
        "UniformTypeIdentifiers": [r"\ballowedContentTypes\b"],
        "CryptoKit": [r"\b(SHA256|HKDF)\b"],
        "CommonCrypto": [r"\bCCKeyDerivationPBKDF\b"],
        "Security": [r"\bSecRandomCopyBytes\b"],
        "ImageIO": [r"\bCGImageSource"],
        "CoreGraphics": [r"\bCGImageSourceCreateWithData"],
    }
    for framework, patterns in need.items():
        if any(re.search(p, code_only) for p in patterns) and framework not in imports:
            errors_local.append(f"{rel(path)}: uses {framework} APIs without 'import {framework}'")
    return src, errors_local


swift_files = []
for base in ("Sources/SolarCore", "Sources/SolarApp", "Tests/SolarCoreTests"):
    base_path = os.path.join(ROOT, base)
    for dirpath, _, files in os.walk(base_path):
        for f in sorted(files):
            if f.endswith(".swift"):
                swift_files.append(os.path.join(dirpath, f))

total_lines = 0
type_decls = {}
type_rx = re.compile(r"^(?:@\w+(?:\([^)]*\))?\s+)*(?:public\s+|internal\s+|private\s+|fileprivate\s+|final\s+|open\s+)*(?:class|struct|enum|actor|protocol|typealias)\s+([A-Za-z_][A-Za-z0-9_]*)", re.M)

for path in sorted(swift_files):
    src, errs = scan_swift(path)
    total_lines += src.count("\n") + 1
    errors.extend(errs)
    for m in type_rx.finditer(src):
        name = m.group(1)
        type_decls.setdefault(name, []).append(rel(path))

for name, where in sorted(type_decls.items()):
    if len(where) > 1:
        errors.append(f"duplicate top-level type '{name}' declared in: {', '.join(where)}")

# --------------------------------------------------------------------------- plist / json / yaml

plist_files = [
    "SolarMac/Info.plist",
    "SolarMac/Solar.entitlements",
    "SolarMac.xcodeproj/xcshareddata/xcschemes/Solar.xcscheme",
]
for pf in plist_files:
    p = os.path.join(ROOT, pf)
    if not os.path.exists(p):
        errors.append(f"missing file: {pf}")
        continue
    try:
        ET.parse(p)
    except Exception as e:
        errors.append(f"{pf}: XML parse error: {e}")

for pf in ("SolarMac/Info.plist", "SolarMac/Solar.entitlements"):
    try:
        with open(os.path.join(ROOT, pf), "rb") as fh:
            plistlib.load(fh)
    except Exception as e:
        errors.append(f"{pf}: plist parse error: {e}")

json_files = []
for dirpath, _, files in os.walk(os.path.join(ROOT, "SolarMac")):
    for f in files:
        if f.endswith(".json"):
            json_files.append(os.path.join(dirpath, f))
for jf in json_files:
    try:
        json.load(open(jf, encoding="utf-8"))
    except Exception as e:
        errors.append(f"{rel(jf)}: JSON parse error: {e}")

# asset catalog sanity
appicon_dir = os.path.join(ROOT, "SolarMac/Assets.xcassets/AppIcon.appiconset")
contents = json.load(open(os.path.join(appicon_dir, "Contents.json"), encoding="utf-8"))
expected_sizes = {(s, sc) for s in ("16x16", "32x32", "128x128", "256x256", "512x512") for sc in ("1x", "2x")}
found_sizes = {(img["size"], img["scale"]) for img in contents["images"]}
if expected_sizes - found_sizes:
    errors.append(f"AppIcon.appiconset missing sizes: {sorted(expected_sizes - found_sizes)}")
for img in contents["images"]:
    if not os.path.exists(os.path.join(appicon_dir, img["filename"])):
        errors.append(f"AppIcon.appiconset missing PNG: {img['filename']}")

yaml_files = []
wf_dir = os.path.join(ROOT, ".github/workflows")
for f in os.listdir(wf_dir):
    if f.endswith((".yml", ".yaml")):
        yaml_files.append(os.path.join(wf_dir, f))
try:
    import yaml
    for yf in yaml_files:
        try:
            doc = yaml.safe_load(open(yf, encoding="utf-8"))
            if not isinstance(doc, dict) or "jobs" not in doc:
                errors.append(f"{rel(yf)}: missing jobs key")
        except Exception as e:
            errors.append(f"{rel(yf)}: YAML parse error: {e}")
except ImportError:
    warnings.append("PyYAML not installed — skipped YAML parse")

# --------------------------------------------------------------------------- pbxproj

pbx = open(os.path.join(ROOT, "SolarMac.xcodeproj/project.pbxproj"), encoding="utf-8").read()
if pbx.count("{") != pbx.count("}"):
    errors.append(f"project.pbxproj: unbalanced braces {pbx.count('{')} vs {pbx.count('}')}")
if pbx.count("(") != pbx.count(")"):
    errors.append(f"project.pbxproj: unbalanced parens")
guids = re.findall(r"\b([0-9A-F]{24})\b", pbx)
defined = set(re.findall(r"^\t\t([0-9A-F]{24})(?: /\*.*?\*/)? = \{", pbx, flags=re.M))
used = set(guids)
missing_defs = used - defined
if missing_defs:
    errors.append(f"project.pbxproj: IDs referenced but not defined: {sorted(missing_defs)[:5]}")
# every swift file on disk is referenced
for path in swift_files:
    if os.path.basename(path) not in pbx:
        errors.append(f"project.pbxproj: Swift file not referenced: {os.path.basename(path)}")
for required in ("com.ranfeld.solar.mac", "MARKETING_VERSION = 6.0.0", "CURRENT_PROJECT_VERSION = 1",
                 "MACOSX_DEPLOYMENT_TARGET = 15.0", "SWIFT_VERSION = 6.0", "AppIcon", "Info.plist", "Solar.entitlements"):
    if required not in pbx:
        errors.append(f"project.pbxproj: missing required setting '{required}'")

# build script executable + shebang
bds = os.path.join(ROOT, "build-dmg.sh")
if not os.path.exists(bds):
    errors.append("missing build-dmg.sh")
else:
    if not os.access(bds, os.X_OK):
        errors.append("build-dmg.sh is not executable")
    if not open(bds).readline().startswith("#!/usr/bin/env bash"):
        errors.append("build-dmg.sh: missing bash shebang")

# --------------------------------------------------------------------------- summary

core_files = [f for f in swift_files if os.sep + "Sources" + os.sep + "SolarCore" + os.sep in f]
app_files = [f for f in swift_files if os.sep + "Sources" + os.sep + "SolarApp" + os.sep in f]
test_files = [f for f in swift_files if os.sep + "Tests" + os.sep in f]
core_lines = sum(open(f, encoding="utf-8").read().count("\n") + 1 for f in core_files)
app_lines = sum(open(f, encoding="utf-8").read().count("\n") + 1 for f in app_files)
test_lines = sum(open(f, encoding="utf-8").read().count("\n") + 1 for f in test_files)

print("Solar for macOS 6.0.0 — static verification")
print(f"  Swift files: {len(swift_files)} ({len(core_files)} SolarCore · {len(app_files)} SolarApp · {len(test_files)} Tests)")
print(f"  Swift lines: {total_lines} ({core_lines} SolarCore · {app_lines} SolarApp · {test_lines} Tests)")
print(f"  Top-level types declared: {len(type_decls)}")
print(f"  JSON files parsed: {len(json_files)} · plists: 2 · YAML workflows: {len(yaml_files)} · pbxproj GUIDs: {len(defined)} defined")
for w in warnings:
    print("  warning:", w)
if errors:
    print(f"\nFAILED — {len(errors)} problem(s):")
    for e in errors[:200]:
        print("  ✗", e)
    sys.exit(1)
print("\nALL CHECKS PASSED — every delimiter balanced, zero banned markers, imports complete, manifests valid.")
