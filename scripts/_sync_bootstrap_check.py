#!/usr/bin/env python3
"""Replace the embedded check.sh body in bootstrap_linux.sh from scripts/check.sh."""
from pathlib import Path

root = Path(__file__).resolve().parent.parent
check = (root / "scripts/check.sh").read_text(encoding="utf-8")
boot_path = root / "scripts/bootstrap_linux.sh"
boot = boot_path.read_text(encoding="utf-8")
start = "cat > \"${AGENT_HOME}/.stackward/check.sh\" << 'CHECK_SCRIPT_EOF'\n"
end = "\nCHECK_SCRIPT_EOF"
i = boot.find(start)
if i < 0:
    raise SystemExit("start marker not found")
j = boot.find(end, i)
if j < 0:
    raise SystemExit("end marker not found")
boot_path.write_text(boot[: i + len(start)] + check.rstrip("\n") + boot[j:], encoding="utf-8", newline="\n")
print("bootstrap updated")