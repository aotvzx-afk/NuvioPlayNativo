# Fast Channel Engine 1.0 — Etapa C: instrumentação e medição

Versão publicada: `20261219-fce-etapa-c1` · Media Station X `1.2.5`.
O APK 2.0.14 abre o mesmo aplicativo publicado; site, Media Station X e
Android/APK recebem a mesma versão ao fechar e abrir.

## Escopo aprovado

Somente diagnóstico e coleta local de métricas. Não altera funcionamento
do player, preview, tela cheia, botão recarregar, buffer, timeout,
reconexões, proxy, layout, identidade visual, navegação, MAC,
autenticação ou identificação do aparelho. Nenhuma funcionalidade removida
ou substituída. Próxima fase não iniciada.

## Métricas locais

Anel de até 120 eventos no aparelho (`nuvioPlayFceMetricsV1`), sem MAC,
token, senha, URL privada ou nome de canal. Snapshot de diagnóstico em
`window.__nuvioFceMetrics.snapshot()` com contagem, p50, p95 e máximo
por tipo.

- `select_to_preview_start`: selecionar canal → iniciar preview.
- `preview_start_to_frame`: iniciar preview → primeiro frame.
- `ok_to_fullscreen_frame`: OK → frame em tela cheia (inclui adoção).
- `reload_to_first_frame`: ⟳ → primeiro frame (preview e player).
- `normal_open_to_first_frame`: abertura normal → primeiro frame.
- `remote_move` e `remote_key_to_focus`: resposta do controle.
- `buffering_start` / `buffering_duration`, `video_error`,
  `playback_failed`: buffering e erros.
- Cada evento amostra players ativos, tocando, estimativa de conexões de
  mídia simultâneas e RAM JS quando `performance.memory` existe.

Conexões são estimativa por elementos de vídeo ativos/carregando; o
navegador não expõe conexões upstream reais do proxy. RAM só existe em
Chromium/WebView que expõe `performance.memory`; TV/MSX pode não expor.

## Arquivos

- `public/app.js` — módulo de métricas e hooks de observação.
- `src/app.html.js`, `src/msx.js` — versão única.
- `src/assets.js` — regenerado, minificação ES2017 para TV antiga.
- `test/fce-etapa-c.test.mjs` — novo; testes focados atualizados.

## Testes e resultados reais

- Suíte focada Etapa C + preview + recarregar + Fase 1 + controle
  remoto/universal + MSX/tela azul + anti-travamento: 41/41.
- Overhead sintético do registro: 1.000 eventos em 14,73 ms no
  ambiente de teste (anel limitado a 120).
- Ao vivo após publicar: health/version/MSX/app.js 200 na versão nova,
  sem TESTE GRÁTIS.

Tempos reais de canal (preview, OK, ⟳, primeiro frame, controle, RAM e
conexões no aparelho) ainda precisam ser medidos no celular/TV do dono:
a instrumentação coleta localmente durante o uso normal, sem interferir
na reprodução.

## Rollback

Versão anterior: `20261219-preview-automatico1` / MSX `1.2.4`.
Backup local `backup-20261219-pre-fce-etapa-c/` com `REVERTER.md`.
