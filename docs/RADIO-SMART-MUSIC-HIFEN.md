# RÁDIO — SMART MUSIC SEM HÍFEN FALSO + MINIPLAYER NÃO SOBREPOR

Versão `20261219-smart-music-hifen1`, Media Station X `1.4.10`.
Android/MSX atualiza fechando e abrindo; APK não muda.
Publicada também a correção anterior do revendedor (ATIVAR fixo), que estava aguardando limite da Cloudflare.

## Bug da foto

Jovem Pan mostrava “Música identificada · AO VIVO” e abaixo só “-”.
Causa: placeholder ICY/ACRCloud (`-`, pontuação ou texto genérico) era tratado como título real.

## Correção

- Backend ICY (`src/radio.js`): `cleanRadioTrackText` rejeita hífen/pontuação sozinho, placeholders, URL e nome da emissora; `splitRadioTrack` só devolve título real, artista real opcional.
- Backend ACRCloud (`src/smart-music.js`): título/artista/álbum placeholder não identifica; fallback ICY só `identified` com título real, preservando título/artista/álbum/ano/capa/programa reais.
- Painel (`public/app.js`): `radioMomentRealText` filtra de novo no aparelho; estado “Música identificada” só com título real, senão aguardando/não foi possível. Discovery/compartilhar não guardam hífen.
- Abrir canal: prévia (`loadPreview`/sessão retornada/canal atual) para a rádio e esconde miniplayer/painel. Abrir filme/série: prévia dos detalhes (`startDetailPreview`) e player completo param/escondem a rádio. Barra também fica oculta na tela do player.

## Testes

- Simulados: ICY `-`/` - `/`Artista - -` na Jovem Pan = sem identificação; Antena 1 `The Cars - Drive` = artista+título; ACRCloud título/artista/álbum `-` = null; ACRCloud real Drive/The Cars/Heartbeat City/1984/capa preservados.
- Ao vivo ICY: Jovem Pan 100.9 retornou `available:false` (sem hífen como música); Antena 1 ICY indisponível na leitura, identificação real depende do ACRCloud configurado no servidor (antes identificou Drive — The Cars).
- Regressão focada: smart-music, moment, radio, engine2, guardião, revendedor, controle remoto, sync/lembrete/dormir — ok.
- Deploy Cloudflare uma vez, sem 429; `/api/version` = `20261219-smart-music-hifen1`, MSX `1.4.10`, endpoint Smart Music sem sessão = 401.

## Rollback

Backup `backup-20261219-pre-smart-music-hifen/` com `REVERTER.md`
(local anterior `20261219-revendedor-ativar-visivel1`/MSX `1.4.9`;
ao vivo anterior `20261219-reset-dono1`).
