# Rádio: cantor no Spotify/YouTube internos

Pedido do dono em 2026-12-20: quando a rádio identifica o
cantor/música, ou lista cantores do histórico/curtidas,
mostrar os ícones do Spotify e do YouTube ao lado do cantor.
Ao tocar, abrir a plataforma dentro do Nuvio Play já com a
busca do cantor preenchida, para ouvir o cantor/álbum sem
sair do aplicativo.

## Entrega

- Ícones oficiais discretos ao lado do cantor identificado
  agora, músicas descobertas, cantores mais ouvidos,
  músicas favoritas e sugestões do Meu Universo Musical.
- A busca usa o nome do cantor, limpo e limitado a 120
  caracteres; perfil infantil não mostra os ícones.
- Ao abrir, a rádio pausa para não tocar dois áudios juntos;
  voltar retorna para a aba Rádio.
- Web/MSX `20261220-radio-artista-oficial1`, MSX 1.8.13:
  YouTube abre resultados incorporados da busca; Spotify
  mostra a busca pronta e aceita link incorporado, porque o
  Spotify não oferece embed oficial de busca e bloqueia a
  página completa em iframe.
- APK 2.0.21 (versionCode 221): nova ponte
  `NuvioOfficialApps.openSearch(id, query)`, validada só para
  `spotify`/`youtube`, abrindo na mesma segunda WebView
  interna com barra azul VOLTAR AO NUVIO:
  - YouTube: `youtube.com/results?search_query=<cantor>`
  - Spotify: `open.spotify.com/search/<cantor>`
- Nenhum Intent para aplicativo instalado, nenhum APK de
  terceiro, nenhuma API/Premium extraída e nenhum desvio de
  login/DRM. Download de álbum só se o serviço oficial
  permitir na conta do usuário.

## Testes e limites

- Novo teste `radio-artista-spotify-youtube` (5/5), focados
  27/27 e suíte 1379/1379 excluindo apenas o arquivo de rede
  `cc-tempo-real-filme`, que trava aguardando rede.
- Web/MSX publicados e conferidos ao vivo.
- APK 2.0.21 precisa compilar no GitHub Actions e da
  aprovação do dono antes de hospedar/compartilhar; ao
  aprovar, excluir o 2.0.20 hospedado. Confirmação no
  aparelho: tocar nos dois ícones e voltar para a rádio.
