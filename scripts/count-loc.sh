#!/usr/bin/env bash
# Counts lines of code per file type for the git-tracked files in this repo.
# Reports total, blank, and comment-only lines. Comment detection is a rough
# prefix match (;; for Clojure, // for Java/JS, # for shell/python/yaml, etc.).
set -euo pipefail

cd "$(git rev-parse --show-toplevel)"

git ls-files -z | while IFS= read -r -d '' f; do
  [ -f "$f" ] || continue
  case "$f" in
    *.clj|*.cljs|*.cljc|*.edn)  lang=Clojure;  prefix=';' ;;
    *.java)                     lang=Java;     prefix='//' ;;
    *.js)                       lang=JavaScript; prefix='//' ;;
    *.py)                       lang=Python;   prefix='#' ;;
    *.sh|*.bin)                 lang=Shell;    prefix='#' ;;
    *.yml|*.yaml)               lang=YAML;     prefix='#' ;;
    *.css)                      lang=CSS;      prefix='/*' ;;
    *.html|*.xml|*.svg)         lang=Markup;   prefix='<!--' ;;
    *.md)                       lang=Markdown; prefix='' ;;
    *.json)                     lang=JSON;     prefix='' ;;
    *)                          continue ;;
  esac
  # Skip binary files.
  if ! grep -Iq . "$f" 2>/dev/null; then continue; fi
  awk -v lang="$lang" -v prefix="$prefix" '
    BEGIN { total = 0; blank = 0; comment = 0 }
    {
      total++
      line = $0
      gsub(/^[ \t]+|[ \t]+$/, "", line)
      if (line == "") { blank++ }
      else if (prefix != "" && index(line, prefix) == 1) { comment++ }
    }
    END { printf "%s\t%d\t%d\t%d\n", lang, total, blank, comment }
  ' "$f"
done | awk -F'\t' '
  {
    files[$1]++
    total[$1] += $2
    blank[$1] += $3
    comment[$1] += $4
  }
  END {
    printf "%-12s %6s %8s %8s %8s %8s\n", "Language", "Files", "Total", "Blank", "Comment", "Code"
    printf "%-12s %6s %8s %8s %8s %8s\n", "--------", "-----", "-----", "-----", "-------", "----"
    for (l in total) {
      order[++n] = l
    }
    # Sort by code lines descending.
    for (i = 1; i <= n; i++) for (j = i + 1; j <= n; j++) {
      ci = total[order[i]] - blank[order[i]] - comment[order[i]]
      cj = total[order[j]] - blank[order[j]] - comment[order[j]]
      if (cj > ci) { t = order[i]; order[i] = order[j]; order[j] = t }
    }
    gt = gb = gc = gf = 0
    for (i = 1; i <= n; i++) {
      l = order[i]
      code = total[l] - blank[l] - comment[l]
      printf "%-12s %6d %8d %8d %8d %8d\n", l, files[l], total[l], blank[l], comment[l], code
      gf += files[l]; gt += total[l]; gb += blank[l]; gc += comment[l]
    }
    printf "%-12s %6s %8s %8s %8s %8s\n", "--------", "-----", "-----", "-----", "-------", "----"
    printf "%-12s %6d %8d %8d %8d %8d\n", "Total", gf, gt, gb, gc, gt - gb - gc
  }
'
