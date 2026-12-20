# XVideos adulto com PIN

Pedido do dono em 2026-12-20: icone XVideos no topo, ao lado de YouTube/Spotify, abrindo dentro do Nuvio Play.

- Icone no topo e em Recursos, somente fora do perfil infantil.
- Toque pede o PIN adulto existente antes de abrir; perfil infantil nao ve nem abre.
- APK 2.0.22 (versionCode 222): ponte `NuvioOfficialApps.open("xvideos")` abre `https://www.xvideos.com/` na segunda WebView interna com VOLTAR AO NUVIO; links do dominio ficam internos e nenhum Intent externo e usado.
- Web/MSX: o site envia `X-Frame-Options: SAMEORIGIN`, entao nao pinta iframe bloqueado; mostra aviso para atualizar o APK.
- Web publicada em `20261220-xvideos-adulto1`, MSX 1.8.18; publicacao paralela posterior incorporou o icone.
- Build/ingestao 2.0.22 concluidos em 2026-12-20: 7.137.734 bytes, sha256 `258e3e2825af1ccdd7d7c3ebe9a645027eed275d42f245e0f37399efdf2eaf4f`, pendente no D1.
- Publicacao bloqueada pelo limite diario gratuito de escrita do D1; tentar apos 00:00 UTC, gerar novo token de publicacao/hash se necessario, publicar, excluir 2.0.21 hospedado e conferir `/baixar?v=2.0.22`.
- Confirmacao no aparelho pendente: instalar 2.0.22 por cima, tocar no icone, digitar PIN, abrir interno e voltar; conferir perfil infantil sem icone.
