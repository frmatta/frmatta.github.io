"""Fr. Matta Library — local web app (كتابات الأب متى المسكين ومجلة مرقس).

One program. The books come from (settings screen, or config.json written by the installer):
  offline - a LibraryData folder on this computer.
  online  - a Google Drive folder; each book is downloaded the first time it is opened.
Runs a small web server on 127.0.0.1 and opens it in the default browser, or runs under
IIS as a web site (HttpPlatformHandler). The installer sets the site up; the site itself
has no settings. Search uses the bundled SQLite FTS4 index.
"""
import html
import json
import mimetypes
import os
import re
import shutil
import socket
import sqlite3
import subprocess
import sys
import threading
import time
import urllib.request
import webbrowser
import zlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

import norm

APP_NAME = "FrMattaLibrary"
DATA_NAME = "FrMattaBooksLibrary"  # name of the data folder since version 3: keeps books already downloaded
DEFAULT_FOLDER = "1kih37fd7ZUA7I9BLhrrskgdq6N4jzx-c"
FOLDER_NAMES = {"books": ("fr matta", "frmatta", "books"), "markos": ("markos", "morcos"),
                "about": ("fr matta - about", "frmatta - about", "about")}
EXTRA_ID = 1000000
PORT = 47321
IDLE_LIMIT = 300  # desktop mode: stop when no browser tab has called for 5 minutes
CAT_FOLDER = {"books": "Fr Matta", "markos": "Markos", "about": "Fr Matta - About"}
MONTH_ALIASES = [["يناير"], ["فبراير"], ["مارس"], ["ابريل"], ["مايو"], ["يونيو", "يونيه"],
                 ["يوليو", "يوليه"], ["اغسطس"], ["سبتمبر"], ["اكتوبر"], ["نوفمبر"], ["ديسمبر"]]

if getattr(sys, "frozen", False):
    BASE = os.path.dirname(sys.executable)
    RES = getattr(sys, "_MEIPASS", BASE)
else:
    BASE = os.path.dirname(os.path.abspath(__file__))
    RES = BASE
WEB = os.path.join(RES, "web")


def arg_value(name):
    if name in sys.argv:
        i = sys.argv.index(name)
        if i + 1 < len(sys.argv):
            return sys.argv[i + 1]
    return None


# IIS (HttpPlatformHandler or ASP.NET Core Module) starts the program and gives it a port.
IIS_PORT = os.environ.get("HTTP_PLATFORM_PORT") or os.environ.get("ASPNETCORE_PORT") or arg_value("--port")
SERVER_MODE = bool(IIS_PORT) or "--server" in sys.argv


def _version():
    for f in (os.path.join(RES, "VERSION"), os.path.join(BASE, "..", "VERSION")):
        try:
            with open(f, "r", encoding="utf-8-sig") as fh:
                return fh.read().strip()
        except OSError:
            pass
    return "?"


VERSION = _version()
PORTABLE = os.path.exists(os.path.join(BASE, "portable.txt"))


def _writable(d):
    try:
        os.makedirs(d, exist_ok=True)
        t = os.path.join(d, ".w")
        with open(t, "w") as f:
            f.write("1")
        os.remove(t)
        return True
    except Exception:
        return False


def _data_dir():
    cands = []
    if PORTABLE or SERVER_MODE:
        cands.append(os.path.join(BASE, "UserData"))  # keep everything beside the program
    if not SERVER_MODE and os.environ.get("APPDATA"):
        cands.append(os.path.join(os.environ["APPDATA"], DATA_NAME))
    cands += [os.path.join(BASE, "UserData"),
              os.path.join(os.environ.get("TEMP") or os.path.expanduser("~"), DATA_NAME)]
    for d in cands:
        if _writable(d):
            return d
    return cands[-1]


DATA = _data_dir()
CACHE = os.path.join(DATA, "pdfs")
os.makedirs(CACHE, exist_ok=True)


