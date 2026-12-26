#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
tool=cli/build/install/foldcheck-app/bin/foldcheck-app
[ -x "$tool" ] || { echo "Run gradle :cli:installDist first" >&2; exit 2; }
check_example() {
  code=0
  output=$("$tool" --package com.example.store --xml "$1" --density 2 --fold v:320:320) || code=$?
  if [ "$code" != "$2" ] || ! printf '%s\n' "$output" | grep -Fq "$3"; then
    printf 'Unexpected result for %s (exit %s)\n%s\n' "$1" "$code" "$output" >&2
    exit 1
  fi
  printf '%s  %s  exit %s\n' "$1" "$3" "$code"
}
check_example examples/checkout.xml 1 '"code": "SEAM"'
check_example examples/checkout-fixed.xml 0 '"status": "clear"'
