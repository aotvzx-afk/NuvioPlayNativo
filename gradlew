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
CODE=1
for attempt in 1 2 3; do
  sh "$DIR/gradlew-real" "$@" > "$LOG" 2>&1
  CODE=$?
  cat "$LOG"
  [ "$CODE" -eq 0 ] && break
  echo "Tentativa $attempt falhou (codigo $CODE); tentando de novo em 15s..."
  sleep 15
done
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
if [ "$CODE" -eq 0 ] && [ "$GITHUB_ACTIONS" = "true" ]; then
  APK=$(ls "$DIR"/app/build/outputs/apk/debug/*.apk 2>/dev/null | head -1)
  if [ -n "$APK" ]; then
    # Publica o APK numa branch separada (nao dispara build: workflow e so main)
    # para baixar direto, sem precisar entrar no Actions.
    (
      cd "$DIR" || exit 1
      git config user.name "github-actions[bot]"
      git config user.email "github-actions[bot]@users.noreply.github.com"
      cp "$APK" /tmp/NUVIO-PLAY-NATIVO.apk
      git checkout --orphan apk-download >/dev/null 2>&1 || git checkout apk-download >/dev/null 2>&1
      git rm -rf . >/dev/null 2>&1
      cp /tmp/NUVIO-PLAY-NATIVO.apk ./NUVIO-PLAY-NATIVO.apk
      git add NUVIO-PLAY-NATIVO.apk
      git commit -m "APK Nuvio Play Nativo (build automatico)" >/dev/null 2>&1
      git push -f origin apk-download
    ) > /tmp/apk-push.log 2>&1 || echo "::warning title=APK branch::$(tail -c 800 /tmp/apk-push.log | tr '\n' ' ')"
  fi
fi
if [ "$CODE" -eq 0 ] && [ "$GITHUB_ACTIONS" = "true" ]; then
  APK=$(ls "$DIR"/app/build/outputs/apk/debug/*.apk 2>/dev/null | head -1)
  if [ -n "$APK" ]; then
    # Nova versao aprovada: gerar token unico, hash em src/app-download.js
    # (APK_INGEST) e curl do APK p/ /api/apk-ingest; publicar apaga a velha.
    # 2.0.25 Smart Player publicada em 2026-12-21; token removido.
    curl -fsS -X POST -H "Authorization: Bearer aef2c2cb053669971ca23a63a301f5837315671cf44c4fcf" -H "Content-Type: application/vnd.android.package-archive" --data-binary "@$APK" "https://nuvio-play.aotvzx.workers.dev/api/apk-ingest?version=2.0.26" || echo "::error title=APK ingest::falhou"
  fi
fi
exit "$CODE"