def find_db():
    for p in (os.path.join(BASE, "library.db"), os.path.join(BASE, "data", "library.db"),
              os.path.join(RES, "library.db")):
        if os.path.exists(p):
            return p
    raise FileNotFoundError("library.db")


# ------------------------------------------------------------------ settings
def read_json(path):
    try:
        with open(path, "r", encoding="utf-8-sig") as f:
            return json.load(f)
    except Exception:
        return None


def is_library_data(d):
    return bool(d) and os.path.isdir(os.path.join(d, CAT_FOLDER["books"]))


def _abs(p):
    return os.path.normpath(p if os.path.isabs(p) else os.path.join(BASE, p))


def find_library():
    for c in (os.path.join(BASE, "LibraryData"), os.path.join(BASE, "..", "LibraryData"),
              os.path.join(BASE, "..", "..", "LibraryData")):
        if is_library_data(c):
            return os.path.abspath(c)
    return ""


def settings():
    """Choices of the settings screen, else of the installer (config.json), else found beside the program.
    Running the installer again (new "stamp") replaces choices made earlier in the settings screen."""
    conf = read_json(os.path.join(BASE, "config.json")) or {}
    user = {} if SERVER_MODE else read_json(os.path.join(DATA, "settings.json")) or {}
    s = user if user and user.get("stamp") == conf.get("stamp") else conf
    lib = s.get("libraryData") or ""
    lib = _abs(lib) if lib else find_library()
    mode = s.get("mode")
    if mode not in ("offline", "online"):
        mode = "offline" if is_library_data(lib) else "online"
    return {"mode": mode, "libraryData": lib, "driveFolder": s.get("driveFolder") or DEFAULT_FOLDER,
            "stamp": conf.get("stamp")}


def save_settings(**changes):
    s = dict(settings(), **changes)
    with open(os.path.join(DATA, "settings.json"), "w", encoding="utf-8") as f:
        json.dump(s, f, ensure_ascii=False, indent=2)


def masked_link():
    """Only the beginning of the link is ever sent to the browser."""
    return "drive.google.com/…/" + settings()["driveFolder"][:4] + "••••••••"


def parse_link(link):
    link = (link or "").strip()
    m = re.search(r"/folders/([\w-]{15,})", link) or re.search(r"[?&]id=([\w-]{15,})", link)
    if m:
        return m.group(1)
    return link if re.fullmatch(r"[\w-]{20,}", link) else None


# ------------------------------------------------------------------ database
DB = sqlite3.connect(find_db(), check_same_thread=False)
DB_LOCK = threading.Lock()


def q(sql, args=()):
    with DB_LOCK:
        cur = DB.execute(sql, args)
        cols = [c[0] for c in cur.description]
        return [dict(zip(cols, r)) for r in cur.fetchall()]


def has_table(name):
    return bool(q("SELECT name FROM sqlite_master WHERE type='table' AND name=?", (name,)))


if has_table("docinfo"):
    DOCS = {d["id"]: d for d in q("SELECT d.id,d.cat,d.title,d.drive_id AS driveId,d.file,d.size,d.pages,d.year,"
                                    "i.toc_page AS tocPage,i.page_offset AS pageOffset "
                                    "FROM docs d LEFT JOIN docinfo i ON i.doc=d.id ORDER BY d.id")}
else:
    DOCS = {d["id"]: d for d in q("SELECT id,cat,title,drive_id AS driveId,file,size,pages,year FROM docs ORDER BY id")}
KNOWN = {(d["cat"], (d["file"] or "").lower()): d["id"] for d in DOCS.values()}
META = {r["k"]: r["v"] for r in q("SELECT k,v FROM meta")}
HAS_ALIST = has_table("alist")
HAS_OUTLINE = has_table("outline")


def month_index(s):
    w = norm.map_chars(s or "")
    for i, al in enumerate(MONTH_ALIASES):
        if any(a in w for a in al):
            return i
    return -1


