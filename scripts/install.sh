#!/bin/sh
set -eu
bin=$HOME/.local/bin
target=$bin/driftingpulsar
source=$1/driftingpulsar
mkdir -p "$bin"
confirm() {
  printf '%s [y/N] ' "$1"
  read -r answer && case "$answer" in y|Y|[Yy][Ee][Ss]) return 0 ;; esac
  return 1
}
if [ "$(readlink "$target" || :)" != "$source" ]; then
  if [ -e "$target" ] || [ -L "$target" ]; then
    if [ ! -t 0 ] || [ -d "$target" ]; then
      echo "$target already exists. No file was replaced." >&2
      exit 1
    fi
    confirm "Replace $target with Drifting Pulsar?" || { echo 'Kept your existing file.'; exit 0; }
  fi
  ln -sf "$source" "$target"
fi
echo "Installed $target"
case ":$PATH:" in
  *":$bin:"*) echo 'Run driftingpulsar connect to start.'; exit 0 ;;
esac
line='export PATH="$HOME/.local/bin:$PATH"'
case "${SHELL:-}" in
  */zsh) profile=$HOME/.zshrc ;;
  */bash) profile=$HOME/.bashrc ;;
  *) profile= ;;
esac
if [ -n "$profile" ] && [ -t 0 ] && confirm "Add ~/.local/bin to your PATH in $profile?"; then
  grep -Fqx "$line" "$profile" 2>/dev/null || printf '\n%s\n' "$line" >> "$profile"
  echo 'Open a new terminal, then run driftingpulsar connect.'
else
  printf 'Run in your terminal to put the command on PATH:\n%s\n' "$line"
fi
