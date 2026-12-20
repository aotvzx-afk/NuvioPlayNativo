# Nuvio Universe — 2026-12-20

Versão web `20261220-nuvio-universe1`, Media Station X `1.5.0`.
Atualização: **fechar e abrir** Android/Media Station X. **Sem APK novo**
(a casca Android não mudou; APK hospedado segue 2.0.17).

Publicado em https://nuvio-play.aotvzx.workers.dev e conferido ao vivo:
`/api/version`, `/msx/start.json`, `/msx/menu.json`, `/api/public-state`
(features), todos os JS/CSS lazy (200) e rotas novas (200/401 sem sessão).
Cron Cloudflare a cada 30 min: limpeza Sentinela/Autopilot + lote Radar.

## Módulos (Recursos, lazy — só carregam ao abrir)

- **Connect / World**: amigos, código, chat (TV leitura+reações), Moments,
  salas privadas por convite, anfitrião controla, enquete, termômetro.
  Infantil fora do Connect e sem chat. Mensagens 90 dias. DO só realtime.
- **Cápsula**: botão no player guarda ponto exato; Minhas Cápsulas,
  compartilhar com amigo Connect, live/rádio só referência.
- **Radar**: interesses e lembretes EPG só com dado real, sem falso/repetido.
- **Sentinela**: diagnóstico rede/fonte/decode, coletivo só com consentimento,
  recuperação só fonte autorizada equivalente.
- **Autopilot**: Device DNA local, RESOLVER PROBLEMA, código SOS 30 min.
- **Passport**: transferir/receber por QR do sync, cofre criptografado,
  aparelhos/revogar, exportar/excluir. PIN nunca transfere.
- **Skip Inteligente**: PULAR abertura/recap/créditos só com confiança alta;
  sem base inicial, marcações nascem de sugestão/confirmação/dono.
- **One**: biblioteca única, fontes reais, dúvida não junta.
- **Lens**: botão LENS no player, O QUE ESTOU ASSISTINDO? só EPG/metadado real.
- **Anime Path**: ordem/etiquetas só com fonte; sem fonte, temporadas reais.
- **Movie DNA / Moment / Predict**: escolha por clima/tempo/momento, local.
- **Recap + Memory**: relembrar sem spoiler, só episódios assistidos.
- **Little World**: infantil, missões curtas, estrelinhas, pais com PIN.
- **Continuar Inteligente**: um cartão, progresso independente de fonte.
- **AI Brain**: especialistas PT, ferramentas reais, provedor externo
  desligado por padrão (custo zero), local determinístico.
- **Clean AI**: WORKING/SUSPECT/BROKEN, 3 falhas separadas, ocultar reversível.
- **Genius**: scoreSource exato, melhor fonte equivalente autorizada.
- **TV Engine**: detecção Media Station/Samsung sem presumir SO, foco/perfil.
- classifySource e scoreSource integrados ao Matrix (testes).

## Testes

- Pilha nova: **298/298** testes dos módulos + Matrix.
- Suíte inteira: 1086 pass / 164 fail — falhas são testes estáticos antigos
  de versão/cache-busting e regex de telas de versões passadas
  (pré-existentes, não desta pilha). Não afirmar suíte verde.
- Sintaxe de todos os JS conferida; build ES2017 dos assets lazy.

## Limitações honestas (sem prova de aparelho ainda)

- Nada desta pilha foi confirmado no celular/TV do Ezequiel: controle,
  preview, Zero Reload, salas, chat TV, Cápsula no player, Lens, Skip,
  Little World e TV Engine precisam do teste dele fechando/abrin­do.
- Chat não é E2E (HTTPS/WSS, só participantes). Retenção 90d oportunista.
- Radar sem snapshot de catálogo/EPG não detecta novidade; lembrete só
  vira aviso no lote (30 min) ou ao abrir o Radar. Sem push app fechado.
- Skip sem marcações até comunidade/dono confirmar. Anime sem fonte de
  ordem/etiqueta não inventa. Recap sem sinopse confiável diz insuficiente.
- AI Brain provedor externo desligado; ligar é decisão/custo do dono.
- Clean AI mede via probe do app; BROKEN leva 3 falhas separadas (~10 min).
- Downloader code continua pendente do captcha do dono. Pix do Gerenciador
  e da renovação seguem pendentes de valor/chave do dono.
- Rollback: backup `backup-20261219-pre-world-connect/` + flags em
  settings desligam cada módulo sem derrubar o app.

## Lista para banner/propaganda (tudo do aplicativo)

Canais ao vivo com prévia, filmes, séries, infantil, animes, novelas,
doramas, Rádio Brasil com Smart Music ID e Music DNA, busca em todos os
servidores, favoritos, continuar assistindo, perfis com PIN, sincronização
por QR entre aparelhos, troca de servidor, Smart Failover/Matrix (fonte
equivalente autorizada), Infinity/Moment/Movie DNA/Predict (escolha por
mim), Connect (amigos/chat/Moments), World (assistir junto), Cápsula,
Radar, Lens, Skip Inteligente, Recap sem spoiler, Anime Path, Little
World infantil, Passport (transferir perfil), Autopilot/SOS, Sentinela,
Clean AI, Genius, AI Brain, One/Continuar Inteligente, TV Engine,
área do revendedor com baixar APK/QR, Gerenciador, ativação por MAC.
Sem teste grátis na tela (ativação manual pelo MAC).
