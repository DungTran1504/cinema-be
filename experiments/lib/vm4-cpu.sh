#!/usr/bin/env bash
# vm4-cpu.sh <giây> — ghi "epoch cpu%" của VM4 mỗi 5 giây (máy tạo tải có thể là nút cổ chai, spec §16).
set -euo pipefail
source "$(dirname "$0")/env.sh"
n=$(( ${1:?giây} / 5 ))
"$INFRA/gcp/ssh.sh" cinema-ops "prev=\$(head -1 /proc/stat)
for i in \$(seq 1 $n); do sleep 5; cur=\$(head -1 /proc/stat)
  printf '%s\n%s\n' \"\$prev\" \"\$cur\" | awk -v t=\$(date +%s) '{idle[NR]=\$5+\$6; tot[NR]=0; for(i=2;i<=NF;i++) tot[NR]+=\$i}
    END {d=tot[2]-tot[1]; printf \"%s %.1f\\n\", t, (d>0 ? 100*(1-(idle[2]-idle[1])/d) : 0)}'
  prev=\$cur; done"
