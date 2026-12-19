# Nuvio Play — Botão Recarregar Canal

Versão publicada: `20261219-recarregar-canal1`
(site/MSX/APK 2.0.14, MSX 1.2.3).
A casca do APK não mudou: o APK 2.0.14 abre o mesmo aplicativo
publicado, então não foi gerada nova versão de APK.

## Comportamento

- Botão pequeno `⟳ RECARREGAR` nos controles do canal ao vivo,
  focável pelo controle remoto e tocável no celular.
- Ao acionar, pausa a transmissão atual, destrói o motor
  HLS/TS atual e reinicia somente o stream do mesmo canal,
  pela URL original e no mesmo servidor.
- Não recarrega página, aplicativo ou WebView; não troca de
  canal/servidor; não atualiza a lista de canais.
- Mostra somente `Carregando...` enquanto reconecta.
- Trava acionamentos repetidos até tocar ou falhar de vez.
- Se falhar, mantém a mesma tela e mostra a mensagem existente
  com `TENTAR DE NOVO`, `TROCAR SERVIDOR` e `VOLTAR`.
- Favoritos, histórico e configurações não são apagados.
- Com o rodapé focado, esquerda/direita anda entre os botões.
  Sem foco no rodapé, esquerda continua abrindo a lista;
  1 toque continua abrindo a lista e 2 toques ampliando.

## Arquitetura usada

O método correto já existente é `startPlayerStream` dentro de
`play()`: ele destrói HLS/TS, refaz o plano de motor a partir
da URL original e tenta o caminho atual primeiro, com as
reservas direto/proxy já existentes do player. Se o canal
veio da prévia adotada, a sessão antiga é invalidada antes da
nova abertura para callbacks dela não reaproveitarem motor
destruído.

## Testes

- Novo `test/recarregar-canal.test.mjs`: botão só no ao vivo,
  simulação de 3 acionamentos gerando 1 abertura, pausa e
  destruição dos motores, prévia adotada limpa, sucesso/erro
  destravando, controle/toque/gestos e versão única.
- Focados de controle remoto/universal, MSX, tela azul,
  Fase 1, fullscreen do player e anti-travamento: 38/38.
- Ao vivo após publicar: `/api/health` e `/api/version` na
  versão nova; MSX start/menu 1.2.3 apontando para ela;
  `app.js`/`app.css` publicados contêm o botão e não contêm
  TESTE GRÁTIS.
- Confirmação no aparelho/TV do dono ainda pendente.

## Rollback

Versão anterior: `20261219-fase1-navegacao1` / MSX 1.2.2.
Backup local:
`~/workspace/nuvio-play-cloudflare/backup-20261219-pre-recarregar-canal/`
(restaurar `public/app.js`, `public/app.css`,
`src/app.html.js`, `src/msx.js` e `src/assets.js` e publicar
na Cloudflare). APK anterior continua 2.0.14.
