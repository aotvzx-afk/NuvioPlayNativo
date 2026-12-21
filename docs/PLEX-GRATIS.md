# Plex grátis dentro do Nuvio Play

Data: 2026-12-20

## Escolha

- Ezequiel rejeitou a Pluto TV e pediu uma plataforma antiga de mercado, só para filmes e séries, para entrar e assistir sem criar cadastro.
- Plataforma escolhida: **Plex** (`https://watch.plex.tv/pt-BR/on-demand`), página oficial brasileira de filmes e séries sob demanda.
- O Plex nasceu em 2008; a página oficial em português diz que não é necessário criar conta para usar o serviço. Conta gratuita é opcional para lista, continuar em outro aparelho e personalização.
- Catálogo gratuito com anúncios; títulos e disponibilidade mudam por país/licença. A página inicial escolhida é a sob demanda, não a grade de canais ao vivo.

## Implementação

- Pluto TV removida do topo, de Recursos, da ponte Android e dos testes.
- Ícone Plex no topo, ao lado de YouTube/Spotify e antes do XVideos, e cartão em Recursos.
- Perfil infantil não vê o ícone, porque o catálogo geral mistura classificações e também pode mostrar aluguel.
- APK 2.0.23 (versionCode 223), fonte preparada: ponte `NuvioOfficialApps.open("plex")` abre a página oficial sob demanda na segunda WebView interna com VOLTAR AO NUVIO; links `plex.tv` ficam internos e nenhum Intent externo é usado.
- Web/Media Station X/APK antigo: o Plex envia `Content-Security-Policy: frame-ancestors 'self'`, então iframe é bloqueado. A área interna mostra aviso para atualizar o APK, sem tela branca nem abertura externa.
- Web `20261220-plex-gratis1`; Media Station X `1.8.27`.

## Limites honestos

- Reprodução/DRM e controle remoto dentro da WebView ainda precisam da confirmação de Ezequiel no aparelho/TV.
- O APK 2.0.23 ainda precisa ser compilado/hospedado no fluxo normal; até lá, o ícone mostra o aviso interno de atualização.
- Backup/reversão: `~/workspace/nuvio-play-cloudflare/backup-20261220-pre-plex-gratis/REVERTER.md`.
