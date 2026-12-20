# Radio Guardião 3.0

Versão web `20261219-radio-guardiao3`, Media Station X
`1.4.2`, APK **2.0.17** (instalar por cima, não
desinstalar). Só o módulo independente de rádios mudou;
canais, filmes, séries, catálogo, autenticação e layout
intactos. Reaproveita o Radio Engine 2.0: um único player
por superfície (ExoPlayer no serviço Android, áudio/HLS
na página), nenhum serviço novo.

## Inteligência local

- **Fingerprint por emissora** (local, teto de 80):
  protocolo, codec, bitrate, tempo médio/último de
  conexão, sucessos, falhas, interrupções, recuperações,
  tentativas de reconexão, indisponibilidades, buffer
  recomendado e disponibilidade observada. Sem URL nem
  dado pessoal no diagnóstico.
- **Adaptive Stream:** emissora instável ganha buffer HLS
  maior (45 s), até 10 tentativas e stall de 15 s;
  emissora lenta espera 20 s antes de declarar sem dados
  e usa backoff 1,5x; rede fraca/economia reduz buffer.
  Progressivo MP3/AAC não recebe configuração de HLS.
- **Predictive Recovery:** buffer a frente abaixo de
  1,5 s repetido marca risco sem reiniciar stream que
  ainda avança. Silêncio natural com tempo avançando não
  é falha. Sem avanço de áudio, erro, fim inesperado ou
  decode disparam uma única recuperação com backoff.
- **Confirmação real:** "ready"/"playing" não conta como
  recuperado. Só avanco de tempo de audio apos a
  reconexao confirma dados + reproducao e registra
  recuperacao e tempo de reconexao.
- **Network Handover:** Wi-Fi, dados moveis, ethernet,
  perda e retorno de internet preservam a emissora e
  disparam no maximo uma recuperacao por transicao
  (debounce de 600 ms), no Android por
  `onCapabilitiesChanged` e na pagina por
  online/offline/`navigator.connection`.
- **Radio Memory:** ultima emissora, estado de
  reproducao, favoritos, busca, estado/genero filtrados,
  posicao de rolagem e foco da lista restaurados sem
  autoplay duplicado. No Android, fila, indice, volume e
  ultima emissora persistem no servico.
- **Self-Healing:** travado, sem dados, buffer esgotado,
  conexao encerrada, decode/formato e falhas repetidas
  classificados; recuperacao so quando necessaria.
- **Diagnostico interno** (nunca exibido ao cliente):
  `window.__nuvioRadioGuardiao.snapshot()` na pagina e
  resumo no estado da ponte Android: tempo ate tocar,
  interrupcoes, reconexao, indisponiveis, memoria,
  tempo em segundo plano e eventos recentes (anel de
  120, sem URL).

## Isolamento

Lista, estado, monitoramento, persistencia e ciclo de
vida proprios da radio. Nao consulta catalogo, sessao ou
player de canais/filmes/series. Nenhuma URL alternativa
inventada e nenhuma troca automatica de emissora.

## Testes

Focados: fingerprint/chave sem URL, disponibilidade,
perfil adaptativo HLS/progressivo/lento/instavel,
backoff, memoria/handover/diagnostico, confirmacao por
avanco, nativo fingerprint/handover/decode e regressao
Radio Engine 2.0, Radio Brasil, controle remoto,
preview persistente e Zero Reload.

Aparelho real pendente: trocar Wi-Fi/dados ouvindo,
perder/retornar internet, emissora instavel, retornar a
lista na mesma posicao e tela bloqueada prolongada.

Rollback: web `20261219-radio-engine2` / MSX `1.4.1`
(backup `backup-20261219-pre-radio-guardiao3/` com
`REVERTER.md`); APK anterior 2.0.16 por cima.