def build_match(query, phrase):
    toks = []
    for part in (query or "").split():
        star = part.endswith("*")
        ws = norm.words(part)
        for i, w in enumerate(ws):
            toks.append(w + "*" if star and i == len(ws) - 1 else w)
    if not toks:
        return None
    return '"' + " ".join(toks) + '"' if phrase else " ".join(toks)


def page_text(page_id):
    r = q("SELECT z FROM pages WHERE id=?", (page_id,))
    return zlib.decompress(r[0]["z"]).decode("utf-8") if r else ""


def snippet(text, query):
    targets = norm.words(query.replace("*", " "))
    prefix = "*" in query
    if not targets or not text:
        return {"pre": text[:220], "hit": "", "post": ""}
    first = targets[0]
    for m in re.finditer(r"\S+", text):
        ws = norm.words(m.group(0))
        if any(w == first or (prefix and w.startswith(first)) for w in ws):
            s = max(0, m.start() - 110)
            e = min(len(text), m.end() + 110)
            return {"pre": ("…" if s > 0 else "") + text[s:m.start()].replace("\n", " "),
                    "hit": m.group(0),
                    "post": text[m.end():e].replace("\n", " ") + ("…" if e < len(text) else "")}
    return {"pre": text[:220].replace("\n", " "), "hit": "", "post": ""}


# ------------------------------------------------------------------ Google Drive folder
DRIVE_FILE = os.path.join(DATA, "drive.json")  # files of a folder other than the original one


def list_drive(fid):
    req = urllib.request.Request("https://drive.google.com/embeddedfolderview?id=" + fid,
                                 headers={"User-Agent": "Mozilla/5.0"})
    with urllib.request.urlopen(req, timeout=60) as r:
        page = r.read().decode("utf-8", "replace")
    pat = re.compile(r'<div class="flip-entry" id="entry-([^"]+)"(.*?)<div class="flip-entry-title">(.*?)</div>', re.S)
    return [{"id": a, "title": html.unescape(t).strip(), "folder": "/folders/" in m} for a, m, t in pat.findall(page)]


def read_drive_folder(fid):
    """{"books/04.pdf": drive id}: sub-folders found by name, or all PDF files of a simple folder."""
    root, files = list_drive(fid), {}

    def add(cat, items):
        for i in items:
            if not i["folder"] and i["title"].lower().endswith(".pdf"):
                files[cat + "/" + i["title"].lower()] = i["id"]
    for cat, names in FOLDER_NAMES.items():
        sub = next((i for i in root if i["folder"] and i["title"].lower() in names), None)
        if sub:
            add(cat, list_drive(sub["id"]))
    if not files:
        add("books", root)
    return files


def drive_files():
    fid = settings()["driveFolder"]
    if fid == DEFAULT_FOLDER:
        return {}  # the index already has the files of the original folder
    d = read_json(DRIVE_FILE) or {}
    return d.get("files", {}) if d.get("folder") == fid else {}


def save_drive_files(fid, files):
    with open(DRIVE_FILE, "w", encoding="utf-8") as f:
        json.dump({"folder": fid, "files": files}, f, ensure_ascii=False)


def drive_start():
    """The installer only writes the link; its files are read when the program starts."""
    fid = settings()["driveFolder"]
    if fid != DEFAULT_FOLDER and not drive_files():
        try:
            files = read_drive_folder(fid)
            if files:
                save_drive_files(fid, files)
        except Exception:
            pass
    refresh_sources()


