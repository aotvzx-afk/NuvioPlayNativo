# Rádio — miniplayer compacto com ícones

Versão `20261219-radio-miniplayer2`, MSX `1.4.6`. APK não muda:
fechar e abrir Android/Media Station X atualiza.

Correção da foto de 19/12/2026 (botões ANTERIOR/PAUSAR/PRÓXIMA/
O QUE ESTÁ TOCANDO/PARAR sobrepostos e cortados no celular
horizontal):

- Causa: botões encolhiam no flex (`flex-shrink` padrão) com texto
  `nowrap`, vazando um sobre o outro; nome da rádio espremido.
- Botões nunca encolhem (`flex: none`), barra com `flex-wrap`.
- Celular horizontal/janela ≤1150px: nome da rádio + status na
  primeira linha inteiros; botões na segunda linha, folgados.
- Anterior/pausar/próxima/momento só ícones de texto prata
  (|◀, ❚❚/▶, ▶|, ♪), sem nomes, 52×44px no celular e 48×42px
  na TV; PARAR continua texto. `aria-label` preserva o significado
  e o foco do controle remoto/toque.
- Painel ♪ (música/cantor/banda) em linha própria abaixo, título e
  artista com reticências — nada sobrepõe nome da rádio.
- TV: linha única compacta.

Teste `test/radio-miniplayer.test.mjs`: regras CSS, ícones sem
nomes e largura da foto (800/700/580/420 CSS) cabendo sem apertar.
Suíte rádio/sync 31/31.

Rollback: `backup-20261219-pre-radio-miniplayer/` no projeto
Cloudflare (`20261219-baixar-apk1`/MSX `1.4.4`), com `REVERTER.md`.
