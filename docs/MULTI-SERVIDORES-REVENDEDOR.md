# Multi-servidores no mesmo MAC (área do revendedor)

Versão `20261219-multi-servidores1` · Media Station X `1.3.7` ·
APK continua 2.0.14 (abre o mesmo aplicativo publicado; atualizar é
fechar e abrir, sem baixar APK novo).

## Como funciona

- Na ativação do cliente (área do revendedor do app e Gerenciador
  revendedor, Nuvio Play), o botão **+ ADICIONAR SERVIDOR** abre um
  bloco compacto abaixo: nome do servidor + lista M3U colada ou
  DNS/usuário/senha. Dá para repetir (Servidor 2, 3, ...) e
  **REMOVER** qualquer bloco antes de ativar.
- Principal primeiro; extras viram reservas do mesmo cliente em
  `client_lists` (mesmo MAC, sem duplicar cliente). O cliente troca
  em **Trocar Servidor** no aplicativo (Android/MSX).
- Limite de MACs conta **uma vez** por MAC, com quantos servidores
  forem (teto: principal + 19 extras = 20).
- Lista extra igual à principal ou repetida não duplica. Bloco
  extra vazio pede a lista ou remover.
- Renovação sem colar a principal de novo também aceita adicionar
  servidor extra, mantendo a principal salva.
- Revendedor e dono veem os nomes de todos os servidores do cliente
  (`serverLabels`); credenciais nunca são expostas.
- Foto do MAC com conferência, Pix/limite do Gerenciador e
  isolamento (só clientes dele) preservados. No Nuvio original o
  bloco extra não aparece (ativação de lista única).

## Arquivos

- `public/app.js` / `public/app.css` — botão +, blocos, coleta.
- `src/resellers.js` — `extraServers`, mescla sem duplicar,
  `serverLabels`.
- Gerenciador `src/ui.js` — mesmo botão/blocos e lista de clientes.
- Teste: `test/multi-servidores-revendedor.test.mjs`.

## Testes

Simulado: ativar 1 MAC com principal + 2 extras (limite 1 conta
uma vez), login do app enxerga os 3 para trocar, extra duplicado
não repete, segundo MAC bloqueado pelo limite, extra vazio recusado,
dono vê servidores sem credenciais. Suíte focada 67/67.

## Rollback

`20261219-pulse1` / MSX `1.3.6`; backup em
`backup-20261219-pre-multi-servidores/` com `REVERTER.md`.

## Orientação automática das áreas

`20261219-multi-servidores2` / MSX `1.3.8` / APK **2.0.15**
(run 50554098368): só Área do dono e Área do revendedor no
celular entram em pé/portrait automaticamente (ponte
`NuvioOrientation` no APK, `screen.orientation` no navegador),
para mexer/adicionar lista. Sair volta horizontal travado do
cliente. TV/MSX não gira. Sem botão girar.
