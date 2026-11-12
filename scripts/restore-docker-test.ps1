param(
    [Parameter(Mandatory=$true)][string]$DumpPath,
    [ValidatePattern('^[a-z0-9][a-z0-9_-]+$')][string]$Project='food-manager-local',
    [ValidatePattern('^[a-zA-Z0-9_]+_restore_test$')][string]$TargetDatabase='food_manager_restore_test'
)
$ErrorActionPreference='Stop'
$projectRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$archive=Get-Item -LiteralPath $DumpPath
$checksum=Get-Content -LiteralPath ($archive.FullName+'.sha256') -Raw
$expected=($checksum.Trim() -split '\s+')[0]
if ($expected -notmatch '^[a-fA-F0-9]{64}$' -or (Get-FileHash -LiteralPath $archive.FullName -Algorithm SHA256).Hash -ine $expected) {
    throw 'Контрольная сумма копии не совпала. База не создавалась.'
}
Push-Location $projectRoot
try {
    $container=(& docker compose -p $Project ps -q db).Trim()
    if ($LASTEXITCODE -ne 0 -or [string]::IsNullOrWhiteSpace($container)) { throw 'База выбранного Docker-проекта не запущена.' }
    & docker compose -p $Project exec -T db createdb -U postgres -O food_manager -- $TargetDatabase
    if ($LASTEXITCODE -ne 0) { throw 'Новая база не создана. Существующая база не очищается.' }
    $temporary='/tmp/food-manager-restore-'+[Guid]::NewGuid().ToString('N')+'.dump'
    try {
        & docker cp $archive.FullName "${container}:$temporary"
        if ($LASTEXITCODE -ne 0) { throw 'Не удалось передать копию в контейнер.' }
        & docker compose -p $Project exec -T db pg_restore -U food_manager -d $TargetDatabase --no-owner --no-privileges --exit-on-error -- $temporary
        if ($LASTEXITCODE -ne 0) { throw 'Восстановление не завершено; новая база оставлена для проверки.' }
    } finally { & docker compose -p $Project exec -T db rm -f -- $temporary }
    Write-Output ('Копия восстановлена в отдельную базу: '+$TargetDatabase)
    Write-Output 'Проверьте совместимое приложение на этой базе; основная Docker-база не заменялась.'
} finally { Pop-Location }
