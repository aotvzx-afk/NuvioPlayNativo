# Sininho do lembrete — prata minimalista

Pedido do Ezequiel (19/12/2026 22:21): sininho do lembrete de programa
não amarelo/grande; moderno e discreto.

- Emoji 🔔 removido dos dois botões (TV e celular) e dos avisos.
- Ícone SVG prata `topIcon("bell")`, traço fino, mesmo tamanho relativo
  dos outros botões da barra da prévia (62% do botão).
- Estado ativo claro: lembrete marcado = sino azul-ciano preenchido
  leve + borda, `aria-pressed=true`, título "Lembrete ativo".
- Estado atualiza ao trocar de canal, marcar e cancelar.
- Publicado junto da versão `20261219-music-dna1` (coordenação com o
  Music DNA, mesmo app.js); fechar e abrir Android/MSX, sem APK novo.
- Rollback: `backup-20261219-pre-sininho-prata/REVERTER.md`.
- Teste: `test/sininho-prata.test.mjs`.
