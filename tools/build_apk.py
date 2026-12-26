#!/usr/bin/env python3
"""CimaHub APK builder: javac -> d8 -> hand-built binary AndroidManifest (AXML) -> zip -> apksigner.

Usage:
  python3 tools/build_apk.py --sdk /tmp/opencode/sdk [--skip-compile]
"""
import argparse
import os
import shutil
import struct
import subprocess
import sys
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
OUT = os.path.join(ROOT, "out")
JAVA_SRC = os.path.join(ROOT, "app", "src", "main", "java")
KEYSTORE = os.path.join(ROOT, "keystore", "cimahub.jks")
KS_PASS = "cimahub123"
KS_ALIAS = "cimahub"

ANDROID_NS = "http://schemas.android.com/apk/res/android"
NO_INDEX = 0xFFFFFFFF

# framework attribute resource ids (android.R.attr, API 34)
ATTR_IDS = {
    "theme": 16842752,
    "label": 16842753,
    "icon": 16842754,
    "name": 16842755,
    "debuggable": 16842767,
    "exported": 16842768,
    "launchMode": 16842781,
    "screenOrientation": 16842782,
    "configChanges": 16842783,
    "versionCode": 16843291,
    "versionName": 16843292,
    "minSdkVersion": 16843276,
    "targetSdkVersion": 16843376,
    "maxSdkVersion": 16843377,
    "allowBackup": 16843392,
    "hardwareAccelerated": 16843475,
    "supportsRtl": 16843695,
    "usesCleartextTraffic": 16844012,
    "resizeableActivity": 16844022,
    "enableOnBackInvokedCallback": 16844396,
}

STYLE_DEVICE_DEFAULT_NO_ACTION_BAR = 16974121
DRAWABLE_IC_MEDIA_PLAY = 17301540

TYPE_REFERENCE = 0x01
TYPE_STRING = 0x03
TYPE_INT_DEC = 0x10
TYPE_INT_HEX = 0x11
TYPE_INT_BOOLEAN = 0x12


def u16(v):
    return struct.pack("<H", v & 0xFFFF)


def u32(v):
    return struct.pack("<I", v & 0xFFFFFFFF)


class AxmlBuilder:
    def __init__(self):
        # attribute-name strings must come first, in resource-map order
        self.attr_order = list(ATTR_IDS.keys())
        self.strings = list(self.attr_order)
        self.index = {s: i for i, s in enumerate(self.strings)}
        self.chunks = []

    def s(self, text):
        if text is None:
            return NO_INDEX
        if text not in self.index:
            self.index[text] = len(self.strings)
            self.strings.append(text)
        return self.index[text]

    def _node(self, ctype, body, line=1):
        size = 16 + len(body)
        return u16(ctype) + u16(16) + u32(size) + u32(line) + u32(NO_INDEX) + body

    def start_ns(self, prefix, uri):
        self.chunks.append(self._node(0x0100, u32(self.s(prefix)) + u32(self.s(uri))))

    def end_ns(self, prefix, uri):
        self.chunks.append(self._node(0x0101, u32(self.s(prefix)) + u32(self.s(uri))))

    def start(self, name, attrs=()):
        body = u32(NO_INDEX) + u32(self.s(name))
        attr_bytes = b""
        for attr in attrs:
            ns, aname, kind, value = attr
            ns_idx = self.s(ANDROID_NS) if ns == "android" else NO_INDEX
            name_idx = self.s(aname)
            if kind == "str":
                v_idx = self.s(value)
                raw, dtype, data = v_idx, TYPE_STRING, v_idx
            elif kind == "int":
                raw, dtype, data = NO_INDEX, TYPE_INT_DEC, int(value)
            elif kind == "hex":
                raw, dtype, data = NO_INDEX, TYPE_INT_HEX, int(value)
            elif kind == "bool":
                raw, dtype, data = NO_INDEX, TYPE_INT_BOOLEAN, (0xFFFFFFFF if value else 0)
            elif kind == "ref":
                raw, dtype, data = NO_INDEX, TYPE_REFERENCE, int(value)
            else:
                raise ValueError("bad kind " + kind)
            attr_bytes += u32(ns_idx) + u32(name_idx) + u32(raw) + u16(8) + u16((dtype << 8) | 0) + u32(data)
        body += u16(20) + u16(20) + u16(len(attrs)) + u16(0) + u16(0) + u16(0) + attr_bytes
        self.chunks.append(self._node(0x0102, body))

    def end(self, name):
        self.chunks.append(self._node(0x0103, u32(NO_INDEX) + u32(self.s(name))))

    def string_pool(self):
        data = bytearray()
        offsets = []
        for st in self.strings:
            offsets.append(len(data))
            data += u16(len(st)) + st.encode("utf-16-le") + u16(0)
            while len(data) % 4:
                data += b"\x00"
        header_size = 28
        strings_start = header_size + 4 * len(self.strings)
        size = strings_start + len(data)
        chunk = (u16(0x0001) + u16(header_size) + u32(size)
                 + u32(len(self.strings)) + u32(0) + u32(0)
                 + u32(strings_start) + u32(0))
        chunk += b"".join(u32(o) for o in offsets)
        chunk += bytes(data)
        return chunk

    def resource_map(self):
        ids = [ATTR_IDS[n] for n in self.attr_order]
        return u16(0x0180) + u16(8) + u32(8 + 4 * len(ids)) + b"".join(u32(i) for i in ids)

    def build(self):
        pool = self.string_pool()
        rmap = self.resource_map()
        body = b"".join(self.chunks)
        total = 8 + len(pool) + len(rmap) + len(body)
        return u16(0x0003) + u16(8) + u32(total) + pool + rmap + body


