# RÁDIO — MINIPLAYER MINIMIZAR/EXPANDIR

Versão `20261219-radio-minimizar1`, Media Station X `1.4.11`.
Android/MSX atualiza fechando e abrindo; APK não muda.

## Comportamento

- Botão ⌄/⌃ no miniplayer, toque e controle remoto, foco preservado no botão.
- Minimizado: pílula compacta no canto inferior direito (máx. 148px), só pausar/continuar + expandir. Sem nome da estação, status, anterior/próxima, PARAR ou painel de música seguindo sobre menus e nomes da lista. Celular em pé fica acima da navegação inferior.
- Expandido: barra completa com nome/status, anterior/pausar/próxima, ♪, PARAR, minimizar e painel de música aberto (título/artista/álbum/ano/capa reais; hífen/placeholder nunca vira “identificada”).
- Transição fluida de posição/tamanho/raio/opacidade (0,28s), respeitando `prefers-reduced-motion`.
- Preferência minimizado/expandido guardada no aparelho.
- Abrir canal (prévia/tela cheia/sessão retornada) ou filme/série (prévia dos detalhes/player) para a rádio e esconde miniplayer/painel; barra também oculta na tela do player.

## Testes

Regressão focada smart-music, moment, radio, engine2, guardião, revendedor, controle remoto e sync/lembrete/dormir: ok.
Deploy Cloudflare uma vez, sem 429; `/api/version` e MSX conferidos ao vivo.

## Rollback

Backup `backup-20261219-pre-radio-minimizar/` com `REVERTER.md`
(anterior `20261219-smart-music-hifen1` / MSX `1.4.10`).
