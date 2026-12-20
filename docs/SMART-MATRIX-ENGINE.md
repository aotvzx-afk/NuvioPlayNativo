# Nuvio Play — Smart Failover, Smart Route, Content Guard, Self-Healing, Sentinel e Matrix Engine

- Web: `20261219-smart-matrix-engine1`
- Media Station X: `1.4.16`
- APK hospedado: continua `2.0.17`; esta camada é servidor/site e chega ao fechar/abrir, sem baixar APK.

## O que entrou

- **Smart Failover:** só com indisponibilidade real do servidor ou degradação confirmada. Usa somente listas/servidores já autorizados para o mesmo cliente, cada um com sua credencial; nunca presume que credencial de um painel funciona em outro e nunca gera lista nova/gasta crédito durante a queda.
- **Smart Route:** health score 0–100 com latência, erros, timeouts, HLS/player, buffering, recuperação e disponibilidade reais; histórico local compacto com médias móveis. Migração preventiva só com degradação confirmada, vantagem comprovada, servidor autorizado e mídia compatível; diferença pequena de latência não migra.
- **Content Guard:** diferencia servidor, mídia/HLS inválida ou desatualizada, segmento, sem avanço, buffering excessivo, decode, autenticação e transmissão isolada usando eventos reais do vídeo. Buffering isolado não prova queda.
- **Self-Healing:** usa `waiting`, `stalled`, `error`, `playing`, `progress`, `emptied`, `abort` e avanço de `currentTime`. Pausa do usuário, troca de canal e buffer normal não são falha. Recuperação específica com limites, cooldown, anti-loop e preservação de posição.
- **Matrix Engine:** Source Passport estável para canal, filme, série e episódio; mapping por servidor com ID do painel, referência protegida `np1.*`, tipo, formato/compatibilidade, status, prioridade, prova e histórico. Equivalência precisa ser comprovada por EPG/ID externo, metadados exatos ou mapping manual/importado confiável; nome parecido não basta. O fallback troca só a fonte equivalente, sem trocar lista/servidor global.
- **Sentinel:** diagnóstico local e painel do dono com indicadores reais. Coleta coletiva desligada por padrão e só com consentimento explícito em Perfil → Configurações; agrega lotes pequenos, com fila offline e limites. Nunca envia credencial, URL, token, M3U, MAC, histórico ou conteúdo pessoal.
- UI discreta: “Reconectando transmissão...” e, ao voltar, “Conexão restabelecida.” Sem detalhe técnico para o cliente.
- Preserva sessão, favoritos, histórico, preferências, navegação e posição de filme/série; ao vivo volta no ponto ao vivo. Retorno ao principal só em momento seguro.

## Arquivos principais

- `src/smart-failover.js`, `src/matrix-engine.js`, `src/sentinel.js`
- `src/worker.js`, `src/xtream.js`, `src/failover.js`
- `public/app.js`
- `migrations/0024_sentinel_metrics.sql`
- `migrations/0025_matrix_engine.sql`
- `test/smart-matrix-engine.test.mjs`

## Testes

- Novo conjunto Smart/Matrix: **24/24**.
- Conjunto focado Smart/Matrix + failover + preview/persistent/zero reload + controle + rádio + multi-servidores/revendedor + baixar APK: **68/69**; a única falha é asserção antiga de versão anterior no teste de entrada.
- Regressão ampla focada anterior: **100/112**; falhas restantes são asserções de versões antigas, exceto um erro real de referência interna do Xtream encontrado e corrigido antes da publicação.
- Simulações cobrem DNS indisponível, timeout, internet local fora, canal isolado, credencial de reserva inválida, dois servidores fora, retorno do principal, troca ao vivo, troca em filme, falha durante a troca, degradação/instabilidade/recuperação/alternativos fora, HLS/segmento/decode/sem avanço, pausa/buffer normal, Matrix com 3 servidores/nomes diferentes/indisponível/incompatível/não autorizado/falha de reprodução/retorno, mapping manual sem credencial e Sentinel consentimento/limites/privacidade/agregação.
- Publicado e verificado ao vivo: `/api/health`, `/api/version`, `/msx/start.json`, `/msx/menu.json` e `/app.js?v=20261219-smart-matrix-engine1` retornaram a versão nova; rotas novas protegidas sem sessão retornaram 401; sem TESTE GRÁTIS.
- Confirmação no aparelho/TV do Ezequiel: **pendente**. Teste controlado de reserva só com aprovação dele.

## Limitações honestas

- O Worker nem sempre distingue DNS, timeout e HTTP quando o painel não responde; classifica como indisponibilidade/timeout sem inventar causa fina.
- Alguns painéis bloqueiam sonda de datacenter mas abrem direto no aparelho; a fonte equivalente pode ser provada no aparelho e o resultado entra no histórico para ordenar/excluir fontes.
- Sem reserva autorizada ou sem mídia equivalente comprovada, permanece a troca manual.
- Se nomes/EPG/metadados forem diferentes demais, pode ser necessário mapping manual na Área do dono.
- Sentinel coletivo fica sem dados até usuários ligarem o consentimento.

## Rollback

Backup local: `~/workspace/nuvio-play-cloudflare/backup-20261219-pre-smart-failover-route-guard-healing/` com `REVERTER.md`. Restaurar arquivos para `20261219-zero-reload-voltar1` / MSX `1.4.15`, remover os três módulos novos da lista de deploy, rebuild de assets, testes focados e um deploy respeitando 429. As tabelas agregadas/mapping podem permanecer no D1: não contêm credencial e a versão antiga as ignora. Nunca rotacionar segredos.