def build_manifest():
    a = AxmlBuilder()
    a.start_ns("android", ANDROID_NS)
    a.start("manifest", [
        (None, "package", "str", "com.mh.cimahub"),
        ("android", "versionCode", "int", 6),
        ("android", "versionName", "str", "3.1"),
    ])
    a.start("uses-sdk", [
        ("android", "minSdkVersion", "int", 24),
        ("android", "targetSdkVersion", "int", 34),
    ])
    a.end("uses-sdk")
    for perm in ("android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE"):
        a.start("uses-permission", [("android", "name", "str", perm)])
        a.end("uses-permission")
    a.start("application", [
        ("android", "label", "str", "CimaHub"),
        ("android", "icon", "ref", DRAWABLE_IC_MEDIA_PLAY),
        ("android", "theme", "ref", STYLE_DEVICE_DEFAULT_NO_ACTION_BAR),
        ("android", "usesCleartextTraffic", "bool", True),
        ("android", "hardwareAccelerated", "bool", True),
        ("android", "allowBackup", "bool", True),
        ("android", "supportsRtl", "bool", True),
        ("android", "resizeableActivity", "bool", True),
        ("android", "enableOnBackInvokedCallback", "bool", False),
    ])
    # 0x0080 orientation | 0x0010 keyboard | 0x0020 keyboardHidden | 0x0100 screenLayout
    # | 0x0200 uiMode | 0x0400 screenSize | 0x0800 smallestScreenSize
    a.start("activity", [
        ("android", "name", "str", ".MainActivity"),
        ("android", "exported", "bool", True),
        ("android", "launchMode", "int", 2),
        ("android", "configChanges", "hex", 0x0FB0),
        ("android", "screenOrientation", "int", -1),
    ])
    a.start("intent-filter")
    a.start("action", [("android", "name", "str", "android.intent.action.MAIN")])
    a.end("action")
    a.start("category", [("android", "name", "str", "android.intent.category.LAUNCHER")])
    a.end("category")
    a.end("intent-filter")
    a.end("activity")
    a.end("application")
    a.end("manifest")
    a.end_ns("android", ANDROID_NS)
    return a.build()


