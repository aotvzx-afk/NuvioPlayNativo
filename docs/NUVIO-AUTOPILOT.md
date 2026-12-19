# Nuvio Autopilot

Versao `20261219-autopilot1`, Media Station X `1.3.4`, APK 2.0.14
abrindo o mesmo aplicativo publicado (fechar e abrir atualiza).

## Auditoria: ja existia

- Diagnosticos FCE locais: preview, fullscreen, reload, abertura
  normal, controle remoto, buffering, erros, RAM quando exposta.
- Buffer adaptativo Turbo por aparelho/rede (nao alterado).
- Vizinhos aquecidos so assinatura/preconnect, sem stream em fundo.
- Cache unificado One Engine com poda por validade/prioridade.
- Home progressiva, preview persistente e Zero Reload.

## Implementado

- Diagnostico: `app_startup`, `vod_open_to_first_frame` e
  `channel_switch_to_frame` somados aos eventos FCE existentes.
- Adaptativo eco/balanced/full por memoria, nucleos, rede,
  economia de dados e pressao de heap: reduz aquecimento de
  canais (12 para 4 em eco), fileiras iniciais da Home (4 para 2),
  preload de capas (0 em eco/tocando) e desliga predicao em eco.
  So tarefa secundaria; buffer/player intactos.
- Preditivo local: contadores por aba (sem historico pessoal);
  pre-busca de catalogo comeca pela aba mais usada, ocioso,
  sem stream em fundo e sem requisicao em eco.
- Auditoria de catalogo ociosa e limitada: duplicados,
  metadados invalidos, imagem sem referencia e sem categoria.
  So conta; nunca exclui conteudo.
- Quality Guardian local: baseline p95 por versao e alerta
  interno de regressao acima de 25% com 5+ amostras.
- `window.__nuvioAutopilot.snapshot()` local, sem MAC, token,
  URL ou nome de canal. Nada e transmitido.

## Testes

Suíte focada Autopilot + One Engine + FCE + preview/persistente/
Zero Reload/recarregar/Turbo/Performance/Cinema/controle/MSX/
atualizar/anti-travamento: 65/65. Auditoria sintetica de
5.000 itens em 11,9 ms no ambiente de teste.

## Rollback

Voltar para `20261219-one-engine1` / MSX `1.3.3`; backup em
`~/workspace/nuvio-play-cloudflare/backup-20261219-pre-autopilot/`.
