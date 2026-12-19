# Persistent Preview — Nuvio Play

Versão publicada: `20261219-persistent-preview1` · Media Station X `1.2.8` · APK continua `2.0.14`, sem baixar APK novo. Site, Media Station X e Android recebem ao fechar e abrir.

## Diagnóstico

A interrupção era explícita no código: ao abrir outra categoria, os layouts TV e celular chamavam `stopPreview()`, limpavam `state.liveChannel` e mostravam “Toque num canal”. Isso destruía HLS/TS e liberava o elemento de vídeo, mesmo sem selecionar outro canal.

## Correção mínima

- `currentPlayingChannel` guarda o canal tocando na prévia, separado de `liveTvCategory`/`livePhoneCategory` e de `focusedChannel`.
- Trocar categoria, pasta, grupo, busca ou lista atualiza só a lista.
- A troca cancela apenas uma seleção ainda no debounce; não chama `pause()`, `load()`, `destroy()`, não recria player e não recarrega o stream.
- A mesma instância de vídeo e o mesmo HLS.js/NuvioTs continuam.
- Voltar à categoria destaca a linha do canal tocando sem reiniciar.
- Só focar parado/tocar/clicar em outro canal troca a prévia, pelo preview automático existente.
- Layout, categorias, fullscreen, buffer, recuperação, Turbo, MAC e autenticação preservados.

## Provas

- Novo teste `persistent-preview`: 4/4, incluindo simulação de 10 categorias com mesma instância e zero `pause/load/destroy`.
- Suíte focada preview/recarregar/controle/Fase 1/Turbo/atualizar automático/Etapa C/MSX/anti-travamento: 53/53.
- Ao vivo: health/version em `20261219-persistent-preview1`; MSX start/menu `1.2.8`; `app.js` publicado com 434.933 bytes e sem TESTE GRÁTIS.
- Confirmação no aparelho/TV do Ezequiel ainda pendente.

## Rollback

Versão anterior `20261219-turbo1` / MSX `1.2.7`; backup local `backup-20261219-pre-persistent-preview/` com `REVERTER.md` no projeto Cloudflare.