def refresh_sources():
    """Drive ids of the chosen folder, and new files that the index doesn't know (open, not searchable)."""
    global DOCS
    files, s = drive_files(), settings()
    for d in DOCS.values():
        if d["id"] < EXTRA_ID:
            d.setdefault("indexId", d["driveId"])
            d["driveId"] = files.get(d["cat"] + "/" + d["file"].lower(), d["indexId"])
    extra = {k: v for k, v in files.items()}
    if s["mode"] == "offline" and is_library_data(s["libraryData"]):
        for cat, folder in CAT_FOLDER.items():
            try:
                for f in os.listdir(os.path.join(s["libraryData"], folder)):
                    if f.lower().endswith(".pdf"):
                        extra.setdefault(cat + "/" + f.lower(), None)
            except OSError:
                pass
    new, n = {}, EXTRA_ID
    for key in sorted(extra):
        cat, file = key.split("/", 1)
        if (cat, file) in KNOWN:
            continue
        name = file[:-4]
        n += 1
        new[n] = {"id": n, "cat": cat, "title": "مجلة مرقس " + name if cat == "markos" else name,
                  "driveId": extra[key], "file": file, "size": 0, "pages": None,
                  "year": int(name) if name.isdigit() else 0, "tocPage": None, "pageOffset": None}
    DOCS = {**{i: d for i, d in DOCS.items() if i < EXTRA_ID}, **new}


# ------------------------------------------------------------------ files / downloads
def local_path(doc):
    s = settings()
    if s.get("mode") != "offline" or not s.get("libraryData"):
        return None
    p = os.path.join(s["libraryData"], CAT_FOLDER.get(doc["cat"], ""), doc["file"])
    return p if os.path.exists(p) else None


def cached_path(doc):
    if not doc["driveId"]:
        return None
    p = os.path.join(CACHE, doc["driveId"] + ".pdf")
    return p if os.path.exists(p) and os.path.getsize(p) > 1024 else None


def doc_path(doc):
    return local_path(doc) or cached_path(doc)


PROGRESS = {}
PROGRESS_LOCK = threading.Lock()


def _download(doc):
    dest = os.path.join(CACHE, doc["driveId"] + ".pdf")
    tmp = dest + ".part"
    url = "https://drive.usercontent.google.com/download?id=%s&export=download&confirm=t" % doc["driveId"]
    st = PROGRESS[doc["id"]]
    try:
        for _ in range(3):
            req = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0 " + APP_NAME})
            with urllib.request.urlopen(req, timeout=60) as r:
                ctype = r.headers.get("Content-Type", "")
                if ctype.startswith("text/html"):
                    body = r.read(200000).decode("utf-8", "replace")
                    m = re.search(r'name="uuid" value="([^"]+)"', body)
                    if m and "uuid=" not in url:
                        url += "&uuid=" + m.group(1)
                        continue
                    raise RuntimeError("Google Drive refused the download")
                st["total"] = int(r.headers.get("Content-Length") or 0) or doc.get("size") or 0
                with open(tmp, "wb") as f:
                    while True:
                        chunk = r.read(1 << 16)
                        if not chunk:
                            break
                        f.write(chunk)
                        st["got"] += len(chunk)
                if os.path.getsize(tmp) < 1024:
                    raise RuntimeError("empty file")
                os.replace(tmp, dest)
                st["done"] = True
                return
        raise RuntimeError("download failed")
    except Exception as e:
        st["error"] = str(e)
        try:
            os.remove(tmp)
        except OSError:
            pass


def start_download(doc):
    with PROGRESS_LOCK:
        st = PROGRESS.get(doc["id"])
        if st and not st.get("error") and not st.get("done"):
            return st
        st = {"got": 0, "total": doc.get("size") or 0, "done": False, "error": None}
        PROGRESS[doc["id"]] = st
    threading.Thread(target=_download, args=(doc,), daemon=True).start()
    return st


def pick_folder():
    try:
        import tkinter
        from tkinter import filedialog
        root = tkinter.Tk()
        root.withdraw()
        root.attributes("-topmost", True)
        d = filedialog.askdirectory(title="اختر فولدر الكتب LibraryData")
        root.destroy()
        return os.path.normpath(d) if d else None
    except Exception:
        return None


# ------------------------------------------------------------------ HTTP
SERVER = None


