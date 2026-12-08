import base64
import gzip
import re
from collections import Counter
from pathlib import Path

path = Path(r"c:\Users\alexs\Downloads\Stackward – UI-Flow.html")
data = path.read_text(encoding="utf-8", errors="replace")

pat = re.compile(
    r'"([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})":\{"mime":"text/html","compressed":true,"data":"([^"]+)"'
)
entries = pat.findall(data)
print(f"frames: {len(entries)}")

all_colors: Counter[str] = Counter()
mono_blocks: list[str] = []

for uid, b64 in entries:
    try:
        raw = gzip.decompress(base64.b64decode(b64))
        text = raw.decode("utf-8", errors="replace")
    except Exception as e:
        print(f"skip {uid}: {e}")
        continue
    for col in re.findall(r"#[0-9a-fA-F]{6}\b", text):
        all_colors[col.lower()] += 1
    if ":root" in text or "--" in text[:2000]:
        print(f"\n=== {uid} has css vars ===")
        print(text[:2500])
    if "Design" in text or "Roboto" in text:
        mono_blocks.append((uid, text[:4000]))

print("\nTop colors across frames:")
for col, n in all_colors.most_common(50):
    print(f"  {n:4d}  {col}")

# dump frames whose board title appears in the outer HTML
titles = re.findall(r'<h2>([^<]+)</h2>', data)
print("\nBoard titles:", len(titles))
for t in titles[:5]:
    print(" ", t)

for uid, b64 in entries:
    raw = gzip.decompress(base64.b64decode(b64))
    text = raw.decode("utf-8", errors="replace")
    title_m = re.search(r"<title>([^<]+)</title>", text)
    title = title_m.group(1) if title_m else uid
    if any(k in title for k in ("Dashboard", "dash", "Host", "Onboarding", "Settings")):
        safe = re.sub(r"[^\w\-]+", "_", title)[:40]
        out = Path(f"scripts/_figma_{safe}.html")
        out.write_text(text, encoding="utf-8")
        print(f"Wrote {title!r} -> {out} ({len(text)} chars)")

# summarize repeated style declarations in decoded inner HTML (second level)
style_freq: Counter[str] = Counter()
for uid, b64 in entries:
    text = gzip.decompress(base64.b64decode(b64)).decode("utf-8", errors="replace")
    for decl in re.findall(r"background(?:-color)?:\s*#[0-9a-fA-F]{6}", text):
        style_freq[decl.lower()] += 1
    for decl in re.findall(r"color:\s*#[0-9a-fA-F]{6}", text):
        style_freq[decl.lower()] += 1

print("\nTop style declarations:")
for decl, n in style_freq.most_common(25):
    print(f"  {n:3d}  {decl}")