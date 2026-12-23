#!/system/bin/sh
run_vibe() {
g=com.google.android.tvlauncher
old=com.vibe.tvlauncher
v=com.vibe.tvlauncher.preview
entry="$v/.HomeEntry"
state=/data/local/tmp/vibe-home21-u0
user=$(am get-current-user)
[ "$user" = 0 ] || { echo "Perfil diferente de 0. Nada alterado."; exit 1; }
home() { cmd package resolve-activity --brief --user 0 -a android.intent.action.MAIN -c android.intent.category.HOME | tail -n 1; }
sethome() { cmd package set-home-activity --user 0 "$1"; }
active() { dumpsys activity activities | grep mResumedActivity | grep -Fq "$v/"; }
enabled() { pm list packages -e --user 0 "$1" | grep -Fxq "package:$1"; }
restore() {
  trap - EXIT HUP INT TERM
  echo "Restaurando Android TV..."
  pm enable --user 0 "$g"
  if [ -f "$state/old" ]; then
    pm enable --user 0 "$old"
    enabled "$old" && rm -f "$state/old"
  fi
  sethome "$g/.MainActivity"
  am start --user 0 -a android.intent.action.MAIN -c android.intent.category.HOME -n "$g/.MainActivity"
  dest=$(home)
  echo "HOME apos restauracao: $dest"
  case "$dest" in "$g/"*) rm -f "$state/google"; return 0;; *) echo "Restauracao nao confirmada."; return 1;; esac
}
if [ "$VIBE_ACTION" = restore ]; then restore; exit $?; fi
[ "$VIBE_ACTION" = apply ] || exit 1
pm path "$g" | grep -q '^package:' || exit 1
enabled "$v" || exit 1
cmd package query-activities --brief --user 0 -a android.intent.action.MAIN -c android.intent.category.HOME | grep -Fq "$entry" || exit 1
before=$(home)
echo "HOME anterior: $before"
case "$before" in "$g/"*|"$v/"*) ;; *) echo "Destino inesperado. Nada alterado."; exit 1;; esac
am start -W --user 0 -a android.intent.action.MAIN -c android.intent.category.HOME -n "$entry" || exit 1
sleep 3
active || { echo "O OrbTV nao abriu. Nada desativado."; exit 1; }
case "$before" in "$v/"*) echo "OrbTV ja e o padrao."; exit 0;; esac
mkdir -p "$state" || exit 1
[ ! -L "$state" ] || exit 1
trap 'restore' EXIT
trap 'exit 1' HUP INT TERM
sethome "$entry"
sleep 2
case "$(home)" in
  "$v/"*) ;;
  "$g/"*)
    touch "$state/google" || exit 1
    pm disable-user --user 0 "$g" || exit 1
    sleep 2
    enabled "$g" && exit 1
    sethome "$entry"
    sleep 2
    case "$(home)" in
      "$v/"*) ;;
      "$old/"*|android/*)
        enabled "$old" || exit 1
        touch "$state/old" || exit 1
        pm disable-user --user 0 "$old" || exit 1
        sleep 2
        sethome "$entry"
        sleep 2;;
      *) exit 1;;
    esac;;
  *) exit 1;;
esac
dest=$(home)
echo "HOME escolhido: $dest"
case "$dest" in "$v/"*) ;; *) exit 1;; esac
am start -W --user 0 -a android.settings.SETTINGS || exit 1
sleep 2
if active; then echo "Nao foi possivel testar de fora do OrbTV."; exit 1; fi
input keyevent 3 || exit 1
sleep 4
active || { echo "HOME nao abriu o OrbTV."; exit 1; }
case "$(home)" in "$v/"*) ;; *) exit 1;; esac
trap - EXIT HUP INT TERM
echo "SUCESSO: OrbTV definido como HOME e aberto pelo Android."
exit 0

}
run_vibe
