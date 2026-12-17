#!/usr/bin/env bash
# Wait until no Minecraft other than the benchmark runner's is running and (optionally) QUIET_IDLE seconds without input (default 0: the per-run disturbance check guards results).
while true; do
  out=$(powershell -NoProfile -Command "\$n=@(Get-CimInstance Win32_Process -Filter \"Name like 'java%'\" | Where-Object { \$_.CommandLine -match '--version 1\.21' -and \$_.CommandLine -notmatch 'vesper-dev' -and (Get-Process -Id \$_.ProcessId).WorkingSet64 -gt 100MB }).Count; Add-Type -Namespace W -Name U -MemberDefinition '[StructLayout(LayoutKind.Sequential)] public struct L{public uint s;public uint t;} [DllImport(\"user32.dll\")] public static extern bool GetLastInputInfo(ref L l);'; \$l=New-Object W.U+L; \$l.s=8; [void][W.U]::GetLastInputInfo([ref]\$l); \$idle=([Environment]::TickCount - \$l.t)/1000; \"\$n \$([int]\$idle)\"")
  set -- $out
  [ "${1:-1}" = "0" ] && [ "${2:-0}" -ge "${QUIET_IDLE:-0}" ] && { echo "quiet at $(date +%H:%M) (other games $1, idle ${2}s)"; exit 0; }
  sleep 60
done
