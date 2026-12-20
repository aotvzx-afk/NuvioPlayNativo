# YouTube e Spotify dentro do Nuvio Play (2026-12-20)

Correcao pedida pelo dono: tocar no icone nao pode direcionar
ao aplicativo instalado nem a outro aplicativo.

- APK 2.0.19: ponte `NuvioOfficialApps` abre o site oficial
  completo (youtube.com / open.spotify.com) numa segunda
  WebView interna sobre o Nuvio Play, com barra azul
  VOLTAR AO NUVIO e recarregar. Links http/https ficam
  dentro; `intent:`, `spotify:`, `youtube:`, `market:` e
  outros esquemas de aplicativo sao bloqueados (fallback
  https oficial, quando existe, abre na mesma WebView).
  Voltar anda no historico interno e depois fecha a area,
  retornando ao Nuvio Play intacto atras. A interceptacao
  principal tambem nao entrega mais youtube/spotify ao
  Android via ACTION_VIEW.
- Web/MSX/APK antigo (fechar/abrir): area interna azul com
  player oficial incorporado. YouTube: embed oficial
  youtube-nocookie de video/playlist colando o link.
  Spotify: embed oficial open.spotify.com/embed de
  musica/album/playlist/artista/podcast colando o link,
  com playlist inicial. O site principal dos dois bloqueia
  iframe; por isso a pagina completa so na WebView interna
  do APK novo.
- Sem APK de terceiro, sem Premium/API extraidos, sem
  contornar login/DRM. Login e o oficial da conta do
  usuario; o Google pode recusar login em WebView em
  alguns aparelhos (limitacao do provedor, nao do Nuvio).
- APK 2.0.19 aprovado pelo dono em 2026-12-20 e hospedado
  no Cloudflare (area do revendedor, /baixar), apagando a
  versao anterior (2.0.17) conforme a regra dele.
