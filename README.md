# Mazzini TV

Tela inicial para Android TV, Google TV, TV Box e Fire TV (Android 6 ou mais novo): apps favoritos, som ambiente, clima, notícias de cinema e séries e o que está em cada streaming no Brasil. Tudo é gerenciado pelo celular, no mesmo Wi-Fi, e fica guardado na própria TV.

**Baixar:** [mazzini-tv.apk](https://github.com/marcellomazzini/MazziniTV/releases/download/Atualizado/mazzini-tv.apk)

## Instalar
1. Leve o APK para a TV pelo LocalSend, por pendrive ou pelo Downloader e permita instalar de fontes desconhecidas.
2. Abra o Mazzini TV e aponte a câmera do celular para o QR code. O endereço também aparece na tela, como `192.168.0.10:8095`.
3. Em **Ajustes > Abrir junto com a TV**, defina o Mazzini TV como launcher padrão. Na Fire TV, veja [Fire TV](#fire-tv).

## Painel no celular
- **Apps:** até 12 favoritos na tela inicial (de fábrica: TV ao Vivo, YouTube, Netflix, Spotify e UniTV) e a tela Todos os apps, com ícones e ordem.
- **Música:** som ambiente do TuneIn ou do Spotify. Para quando você abre um app e volta com a tela inicial. Também dá para escolher na TV, em Ajustes.
- **Streamings:** os favoritos, o Nuvio (se estiver instalado) e o plano de fundo: filmes e séries dos streamings do Brasil (TMDB), fotos e vídeos do celular, um vídeo do YouTube ou só uma cor. Aqui também ficam os 10 títulos em alta de cada streaming, que aparecem ao descer a tela inicial.
- **Notícias:** RSS de cinema, séries e streaming, com velocidade e cor da barra.
- **Ajustes:** foto de perfil, nome, logotipo, cores, clima, ícones do topo e do rodapé, abrir junto com a TV e atualização.

O painel não tem senha: quem estiver no mesmo Wi-Fi pode mudar a tela inicial.

## Filmes e séries
Cole no painel, em **Streamings**, o Token de Leitura da API do [TMDB](https://www.themoviedb.org/settings/api). Ele fica só na TV. **Nunca coloque o token no código deste repositório, que é público.**

O Top 10 oficial (Netflix, Amazon Prime Video, Disney+, HBO Max e Apple TV+) e a data em que cada título entrou no streaming vêm da [Streaming Availability API by Movie of the Night](https://www.movieofthenight.com/about/api), com uma chave grátis que também é colada no painel e fica só na TV. Sem ela, as listas são os títulos em alta no TMDB.

Este produto usa a API do TMDB, mas não é endossado nem certificado pelo TMDB. A disponibilidade nos streamings é fornecida pelo JustWatch. Clima: MET Norway (CC BY 4.0). Cidades: OpenStreetMap.

## Fire TV
A Fire TV não deixa trocar o launcher padrão. Para o botão Home abrir o Mazzini TV, libere uma vez pelo computador:

```
adb connect IP-DA-TV:5555
adb shell pm grant br.mazzinitv.app android.permission.WRITE_SECURE_SETTINGS
```

Com isso, o app liga o próprio serviço de acessibilidade, que percebe quando a tela da Amazon aparece e abre o Mazzini TV por cima. Ele recebe só o nome da tela que abriu, nunca o conteúdo. Desligue quando quiser em **Ajustes > Botão Home e ligar a TV**. Desinstalar o app desfaz tudo. A ideia e a espera para não bloquear as Configurações vêm do [fire-tv-toolkit](https://github.com/jeremykenedy/fire-tv-toolkit), de Jeremy Kenedy; o código daqui é próprio.

Para trocar de playlist sem o Spotify aparecer, há outra permissão, opcional:

```
adb shell appops set br.mazzinitv.app SYSTEM_ALERT_WINDOW allow
```

## Gerar o APK
Cada envio ao GitHub gera o APK em **Actions** e atualiza a página **Releases**. Com o segredo `CHAVE_MAZZINITV` (`senha.keystore-pkcs12-em-base64`, alias `mazzinitv`), as versões novas instalam por cima das antigas.
