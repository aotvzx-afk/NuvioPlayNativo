# Preview automático de canais — 2026-12-19

Versão publicada: `20261219-preview-automatico1` · Media Station X `1.2.4`.
O APK 2.0.14 abre o mesmo aplicativo publicado; site, Media Station X e
Android/APK recebem a mesma versão ao fechar e abrir.

## Comportamento

- Focar um canal com as setas agenda a prévia real com debounce
  (350 ms na TV/MSX, 300 ms no layout de celular).
- Navegação rápida cancela o timer anterior; geração obsoleta é ignorada,
  motores HLS/TS anteriores são destruídos e o elemento de mídia é liberado
  antes da nova tentativa. Só uma prévia/conexão fica ativa.
- OK/ENTER no canal ou um toque/clique na prévia promove a mesma sessão
  para tela cheia quando ela já existe, sem reiniciar o stream.
- Botão ⟳ na barra da prévia recarrega somente o canal atual, com trava
  contra acionamento repetido. O botão ⟳ do player em tela cheia continua.
- Canal que falha em todos os caminhos mostra mensagem discreta de
  indisponibilidade e orientação para tocar ⟳; a nova tentativa automática
  no mesmo servidor continua espaçada.
- Trocar de categoria ou sair da lista libera prévia, motores, timers e
  decodificador. Adulto travado não gera prévia nem aquecimento.
- Buffers da prévia continuam limitados; nenhum canal é pré-carregado em
  massa e nenhum segundo sistema de player foi criado.

## Arquivos

- `public/app.js`
- `public/app.css`
- `src/app.html.js`
- `src/msx.js`
- `src/assets.js` regenerado com alvo ES2017 para TV antiga
- `test/preview-automatico.test.mjs`

## Testes

- Suíte focada preview/recarregar/controle/MSX/Fase 1: 36/36.
- Ao vivo: health, `msx/start.json`, `msx/menu.json` e `app.js`
  versionado responderam com a versão nova, sem TESTE GRÁTIS.
- Confirmação no aparelho/TV do dono ainda pendente.

## Rollback

Versão anterior: `20261219-recarregar-canal1` / MSX `1.2.3`.
Backup local: `backup-20261219-pre-preview-automatico/` no projeto
Cloudflare, com `REVERTER.md`.
