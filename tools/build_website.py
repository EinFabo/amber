#!/usr/bin/env python3
"""Builds sayEmber's website into website/ (served as it is by Cloudflare Pages).

The landing pages and the legal notice come from tools/website/*.html (a few "key: value" lines,
"---", then the page's body). The privacy policy pages are made from the texts the app shows,
app/src/main/res/raw/privacy_policy.txt and raw-de/privacy_policy.txt, read by the same rules as
PrivacyPolicy.parse in :core, so the website and the app never say different things.

    python3 -I tools/build_website.py           # write the pages
    python3 -I tools/build_website.py --check   # fail if a page is out of date
"""
import html
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
SOURCES = ROOT / "tools" / "website"
OUT = ROOT / "website"
SITE = "https://sayember.com"

POLICIES = [
    {"lang": "en", "path": "/privacy/", "other": "/de/datenschutz/",
     "source": ROOT / "app/src/main/res/raw/privacy_policy.txt",
     "description": "What sayEmber does with your voice, your text and everything else it touches."},
    {"lang": "de", "path": "/de/datenschutz/", "other": "/privacy/",
     "source": ROOT / "app/src/main/res/raw-de/privacy_policy.txt",
     "description": "Was sayEmber mit deiner Stimme, deinem Text und allem anderen tut."},
]

WORDS = {
    "en": {"home": "/", "privacy": "Privacy policy", "privacy_path": "/privacy/", "imprint": "Legal notice",
           "home_label": "sayEmber, home", "how": "How it works", "privacy_nav": "Privacy", "faq": "FAQ",
           "download": "Download", "app": "App", "legal": "Legal", "contact": "Contact",
           "source": "Source code", "changes": "What's new", "language": "Language",
           "about": "Voice dictation for Android, made by Fabian Raasch in Berlin."},
    "de": {"home": "/de/", "privacy": "Datenschutz", "privacy_path": "/de/datenschutz/", "imprint": "Impressum",
           "home_label": "sayEmber, Startseite", "how": "So geht's", "privacy_nav": "Datenschutz", "faq": "Fragen",
           "download": "Herunterladen", "app": "App", "legal": "Rechtliches", "contact": "Kontakt",
           "source": "Quellcode", "changes": "Neuigkeiten", "language": "Sprache",
           "about": "Diktieren auf Android, entwickelt von Fabian Raasch in Berlin."},
}

RELEASES = "https://github.com/EinFabo/amber/releases"
GLOBE = ('<svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="9"/>'
         '<path d="M3 12h18M12 3c2.5 2.7 3.8 5.7 3.8 9s-1.3 6.3-3.8 9c-2.5-2.7-3.8-5.7-3.8-9S9.5 5.7 12 3Z"/></svg>')

# On the English start page only: a browser set to German goes to /de/ on its first visit from
# elsewhere. "English" in the footer links to /?lang=en, which stays. Nothing is stored.
REDIRECT = ("<script>(function(){var l=(navigator.languages&&navigator.languages[0])||navigator.language||'';"
            "if(/^de\\b/i.test(l)&&location.search.indexOf('lang=en')<0&&document.referrer.indexOf(location.origin)!==0)"
            "location.replace('/de/');})();</script>\n")

URL = re.compile(r"https://[^\s)<]+[^\s).,;:<]")


def shell(meta, body):
    lang = meta["lang"]
    w = WORDS[lang]
    other = meta.get("other")
    alternates = ""
    if other:
        other_lang = "de" if lang == "en" else "en"
        alternates = (f'<link rel="alternate" hreflang="{lang}" href="{SITE}{meta["path"]}">\n'
                      f'<link rel="alternate" hreflang="{other_lang}" href="{SITE}{other}">\n')
        if "/" in (meta["path"], other):
            alternates += f'<link rel="alternate" hreflang="x-default" href="{SITE}/">\n'
    # The footer's language choice: the same page in the other language where there is one.
    en_href = (meta["path"] if lang == "en" else other) or "/"
    de_href = (meta["path"] if lang == "de" else other) or "/de/"
    if en_href == "/":
        en_href = "/?lang=en"
    current = ' aria-current="true"'
    languages = (f'<span class="language">{GLOBE}<span class="sr">{w["language"]}:</span>'
                 f'<a href="{en_href}" hreflang="en" lang="en"{current if lang == "en" else ""}>English</a>'
                 f'<a href="{de_href}" hreflang="de" lang="de"{current if lang == "de" else ""}>Deutsch</a></span>')
    script = f'<script src="{meta["script"]}" defer></script>\n' if meta.get("script") else ""
    redirect = REDIRECT if meta.get("redirect") else ""
    home = w["home"]
    return f"""<!DOCTYPE html>
<html lang="{lang}">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
{redirect}<title>{html.escape(meta["title"])}</title>
<meta name="description" content="{html.escape(meta["description"])}">
{"" if meta["path"].endswith(".html") else f'<link rel="canonical" href="{SITE}{meta["path"]}">'}
{alternates}<meta name="theme-color" content="#0a0a0a">
<link rel="icon" href="/favicon.png" type="image/png">
<link rel="apple-touch-icon" href="/apple-touch-icon.png">
<link rel="preload" href="/fonts/bricolage-grotesque.woff2" as="font" type="font/woff2" crossorigin>
<link rel="stylesheet" href="/style.css">
{script}</head>
<body>
<header class="masthead">
<div class="wrap">
<a class="wordmark" href="{home}" aria-label="{w["home_label"]}">say<span>Ember</span></a>
<nav aria-label="{w["home_label"]}">
<a href="{home}#how">{w["how"]}</a>
<a href="{home}#privacy">{w["privacy_nav"]}</a>
<a href="{home}#faq">{w["faq"]}</a>
</nav>
<a class="button small" href="{RELEASES}/latest">{w["download"]}</a>
</div>
</header>
<main>
{body.strip()}
</main>
<footer class="footer">
<div class="wrap">
<div class="footer-grid">
<div><a class="wordmark" href="{home}">say<span>Ember</span></a><p class="about">{w["about"]}</p></div>
<div><h4>{w["app"]}</h4><ul>
<li><a href="{RELEASES}/latest">{w["download"]}</a></li>
<li><a href="{RELEASES}">{w["changes"]}</a></li>
<li><a href="https://github.com/EinFabo/amber">{w["source"]}</a></li>
</ul></div>
<div><h4>{w["legal"]}</h4><ul>
<li><a href="{w["privacy_path"]}">{w["privacy"]}</a></li>
<li><a href="/impressum/">{w["imprint"]}</a></li>
</ul></div>
<div><h4>{w["contact"]}</h4><ul>
<li><a href="mailto:support@sayember.com">support@sayember.com</a></li>
</ul></div>
</div>
<div class="footer-base"><span>© 2026 Fabian Raasch</span>{languages}</div>
</div>
</footer>
</body>
</html>
"""