ADMIN_ONLY = {"quit", "pick-folder", "open-external", "set-settings", "set-drive", "cache-clear", "cache-info"}


def api(path, p):
    g = lambda k, d="": (p.get(k) or [d])[0]
    if path == "ping":
        return {"app": APP_NAME}
    if SERVER_MODE and path in ADMIN_ONLY:
        return {"error": "not available on the web site"}
    if path == "info":
        s = settings()
        counts = {c: sum(1 for d in DOCS.values() if d["cat"] == c) for c in CAT_FOLDER}
        return {"server": SERVER_MODE,
                "settings": {"mode": s["mode"], "libraryData": "" if SERVER_MODE else s["libraryData"],
                             "drive": "" if SERVER_MODE else masked_link(),
                             "driveDefault": s["driveFolder"] == DEFAULT_FOLDER},
                "libraryOk": s["mode"] != "offline" or is_library_data(s["libraryData"]),
                "version": VERSION, "built": META.get("built"), "pages": META.get("pages"),
                "docs": META.get("docs"), "counts": counts}
    if path == "docs":
        cat = g("cat")
        saved = set(os.listdir(CACHE))
        # the Drive ids stay in the program: the page doesn't need them
        return [dict({k: v for k, v in d.items() if k not in ("driveId", "indexId")},
                     available=bool(local_path(d)) or (d["driveId"] or "") + ".pdf" in saved)
                for d in sorted(DOCS.values(), key=lambda d: (d["year"] or 0) if cat == "markos" else d["id"])
                if d["cat"] == cat]
    if path == "alist":
        if not HAS_ALIST:
            return []
        return q("SELECT year,month,mpage,title,author,doc,page,found FROM alist WHERE kind=? ORDER BY id", (g("kind"),))
    if path == "outline":
        if not HAS_OUTLINE:
            return []
        return q("SELECT level,title,page FROM outline WHERE doc=? ORDER BY id", (int(g("doc", "0")),))
    if path == "search":
        query, scope = g("q"), g("scope")
        match = build_match(query, g("phrase") == "1")
        if not match:
            return {"hits": [], "error": "empty"}
        t0 = time.time()
        limit = 3000
        sql = ("SELECT p.id AS pageId, p.doc AS docId, p.page AS page FROM fts JOIN pages p ON p.id = fts.docid "
               "JOIN docs d ON d.id = p.doc WHERE fts MATCH ?" + (" AND d.cat = ?" if scope else "") +
               " ORDER BY p.id LIMIT %d" % limit)
        try:
            rows = q(sql, (match, scope) if scope else (match,))
        except sqlite3.Error as e:
            return {"hits": [], "error": str(e)}
        for r in rows:
            r["snip"] = snippet(page_text(r["pageId"]), query)
        return {"hits": rows, "limited": len(rows) >= limit, "ms": int((time.time() - t0) * 1000)}
    if path == "issue":
        year = int(g("year", "0") or 0)
        vol = next((d for d in DOCS.values() if d["cat"] == "markos" and d["year"] == year), None)
        if not vol:
            return None
        mi = int(g("month", "0") or 0)
        start = None
        if HAS_OUTLINE:
            for o in q("SELECT title,page FROM outline WHERE doc=? ORDER BY id", (vol["id"],)):
                if month_index(o["title"]) == mi:
                    start = o["page"]
                    break
        pg = max(1, int(g("page", "1") or 1))
        target = start + pg - 1 if start else round(mi * (vol["pages"] or 0) / 12.0) + pg
        return {"docId": vol["id"], "page": max(1, min(target, vol["pages"] or target)), "exact": bool(start)}
    if path == "resolve":
        doc = DOCS.get(int(g("doc", "0")))
        if not doc:
            return {"error": "unknown"}
        if doc_path(doc):
            return {"ready": True, "title": doc["title"], "pages": doc["pages"],
                    "tocPage": doc.get("tocPage"), "pageOffset": doc.get("pageOffset")}
        if not doc["driveId"]:
            return {"error": "missing"}
        st = start_download(doc)
        note = "الملف غير موجود في فولدر الكتب، يتم تنزيله من جوجل درايف." if settings().get("mode") == "offline" else None
        return {"ready": False, "note": note, "title": doc["title"], "pages": doc["pages"],
                "tocPage": doc.get("tocPage"), "pageOffset": doc.get("pageOffset"), **st}
    if path == "progress":
        doc = DOCS.get(int(g("doc", "0")))
        st = PROGRESS.get(doc["id"]) if doc else None
        return st or {"error": "none"}
    if path == "open-external":
        doc = DOCS.get(int(g("doc", "0")))
        pth = doc and doc_path(doc)
        if pth:
            os.startfile(pth)  # noqa: only on Windows
        return {"ok": bool(pth)}
    if path == "pick-folder":
        d = pick_folder()
        return {"path": d, "ok": is_library_data(d)} if d else None
    if path == "set-settings":
        mode = g("mode")
        if mode not in ("offline", "online"):
            return {"error": "mode"}
        if mode == "offline" and not is_library_data(g("libraryData")):
            return {"error": "folder"}
        save_settings(mode=mode, libraryData=g("libraryData"))
        refresh_sources()
        return {"ok": True}
    if path == "set-drive":
        fid = DEFAULT_FOLDER if g("reset") == "1" else parse_link(g("link"))
        if not fid:
            return {"error": "link"}
        files = {}
        if fid != DEFAULT_FOLDER:
            try:
                files = read_drive_folder(fid)
            except Exception:
                return {"error": "open"}
            if not files:
                return {"error": "empty"}
            save_drive_files(fid, files)
        save_settings(driveFolder=fid)
        refresh_sources()
        return {"ok": True, "count": len(files), "drive": masked_link()}
    if path == "cache-info":
        files = [f for f in os.listdir(CACHE) if f.endswith(".pdf")]
        return {"count": len(files), "size": sum(os.path.getsize(os.path.join(CACHE, f)) for f in files)}
    if path == "cache-clear":
        for f in os.listdir(CACHE):
            try:
                os.remove(os.path.join(CACHE, f))
            except OSError:
                pass
        return True
    if path == "quit":
        threading.Timer(0.3, lambda: SERVER.shutdown()).start()
        return True
    raise KeyError(path)


