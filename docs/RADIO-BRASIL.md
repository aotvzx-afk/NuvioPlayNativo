# Rádio Brasil nativa

Versão `20261219-radio-brasil1`, Media Station X `1.4.0`.
APK continua 2.0.15, abrindo o mesmo aplicativo publicado:
fechar e abrir atualiza Android/MSX.

- Menu RÁDIO de volta, azul/minimalista, no topo e no celular.
- Fonte pública Radio Browser, só estações do Brasil marcadas
  responsivas na última checagem do diretório.
- Independente da lista/MAC do cliente; diretório em cache de
  6 horas no Worker e carregado só ao abrir o menu.
- Busca por nome, cidade, estado ou gênero; filtros de estado
  e gênero; favoritas por perfil.
- Miniplayer com anterior, pausar/continuar, próxima e PARAR.
  Continua navegando e em segundo plano no celular quando o
  navegador/APK permite, com MediaSession quando disponível.
- Abrir canal ou filme para a rádio. Estação que não responde
  mostra aviso discreto e PRÓXIMA tenta outra.
- Acesso: rádio não depende da lista, mas a entrada no
  aplicativo continua pelo MAC ativado. Vencido cai na
  renovação e não fura por aqui.

Rollback: `20261219-sync-lembrete-dormir1` / MSX `1.3.9`,
backup `backup-20261219-pre-radio-brasil/` com `REVERTER.md`.

Testes focados: rádio Brasil, rádio antiga, categorias,
sincronização, controle, MSX, preview persistente, Zero
Reload, recarregar e Fase 1 verdes nas suítes executadas.
Confirmação no celular/TV do dono ainda pendente.
