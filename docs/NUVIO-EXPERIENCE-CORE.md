# NUVIO EXPERIENCE CORE

Versão `20261219-experience-core1` · Media Station X `1.3.5` · APK 2.0.14 (fechar e abrir).

## Mapa de dependências (auditoria)
- Performance Engine: índice de catálogo, cache LRU, proxy winner-grace.
- Cinema Intelligence: continuar assistindo, próximo episódio, metadados, busca indexada, já assistidos.
- One Engine: busca universal local+servidor, Home progressiva, cache unificado.
- Autopilot: diagnósticos FCE, perfil eco/balanced/full, predição de aba, auditoria de catálogo, Quality Guardian.
- Base: Preview Persistente, Zero Reload, Turbo, Fase 1 foco, atualizar automático.
Nada disso foi duplicado.

## Lacunas tratadas
- Continuidade de sessão: aba e categorias de canais salvas localmente (sem canal/título/MAC/URL) e restauradas ao reabrir, validade 7 dias, sem iniciar reprodução.
- Velocidade percebida: Recomendações com cache fresco pinta direto, sem piscar "Carregando...".
- Release safety: feature flags locais `sessionContinuity`/`perceivedSpeed` desligáveis sem nova versão via `window.__nuvioExperience.setFlag`.
- Diagnóstico local `window.__nuvioExperience.snapshot()`, sem dado pessoal.

## Testes
Suíte focada 89/89 (Experience, Autopilot, One, Cinema, Performance, preview, persistente, Zero Reload, recarregar, Turbo, controle, MSX, atualizar, FCE, Fase 1, anti-travamento, continuar/favoritos).
Ao vivo: health/version `20261219-experience-core1`, MSX 1.3.5, app.js 452.255 bytes, sem TESTE GRÁTIS.

## Rollback
`20261219-autopilot1` / MSX 1.3.4, backup `backup-20261219-pre-experience-core/` no projeto Cloudflare.
