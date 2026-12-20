# Zero Reload — regressão ao voltar da tela cheia

Versão: `20261219-zero-reload-voltar1` · MSX `1.4.15`.
Android/Media Station X atualiza fechando e abrindo, sem baixar APK.
Inclui o topo com ⟳ e sininho ao lado do servidor (`topo-canal1`).

## Diagnóstico

Ao voltar do canal ampliado, `closePlayer()` guardava a sessão,
mas `renderCatalog()` chamava `stopPreview()` sem exceção.
Como `previewHls`/`previewTs` apontam para o mesmo motor da
sessão retornada, o HLS/TS era destruído. Além disso, o vídeo
ficava desanexado do DOM durante a leitura assíncrona do
catálogo, podendo pausar/perder `readyState` no WebView/TV.
Resultado: preview preto com “Carregando...” até recarregar.
Na ida, `destroyPlayerHls()` também podia destruir o motor
adotado da prévia.

## Correção

- Voltar para VIVO não chama `stopPreview()` sobre a sessão
  retornada; Persistent Preview preservado.
- O mesmo vídeo fica estacionado invisível no DOM
  (`live-session-park`) enquanto o catálogo remonta, sem
  pause/load/destroy, e é adotado sincronamente na montagem.
- `hadImage`/`wasPlaying`: canal que já tinha imagem nunca é
  coberto por fallback preto/“Carregando...” por oscilação de
  `readyState`; se pausou na troca de pai, retoma o mesmo vídeo.
- Mesmo canal refocado só sincroniza/resume; recarga manual
  continua forçando. Foco inicial nunca cai em outro canal ao
  voltar (desenha até a linha do canal retornado).
- Ampliar não destrói HLS/vídeo adotados da prévia.
- Sem nova solicitação de stream, sem trocar servidor.

## Testes

29/29 focados: zero-reload, persistent-preview,
preview-automatico, previa-amplia-sem-carregar,
recarregar-canal, topo-canal e sininho-prata. Inclui 10 idas
e voltas simuladas com mesma instância e zero inicialização,
mais regressões do catálogo/estacionamento/foco. Regressão
maior teve falhas pré-existentes de versão antiga em testes
de controle/MSX. Confirmação no aparelho/TV pendente:
ampliar e voltar várias vezes conferindo imagem contínua.

Rollback: `backup-20261219-pre-zero-reload-voltar/REVERTER.md`
(estado local `20261219-topo-canal1` / MSX `1.4.14`).
