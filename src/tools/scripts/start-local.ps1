param([switch]$Build,[ValidateRange(1024,65535)][int]$Port=8080)
$ErrorActionPreference='Stop'
$projectRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
$configuration=Join-Path $projectRoot 'src/main/resources/application.yml'
if (-not (Test-Path -LiteralPath $configuration)) {
    Copy-Item -LiteralPath (Join-Path $projectRoot 'src/main/resources/application.example.yml') -Destination $configuration
    throw 'Создан application.yml из примера. Укажите в нём локальный пароль PostgreSQL, затем повторите запуск.'
}
. (Join-Path $PSScriptRoot 'use-java21.ps1')
$javaCommand=Initialize-FoodManagerJava
Push-Location $projectRoot
try {
    $jar=Join-Path $projectRoot 'target/food-manager-1.0-SNAPSHOT.jar'
    if ($Build -or -not (Test-Path -LiteralPath $jar)) {
        Push-Location (Join-Path $projectRoot 'src/main/resources/frontend')
        try {
            & npm ci --no-audit --no-fund
            if ($LASTEXITCODE -ne 0) { throw 'Не удалось установить зависимости интерфейса.' }
            & npm run build
            if ($LASTEXITCODE -ne 0) { throw 'Не прошла сборка интерфейса.' }
        } finally { Pop-Location }
        & (Join-Path $projectRoot 'mvnw.cmd') package -DskipTests
        if ($LASTEXITCODE -ne 0) { throw 'Не прошла сборка приложения.' }
    }
    Write-Host ('Приложение: http://localhost:'+$Port+'/; остановка — Ctrl+C.')
    Write-Host 'Подключение читается из src/main/resources/application.yml. После изменения кода запускайте с -Build.'
    & $javaCommand -jar $jar "--server.port=$Port" '--spring.config.additional-location=optional:file:./src/main/resources/'
    if ($LASTEXITCODE -ne 0) { throw 'Приложение остановилось с ошибкой; причина указана выше.' }
} finally { Pop-Location }
