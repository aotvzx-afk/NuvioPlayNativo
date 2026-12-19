# Nuvio Play — Fase 1: navegação e catálogo

Versão publicada: `20261219-fase1-navegacao1` (site/MSX/APK 2.0.14, MSX 1.2.2).
A casca do APK não mudou: o APK 2.0.14 abre o mesmo aplicativo publicado,
então não foi gerada nova versão de APK nesta fase.

## Alterações (somente navegação e catálogo)

- Índice de foco por pintura com invalidação por MutationObserver;
  seta avalia janela de candidatos (vizinhos + começo + fim),
  sem varrer/medir milhares de itens.
- Retângulos reaproveitados por até 750 ms; rolagem invalida a geometria.
- Favoritos e perfis em memória com índice por chave; sem leitura/parse
  repetido do localStorage por linha/cartão.
- Ordenação com chave/qualidade pré-calculadas e um Intl.Collator
  reutilizado.
- Cartões e chips com um ouvinte delegado de clique.
- Design, cores, fontes, logo, autenticação/MAC e reprodução intactos.

## Medições sintéticas reproduzíveis (antes -> depois)

- Seta com 1.440 canais (2.880 focáveis): 5.760 medições de retângulo
  -> no máximo 433 candidatos medidos (-92,5%).
- Lote de 240 linhas, favoritos/perfil: 720 leituras+parses -> 2.
- Ordenar 1.440 canais: 23.326 cálculos de chave -> 1.440;
  ~158 ms -> ~6,7 ms no ambiente de teste, mesma ordem final.
- app.js fonte: 838.841 -> 846.605 bytes (código da Fase 1);
  publicado minificado: 551.363 bytes.

## Rollback

Versão anterior: `20261219-msx-tela-azul1` / MSX 1.2.1.
Backup local: `~/workspace/nuvio-play-cloudflare/backup-20261219-pre-fase1-navegacao/`
(restaurar public/app.js, src/app.html.js, src/msx.js e src/assets.js
e publicar na Cloudflare). APK anterior: commit
`0b6d0e3fab0f1563b0c8b5ed0debf4817be1e936` (2.0.14).

Não avançar para a Fase 2 sem apresentar estes resultados e sem a
confirmação no aparelho/TV.
