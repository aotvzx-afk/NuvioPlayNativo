# NUVIO SMART MUSIC ID

Versão `20261219-smart-music-id1`, Media Station X `1.4.7`. Android/MSX atualiza fechando e abrindo; APK não muda.

## Arquitetura

- Módulo backend independente `src/smart-music.js` (`SmartMusicRecognition`), rota autenticada `GET /api/radio-smart-music?id=`.
- Só estação existente no diretório Radio Browser; cliente nunca envia URL arbitrária.
- Captura curta do stream no servidor (progressivo MP3/AAC com remoção de metadados ICY; HLS pelo primeiro segmento), sem microfone e sem analisar áudio no aparelho.
- ACRCloud Identification API `/v1/identify`, assinatura HMAC-SHA1 no backend. Retorna música, artista/banda, álbum, ano e capa quando disponíveis.
- Cache central por estação: identificada 90s, não identificada 35s, falha 45s; requisições simultâneas compartilham a mesma chamada. Sem cliente consultando, nenhum reconhecimento roda.
- Sem credenciais ou com ACRCloud indisponível: fallback para metadados ICY/HLS existentes, sem inventar música/artista. Rádio continua tocando.
- Interface no painel ♪ existente: capa, música, artista/banda, álbum/ano e estados Identificando música... / Música identificada / Aguardando próxima música. / Não foi possível identificar.
- Discovery local passa a guardar álbum/ano quando identificados.

## Configuração segura

Área do dono → Configurações → **Smart Music ID · ACRCloud**: host, access key e access secret do projeto ACRCloud. Valores são cifrados no D1 do servidor e nunca voltam ao aplicativo. Também aceita secrets do Worker `ACRCLOUD_HOST`, `ACRCLOUD_ACCESS_KEY` e `ACRCLOUD_ACCESS_SECRET`.

ACRCloud é serviço externo com conta própria; pode haver teste e custo conforme o plano contratado. Não colar chave em chat.

## Arquivos

- Criado: `src/smart-music.js`, `test/radio-smart-music.test.mjs`.
- Alterados: `src/radio.js` (exports reutilizáveis), `src/worker.js` (rota/configuração cifrada), `public/app.js` (painel automático/configuração do dono), `src/app.html.js`, `src/msx.js`, `src/assets.js` regenerado.
- Deploy inclui `smart-music.js` na lista de módulos do Worker.

## Testes

Simulados: assinatura, host inválido, remoção ICY, artista solo, banda, mudança de música, cache central sem duplicada, serviço indisponível, sem credenciais/fallback, painel/estados e ausência de microfone/chave no cliente. Regressão focada rádio/sync/controle/baixar APK: 37/37.

Pendente: configurar ACRCloud real e confirmar no celular/TV com emissoras diferentes. Sem credenciais, o reconhecimento acústico ainda não identifica; só o fallback da emissora funciona.

## Rollback

`20261219-radio-miniplayer2` / MSX `1.4.6`; backup `backup-20261219-pre-smart-music-id/` com `REVERTER.md`.
