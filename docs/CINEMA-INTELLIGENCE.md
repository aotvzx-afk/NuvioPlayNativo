# Nuvio Cinema Intelligence

Versão `20261219-cinema-intelligence2`, Media Station X `1.3.2`.
APK continua 2.0.14 abrindo o mesmo aplicativo publicado:
atualização só fechar e abrir Android/MSX.

## Já existia (não duplicado)

Continuar assistindo por perfil com posição a cada 5s, pausa e
saída; retomada exata; próximo episódio com contagem;
detalhes com capa/backdrop/sinopse/elenco/direção/gênero/
nota/ano/duração/idiomas; favoritos, listas nomeadas,
histórico e perfis; recomendações locais por gênero/histórico;
áudio e legendas de faixas reais; cache de catálogo LRU.

## Implementado

- Estado assistido por perfil (`nuvioPlayWatched`): concluído
  em 95% ou no fim, ✓ nos cards e episódios, barra de
  progresso nos cards de filme/série, Continuar sem repetir
  episódios da mesma série, flag adulto guardada.
- Próximo episódio a partir de qualquer entrada (Continuar,
  histórico, favoritos): metadados buscados em segundo plano,
  sem segunda reprodução. Autoplay configurável no Perfil.
- Correção: HLS opaco de filme/série (`np1.movie/series...m3u8`)
  agora é reconhecido como HLS, destravando hls.js e faixas
  de áudio/legenda; faixas nativas tardias ganham botão.
- Metadados: título original, classificação, duração,
  temporadas/episódios quando a lista informa; especiais
  (temporada 0), episódios ordenados por número, sinopse do
  episódio; cache de detalhes 10 min no aparelho e no Worker
  (LRU 60/200), falha com aviso em vez de silêncio.
- Busca instantânea: índice por leitura da lista (nome,
  original, gênero, ano normalizados uma vez), relevância
  exato/prefixo/palavra, filtros tipo/gênero/ano na tela,
  debounce mantido, ordem de relevância preservada.
- Histórico por recência, limpar histórico, fileira
  Já assistidos; recomendações também por elenco.
- Correção de catálogo: plataformas e adicionados
  recentemente não quebram mais por variável indefinida;
  animes e rádio devolvem a lista já ordenada.

## Métricas sintéticas

Catálogo simulado de 30.000 filmes: 20 buscas indexadas em
181–510 ms no ambiente de teste (antes, simulação equivalente
sem índice: 560 ms). Tempos reais de catálogo/detalhes/
retomada no aparelho continuam coletados pela instrumentação
Etapa C; não foram inventados.

## Rollback

Versão anterior imediata `20261219-cinema-intelligence1` /
MSX `1.3.1`; backup local
`backup-20261219-pre-cinema-intelligence2/` com `REVERTER.md`.
Rollback completo anterior: `20261219-performance-engine1` /
MSX `1.3.0`, backup `backup-20261219-pre-cinema-intelligence/`.


## Testes

Suíte focada Cinema/catálogo/player/MSX: 86/86.