def run(cmd, cwd=None):
    print("+", " ".join(str(c) for c in cmd))
    p = subprocess.run(cmd, cwd=cwd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    if p.stdout.strip():
        print(p.stdout.strip())
    if p.returncode != 0:
        raise SystemExit("command failed (%d): %s" % (p.returncode, " ".join(map(str, cmd))))


def ensure_keystore():
    if os.path.exists(KEYSTORE):
        return
    os.makedirs(os.path.dirname(KEYSTORE), exist_ok=True)
    run(["keytool", "-genkeypair", "-v",
         "-keystore", KEYSTORE, "-alias", KS_ALIAS,
         "-keyalg", "RSA", "-keysize", "2048", "-validity", "10000",
         "-storepass", KS_PASS, "-keypass", KS_PASS,
         "-dname", "CN=CimaHub, OU=MH, O=MH, L=Cairo, C=EG"])


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--sdk", default="/tmp/opencode/sdk")
    ap.add_argument("--skip-compile", action="store_true")
    ap.add_argument("--no-sign", action="store_true")
    args = ap.parse_args()

    sdk = args.sdk
    android_jar = os.path.join(sdk, "platform", "android-34", "android.jar")
    build_tools = os.path.join(sdk, "bt", "android-14")
    d8_jar = os.path.join(build_tools, "lib", "d8.jar")
    apksigner_jar = os.path.join(build_tools, "lib", "apksigner.jar")
    for p in (android_jar, d8_jar, apksigner_jar):
        if not os.path.exists(p):
            raise SystemExit("missing SDK file: " + p)

    os.makedirs(OUT, exist_ok=True)
    classes_dir = os.path.join(OUT, "classes")
    dex_dir = os.path.join(OUT, "dex")

    if not args.skip_compile:
        shutil.rmtree(classes_dir, ignore_errors=True)
        shutil.rmtree(dex_dir, ignore_errors=True)
        os.makedirs(classes_dir, exist_ok=True)
        os.makedirs(dex_dir, exist_ok=True)

        sources = []
        for base, _, files in os.walk(JAVA_SRC):
            for f in files:
                if f.endswith(".java"):
                    sources.append(os.path.join(base, f))
        run(["javac", "-encoding", "UTF-8", "-source", "8", "-target", "8",
             "-Xlint:-options", "-classpath", android_jar, "-d", classes_dir] + sources)

        class_files = []
        for base, _, files in os.walk(classes_dir):
            for f in files:
                if f.endswith(".class"):
                    class_files.append(os.path.join(base, f))
        run(["java", "-Xmx2g", "-cp", d8_jar, "com.android.tools.r8.D8",
             "--release", "--min-api", "24", "--lib", android_jar,
             "--output", dex_dir] + class_files)

    manifest_path = os.path.join(OUT, "AndroidManifest.xml")
    with open(manifest_path, "wb") as f:
        f.write(build_manifest())
    print("wrote", manifest_path, os.path.getsize(manifest_path), "bytes")

    dex_path = os.path.join(dex_dir, "classes.dex")
    if not os.path.exists(dex_path):
        raise SystemExit("classes.dex not found: " + dex_path)

    unsigned = os.path.join(OUT, "cimahub-unsigned.apk")
    if os.path.exists(unsigned):
        os.remove(unsigned)
    with zipfile.ZipFile(unsigned, "w", zipfile.ZIP_DEFLATED) as z:
        zi = zipfile.ZipInfo("AndroidManifest.xml", date_time=(2026, 1, 1, 0, 0, 0))
        zi.compress_type = zipfile.ZIP_DEFLATED
        z.writestr(zi, open(manifest_path, "rb").read())
        zi = zipfile.ZipInfo("classes.dex", date_time=(2026, 1, 1, 0, 0, 0))
        zi.compress_type = zipfile.ZIP_DEFLATED
        z.writestr(zi, open(dex_path, "rb").read())
        assets_dir = os.path.join(ROOT, "app", "src", "main", "assets")
        if os.path.isdir(assets_dir):
            for base, _, files in os.walk(assets_dir):
                for f in sorted(files):
                    full = os.path.join(base, f)
                    rel = os.path.relpath(full, assets_dir).replace(os.sep, "/")
                    zi = zipfile.ZipInfo("assets/" + rel, date_time=(2026, 1, 1, 0, 0, 0))
                    zi.compress_type = zipfile.ZIP_DEFLATED
                    z.writestr(zi, open(full, "rb").read())
    print("wrote", unsigned, os.path.getsize(unsigned), "bytes")

    if args.no_sign:
        return

    ensure_keystore()
    signed = os.path.join(OUT, "cimahub.apk")
    if os.path.exists(signed):
        os.remove(signed)
    run(["java", "-jar", apksigner_jar, "sign",
         "--ks", KEYSTORE, "--ks-key-alias", KS_ALIAS,
         "--ks-pass", "pass:" + KS_PASS, "--key-pass", "pass:" + KS_PASS,
         "--min-sdk-version", "24",
         "--v1-signing-enabled", "true", "--v2-signing-enabled", "true",
         "--out", signed, unsigned])
    run(["java", "-jar", apksigner_jar, "verify", "--verbose", "--print-certs", signed])
    print("\nAPK ready:", signed, os.path.getsize(signed), "bytes")


if __name__ == "__main__":
    main()
