# NUVIO ONE ENGINE

Versão `20261219-one-engine1`, Media Station X `1.3.3`, APK `2.0.14` abrindo o mesmo aplicativo publicado. Atualização Android/MSX: fechar e abrir.

## Auditoria

Já existiam e não foram duplicados: busca universal indexada no Worker (canais/filmes/séries), Home adaptativa Nuvio Inteligente (histórico/favoritos/continuar/recentes), pintura progressiva de filmes/séries, cache LRU de catálogo/detalhes, instrumentação FCE, Preview Persistente, Zero Reload, recuperação anti-travamento e player único HTML5/HLS.js/NuvioTs.

Lacunas com benefício comprovável: busca repetida sempre chamava o servidor e resultado conhecido no aparelho só aparecia depois da rede; caches tinham validade/teto separados sem poda unificada; fileiras da Home pintavam todas de uma vez; diagnóstico estava espalhado.

## Implementado

- Busca universal: resultado local instantâneo de continuar/favoritos/histórico/minhas listas/já assistidos, mesclado sem duplicar com o índice do servidor; adulto trancado fora do local; filtros tipo/gênero/ano/infantil preservados.
- Cache de busca LRU: 30 consultas, 2 MB, validade 5 minutos, separado por sessão/filtros. Consulta repetida e populares não chamam o servidor de novo.
- Home progressiva: primeiras 4 fileiras pintam primeiro; restante entra em idle sem perder foco (cartões por delegação).
- Cache unificado: poda por validade/prioridade de catálogo (10 min), busca (5 min), detalhes (10 min) e fotos de elenco (teto 120) ao ocultar/fechar.
- Diagnóstico único local `window.__nuvioOneEngine.snapshot()`: caches, players, preview e métricas FCE, sem MAC/token/URL/nome de canal.
- Sem segundo player, sem stream em segundo plano, sem dependência nova, visual/MAC/autenticação/controle preservados.

## Testes e métricas

Suíte focada One Engine + Cinema + preview/persistente/Zero Reload/recarregar/Turbo/Performance/Fase 1/Etapa C/controle/MSX/atualizar/anti-travamento/continuar: **78/78**.

Métrica sintética: busca local 100 consultas × 5.000 itens em **286,5 ms** no ambiente de teste. Consulta repetida: 1 chamada ao servidor na primeira vez, 0 nas repetições dentro de 5 minutos (antes: 1 por consulta). Home: primeiras 4 fileiras na pintura inicial, restante em idle.

Ao vivo: health/version `20261219-one-engine1`, MSX start/menu `1.3.3`, `app.js` publicado 445.915 bytes com One Engine. Confirmação no celular/TV pendente.

## Não feito e motivo

Virtualização DOM completa e split admin/revendedor: etapa própria com medição no aparelho, risco de foco/scroll. Pré-carregar streams de vizinhos: limite de conexões da lista. Novo motor de recomendação: o Nuvio Inteligente já cobre sem IA pesada.

## Rollback

Voltar para `20261219-cinema-intelligence2` / MSX `1.3.2`; backup `backup-20261219-pre-one-engine/` com `REVERTER.md`.
