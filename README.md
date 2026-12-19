# Nuvio Play Nativo (Android, sem WebView)

APK Android nativo do Nuvio Play: mesmo servidor e mesma ativacao
por MAC do aplicativo atual, azul TV horizontal, controle remoto,
categorias a esquerda + lista no meio + previa 16:9 a direita,
ampliar sem recarregar, motor Media3/ExoPlayer com .ts direto e
anti-travamento que reconecta no mesmo canal/servidor.

- Pacote: com.nuvio.play, versao 2.0.1-nativo
- Entrada: so ENTRAR pelo MAC. Em Ajustes, "Usar MAC ja ativado"
  reaproveita o MAC da tela do aplicativo atual.
- Nenhuma credencial de lista fica guardada no aparelho.
- Build: GitHub Actions (workflow Build Nuvio Play Nativo APK),
  Gradle 8.14.5, JDK 21. Baixe o artefato NUVIO-PLAY-NATIVO-apk.

Atualizacao 2026-12-19 (reversao do FECHAR + check-up):
- Sem botao FECHAR no topo (igual a versao anterior aprovada);
  sair continua pelo SAIR/Voltar com confirmacao.
- Controle: seta para cima do conteudo chega nos menus e deles
  na linha do topo; baixo volta; esquerda/direita anda na linha;
  Menu=INICIO, Guia=VIVO, vermelho=Servidor, verde=Buscar,
  CH+/CH-, play/pause/stop, avancar/voltar 30s; segurar
  OK/Voltar nao pula telas.
- Player mais rapido: toca a URL direta (.ts) assim que chega,
  sem esperar assinar o proxy (proxy vira reserva), primeiro
  quadro com buffer curto (700ms) e reserva maior (30s/32MB),
  timeouts menores e anti-travamento no mesmo canal/servidor.
