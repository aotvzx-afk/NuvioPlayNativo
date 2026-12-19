# Nuvio Performance Engine

Versão publicada: `20261219-performance-engine1` · Media Station X `1.3.0` · APK continua `2.0.14` (abre o mesmo aplicativo publicado; fechar e abrir).

## Diagnóstico

Não há parse de arquivo M3U no cliente: o link é desmontado em DNS/usuário/senha e o catálogo vem do `player_api.php` Xtream lido no Worker. Já existiam Fase 1 (foco/favoritos/ordenação), Turbo (proxy vencedor, vizinhos, DOM menor, buffer adaptativo), preview automático/persistente, Zero Reload, atualizar automático e instrumentação Etapa C.

Gargalos comprováveis restantes:

1. Corrida do `player_api` duplicava download+parse do catálogo pesado mesmo com vencedor conhecido.
2. Cada categoria varria/contava/filtrava a lista inteira e reordenava com regex/`localeCompare` por comparação; gênero remapeava tudo.
3. `scheduleCatalogPrefetch` existia mas não era chamada; cache do aparelho clonava JSON profundo em todo acesso, sem teto de bytes/LRU.
4. Assinatura de canal fazia 3 leituras D1 em série + varredura completa do pool; lote assinava um a um.
5. Erro fatal HLS/TS depois do primeiro quadro caía na lógica de abertura e só voltava no reload do anti-travamento.

## Implementado

- **Smart Index** (`src/xtream.js`): índice por categoria em `WeakMap` por leitura da lista, categoria de canais ordenada uma vez com chave pré-calculada, nome normalizado uma vez por linha, itens mapeados e resultado de gênero cacheados com teto. Ordem original de filmes/séries preservada.
- **Winner grace** no catálogo pesado: vencedor conhecido busca sozinho por 1,5 s; falha rápida libera a próxima combinação na hora; sem vencedor, comportamento anterior.
- **Cache inteligente no aparelho**: JSON serializado uma vez, parse só no hit, LRU com teto de 40 entradas/4 MB.
- **Predictive**: prefetch Filmes→Séries religado, ocioso e sequencial, adiado enquanto prévia/player estiver ativo; vizinhos de canal continuam só assinatura/preconnect, sem stream.
- **Network**: leituras D1 da assinatura em paralelo, pool filtrado por usuário, lote de assinatura em paralelo, mesma checagem de posse.
- **Self-healing**: erro fatal HLS/TS assistindo usa a mesma recuperação do erro do elemento (~1,2 s, até 3 tentativas, mesmo canal/servidor; nunca troca servidor sozinho).
- **Monitor**: contadores FCE agregados que não são expulsos pelo anel de 120 eventos; evento `playback_recovery` sem MAC/token/URL/nome de canal.
- Buffer não foi aumentado genericamente: sem baseline real do aparelho, isso seria chute e risco de memória. Player, visual, MAC, autenticação, Preview Persistente e Zero Reload preservados.

## Métricas sintéticas antes × depois

Mesma máquina, rede simulada local, lista de 30.000 filmes/80 categorias e 1.500 canais:

| Cenário | Antes | Depois |
|---|---:|---:|
| 100 aberturas de categoria de filmes | 625,52 ms | 101,37 ms |
| 100 aberturas de categoria de canais | 97,98 ms | 28,32 ms |
| 20× home de filmes | 102,22 ms | 52,74 ms |
| 200 hits de cache (600 itens) | ~292 ms clone | ~97 ms parse serializado |
| Catálogo pesado lento (800 ms), vencedor conhecido | 3 buscas upstream | 1 busca upstream |

São medições sintéticas de código, não tempos do aparelho/TV. Tempos reais de abertura/preview/buffering continuam sendo coletados pela Etapa C no uso normal.

## Testes

- Novo `test/performance-engine.test.mjs`: índice/ordem/total, gênero cacheado, winner grace com upstream lento, guardas de frontend/backend/versão.
- Suíte focada (Performance Engine, Turbo, Etapa C, Preview Persistente, Zero Reload, preview automático, recarregar, Fase 1, atualizar automático, anti-travamento, controle remoto/universal, MSX/tela azul, ordenação, favoritos, perfil): **76/78**. As 2 falhas são pré-existentes (`dvh` em comentário CSS; CSS não foi tocado).
- Ao vivo: `/api/health` e `/api/version` em `20261219-performance-engine1`, MSX `1.3.0`, `app.js` publicado 436.991 bytes, sem TESTE GRÁTIS. Deploy preservou secrets/bindings.

## Rollback

Versão anterior `20261219-zero-reload1` / MSX `1.2.9`; backup em `~/workspace/nuvio-play-cloudflare/backup-20261219-pre-performance-engine/` com `REVERTER.md`.

## Não apropriado agora

- Worker/Web Worker para parse M3U: não há parse M3U; mover catálogo para o aparelho aumentaria memória/transferência na TV fraca.
- Pré-carregar streams de vizinhos: estoura limite de conexões da lista.
- Aumentar buffer sem baseline do aparelho: risco de OOM/saída sozinha.
- Cachear checagem de sessão do proxy por segmento: enfraquece revogação; exige decisão explícita.
- Virtualização DOM completa e split admin/revendedor: maior risco para foco/versão; ficam para etapa própria com medição no aparelho.
