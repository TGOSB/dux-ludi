#!/usr/bin/env python3
"""Builds app/src/main/assets/manuals.txt, the list of game manuals at the Internet Archive that the app searches.

Usage: python3 tools/manual_index.py CACHE_FOLDER

The list holds names, languages and sizes only. Delete the cache folder to fetch everything again.

Format: "@console<TAB>item<TAB>folder" starts a group, and each line after it is
"title<TAB>languages<TAB>size in KB<TAB>file". An empty file means "folder/title (languages).pdf".
A group without a folder ("-") lists whole items, and its file column is the item's name.
"""
import concurrent.futures
import html
import json
import pathlib
import re
import sys
import time
import unicodedata
import urllib.parse
import urllib.request

SITE = "https://archive.org"
AGENT = {"User-Agent": "DuxLudi-index/1.0"}
OUT = pathlib.Path(__file__).parent.parent / "app/src/main/assets/manuals.txt"
CACHE = pathlib.Path(sys.argv[1])

# Folder in the retrokit-manuals item -> console name in the app.
RETROKIT = {
    "nes": "NES", "snes": "SNES", "n64": "Nintendo 64", "gb": "Game Boy", "gbc": "Game Boy Color", "gba": "Game Boy Advance", "nds": "Nintendo DS",
    "pokemini": "Pokémon Mini", "gameandwatch": "Game & Watch", "sg-1000": "SG-1000", "mastersystem": "Master System", "megadrive": "Genesis / Mega Drive",
    "gamegear": "Game Gear", "segacd": "Sega CD", "sega32x": "Sega 32X", "saturn": "Saturn", "dreamcast": "Dreamcast", "psx": "PlayStation", "psp": "PSP",
    "pcengine": "TurboGrafx-16", "pce-cd": "TurboGrafx-CD", "supergrafx": "SuperGrafx", "neogeocd": "Neo Geo CD", "ngp": "Neo Geo Pocket",
    "ngpc": "Neo Geo Pocket Color", "wonderswan": "WonderSwan", "wonderswancolor": "WonderSwan Color", "3do": "3DO", "atari2600": "Atari 2600",
    "atari5200": "Atari 5200", "atari7800": "Atari 7800", "atarijaguar": "Atari Jaguar", "atarilynx": "Atari Lynx", "coleco": "ColecoVision",
    "intellivision": "Intellivision", "vectrex": "Vectrex", "videopac": "Odyssey 2 / Videopac", "channelf": "Channel F", "arcade": "Arcade", "daphne": "Arcade",
    "pc": "PC (DOS)", "amiga": "Amiga", "c64": "Commodore 64",
}
REGIONS = {"USA": "en", "World": "en", "Europe": "en", "UK": "en", "Australia": "en", "Canada": "en", "Japan": "ja", "Germany": "de", "France": "fr", "Spain": "es", "Italy": "it"}


def fetch(url, name):
    file = CACHE / name
    if not file.exists():
        for attempt in range(5):
            try:
                with urllib.request.urlopen(urllib.request.Request(url, headers=AGENT), timeout=90) as r:
                    file.write_bytes(r.read())
                break
            except OSError as e:
                print("retry", url, e)
                time.sleep(5 * 2 ** attempt)
        time.sleep(1)
    return file.read_text("utf-8")


def files(item):
    listed = json.loads(fetch(f"{SITE}/metadata/{item}", item + ".json")).get("files", [])
    return [(f["name"], int(f.get("size") or 0)) for f in listed if f.get("source") == "original" and f["name"].lower().endswith(".pdf") and f.get("private") != "true"]


def key(title):
    plain = unicodedata.normalize("NFD", title).encode("ascii", "ignore").decode().lower().replace("&", " and ")
    return "".join(w for w in re.findall(r"[a-z0-9]+", plain.replace("'", "")) if w not in ("the", "and"))


def split_region(name):
    """"Game, The (USA, Europe) (Rev 1)" gives the title without brackets, and the languages."""
    marks = re.findall(r"\(([^)]*)\)", name)
    codes = {REGIONS[r.strip()] for m in marks for r in m.split(",") if r.strip() in REGIONS}
    title = re.sub(r"\s*\([^)]*\)", "", name).strip()
    return title, ",".join(sorted(codes)) or "en"


def words(slug):
    small = {"of", "the", "a", "an", "and", "in", "on", "to", "for", "vs", "at", "with"}
    parts = re.split(r"[-_ ]+", slug)
    return " ".join(w if w != w.lower() or (i and w in small) else w.capitalize() for i, w in enumerate(parts) if w)


groups = []  # (console, item, folder, [(title, languages, kilobytes, file)])


def group(console, item, folder, rows, known=()):
    """Adds rows, leaving out repeats and games that [known] groups already have."""
    seen = {(key(r[0]), r[1]) for g in known for r in g[3]}
    keep = []
    for r in sorted(rows, key=lambda r: (r[0].lower(), r[1])):
        if key(r[0]) and (key(r[0]), r[1]) not in seen:
            seen.add((key(r[0]), r[1]))
            keep.append(r)
    groups.append((console, item, folder, keep))
    return groups[-1]


