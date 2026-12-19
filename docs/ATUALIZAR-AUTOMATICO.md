# Atualizar automático

Versão `20261219-atualizar-automatico1`, Media Station X `1.2.6`, APK 2.0.14 sem baixar novo.

- Ao entrar na principal/catálogo, atualização inteligente uma vez, com cooldown de 10 minutos.
- Canais primeiro: categorias e primeira página; depois filmes, séries e rádio, sequencial em idle.
- Não disputa rede/CPU com player ou prévia; espera em segundo plano.
- Falha mantém catálogo atual; sucesso prepara cache normal e aquece assinatura/motor dos primeiros canais sem abrir streams.
- Não recarrega página/WebView, não troca servidor e não apaga favoritos, histórico, configurações ou MAC.
- Botão ATUALIZAR continua manual.
- Rollback: `20261219-fce-etapa-c1` / MSX 1.2.5, backup local `backup-20261219-pre-atualizar-automatico/REVERTER.md`.
