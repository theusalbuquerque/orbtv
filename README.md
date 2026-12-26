# OrbTV

![OrbTV — launcher para Android TV e Google TV](docs/orbtv-cover.webp)

Launcher experimental para Android TV, Google TV e Amazon Fire TV Stick (Fire OS), com interface de filmes, séries, aplicativos, busca, clima, agenda, widget de RAM e integrações opcionais.

> **Manual completo:** veja o passo a passo detalhado para **Android TV, Google TV e Amazon Fire TV Stick** (incluindo ADB, app Downloader, assinatura e solução de problemas) em **[docs/MANUAL-INSTALACAO.md](docs/MANUAL-INSTALACAO.md)**.

## Instalacao (Android TV e Google TV)

1. Baixe o APK em [Releases](https://github.com/theusalbuquerque/orbtv/releases), quando disponivel.
2. Na TV, habilite a instalacao de apps desconhecidos para o instalador utilizado, ou habilite as opcoes de desenvolvedor e a depuracao ADB.
3. No computador, instale [Android Platform Tools](https://developer.android.com/tools/releases/platform-tools). Conecte PC e TV na mesma rede. Use o IP e a porta exibidos pela TV; em dispositivos com depuracao sem fio, faca o pareamento antes.
4. Execute:

```sh
adb connect IP_DA_TV:5555
adb devices
adb install -r OrbTV-1.2.1.apk
adb shell am start -n com.vibe.tvlauncher.preview/.MainActivity
```

Autorize a depuracao na TV. A porta 5555 e apenas um exemplo. Teste o launcher antes de defini-lo como tela inicial. Use as configuracoes nativas da TV quando houver escolha de app Home. Nao desative o launcher original sem um plano de restauracao.

## Compilar no Windows

Instale JDK com javac e jar no PATH, Android SDK Platform 35, Build Tools 35.0.0 e Platform Tools. O script espera o SDK em %LOCALAPPDATA%\Android\Sdk e uma debug.keystore em %USERPROFILE%\.android (criada pelo Android Studio em um build debug).

```powershell
powershell -ExecutionPolicy Bypass -File .\build.ps1
```

O APK gerado localmente e OrbTV-1.2.1.apk, assinado com a chave debug. Para gerar um APK alinhado sem assinatura, execute `build-unsigned.ps1`; o arquivo fica em `build/aligned.apk`. A assinatura debug local nao e necessariamente compativel com APKs de outros computadores. Para atualizacoes, mantenha a mesma chave de assinatura. Nunca publique a chave privada.

## Compatibilidade e recuperacao

Versão 1.2.1, versionCode 92, minSdk 21, targetSdk 34. Compatibilidade varia por fabricante. Os scripts CMD auxiliares foram feitos para a TCL de desenvolvimento; ajuste o IP antes de usar. Testar-na-TCL.cmd aceita IP:porta como argumento. Home.cmd e Restaurar-padrao.cmd podem alterar o launcher padrao; revise antes de executar. Para recuperar o launcher Google em aparelhos que o possuem:

```sh
adb shell pm enable --user 0 com.google.android.tvlauncher
```

## Data e hora offline

O OrbTV mantém uma referência local de data e hora e utiliza o contador monotônico do Android para avançar o relógio mesmo sem internet, inclusive em modo de espera e após reiniciar o launcher no mesmo boot da TV. A rede é usada apenas para recalibrar a referência, em segundo plano e após reconectar. O fuso horário vem do Android. Se a TV reiniciar completamente e perder sua referência de data, ajuste o relógio em Perfil > Clima e agenda > Relógio > Ajustar data e hora do OrbTV, ou aguarde a sincronização. A data e a hora do sistema Android não são alteradas pelo OrbTV.

Para executar os testes de lógica do relógio com o JDK:

```powershell
New-Item -ItemType Directory -Force build/clock-tests | Out-Null
javac -encoding UTF-8 -d build/clock-tests OrbClockState.java OrbClockStateTest.java
java -cp build/clock-tests com.vibe.tvlauncher.preview.OrbClockStateTest
```

## Integracoes e atualizacoes

TMDB e YouTube podem exigir configuracao propria; veja YouTube-OAuth-opcional.txt. Nao publique tokens, credenciais ou dados pessoais. O perfil local de desenvolvimento foi excluido. IPTV exige fonte legitima do usuario; o launcher nao fornece assinatura de streaming. Atualizacoes OTA dependem de releases acessiveis e APKs assinados com a mesma chave; Android pode solicitar confirmacao. A verificacao automatica e opcional.

Projeto em desenvolvimento, sem garantia de compatibilidade universal. Reporte problemas em Issues com modelo da TV, versao Android e passos para reproduzir, sem dados pessoais.

## Fire TV Stick (Fire OS)

O OrbTV 1.2.1 inclui suporte aos pacotes específicos do Fire OS para **Prime Video** (`com.amazon.firebat`, `com.amazon.avod`), **YouTube** (`com.amazon.firetv.youtube`) e **Apple TV** (`com.apple.atve.amazon.appletv`).

### Passo a passo rápido (Fire OS)
1. **Ative as Opções de Desenvolvedor:** vá em *Configurações → Meu Fire TV → Sobre*, selecione o nome do Fire TV Stick e pressione **OK 7 vezes**.
2. **Ative a Depuração ADB e Apps Desconhecidos:** em *Meu Fire TV → Opções de desenvolvedor*.
3. **Instale via ADB (PC na mesma rede):** veja o IP em *Meu Fire TV → Sobre → Rede* e execute:

```sh
adb connect IP_DO_FIRE_STICK:5555
adb devices
adb install -r OrbTV-1.2.1.apk
adb shell am start -n com.vibe.tvlauncher.preview/.MainActivity
```

*(Alternativa sem PC: instale o app **Downloader** na Amazon Appstore, libere aplicativos desconhecidos para ele e baixe o APK em `https://github.com/theusalbuquerque/orbtv/releases/latest`.)*

O Fire OS bloqueia substituir o launcher nativo pelas configurações comuns; o OrbTV pode ser aberto normalmente como app (e o widget de RAM aparece automaticamente quando não há agenda Google configurada). Modelos novos com **Vega OS** (não Android) não suportam APKs.

Para instruções completas (incluindo solução de problemas e assinatura do APK), consulte **[docs/MANUAL-INSTALACAO.md](docs/MANUAL-INSTALACAO.md)**.