def retrokit(folder):
    page = fetch(f"{SITE}/download/retrokit-manuals/{folder}/{folder}-compressed.zip/", f"retrokit-{folder}.html")
    rows = []
    for name, size in re.findall(r'<tr><td><a href="[^"]*">([^<]*)\.pdf</a>.*?<td id="size">(\d+)', page):
        name = html.unescape(name)
        m = re.fullmatch(r"(.*) \(([a-z,-]+)\)", name)
        title, languages = (m[1], m[2]) if m else (name, "en")
        rows.append((title, languages, int(size) // 1024, "" if m else name + ".pdf"))
    group(RETROKIT[folder], "retrokit-manuals", f"{folder}/{folder}-compressed.zip", rows)


def plain_set(console, item, known=(), clean=lambda n: n):
    rows = []
    for path, size in files(item):
        title, languages = split_region(clean(path.rsplit("/", 1)[-1][:-4]))
        rows.append((title, languages, size // 1024, path))
    return group(console, item, "", rows, known)


def nintendo(console, item, pattern, known=()):
    """Nintendo's own files are named like manual-3DS-crashmo-en.pdf, some of them inside a folder with the game's name."""
    rows = []
    for path, size in files(item):
        m = re.search(pattern, path)
        if not m or re.search(r"single_sheet|quick_?start", path, re.I):
            continue
        stem = path.rsplit("/", 1)[-1][:-4]
        end = re.search(r"[-_](en|es|fr|de|it|pt|ja|english|spanish|french|spn|frn)$", stem, re.I)
        language = {"english": "en", "spanish": "es", "french": "fr", "spn": "es", "frn": "fr"}.get(end[1].lower(), end[1].lower()) if end else "en"
        title = m.groupdict().get("game")
        if not title:
            title = words(re.sub(r"^(manual[-_])?(3DS|WiiU|Wii|DS|GCN)[-_](eshop[-_])?", "", stem[:end.start()] if end else stem, flags=re.I).replace("e-manual", "").strip("-_ "))
        rows.append((title.strip(), language, size // 1024, path))
    return group(console, item, "", rows, known)


def single_items(console, prefix, title_pattern, known=()):
    """Items of the archive's console manual collection that hold one game each."""
    query = urllib.parse.urlencode({"q": f"collection:consolemanuals AND mediatype:texts AND identifier:{prefix}*", "fields": "identifier,title,item_size", "count": "10000"})
    rows = []
    for x in json.loads(fetch(f"{SITE}/services/search/v1/scrape?{query}", f"items-{prefix}.json"))["items"]:
        title, languages = split_region(re.sub(title_pattern, "", x["title"]))
        if not re.search(r"hardware manual|^system$|adapter|playback kit", title, re.I):
            rows.append((title, languages, 0, x["identifier"]))
    return group(console, "-", "", rows, known)


def main():
    CACHE.mkdir(parents=True, exist_ok=True)
    for folder in RETROKIT:
        retrokit(folder)
    ps2 = plain_set("PlayStation 2", "SonyPlaystation2Manuals_201812")
    single_items("PlayStation 2", "ps2_", r"$^", [ps2])
    plain_set("GameCube", "NintendoGameCubeManuals")
    xbox_items = single_items("Xbox", "xboxmanual_", r"^XBOX Manual: ")
    plain_set("Xbox", "MicrosoftXboxManuals", [xbox_items], lambda n: re.sub(r"(?<=[a-z0-9.])(?=[A-Z])", " ", re.sub(r"(usa|europe|world)([a-z]{2})*$", "", n)).replace("-", " - "))
    plain_set("Xbox 360", "xbox-360-marketplace-game-manuals")
    plain_set("PS Vita", "persona-4-golden")
    plain_set("Virtual Boy", "NintendoVirtualBoyManuals")
    folder = r"/(?:Game Electronic Manuals|Game Instruction Booklets|Games)/(?P<game>[^/]+)/"
    n3ds = nintendo("Nintendo 3DS", "nintendo-manual-booklet-e.t.c-as-pdfs", "Nintendo 3DS" + folder)
    nintendo("Nintendo 3DS", "nintendo-manuals-official-webpage", "^3ds_games/", [n3ds])
    wii = nintendo("Wii", "nintendo-manual-booklet-e.t.c-as-pdfs", "Nintendo Wii" + folder)
    plain_set("Wii", "wii-manuals_202508", [wii])
    nintendo("Wii U", "nintendo-manuals-official-webpage", "^wiiu_games/")

    lines, total = [], 0
    for console, item, folder, rows in groups:
        lines.append(f"@{console}\t{item}\t{folder}")
        lines += ["\t".join(map(str, r)) for r in rows]
        total += len(rows)
        print(f"{console:24}{len(rows):6}  {item}")
    OUT.write_text("\n".join(lines) + "\n", "utf-8")
    print(total, "manuals,", OUT.stat().st_size // 1024, "KB")


main()