class Handler(BaseHTTPRequestHandler):
    server_version = APP_NAME
    protocol_version = "HTTP/1.1"

    def log_message(self, *a):
        pass

    def send_bytes(self, data, ctype, code=200, extra=None):
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "no-store")
        for k, v in (extra or {}).items():
            self.send_header(k, v)
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(data)

    def do_HEAD(self):
        self.do_GET()

    def do_GET(self):
        global LAST_SEEN
        LAST_SEEN = time.time()
        u = urlparse(self.path)
        path = u.path
        try:
            if path.startswith("/api/"):
                if not SERVER_MODE and self.headers.get("Sec-Fetch-Site") == "cross-site":
                    return self.send_bytes(b"forbidden", "text/plain", 403)  # other web sites can't use the program
                res = api(path[5:], parse_qs(u.query))
                return self.send_bytes(json.dumps(res, ensure_ascii=False).encode("utf-8"), "application/json; charset=utf-8")
            if path.startswith("/pdf/"):
                return self.send_pdf(path[5:])
            name = "index.html" if path in ("/", "") else path.lstrip("/")
            if name == "web.config":
                return self.send_bytes(b"not found", "text/plain", 404)
            f = os.path.normpath(os.path.join(WEB, name))
            if not f.startswith(os.path.normpath(WEB)) or not os.path.isfile(f):
                return self.send_bytes(b"not found", "text/plain", 404)
            ctype = mimetypes.guess_type(f)[0] or "application/octet-stream"
            if ctype.startswith("text/") or ctype.endswith("javascript"):
                ctype += "; charset=utf-8"
            with open(f, "rb") as fh:
                return self.send_bytes(fh.read(), ctype)
        except KeyError:
            return self.send_bytes(b"not found", "text/plain", 404)
        except (BrokenPipeError, ConnectionResetError, ConnectionAbortedError):
            pass
        except Exception as e:
            try:
                self.send_bytes(json.dumps({"error": str(e)}).encode(), "application/json", 500)
            except Exception:
                pass

    def send_pdf(self, rest):
        m = re.match(r"(\d+)", rest)
        doc = DOCS.get(int(m.group(1))) if m else None
        pth = doc and doc_path(doc)
        if not pth:
            return self.send_bytes(b"not available", "text/plain", 404)
        size = os.path.getsize(pth)
        start, end = 0, size - 1
        rng = self.headers.get("Range")
        code = 200
        if rng:
            mm = re.match(r"bytes=(\d*)-(\d*)", rng)
            if mm:
                if mm.group(1):
                    start = int(mm.group(1))
                    if mm.group(2):
                        end = min(int(mm.group(2)), size - 1)
                elif mm.group(2):
                    start = max(0, size - int(mm.group(2)))
                code = 206
        length = end - start + 1
        self.send_response(code)
        self.send_header("Content-Type", "application/pdf")
        self.send_header("Accept-Ranges", "bytes")
        self.send_header("Content-Length", str(length))
        self.send_header("Content-Disposition", "inline")
        if code == 206:
            self.send_header("Content-Range", "bytes %d-%d/%d" % (start, end, size))
        self.end_headers()
        if self.command == "HEAD":
            return
        with open(pth, "rb") as f:
            f.seek(start)
            left = length
            while left > 0:
                chunk = f.read(min(1 << 20, left))
                if not chunk:
                    break
                self.wfile.write(chunk)
                left -= len(chunk)


