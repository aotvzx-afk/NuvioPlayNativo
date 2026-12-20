# Topo canal — recarregar e sininho ao lado do servidor

Versão web `20261219-topo-canal1`, Media Station X `1.4.14`.
Android/MSX atualiza fechando e abrindo, sem baixar APK.

- Na aba VIVO, ⟳ recarregar canal e o sininho prata do lembrete
  ficam no topo, logo ao lado do nome do servidor conectado
  (ex.: FORCE TV), antes de trocar servidor/Mestre/busca/perfil.
- Removidos da barra/rodape da previa no celular e na TV:
  sem duplicar. A previa mantem nome, guia e ampliar.
- Mesmos ids e funcoes: recarregar reinicia so a transmissao do
  canal atual; sininho marca/cancela o lembrete do proximo
  programa, com estado ativo azul-ciano.
- Botoes focaveis: toque no celular e setas/OK no controle
  (linha do topo). Sem canal escolhido, avisa para escolher.
- Overlay/busca abertos nao acionam recarregar/lembrete atras.
- Player em tela cheia mantem seu RECARREGAR proprio no rodape
  do player, pois ali nao existe topo.

Testes focados: topo-canal, sininho-prata e radio-estacao-atual
8/8. Rollback local:
`backup-20261219-pre-topo-canal/REVERTER.md` no projeto Cloudflare.
Confirmacao no aparelho/TV pendente.
