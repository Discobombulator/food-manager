param([ValidateRange(0,65535)][int]$Port=0)
$ErrorActionPreference='Stop'
$projectRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
function New-LocalDockerSecret {
    $bytes=New-Object byte[] 32
    $generator=[Security.Cryptography.RandomNumberGenerator]::Create()
    try { $generator.GetBytes($bytes) } finally { $generator.Dispose() }
    return ([BitConverter]::ToString($bytes)).Replace('-','').ToLowerInvariant()
}
Push-Location $projectRoot
try {
    if (-not (Get-Command docker -ErrorAction SilentlyContinue)) { throw 'Установите и запустите Docker Desktop.' }
    & docker info --format '{{.ServerVersion}}'
    if ($LASTEXITCODE -ne 0) { throw 'Docker Desktop недоступен.' }
    if (-not (Test-Path -LiteralPath .env)) {
        $secret=New-LocalDockerSecret
        $adminSecret=New-LocalDockerSecret
        @("DB_PASSWORD=$secret","DB_ADMIN_PASSWORD=$adminSecret",'APP_PORT=8081','CATALOG_DEMO_ENABLED=true','BACKUP_PATH=./.cache/docker-backups','BACKUP_INTERVAL_SECONDS=86400','BACKUP_RETENTION_DAYS=7') | Set-Content -LiteralPath .env -Encoding utf8
        Write-Host 'Создан локальный .env с отдельным паролем Docker. Ручные настройки PostgreSQL не изменены.'
    }
    if ((Get-Content -LiteralPath .env -Raw) -notmatch '(?m)^DB_ADMIN_PASSWORD=') {
        $adminSecret=New-LocalDockerSecret
        Add-Content -LiteralPath .env -Value "DB_ADMIN_PASSWORD=$adminSecret" -Encoding utf8
        Write-Host 'Добавлен отдельный пароль администратора новой Docker-базы.'
    }
    if ($Port -gt 0) { $env:APP_PORT=$Port }
    & docker compose config --quiet
    if ($LASTEXITCODE -ne 0) { throw 'Проверьте локальный .env и конфигурацию Docker.' }
    & docker compose up --build -d --wait --wait-timeout 180
    if ($LASTEXITCODE -ne 0) { throw 'Контейнеры не готовы. Проверьте docker compose logs; данные тома не удалены.' }
    $address=(& docker compose port proxy 8080).Trim()
    Write-Host ('Приложение: http://'+$address+'/')
    Write-Host 'Docker использует отдельную базу. Ваша Windows foodManagerDB и запуск на 8080 не изменены.'
} finally { Pop-Location }
