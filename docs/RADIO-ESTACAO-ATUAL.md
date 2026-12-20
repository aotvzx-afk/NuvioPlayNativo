# Rádio — nome/identificação acompanham a estação atual

Pedido do Ezequiel (19/12/2026 22:25, foto): escolher outra
rádio trocava o áudio, mas o miniplayer continuava
"Rádio Jovem Pan 100.9 FM"; botões pretos e grandes.

## Causa

No serviço Android, `onMediaItemTransition` mapeava
`currentMediaItemIndex` (sempre 0, porque o player tem um
item só) para o índice da fila. Ao selecionar qualquer
estação, o serviço passava a publicar a primeira da fila
(Jovem Pan na foto) e a página aceitava, revertendo nome,
status e identificação — com o áudio da estação escolhida.

## Correção publicada (fechar e abrir, sem APK novo)

Versão `20261219-radio-estacao-atual1`, MSX `1.4.13`,
sobre `20261219-music-dna1` (sininho prata preservado).

- A estação escolhida na tela é a referência de nome,
  status, controles e música; evento do APK atual com
  outra emissora espelha só o estado (tocando/pausado).
- Trocar de estação (lista, anterior/próxima, retomar)
  limpa música/artista/capa anteriores na hora, volta a
  "Identificando música..." e o Smart Music consulta só a
  estação atual; resposta velha de troca rápida é ignorada
  (geração + id) e consulta duplicada é deduplicada.
- Anterior/próxima e retomar pelo miniplayer mandam play
  exato da estação calculada, sem usar o índice errado do
  serviço.
- Botões do miniplayer pequenos, azuis com ícone prata
  (42×38 TV, 44×40 celular; minimizado 42×40), foco ciano.

## Origem corrigida para o próximo APK

`RadioService.kt`: transição do player não mexe mais no
índice da fila; estado publica `stationIndex`, `queueSize`
e `selectionSeq`. Com esse serviço, troca externa pela
notificação volta a ser aceita pela página. APK hospedado
continua o 2.0.17 aprovado; nada foi hospedado de novo.

## Testes

`test/radio-estacao-atual.test.mjs` (várias estações com
evento velho da primeira, limpeza/consulta da atual,
botões, serviço sem mapeamento) + regressão focada
rádio/momento/smart-music/engine2/guardião/music-dna/
miniplayer/sininho/controle/sync: 48/48.

Rollback: `backup-20261219-pre-radio-estacao-atual/REVERTER.md`
(anterior `20261219-music-dna1` / MSX `1.4.12`).

Pendente confirmação no aparelho: trocar entre várias
estações conferindo nome, música/artista e botões.
