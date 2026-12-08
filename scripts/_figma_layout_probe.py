"""Pull layout hints from decoded Figma HTML frames."""
import base64
import gzip
import re
from pathlib import Path

ROOT = Path(r"c:\Users\alexs\Downloads\Stackward – UI-Flow.html")
data = ROOT.read_text(encoding="utf-8", errors="replace")
pat = re.compile(
    r'"([0-9a-f-]{36})":\{"mime":"text/html","compressed":true,"data":"([^"]+)"'
)

frames: list[tuple[str, str]] = []
for u, b64 in pat.findall(data):
    text = gzip.decompress(base64.b64decode(b64)).decode("utf-8", errors="replace")
    title_m = re.search(r"<title>([^<]+)", text)
    title = title_m.group(1).strip() if title_m else u
    frames.append((title, text))

out_dir = Path(__file__).parent
for title, text in frames:
    safe = re.sub(r"[^\w\-]+", "_", title)[:50]
    chunks = re.findall(r'style="[^"]{15,500}"', text)
    texts = [t.strip() for t in re.findall(r">([^<>]{2,80})<", text) if t.strip()][:40]
    snip = (
        f"TITLE: {title}\nbytes: {len(text)}\n\n"
        f"STYLES ({len(chunks)}):\n"
        + "\n".join(chunks[:40])
        + "\n\nVISIBLE TEXT:\n"
        + "\n".join(texts)
    )
    (out_dir / f"_figma_snip_{safe}.txt").write_text(snip, encoding="utf-8")
    print(title, len(chunks), "styles")