#!/bin/bash
# The whole matrix: 3 rounds, two holds a round (5 JVMs each, ~5 min), the
# configurations' order rotated each round; zgc runs in both holds, the
# holds' common reference.
#   scratch/gc/run_all.sh
set -u
cd "$(dirname "$0")"
A=(zgc g1 serial zgc-coh g1-coh)
B=(serial-coh zgc-pretouch g1-nocoops parallel zgc)
rot() { local n=$1; shift; local a=("$@"); local k=$(( n % ${#a[@]} )); echo "${a[@]:k}" "${a[@]:0:k}"; }
for r in 1 2 3; do
  # shellcheck disable=SC2046
  HOLD=a ./run_matrix.sh "$r" $(rot $(( (r - 1) * 2 )) "${A[@]}")
  # shellcheck disable=SC2046
  HOLD=b ./run_matrix.sh "$r" $(rot $(( (r - 1) * 2 )) "${B[@]}")
done
echo "matrix done $(date '+%H:%M:%S')"
