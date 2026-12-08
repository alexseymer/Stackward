import base64
import gzip
import re
from collections import Counter
from pathlib import Path

data = Path(r"c:\Users\alexs\Downloads\Stackward – UI-Flow.html").read_text(encoding="utf-8", errors="replace")
pat = re.compile(
    r'"([0-9a-f-]{36})":\{"mime":"text/html","compressed":true,"data":"([^"]+)"'
)
texts = []
for _, b64 in pat.findall(data):
    texts.append(gzip.decompress(base64.b64decode(b64)).decode("utf-8", errors="replace"))
all_text = "\n".join(texts)

for pattern in [
    r"border-radius:\s*(\d+)px",
    r"font-size:\s*(\d+)px",
    r"font-weight:\s*(\d+)",
    r"padding:\s*(\d+)px",
    r"gap:\s*(\d+)px",
]:
    c = Counter(re.findall(pattern, all_text))
    print(pattern, c.most_common(12))