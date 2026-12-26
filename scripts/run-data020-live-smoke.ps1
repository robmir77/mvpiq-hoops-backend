$ErrorActionPreference = "Stop"

$branch = (git branch --show-current).Trim()
if ($branch -ne "Validation-1.0") {
    throw "DATA-020 live smoke can run only from Validation-1.0. Current branch: $branch"
}

if ([string]::IsNullOrWhiteSpace($env:SUPABASE_SECRET_KEY)) {
    throw "Set SUPABASE_SECRET_KEY to the Supabase Validation secret key in this PowerShell session before running."
}

$previousUrl = $env:SUPABASE_URL
$env:SUPABASE_URL = "https://gnjwgcronnnzxokmuqlw.supabase.co"

try {
    mvn -B -Ddata020.live=true -Dtest=SupabaseStorageLiveSmokeTest test
    if ($LASTEXITCODE -ne 0) {
        throw "DATA-020 live smoke failed with Maven exit code $LASTEXITCODE."
    }
    Write-Host "DATA-020 live smoke completed successfully against Supabase Validation."
}
finally {
    if ($null -eq $previousUrl) {
        Remove-Item Env:SUPABASE_URL -ErrorAction SilentlyContinue
    } else {
        $env:SUPABASE_URL = $previousUrl
    }
}
