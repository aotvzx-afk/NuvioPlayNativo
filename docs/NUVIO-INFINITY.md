# Nuvio Infinity — Me surpreenda

Versão web `20261219-nuvio-infinity1`, Media Station X `1.4.17`.
Android/MSX atualiza fechando e abrindo, sem baixar APK.

## Auditoria reaproveitada
- Nuvio Inteligente já tinha sinais locais por perfil (histórico,
  continuar assistindo, favoritos, minhas listas) e pontuação
  por gênero/elenco/nota/ano (`smartSignals`/`smartScore`).
- Concluídos: `nuvioPlayWatched` (95%/fim). Gênero e duração só
  quando a lista informa; sem dado, fallback seguro (não inventa).
- Catálogo: mesmo `/api/catalog?kind=movie&mode=discover` com
  cache de 5 min, carregado só ao abrir o Infinity.

## O que entrou
- Botão minimalista **Me surpreenda**: Início TV (ação),
  Recomendações (celular) e Destaques/Explorar.
- Escolhas: humor (relaxar/rir/emocionar/adrenalina/pensar/
  família), tempo (até 1h/1–2h/sem pressa), tipo
  (filme/série/canal) e gênero real do catálogo.
- Pontuação local: histórico, concluídos fora, preferências,
  ignorados/rejeitados fora, categorias/gêneros mais vistos,
  tempo/duração, nota, diversidade leve entre as 3.
- **3 recomendações** com explicação breve de cada uma.
- Feedback: Gostei / Não gostei / Já assisti / Quero algo
  parecido — aprende afinidade de gênero no aparelho.
- **Me surpreenda**: surpresa inteligente ponderada entre os
  melhores, sem repetir rejeitados/já assistidos/concluídos.
- Persistência local por perfil `nuvioPlayInfinityV1`
  (prefs/feedback teto 300/mostrados teto 200).

## Regras respeitadas
Sem API externa de IA, sem dependência pesada, sem novo player,
sem mexer canais/filmes/séries/rádio/player/navegação. Adulto
nunca entra; perfil infantil só conteúdo infantil. Abrir a
recomendação usa o card/detalhes/player existentes.

## Testes
`test/nuvio-infinity.test.mjs`: sem/com histórico, humor+tempo,
feedback, parecido, surpresa sem rejeitados, catálogo
vazio/incompleto, duração em formatos, persistência/tetos e
desempenho (20× 5.000 itens ~1,1s no teste). Regressão focada:
cinema-intelligence, radio-brasil, smart-matrix-engine,
zero-reload e topo-canal ok; one-engine/controle-remoto-tv/msx
falham só em expectativa de versão antiga (pré-existente).

## Rollback
`backup-20261219-pre-nuvio-infinity/REVERTER.md`
(anterior `20261219-smart-matrix-engine1` / MSX `1.4.16`).
