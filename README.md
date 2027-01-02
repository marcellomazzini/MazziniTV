# Mazzini TV

Tela inicial para Android TV, Google TV, TV Box e Fire TV (Android 6 ou mais novo): apps favoritos, som ambiente, clima, notícias de cinema e séries e o que está em cada streaming no Brasil. Tudo é gerenciado pelo celular, no mesmo Wi-Fi, e fica guardado na própria TV.

**Baixar:** [mazzini-tv.apk](https://github.com/marcellomazzini/MazziniTV/releases/download/Atualizado/mazzini-tv.apk)

No app **Downloader**, digite o código `4456817`: ele abre a página de download.

## Instalar
1. Leve o APK para a TV pelo LocalSend, por pendrive ou pelo Downloader (código `4456817`) e permita instalar de fontes desconhecidas.
2. Abra o Mazzini TV e aponte a câmera do celular para o QR code. O endereço também aparece na tela, como `192.168.0.10:8095`.
3. Em **Ajustes > Abrir junto com a TV**, defina o Mazzini TV como launcher padrão. Na Fire TV, veja [Fire TV](#fire-tv).

## Painel no celular
- **Apps:** até 12 favoritos na tela inicial, só os instalados na TV, com um + em cada vaga até seis (de fábrica: TV ao Vivo, Nuvio, YouTube, Netflix, Spotify e RetroArch), os ícones do topo (com um Navegador à escolha) e do rodapé, e a tela Todos os apps, com ícones e ordem.
- **Música:** som ambiente do TuneIn ou do Spotify. Para quando você abre um app e volta com a tela inicial. Também dá para escolher na TV, em Ajustes.
- **Streamings:** os favoritos, o Nuvio (se estiver instalado) e o plano de fundo: filmes e séries dos streamings do Brasil (TMDB), fotos e vídeos do celular, um vídeo do YouTube ou só uma cor. Aqui também ficam os 10 títulos em alta de cada streaming, que aparecem ao descer a tela inicial.
- **Mais informações:** todo título tem sinopse, nota do IMDb, onde assistir, botões do Nuvio e do app de streaming (se estiverem na TV) e o trailer, ao apertar OK na capa.
- **Direto na TV:** segure o OK em um app da tela inicial para mudar a ordem, trocar ou remover.
- **Seu gosto:** o fundo mostra só lançamentos dos streamings e temporadas novas, e mistura títulos para você, também do último ano: gêneros de que gosta (e os que nunca quer ver), parecidos com os favoritos e o que parou no Nuvio. “Não tenho interesse”, na TV, tira um título. Tudo fica só na TV.
- **Notícias:** RSS de cinema, séries e streaming no topo, entre a data e o clima. Vêm desligadas; ligue nos Ajustes da TV ou no painel.
- **Descanso de tela:** suas fotos e vídeos, cenas dos filmes ou só o relógio, com data e temperatura, depois de 1, 3, 15 ou 30 minutos ou 1 hora parada. Não entra por cima de filme ou trailer passando. Funciona na tela inicial do Fire TV Stick sem configurar nada; para valer também nos outros apps, siga o passo a passo em Ajustes, Descanso de tela.
- **Ajustes:** foto de perfil, nome, logotipo, cores, clima, abrir junto com a TV e atualização.

O painel não tem senha: quem estiver no mesmo Wi-Fi pode mudar a tela inicial.

## Filmes e séries
Cole no painel, em **Streamings**, o Token de Leitura da API do [TMDB](https://www.themoviedb.org/settings/api). Ele fica só na TV. **Nunca coloque o token no código deste repositório, que é público.**

O Top 10 de cada streaming pode vir do [TOP Streaming](https://top-streaming.stream), um addon grátis de listas: escolha o Brasil e os streamings no site, copie o link e cole no painel, em Streamings. Outros addons de catálogo do mesmo formato também servem. O link fica só na TV.

O Top 10 oficial (Netflix, Amazon Prime Video, Disney+, HBO Max e Apple TV+) e a data em que cada título entrou no streaming vêm da [Streaming Availability API by Movie of the Night](https://www.movieofthenight.com/about/api), com uma chave grátis que também é colada no painel e fica só na TV. Sem ela, as listas são os títulos em alta no TMDB.

Este produto usa a API do TMDB, mas não é endossado nem certificado pelo TMDB. A disponibilidade nos streamings é fornecida pelo JustWatch. Clima: MET Norway (CC BY 4.0). Cidades: OpenStreetMap.

## Fire TV
A Fire TV não deixa trocar o launcher padrão. Para o botão Home abrir o Mazzini TV, use o [Home Redirect](https://github.com/Home-Redirect/firetv-home-redirect), grátis e de código aberto ([baixar o APK](https://github.com/Home-Redirect/firetv-home-redirect/releases/latest/download/home-redirect.apk)):

1. Ligue a Depuração ADB: Configurações, Minha Fire TV, Opções do desenvolvedor.
2. No app Downloader, digite o código `7857609` e instale o Home Redirect.
3. Abra o Home Redirect, escolha **Set up on this TV** e aceite as duas perguntas.
4. Escolha o Mazzini TV como destino e reinicie a TV.

Pelo computador, no lugar do passo 3:

```
adb connect IP-DA-TV:5555
adb shell "content read --uri content://app.homeredirect.tv/setup | sh"
adb reboot
```

O [**Instant Home**](https://github.com/Home-Redirect/firetv-home-redirect#instant-home), que faz parte do Home Redirect, tira a tela preta ou o logo que aparece na troca.

O Mazzini TV também tem um serviço próprio para o botão Home, de quando ele foi liberado por `WRITE_SECURE_SETTINGS`. Com o Home Redirect instalado, esse serviço se desliga sozinho, para os dois não disputarem o botão.

Para trocar de playlist sem o Spotify aparecer, há outra permissão, opcional:

```
adb shell appops set br.mazzinitv.app SYSTEM_ALERT_WINDOW allow
```

## Gerar o APK
Cada envio ao GitHub gera o APK em **Actions** e atualiza a página **Releases**. Com o segredo `CHAVE_MAZZINITV` (`senha.keystore-pkcs12-em-base64`, alias `mazzinitv`), as versões novas instalam por cima das antigas.

Notas: informações cedidas por IMDb (https://www.imdb.com), para uso pessoal e não comercial. A TV baixa o arquivo público de notas uma vez por semana.
