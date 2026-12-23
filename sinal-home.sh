check_home() {
echo 'Sinal de navegacao - janela de 15 segundos'
if ! command -v timeout >/dev/null; then echo 'timeout indisponivel'; return; fi
timeout 15 getevent -lt 2>&1 | grep -E 'KEY_(HOME|HOMEPAGE|MENU|BACK|EXIT|GUIDE|TV|APPSELECT|F[0-9]+) +DOWN|Permission denied|not found' || echo 'Sem sinal reconhecido ou leitura indisponivel'
echo 'Fim da janela'
}
check_home
