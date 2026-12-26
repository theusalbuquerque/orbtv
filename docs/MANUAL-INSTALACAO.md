# Manual Completo de Instalação do OrbTV

Guia completo para instalar, compilar, assinar e recuperar o **OrbTV** em **Android TV**, **Google TV** e **Amazon Fire TV Stick (Fire OS)**.

---

## 1. Visão geral e compatibilidade

- **Versão atual:** `1.2.1` (`versionCode 92`)
- **Pacote Android:** `com.vibe.tvlauncher.preview`
- **Requisitos:** `minSdk 21` (Android 5.0 / Fire OS 5) até `targetSdk 34`
- **Sistemas compatíveis:**
  - **Android TV / Google TV** (TCL, Philips, Sony, Xiaomi Mi Box/Stick, Chromecast com Google TV etc.)
  - **Amazon Fire TV Stick com Fire OS** (Fire OS 5, 6, 7 e 8 — baseados em Android)
- **Não compatível:** modelos mais novos de Fire TV Stick com **Vega OS** (sistema não Android que não executa APKs).

---

## 2. Instalação em Android TV e Google TV

1. Baixe o APK em [Releases](https://github.com/theusalbuquerque/orbtv/releases), quando disponível.
2. Na TV, habilite a **instalação de apps desconhecidos** para o instalador utilizado, ou habilite as **Opções de desenvolvedor** e a **Depuração ADB**.
3. No computador, instale o [Android Platform Tools](https://developer.android.com/tools/releases/platform-tools).
4. Conecte o PC e a TV na **mesma rede Wi-Fi/cabo**.
5. Use o IP e a porta exibidos pela TV (em dispositivos com **depuração sem fio**, faça o pareamento antes).
6. Execute no terminal (CMD ou PowerShell):

```sh
adb connect IP_DA_TV:5555
adb devices
adb install -r OrbTV-1.2.1.apk
adb shell am start -n com.vibe.tvlauncher.preview/.MainActivity
```

7. **Autorize a depuração na TV** quando o aviso aparecer na tela. A porta `5555` é apenas um exemplo.
8. **Teste o launcher antes de defini-lo como tela inicial.** Use as configurações nativas da TV quando houver escolha de app Home. Não desative o launcher original sem um plano de restauração.

> **Dica:** se houver mais de um dispositivo conectado no ADB, passe o endereço explicitamente:
> ```sh
> adb -s IP_DA_TV:5555 install -r OrbTV-1.2.1.apk
> ```

---

## 3. Manual de Instalação no Amazon Fire TV Stick (Fire OS)

### 3.1. Confirmar que o dispositivo usa Fire OS
1. Na tela inicial do Fire Stick, vá em **Configurações** (ícone de engrenagem).
2. Abra **Meu Fire TV** (ou **Dispositivo e Software**) → **Sobre**.
3. Verifique a linha **Versão do software**: precisa indicar **Fire OS** (5, 6, 7 ou 8).

### 3.2. Ativar as Opções de Desenvolvedor
*(Se o menu **Opções de desenvolvedor** já aparecer dentro de **Meu Fire TV**, pule esta etapa.)*
1. Vá em **Configurações → Meu Fire TV → Sobre**.
2. Selecione o **nome do seu Fire TV Stick** (primeiro item da lista).
3. Pressione o botão central (**OK**) **7 vezes seguidas** até aparecer a mensagem *"Não é necessário, você já é um desenvolvedor"*.

### 3.3. Ativar Depuração ADB e Apps Desconhecidos
1. Volte uma tela para **Meu Fire TV → Opções de desenvolvedor**.
2. Ative **Depuração ADB**.
3. Abra **Instalar aplicativos desconhecidos** e ative para o app instalador que você for usar (por exemplo, **Downloader**).

### 3.4. Descobrir o IP do Fire Stick
1. Vá em **Configurações → Meu Fire TV → Sobre → Rede**.
2. Anote o **Endereço IP** exibido (exemplo: `192.168.1.25`).

### 3.5. Método A — Instalar pelo computador via ADB (recomendado)
1. Certifique-se de que o computador e o Fire Stick estão na **mesma rede**.
2. Baixe o **`OrbTV-1.2.1.apk`** em [Releases](https://github.com/theusalbuquerque/orbtv/releases) (ou compile conforme a [seção 4](#4-compilar-e-assinar-no-windows)).
3. No terminal (com o [Android Platform Tools](https://developer.android.com/tools/releases/platform-tools) instalado), execute:

```sh
adb connect IP_DO_FIRE_STICK:5555
adb devices
adb install -r OrbTV-1.2.1.apk
adb shell am start -n com.vibe.tvlauncher.preview/.MainActivity
```

4. Quando aparecer a mensagem **"Permitir depuração USB?"** na TV, marque **"Sempre permitir deste computador"** e clique em **OK**.
5. Se o comando `adb devices` mostrar `unauthorized` na primeira tentativa, aceite o aviso na TV e rode `adb install -r OrbTV-1.2.1.apk` novamente.

### 3.6. Método B — Instalar direto pelo Fire Stick (app Downloader)
1. Na tela inicial do Fire Stick, procure e instale o app **Downloader** (by AFTVnews) pela **Amazon Appstore**.
2. Em **Configurações → Meu Fire TV → Opções de desenvolvedor → Instalar aplicativos desconhecidos**, ative a permissão para o **Downloader**.
3. Abra o **Downloader**.
4. No campo de endereço (URL), acesse:
   ```
   https://github.com/theusalbuquerque/orbtv/releases/latest
   ```
5. Baixe o arquivo **`OrbTV-1.2.1.apk`** quando disponível na Release.
6. Confirme a instalação quando o Android solicitar.
7. Após concluir, abra o **OrbTV** (você também pode apagar o arquivo `.apk` baixado dentro do Downloader para liberar espaço).

### 3.7. O que esperar no Fire OS
- **Pacotes Amazon suportados na versão 1.2.1:**
  - **Prime Video:** `com.amazon.firebat`, `com.amazon.avod` (além dos pacotes Android TV)
  - **YouTube:** `com.amazon.firetv.youtube` (`YT_FIRE`)
  - **Apple TV:** `com.apple.atve.amazon.appletv`
- **Botão Home / Launcher padrão:** o Fire OS bloqueia substituir o launcher nativo da Amazon pelas configurações comuns. No Fire Stick, o OrbTV abre normalmente pela grade de aplicativos (e pode ser fixado no topo da lista de apps).
- **Agenda Google e widget de RAM:** como o Fire OS não traz Google Play Services / Agenda Google nativos, o widget de agenda fica oculto e o **widget de RAM** aparece automaticamente ao lado do clima (10 segundos após o clima retornar ao formato normal).

### 3.8. Solução de problemas no Fire Stick
| Mensagem / Problema | Como resolver |
|---|---|
| `failed to authenticate` ou `unauthorized` | Aceite o aviso de depuração na TV; se não aparecer, desative e reative a **Depuração ADB** e reconecte. |
| `more than one device/emulator` | Use `adb -s IP_DO_FIRE_STICK:5555 ...` em todos os comandos. |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | A versão instalada foi assinada com uma chave diferente. Desinstale a versão anterior (`adb uninstall com.vibe.tvlauncher.preview`) e instale novamente — *isso apaga os dados locais do app*. |
| `INSTALL_FAILED_VERSION_DOWNGRADE` | Já existe uma versão com `versionCode` maior instalada. Use um APK mais recente ou desinstale a antiga antes. |
| O OrbTV não aparece na tela inicial | Segure o botão **Home** → **Apps** (ou abra pela lista completa de aplicativos) e mova o OrbTV para os favoritos. |

---

## 4. Compilar e assinar no Windows

### Pré-requisitos
- JDK com `javac`, `jar` e `keytool` no `PATH`
- Android SDK Platform 35, Build Tools 35.0.0 e Platform Tools (esperado em `%LOCALAPPDATA%\Android\Sdk`)
- Uma chave `debug.keystore` em `%USERPROFILE%\.android` (criada pelo Android Studio em um build debug) **ou** a sua própria chave de lançamento (`.keystore` / `.jks`)

### Compilar e assinar com a chave debug local
Abra o **PowerShell** dentro da pasta do projeto (barra de endereço do Explorador de Arquivos → digite `powershell` → Enter) e execute:

```powershell
powershell -ExecutionPolicy Bypass -File .\build.ps1
```

O APK gerado localmente é **`OrbTV-1.2.1.apk`**, assinado com a chave debug.

### Gerar APK alinhado sem assinatura
```powershell
powershell -ExecutionPolicy Bypass -File .\build-unsigned.ps1
```
O arquivo fica em `build/aligned.apk`.

### Assinar um APK manualmente (`.keystore` / `.jks` ou `debug.keystore`)
- **Com a sua chave de lançamento:**
  ```powershell
  $bt = (Get-ChildItem "$env:LOCALAPPDATA\Android\Sdk\build-tools" | Sort-Object Name | Select-Object -Last 1).FullName
  & "$bt\apksigner.bat" sign --ks "CAMINHO_DA_SUA_CHAVE.keystore" --ks-key-alias "SEU_ALIAS" --out OrbTV-1.2.1.apk build\aligned.apk
  & "$bt\apksigner.bat" verify --verbose OrbTV-1.2.1.apk
  ```
- **Com a chave debug local:**
  ```powershell
  $bt = (Get-ChildItem "$env:LOCALAPPDATA\Android\Sdk\build-tools" | Sort-Object Name | Select-Object -Last 1).FullName
  & "$bt\apksigner.bat" sign --ks "$HOME\.android\debug.keystore" --ks-pass pass:android --ks-key-alias androiddebugkey --out OrbTV-1.2.1.apk build\aligned.apk
  & "$bt\apksigner.bat" verify --verbose OrbTV-1.2.1.apk
  ```

> **Importante:** a assinatura debug local não é necessariamente compatível com APKs gerados em outros computadores. Para atualizações sem desinstalar o app, mantenha sempre a mesma chave de assinatura. **Nunca publique a sua chave privada ou senhas.**

---

## 5. Scripts auxiliares e recuperação (Android TV / Google TV)

- Os scripts `.cmd` auxiliares no repositório foram feitos para a TCL de desenvolvimento; ajuste o IP antes de usar.
- `Testar-na-TCL.cmd` aceita `IP:porta` como argumento.
- `Home.cmd` e `Restaurar-padrao.cmd` podem alterar o launcher padrão; revise antes de executar.
- Para recuperar o launcher Google em aparelhos que o possuem:

```sh
adb shell pm enable --user 0 com.google.android.tvlauncher
```

---

## 6. Data e hora offline

O OrbTV mantém uma referência local de data e hora e utiliza o contador monotônico do Android para avançar o relógio mesmo sem internet, inclusive em modo de espera e após reiniciar o launcher no mesmo boot da TV. A rede é usada apenas para recalibrar a referência, em segundo plano e após reconectar. O fuso horário vem do Android.

Se a TV reiniciar completamente e perder sua referência de data, ajuste o relógio em:
**Perfil → Clima e agenda → Relógio → Ajustar data e hora do OrbTV**
(ou aguarde a sincronização). A data e a hora do sistema Android não são alteradas pelo OrbTV.

Para executar os testes de lógica do relógio com o JDK:

```powershell
New-Item -ItemType Directory -Force build/clock-tests | Out-Null
javac -encoding UTF-8 -d build/clock-tests OrbClockState.java OrbClockStateTest.java
java -cp build/clock-tests com.vibe.tvlauncher.preview.OrbClockStateTest
```

---

## 7. Integrações e atualizações

- **TMDB e YouTube:** podem exigir configuração própria (veja `YouTube-OAuth-opcional.txt`). O token do TMDB pode ser configurado diretamente em **Configurações → Token do TMDB**. Não publique tokens, credenciais ou dados pessoais.
- **Perfil local:** o arquivo `assets/profile.bin` de desenvolvimento é excluído do repositório.
- **IPTV:** suporta servidores **Xtream Codes** e listas **M3U/M3U8**, além da escolha do player de IPTV padrão nas Configurações. Exige fonte legítima do usuário; o launcher não fornece assinatura de streaming.
- **Atualizações OTA:** dependem de releases acessíveis e APKs assinados com a mesma chave; o Android pode solicitar confirmação. A verificação automática é opcional.

Projeto em desenvolvimento, sem garantia de compatibilidade universal. Reporte problemas em **Issues** com modelo da TV/Fire Stick, versão do Android/Fire OS e passos para reproduzir, sem dados pessoais.
