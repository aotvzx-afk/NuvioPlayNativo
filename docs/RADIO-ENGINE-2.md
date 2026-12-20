# Radio Engine 2.0

Versão web `20261219-radio-engine2`, Media Station X `1.4.1`,
APK **2.0.16** (instalar por cima, não desinstalar).
Só o módulo de rádios mudou; canais, filmes, séries,
catálogo, autenticação e layout intactos.

## Arquitetura

- A lista continua nativa e independente (Radio Browser,
  só Brasil responsivas), sem consultar o catálogo.
- No APK, quem toca é o serviço Android `RadioService`:
  Foreground Service `mediaPlayback`, um único ExoPlayer
  (já presente no APK), MediaSession do sistema,
  notificação persistente com anterior/tocar-pausar/
  próxima/parar e controles na tela bloqueada/Bluetooth.
  A página só manda a fila pela ponte `NuvioRadio` e
  espelha o estado; o áudio HTML5 nem nasce no APK.
- No navegador/MSX o mesmo motor roda na página: estados
  reais (carregando/tocando/reconectando/pausado/
  indisponível), sem segundo player.
- Minimizar com rádio tocando não congela a página
  (`web.onPause` só sem rádio ativa); abrir canal/filme
  ou DORMIR para a rádio.

## Anti-interrupção e buffer

- Erro de transmissão, fim inesperado do stream, perda
  de rede e áudio parado por 12 s (watchdog) reconectam
  a mesma emissora com backoff 1/2/4/8/16/30 s, máximo
  8 tentativas; depois estado honesto "indisponível".
- Internet voltou (Wi-Fi/dados): tenta na hora.
- Buffer de áudio ao vivo com teto de tempo (15–50 s);
  HLS só recebe configuração HLS (na página, buffer
  menor em rede fraca/economia de dados), progressivo
  MP3/AAC não recebe configuração de HLS.
- Troca de emissora encerra a conexão anterior antes de
  abrir a nova: um stream e uma sessão por vez. Retomar
  entra no ponto atual da transmissão, não no buffer velho.

## Áudio e bateria

- Audio focus do sistema: chamada e outro aplicativo
  pausam/abaixam e retomam ao voltar. Fone/Bluetooth
  desconectado pausa (becoming noisy).
- Wake lock só de rede e só enquanto toca
  (`WAKE_MODE_NETWORK`); nenhum processo permanente sem
  rádio, nenhuma permissão de bateria desnecessária.
- Processo morto pelo fabricante: o serviço reinicia e
  retoma a última emissora se estava tocando. Fabricantes
  com economia agressiva ainda podem encerrar; o usuário
  pode liberar o aplicativo nas configurações de bateria
  do aparelho (não pedimos isso por código).

## Permissões novas

`FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`
e `POST_NOTIFICATIONS` (pedida ao tocar a primeira rádio;
sem ela a rádio toca, mas a notificação pode não aparecer).

## Testes

Automatizados/simulados: protocolo HLS x progressivo,
backoff com teto e desistência, watchdog, estados,
ponte/serviço/manifest, independência da lista e
regressão de preview/Zero Reload/controle/MSX.
Aparelho real pendente: minimizar, tela bloqueada por
30 min, alternar aplicativos, desligar/religar internet,
Wi-Fi x dados, troca rápida de emissoras, chamada,
Bluetooth e retorno após longo segundo plano.

Rollback: web `20261219-radio-brasil1` / MSX `1.4.0`
(backup `backup-20261219-pre-radio-engine2/` com
`REVERTER.md`); APK anterior 2.0.15 por cima.
