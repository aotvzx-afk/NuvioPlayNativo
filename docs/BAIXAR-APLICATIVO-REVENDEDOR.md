# BAIXAR APLICATIVO — área do revendedor + Gerenciador

Versão web `20261219-baixar-apk1`, MSX `1.4.4`. APK alvo: 2.0.17.

- Revendedor (app, aba Loja de aplicativos, topo) e Gerenciador
  (menu Baixar aplicativo): versão, botão BAIXAR APK, código
  Downloader grande com COPIAR CÓDIGO, QR + link curto `/baixar`
  com COPIAR LINK e instruções do Downloader na TV.
- Dono controla a versão publicada (Área do dono → Loja →
  BAIXAR APLICATIVO): versão, link direto https do .apk, código
  Downloader e publicar/despublicar. Sem publicar, revendedor só
  vê "aguardando o dono liberar" — nenhum link/código inventado.
- Regra do dono (2026-12-19): versão nova só é hospedada e
  compartilhada depois de ele aprovar. Perguntar antes de trocar
  a versão publicada.
- Bloqueio atual: o APK 2.0.17 está só como artifact do GitHub
  Actions (run 50557265346), que exige login e não é URL direta
  pública estável. Para liberar: hospedar o .apk num link direto
  https estável, criar o código no Downloader apontando para
  esse link e cadastrar os dois na Área do dono marcando publicar.
- API: GET /api/app-download, GET /baixar (302 p/ APK quando
  publicado), POST /api/admin/app-download (só dono).
