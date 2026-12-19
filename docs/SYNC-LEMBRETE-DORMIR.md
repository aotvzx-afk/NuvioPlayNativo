# Sincronização, lembrete do guia e temporizador dormir

Publicado em 2026-12-19, mesclado com a versão ao vivo
`20261219-radio-brasil1` / Media Station X `1.4.0`.
Android/APK continua 2.0.14 abrindo o mesmo aplicativo:
atualização é fechar e abrir, sem baixar APK novo.

## Sincronização entre aparelhos

- Perfil → Sincronização → CRIAR E MOSTRAR QR.
- Outro aparelho: Perfil → Sincronização → digitar o código
  (ou abrir o QR, que guarda o código para ligar).
- Código de uso único, válido por 10 minutos; código errado
  ou vencido é recusado.
- Sincroniza continuar assistindo, favoritos, histórico e já
  assistidos, separado por perfil, com merge por item e
  tombstone para remoção não ressuscitar.
- Conta separada da lista/MAC: cada aparelho mantém sua lista
  e seu MAC. Sem senha, lista, MAC ou URL com credencial no
  servidor; só referência opaca `np1.*` quando existe.
- DESLIGAR NESTE APARELHO desvincula só ele; APAGAR
  SINCRONIZAÇÃO apaga conta, aparelhos e dados.
- Push adiado fora do player/prévia para não disputar rede
  com canal/filme; pull leve ao abrir o Perfil e a cada
  5 minutos no catálogo parado.

Backend: `src/sync.js`, rotas `/api/sync/create|code|link|
pull|push|unlink` exigindo sessão MAC ativa, migração
`0021_sync_accounts.sql`. Token do aparelho só em hash no D1.

## Lembrete do guia

Botão 🔔 na barra da prévia (TV e celular). Usa o próximo
programa que o EPG da lista informa; aviso discreto 1 minuto
antes, sem abrir stream em segundo plano. Tocar de novo no
mesmo programa cancela. Sem próximo programa no guia, avisa.

## Temporizador dormir

Botão DORMIR nos controles de canal, filme/série e rádio:
desligado → 15 → 30 → 60 → 90 → desligado. Ao disparar,
pausa, salva o progresso (continuar assistindo preservado),
sai do player e para também a prévia do canal. Fechar o
player manualmente cancela.

## Testes

`test/sync-lembrete-dormir.test.mjs`: merge/tombstone/sem
credencial, dois aparelhos ligando por código, código errado,
reuso e vencido recusados, push/pull e desvincular.
Suíte focada com preview/persistente/Zero Reload/recarregar/
controle/MSX/continuar: 34/34 na versão mesclada.

Rollback: versão anterior `20261219-multi-servidores2` /
MSX 1.3.8; tabelas `sync_*` podem ficar no D1 sem uso.
Confirmação no aparelho/TV do Ezequiel pendente.
