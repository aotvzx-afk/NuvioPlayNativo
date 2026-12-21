# BAIXAR APLICATIVO (área do revendedor)

- APK publicado: https://nuvio-play.aotvzx.workers.dev/nuvio-play.apk
- Link curto/QR: https://nuvio-play.aotvzx.workers.dev/baixar
- Versão atual aprovada: 2.0.23 (7.137.926 bytes,
  sha256 84a3263b70b23920542608e59d77d37582941a5c82fd804cc40ebc144ba35aa0)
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