def read_fragment(path):
    head, body = path.read_text(encoding="utf-8").split("\n---\n", 1)
    meta = dict(line.split(": ", 1) for line in head.splitlines() if line.strip())
    return meta, body


def inline(text):
    out, last = [], 0
    for m in URL.finditer(text):
        out.append(html.escape(text[last:m.start()]))
        url = m.group(0)
        out.append(f'<a href="{html.escape(url)}">{html.escape(url)}</a>')
        last = m.end()
    out.append(html.escape(text[last:]))
    text = "".join(out)
    return re.sub(r"[\w.+-]+@sayember\.com", lambda m: f'<a href="mailto:{m.group(0)}">{m.group(0)}</a>', text)


def policy_body(text):
    """The rules of PrivacyPolicy.parse: title, headings, points (indented lines go on with the
    point), paragraphs (lines joined), and a bracketed line still to be filled in."""
    parts, lines, kind, in_list = [], [], None, False
    title = None

    def flush():
        nonlocal lines, kind
        if kind:
            joined = inline(" ".join(lines))
            parts.append(f"<li>{joined}</li>" if kind == "point" else f"<p>{joined}</p>")
        lines, kind = [], None

    def close_list():
        nonlocal in_list
        if in_list:
            parts.append("</ul>")
            in_list = False

    def start(k, line):
        nonlocal kind, in_list
        flush()
        if k == "point" and not in_list:
            parts.append("<ul>")
            in_list = True
        if k != "point":
            close_list()
        lines.append(line)
        kind = k

    for raw in text.splitlines():
        line = raw.strip()
        if not line:
            flush()
        elif line.startswith("## "):
            flush(); close_list(); parts.append(f"<h2>{inline(line[3:].strip())}</h2>")
        elif line.startswith("# "):
            flush(); close_list(); title = line[2:].strip()
        elif line.startswith("- "):
            start("point", line[2:].strip())
        elif line.startswith("[") and line.endswith("]") and kind is None:
            close_list(); parts.append(f'<p class="missing">{inline(line)}</p>')
        elif kind == "point" and not raw.startswith(" "):
            start("paragraph", line)
        elif kind is None:
            start("paragraph", line)
        else:
            lines.append(line)
    flush()
    close_list()
    body = ('<div class="wrap">\n<article class="doc">\n' + f"<h1>{html.escape(title)}</h1>\n"
            + "\n".join(parts) + "\n</article>\n</div>")
    return title, body


def pages():
    for path in sorted(SOURCES.glob("*.html")):
        meta, body = read_fragment(path)
        yield meta["path"], shell(meta, body)
    for p in POLICIES:
        title, body = policy_body(p["source"].read_text(encoding="utf-8"))
        meta = dict(p, title=f"{title}: sayEmber")
        yield p["path"], shell(meta, body)


def main():
    check = "--check" in sys.argv[1:]
    stale = []
    for path, content in pages():
        if path.endswith(".html"):
            target = OUT / path.strip("/")
        else:
            target = OUT / path.strip("/") / "index.html" if path != "/" else OUT / "index.html"
        if check:
            if not target.exists() or target.read_text(encoding="utf-8") != content:
                stale.append(str(target.relative_to(ROOT)))
        else:
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(content, encoding="utf-8")
    if stale:
        print("Out of date (run python3 -I tools/build_website.py): " + ", ".join(stale))
        sys.exit(1)
    print("OK: the website's pages are up to date." if check else "Wrote the website's pages to website/.")


if __name__ == "__main__":
    main()
