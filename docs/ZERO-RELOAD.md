# Zero Reload — Preview ↔ Fullscreen

Versao: 20261219-zero-reload1 · MSX 1.2.9 · APK 2.0.14 (mesmo app publicado).

## Diagnostico
Ao voltar da tela cheia, a tela de canais era remontada com um
novo elemento de video e fallback "Carregando...". A sessao
retornada so era adotada quando o foco inicial disparava
loadPreview apos o debounce (350 ms TV / 300 ms celular),
gerando o reload visivel. No celular, openChannel ainda
chamava stopPreview() antes de ampliar, destruindo a sessao.

## Correcao
- adoptReturnedLiveSession(): mesma instancia de video/HLS/TS
  entra na previa sincronamente na montagem, sem fallback,
  sem load()/src/destroy/attachMedia/loadSource.
- previewAlreadyPlaying(): refoco no mesmo canal so
  sincroniza a tela; recarga manual/recuperacao usam force.
- Ampliar nao para a previa (celular e ocio); play() adota.
- Estado separado: isFullscreen, currentPlayingChannel,
  playbackState, playerInstance.

## Testes
58/58 focados (zero-reload, persistent preview, preview
automatico, recarregar, turbo, controle, MSX, atualizar
automatico, etapa C, fase 1, anti-travamento), incluindo
simulacao de 10 idas e voltas com mesma instancia e zero
inicializacao. Confirmacao real no aparelho/TV pendente.

Rollback: 20261219-persistent-preview1 / MSX 1.2.8.
