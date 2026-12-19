# Função Turbo — Nuvio Play

Versão publicada: `20261219-turbo1` · Media Station X `1.2.7` · APK continua `2.0.14`, sem baixar APK novo. Site, Media Station X e Android recebem ao fechar e abrir.

## O que entrou

1. **Proxy sem corrida repetida:** vencedor conhecido busca sozinho primeiro (graça de 1,6 s no manifesto e 2,2 s no segmento) e vale do manifesto para os segmentos do mesmo host; falha rápida libera o fallback na hora. Sem vencedor, a corrida escalonada antiga continua.
2. **Vizinhos aquecidos:** lote inicial de assinatura menor (12), pré-conexão da origem direta devolvida e vizinhos ±2 do canal focado só com assinatura/pré-conexão — nenhum manifesto, segmento ou stream extra. Adulto travado nunca aquece.
3. **DOM menor:** lote de canais TV 240→120 e celular 80→60; coleções 240→120 com "mostrar mais" anexando só o lote novo; celular não reconstrói a lista quando a página nova não muda o prefixo desenhado; índice de foco não invalida por EPG/playing/favorito.
4. **Boot menor:** `app.js` publicado com minificação completa de identificadores (alvo ES2017 para TV antiga) e preload do script.
5. **Motor TS com menos cópias:** chunk processado sem copiar o bloco inteiro quando não há sobra; PES em buffer crescente sem slice por pacote; fragmento fMP4 montado numa alocação só, cada amostra copiada uma vez.
6. **Buffer adaptativo conservador:** aparelho fraco, rede lenta ou economia de dados reduzem tetos; celular nunca sobe do teto histórico; prévia com teto de qualidade pelo tamanho do player.

Visual, funções, MAC, autenticação, controle remoto e player preservados. Nenhum player novo e nenhum Media3 nesta etapa.

## Medições

- `app.js` publicado: 564.545 → 434.185 bytes (−23,1%); gzip local 143.590 → 124.933 bytes (−13,0%).
- Proxy sintético com vencedor demorando 900 ms no manifesto: 1 busca upstream (antes alternativas entravam a cada 450 ms). Vencedor recusando na hora: fallback em 2 buscas, sem esperar a graça.
- DOM inicial de canais: metade das linhas desenhadas na TV e 25% menos no celular; coleções metade dos cartões iniciais.
- Testes: Turbo 5/5; suíte focada 72/75, com 3 falhas pré-existentes (2 por `dvh` em comentário CSS e 1 por expectativa antiga de versão do hls.js).
- Ao vivo: `/api/health` e `/api/version` em `20261219-turbo1`; MSX start/menu `1.2.7`; `app.js` servido com 434.185 bytes e sem botão de teste.

## Limites honestos

- Split de admin/revendedor fora do boot não entrou: a IIFE única torna a separação invasiva; a minificação completa entregou redução maior sem esse risco.
- Janela DOM com reciclagem completa não entrou; entrou redução de lote + anexação incremental, sem risco para foco/scroll/preview.
- Tempos reais de canal na TV/celular continuam dependendo do aparelho, da lista e da rede; a instrumentação da Etapa C segue medindo no uso.

## Rollback

Versão anterior `20261219-atualizar-automatico1` / MSX `1.2.6`; backup local `backup-20261219-pre-turbo/` com `REVERTER.md` no projeto Cloudflare.

Observação: logo depois, a versão `20261219-persistent-preview1` / MSX `1.2.8` foi publicada sobre a Turbo, preservando estas otimizações; fechar e abrir já pega a mais nova.
