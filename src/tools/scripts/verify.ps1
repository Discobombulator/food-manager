param([switch]$RequireIntegration)
$ErrorActionPreference = 'Stop'
$projectRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
if ($env:OS -eq 'Windows_NT') {
    . (Join-Path $PSScriptRoot 'use-java21.ps1')
    $null=Initialize-FoodManagerJava
}
if ($RequireIntegration -and [string]::IsNullOrWhiteSpace($env:TEST_DB_URL)) {
    throw 'Задайте TEST_DB_URL для отдельной тестовой базы.'
}
if ([string]::IsNullOrWhiteSpace($env:TEST_DB_URL)) {
    Write-Host 'TEST_DB_URL не задан: HTTP-проверки будут пропущены, выполнятся модульные проверки.'
}
Push-Location $projectRoot
try {
    if (-not (Test-Path -LiteralPath 'src/main/resources/application.yml')) {
        Copy-Item -LiteralPath 'src/main/resources/application.example.yml' -Destination 'src/main/resources/application.yml'
        Write-Host 'Создан application.yml из примера. Перед обычным запуском укажите в нём локальный пароль.'
    }
    Push-Location (Join-Path $projectRoot 'src/main/resources/frontend')
    try {
        & npm ci --no-audit --no-fund
        if ($LASTEXITCODE -ne 0) { throw 'Не удалось установить зависимости интерфейса.' }
        & npm run build
        if ($LASTEXITCODE -ne 0) { throw 'Не прошла сборка интерфейса.' }
    } finally { Pop-Location }
    if ($env:OS -eq 'Windows_NT') { & (Join-Path $projectRoot 'mvnw.cmd') verify }
    else { & sh (Join-Path $projectRoot 'mvnw') verify }
    if ($LASTEXITCODE -ne 0) { throw 'Не прошла сборка или проверка сервера.' }
    Write-Host 'Сборка готова: target/food-manager-1.0-SNAPSHOT.jar'
} finally { Pop-Location }
