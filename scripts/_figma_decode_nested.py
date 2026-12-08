import base64
import gzip
import json
import re
from pathlib import Path

ROOT = Path(r"c:\Users\alexs\Downloads\Stackward – UI-Flow.html")
data = ROOT.read_text(encoding="utf-8", errors="replace")
outer_pat = re.compile(
    r'"([0-9a-f-]{36})":\{"mime":"text/html","compressed":true,"data":"([^"]+)"'
)


def decompress_frame(outer_html: str) -> str:
    """Frames are often a second bundler page; find largest gzip blob or inner HTML."""
    inner_pat = re.compile(
        r'"([0-9a-f-]{36})":\{"mime":"text/html","compressed":true,"data":"([^"]+)"'
    )
    best = outer_html
    best_len = 0
    for _, b64 in inner_pat.findall(outer_html):
        try:
            text = gzip.decompress(base64.b64decode(b64)).decode("utf-8", errors="replace")
        except Exception:
            continue
        if len(text) > best_len:
            best_len = len(text)
            best = text
    return best


def main() -> None:
    for u, b64 in outer_pat.findall(data):
        outer = gzip.decompress(base64.b64decode(b64)).decode("utf-8", errors="replace")
        title_m = re.search(r"<title>([^<]+)", outer)
        title = title_m.group(1).strip() if title_m else u
        inner = decompress_frame(outer)
        if len(inner) < 5000:
            inner = outer  # maybe single-level
        safe = re.sub(r"[^\w\-]+", "_", title)[:50]
        out = Path(__file__).parent / f"_figma_inner_{safe}.html"
        out.write_text(inner[:800000], encoding="utf-8")
        styles = re.findall(r'style="[^"]{20,600}"', inner)
        texts = [t.strip() for t in re.findall(r">([^<>]{2,100})<", inner)]
        txt_out = Path(__file__).parent / f"_figma_inner_{safe}_hints.txt"
        txt_out.write_text(
            f"title={title}\nlen={len(inner)}\nstyles={len(styles)}\n\n"
            + "\n".join(styles[:60])
            + "\n\nTEXT:\n"
            + "\n".join(texts[:80]),
            encoding="utf-8",
        )
        print(title, len(inner), "styles", len(styles))


if __name__ == "__main__":
    main()