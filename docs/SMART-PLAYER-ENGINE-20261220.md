# NUVIO SMART PLAYER ENGINE 20/12/2026
APK 2.0.25 (225), web 20261220-canal-leve1, MSX 1.8.32.
Canal ao vivo no APK: Media3/ExoPlayer nativo (H264/H265, TS/HLS/DASH/RTSP, DefaultTrackSelector, LoadControl TV Box buffer 4-20s teto 24MB, decoder hardware), vista sobre o WebView no retangulo da interface (previa/tela cheia/lista lateral/barra 5s/miniplayer), toque volta para a interface. Tentativas mesmo servidor: direto TS (HTTP antes do HTTPS que redireciona) -> direto HLS -> proxy HLS; erro/timeout avanca sem loop; esgotado cai para player web no mesmo canal. H265 sem decode web: variante compativel do mesmo canal na mesma lista (BAND SPORTS FHD/HD/SD/UHD existem na FORCE TV). Filmes/series/radio/CC seguem web, intocados.
Casca leve: MainActivity/Api mortos removidos, recyclerview fora, WebView oficial destruida ao fechar (teclas CH/midia voltam), release com R8.
Diagnostico local sem token/URL: nuvioSmartPlayerDiag (canal/tipo/caminho/tempo/erro).
Desligar nativo neste aparelho: localStorage nuvioNativePlayer=off.
Entregue para teste no aparelho/retroprojetor; nao confirmado no aparelho.
