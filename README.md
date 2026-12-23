# OrbTV

![OrbTV — launcher para Android TV e Google TV](docs/orbtv-cover.webp)

Launcher experimental para Android TV e Google TV, com interface de filmes, series, aplicativos, busca, clima, agenda e integracoes opcionais.

## Instalacao

1. Baixe o APK em [Releases](https://github.com/theusalbuquerque/orbtv/releases), quando disponivel.
2. Na TV, habilite a instalacao de apps desconhecidos para o instalador utilizado, ou habilite as opcoes de desenvolvedor e a depuracao ADB.
3. No computador, instale [Android Platform Tools](https://developer.android.com/tools/releases/platform-tools). Conecte PC e TV na mesma rede. Use o IP e a porta exibidos pela TV; em dispositivos com depuracao sem fio, faca o pareamento antes.
4. Execute:

```sh
adb connect IP_DA_TV:5555
adb devices
adb install -r OrbTV-1.1-beta67.apk
adb shell am start -n com.vibe.tvlauncher.preview/.MainActivity
```

Autorize a depuracao na TV. A porta 5555 e apenas um exemplo. Teste o launcher antes de defini-lo como tela inicial. Use as configuracoes nativas da TV quando houver escolha de app Home. Nao desative o launcher original sem um plano de restauracao.

## Compilar no Windows

Instale JDK com javac e jar no PATH, Android SDK Platform 35, Build Tools 35.0.0 e Platform Tools. O script espera o SDK em %LOCALAPPDATA%\Android\Sdk e uma debug.keystore em %USERPROFILE%\.android (criada pelo Android Studio em um build debug).

```powershell
powershell -ExecutionPolicy Bypass -File .\build.ps1
```

O APK gerado e OrbTV-1.1-beta67.apk. A assinatura debug local nao e necessariamente compativel com APKs de outros computadores. Para atualizacoes, mantenha a mesma chave de assinatura. Nunca publique a chave privada.

## Compatibilidade e recuperacao

Beta 67, versionCode 68, minSdk 21, targetSdk 34. Compatibilidade varia por fabricante. Os scripts CMD auxiliares foram feitos para a TCL de desenvolvimento; ajuste o IP antes de usar. Testar-na-TCL.cmd aceita IP:porta como argumento. Home.cmd e Restaurar-padrao.cmd podem alterar o launcher padrao; revise antes de executar. Para recuperar o launcher Google em aparelhos que o possuem:

```sh
adb shell pm enable --user 0 com.google.android.tvlauncher
```

## Integracoes e atualizacoes

TMDB e YouTube podem exigir configuracao propria; veja YouTube-OAuth-opcional.txt. Nao publique tokens, credenciais ou dados pessoais. O perfil local de desenvolvimento foi excluido. IPTV exige fonte legitima do usuario; o launcher nao fornece assinatura de streaming. Atualizacoes OTA dependem de releases acessiveis e APKs assinados com a mesma chave; Android pode solicitar confirmacao. A verificacao automatica e opcional.

Projeto beta, sem garantia de compatibilidade universal. Reporte problemas em Issues com modelo da TV, versao Android e passos para reproduzir, sem dados pessoais.
