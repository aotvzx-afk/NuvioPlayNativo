# BAIXAR APLICATIVO (área do revendedor)

- APK publicado: https://nuvio-play.aotvzx.workers.dev/nuvio-play.apk
- Link curto/QR: https://nuvio-play.aotvzx.workers.dev/baixar
- Versão atual aprovada: 2.0.24 (7.138.658 bytes,
  sha256 fb8e6d93fdf5fc1e9983cec4d1e918d09fae17f0690c4f2f895914dfe777aafd)
- Hospedagem própria Cloudflare Worker + D1 (pedaços), sem GitHub
  para o cliente baixar. Área do revendedor do app e Gerenciador
  mostram botão BAIXAR APK, QR e copiar link.
- Código Downloader: criar em go.aftvnews.com colando o link curto
  (exige captcha, sem conta) e cadastrar o número na área do dono.
  Nunca inventar código.
- Regra: app atualizou e nova versão foi aprovada pelo dono ->
  publicar a nova e excluir a velha hospedada. Só a última aprovada
  fica (apkPublish e salvar do dono apagam meta/pedaços antigos).
- Nova versão: gerar token único, pôr só o hash em APK_INGEST
  (src/app-download.js), workflow envia o APK p/ /api/apk-ingest
  (entra pendente), conferir tamanho/hash/versão e publicar.
