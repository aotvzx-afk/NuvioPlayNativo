#!/bin/bash
# Wrapper: roda o Gradle de verdade e, se falhar, publica as linhas
# de erro como anotacoes do Actions (o log completo exige admin).
DIR=$(dirname "$0")
# Restaura binarios .b64 (icones/wrapper) e remove os .b64: dentro de
# res/ eles quebram o mergeDebugResources ("must end with .xml or .png").
find "$DIR" -name '*.b64' -print0 | while IFS= read -r -d '' f; do
  base64 -d "$f" > "${f%.b64}" && rm -f "$f"
done
LOG=$(mktemp)
sh "$DIR/gradlew-real" "$@" > "$LOG" 2>&1
CODE=$?
cat "$LOG"
if [ "$CODE" -ne 0 ]; then
  python3 - "$LOG" <<'PY'
import re, sys
lines = open(sys.argv[1], errors="replace").read().splitlines()
pat = re.compile(r"(^e: |error:|FAILURE|What went wrong|^> |Caused by|Execution failed|Could not|Unresolved|Type mismatch|None of the following|incompatible|requires|No matching|SDK location|licence|license)", re.I)
sel = [l for l in lines if pat.search(l)]
if not sel:
    sel = lines[-40:]
# contexto: tambem as 25 ultimas linhas
sel = sel[:60] + ["---TAIL---"] + lines[-25:]
text = "\n".join(sel)
def esc(s):
    return s.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
for i in range(0, min(len(text), 1200 * 9), 1200):
    print("::error title=Gradle log::" + esc(text[i:i+1200]))
PY
fi
exit "$CODE"