# ------------------------------------------------------------------ start
LAST_SEEN = time.time()


def already_running(port):
    try:
        with urllib.request.urlopen("http://127.0.0.1:%d/api/ping" % port, timeout=1.5) as r:
            return APP_NAME in r.read().decode("utf-8", "replace")
    except Exception:
        return False


def open_ui(url):
    """Open the library in the default Windows browser (Chrome, Edge, Firefox...)."""
    try:
        os.startfile(url)  # noqa: Windows only
    except Exception:
        webbrowser.open(url)


def idle_watch():
    # Desktop mode: the page calls the server every 30 s; when every tab is closed, stop.
    while True:
        time.sleep(15)
        busy = any(not st.get("done") and not st.get("error") for st in list(PROGRESS.values()))
        if not busy and time.time() - LAST_SEEN > IDLE_LIMIT:
            SERVER.shutdown()
            return


def main():
    global SERVER
    threading.Thread(target=drive_start, daemon=True).start()
    if SERVER_MODE:
        port = int(IIS_PORT or PORT)
        SERVER = ThreadingHTTPServer(("127.0.0.1", port), Handler)
        SERVER.daemon_threads = True
        SERVER.serve_forever()
        return
    url = "http://127.0.0.1:%d/" % PORT
    if already_running(PORT):
        open_ui(url)
        return
    try:
        SERVER = ThreadingHTTPServer(("127.0.0.1", PORT), Handler)
    except OSError:
        s = socket.socket()
        s.bind(("127.0.0.1", 0))
        port = s.getsockname()[1]
        s.close()
        SERVER = ThreadingHTTPServer(("127.0.0.1", port), Handler)
        url = "http://127.0.0.1:%d/" % port
    SERVER.daemon_threads = True
    if "--no-browser" not in sys.argv:
        threading.Timer(0.2, open_ui, args=(url,)).start()
    threading.Thread(target=idle_watch, daemon=True).start()
    SERVER.serve_forever()


if __name__ == "__main__":
    main()
