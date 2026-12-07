# Runs SafeNest's daily hunt on this Windows PC, using a local text model (Qwen in LM Studio or Ollama)
# as a free second opinion on borderline pages. Publishing the signed catalogue stays on the server.
#
# One-time setup (see README.md next to this file):
#   1. Copy hunt.env.example to hunt.env in this folder and fill it in.
#   2. Start your local model server (LM Studio: Developer tab -> Start Server; Ollama runs by itself).
#   3. Test:   powershell -ExecutionPolicy Bypass -File run-hunt.ps1
#   4. Daily:  schtasks /Create /SC DAILY /ST 02:30 /TN "SafeNest hunt" /TR "powershell -ExecutionPolicy Bypass -File `"$PSCommandPath`""
$ErrorActionPreference = 'Stop'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$envFile = Join-Path $here 'hunt.env'
if (-not (Test-Path $envFile)) { throw "Missing $envFile - copy hunt.env.example to hunt.env and fill it in." }
Get-Content $envFile | Where-Object { $_ -match '^\s*[A-Z_]+=' } | ForEach-Object {
  $name, $value = $_ -split '=', 2
  [Environment]::SetEnvironmentVariable($name.Trim(), $value.Trim(), 'Process')
}
if ($env:LOCAL_LLM_URL) {
  try { Invoke-RestMethod -Uri ($env:LOCAL_LLM_URL.TrimEnd('/') + '/models') -TimeoutSec 5 | Out-Null }
  catch { Write-Warning "Local model server not reachable at $($env:LOCAL_LLM_URL); the hunt runs without it." }
}
$intelligence = Resolve-Path (Join-Path $here '..\..')
Push-Location $intelligence
try {
  if (-not (Test-Path 'node_modules')) { npm ci --no-audit --no-fund }
  $log = Join-Path $here ("hunt-" + (Get-Date -Format 'yyyy-MM-dd') + ".log")
  node src/cli.mjs hunt 2>&1 | Tee-Object -FilePath $log
} finally { Pop-Location }
