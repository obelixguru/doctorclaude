# Deploys the Dr Claude edge functions to your own Supabase project.
#
# Order matters: run supabase/migrations/20261106_v40.sql, then 20261107_v40_forecast.sql, then
# 20261107_v40_named_doses.sql, in the SQL editor FIRST. The functions read the new columns, and without
# them every analysis would lose its readings and its meals. Without the third one doses are still named
# and remembered, but the dose score stays as it was. 20261107_v40_domino_passes.sql and the secret
# MECHABETICS_DOMINO_DOOR are for optional extra model servers; without them DeepSeek answers alone.
# 20261210_challenge_quiz.sql is for the weekly challenge and its quiz.
#
# Usage, from the repository root:
#   npx -y supabase@latest login       (once: opens the browser, the token stays on this machine)
#   .\scripts\deploy-v4.ps1
#
# The server-side bundler (--use-api) means no Docker and no local Deno are needed.

$ErrorActionPreference = "Stop"
$ref = $env:SUPABASE_PROJECT_REF
if (-not $ref) { throw "Set SUPABASE_PROJECT_REF to your own project first." }
# The new function first: the analysis calls it. Then the ones that decide, then the ones that read.
$functions = @(
  "mechabetics-claim",
  "mechabetics-learn",
  "mechabetics-coach",
  "mechabetics-ask",
  "mechabetics-scan",
  "mechabetics-meals",
  "mechabetics-history",
  "mechabetics-profile",
  "mechabetics-monitor",
  "mechabetics-autotune",
  "mechabetics-diet",
  "mechabetics-quiz"
)
# Deployed without JWT verification: the cron job calls the monitor; diet goes through access.ts like the others.
# The monitor checks its caller itself once the secret MECHABETICS_MONITOR_KEY is set: keep the same value in
# Vault as mechabetics_monitor_key, and add to the cron job's headers
#   'x-monitor-key', (select decrypted_secret from vault.decrypted_secrets where name = 'mechabetics_monitor_key')
# Without the secret it runs for any caller.
$noJwt = @("mechabetics-monitor", "mechabetics-diet")
foreach ($f in $functions) {
  Write-Host "--- $f"
  $extra = if ($noJwt -contains $f) { @("--no-verify-jwt") } else { @() }
  npx -y supabase@latest functions deploy $f --project-ref $ref --use-api @extra
  if ($LASTEXITCODE -ne 0) { throw "Deployment stopped at $f" }
}
Write-Host "Done."
