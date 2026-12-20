# NUVIO MUSIC DNA

Versão publicada: `20261219-music-dna1` · Media Station X `1.4.12` · APK sem mudança (fechar e abrir Android/Media Station X).

## Arquitetura e plano de integração

- Reaproveita `SmartMusicRecognition` (ACRCloud/ICY) e Radio Discovery já existentes. Nenhuma captura adicional, nenhum outro reconhecimento e nenhuma IA contínua.
- Módulo cliente isolado em `public/app.js`: histórico local por perfil em `nuvioPlayMusicDnaV1:<perfil>`, com migração única das músicas/reproduções do Discovery. Tetos: 600 eventos, 400 dias de escuta, 80 artistas favoritos, 120 músicas favoritas e 8 sugestões.
- Hooks apenas registram estação, música já identificada e tempo de escuta, sempre com falha isolada. Player, transmissão, canais, filmes, séries, M3U e autenticação não foram alterados.
- Estatísticas são calculadas em `requestIdleCallback` (fallback `setTimeout`) e com cache por assinatura dos dados.
- API própria isolada: `GET /api/radio-music-dna/suggestions?artists=...`, sessão MAC exigida, no máximo 3 artistas. O backend `src/music-dna.js` consulta o catálogo público Deezer (related/top) somente ao abrir a seção e com cache de 24h por artista e chamadas simultâneas deduplicadas. Envia apenas nomes de artistas já identificados; nunca histórico, MAC ou lista.
- Sem correspondência exata do artista ou com a fonte fora, a resposta é vazia honesta. Artista semelhante/música sugerida nunca é inventado.

## Interface

Seção minimalista **Meu Universo Musical** dentro da aba RÁDIO, sem aba principal nova:

- perfil musical por rádios/músicas identificadas;
- artistas e gêneros mais ouvidos;
- estatísticas de hoje, 7 dias e mês (tempo, músicas, rádios, artista/gênero principais);
- retrospectiva mensal com artista/música/rádio do mês e comparação de tempo com o mês anterior;
- artistas semelhantes e sugestões de músicas com fonte Deezer e motivo (“porque você ouve …”);
- favoritar artistas e músicas;
- desativar/reativar histórico e limpar histórico musical.

Gênero antigo do Discovery, quando desconhecido, fica vazio. A partir desta versão, estação/música registram o gênero real da emissora e o tempo de escuta é agregado por dia/gênero/estação.

## Arquivos

- `public/app.js` — módulo Music DNA, seção, favoritos, estatísticas e hooks isolados.
- `public/app.css` — estilos da seção.
- `src/music-dna.js` — API própria de sugestões reais com cache.
- `src/worker.js` — rota `/api/radio-music-dna/suggestions`.
- `src/app.html.js`, `src/msx.js`, `src/assets.js` — versão única e assets regenerados ES2017.
- `test/radio-music-dna.test.mjs` — fonte/cache/autenticação, estatísticas extraídas do cliente, desempenho e isolamento.
- Deploy inclui `music-dna.js` nos módulos do Worker, preservando secrets/bindings.

## Testes

- Music DNA: normalização/dedupe, artista exato, sugestão sem música, 401 sem sessão, fonte simulada, cache sem nova chamada, estatísticas hoje/semana, tops e desempenho (20 cálculos × 600 eventos abaixo do teto do teste).
- Regressão focada: Radio Moment, Smart Music ID, Rádio Brasil, Engine 2.0, Guardião 3.0, controle remoto, sync/lembrete/dormir e revendedor.
- Ao vivo: `/api/version` em `20261219-music-dna1`, MSX `1.4.12`; sugestões sem sessão respondem 401 como esperado.
- Pendente confirmação no aparelho/TV: abrir RÁDIO, ver Meu Universo Musical, favoritar artista/música, desativar/limpar e conferir sugestões após músicas identificadas.

## Rollback

Anterior: `20261219-radio-minimizar1` / MSX `1.4.11`. Backup local `backup-20261219-pre-music-dna/` com `REVERTER.md`: restaurar arquivos, remover `src/music-dna.js` e a rota, rodar `build_assets.py`, testes focados e deploy uma vez respeitando 429. Dados locais `nuvioPlayMusicDnaV1` podem ficar sem uso.
