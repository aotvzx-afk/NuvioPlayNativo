# Revendedor — botão ATIVAR sempre visível

Bug: formulário longo de ativação deixava ATIVAR CLIENTE no fim, fora da tela; no Gerenciador o Pix pendente ainda desabilitava o botão.
Correção: barra fixa (sticky) embaixo com erro + ATIVAR CLIENTE na área do revendedor do app e no Gerenciador; Pix pendente mostra o motivo ao tocar, sem desabilitar nem apagar o preenchido.
Versão app: 20261219-revendedor-ativar-visivel1 / MSX 1.4.9. Rollback: backup-20261219-pre-revendedor-ativar-visivel/REVERTER.md.
Testes: ativação simulada completa multi-servidores/limite/plano/foto MAC 45/45; Gerenciador 1/1.
