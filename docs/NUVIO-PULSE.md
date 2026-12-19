# NUVIO PULSE — 2026-12-19

Versão `20261219-pulse1` · Media Station X `1.3.6` · APK 2.0.14 (fechar e abrir).

Quarta camada sobre Performance/Autopilot/One/Experience, sem duplicar:
- Experience Score por componente (primeiro quadro, abertura, interface,
  buffering, estabilidade) a partir das métricas locais FCE; componente
  sem amostra fica null e falhas individuais aparecem junto do geral.
- Graceful Degradation: sob pressão de memória/rede/CPU suspende
  animação dispensável e vídeo de fundo; player nunca é tocado.
- Device Compatibility leve: Android, tela, núcleos, memória, MSE,
  HLS nativo, MP4/H.264, rede — sem teste pesado de hardware.
- Safe Evolution: feature flags locais versionadas (config v1),
  desligáveis sem nova versão; sem código remoto arbitrário e sem
  configuração remota (sem infraestrutura segura para isso hoje).
- Accessibility por perfil: texto maior, contraste/foco fortes;
  legendas já existiam nas Configurações.
- Privacy: tudo local, sem MAC/token/URL/histórico, sem coleta remota.
- Dashboard local do dono em Perfil > Diagnóstico deste aparelho:
  score, componentes, falhas/recuperações, aparelho, causa provável
  (versão/dispositivo/rede/servidor) e regressões locais. Sem coleta
  remota não há distribuição entre aparelhos/modelos.

Rollback: `20261219-experience-core1` / MSX `1.3.5`, backup
`backup-20261219-pre-pulse/` no projeto Cloudflare.
