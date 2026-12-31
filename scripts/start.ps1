$ErrorActionPreference = 'Stop'
Push-Location (Join-Path $PSScriptRoot '..')
try {
    if (-not (Test-Path -LiteralPath '.env')) {
        $values = Get-Content -Raw -LiteralPath '.env.example'
        foreach ($key in 'MYSQL_ROOT_PASSWORD', 'MYSQL_PASSWORD', 'JWT_SECRET', 'DEMO_PASSWORD') {
            $bytes = [byte[]]::new(32)
            [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
            $secret = [System.BitConverter]::ToString($bytes).Replace('-', '').ToLowerInvariant()
            $values = $values -replace "(?m)^${key}=\r?$", "$key=$secret"
        }
        Set-Content -LiteralPath '.env' -Value $values -Encoding ascii
    }
    docker compose up --build --wait
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
} finally {
    Pop-Location
}
