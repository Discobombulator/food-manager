param(
    [Parameter(Mandatory=$true)][string]$ManifestPath,
    [Parameter(Mandatory=$true)][string]$TargetDatabase,
    [string]$DatabaseHost='localhost',
    [int]$Port=5432,
    [string]$Username='postgres',
    [string]$PostgresBin='C:\Program Files\PostgreSQL\17\bin'
)
$ErrorActionPreference='Stop'
if ($TargetDatabase -notmatch '^[a-zA-Z0-9_]+_restore_test$') { throw 'Имя новой базы должно заканчиваться на _restore_test.' }
$manifestFile=Get-Item -LiteralPath $ManifestPath
$manifest=Get-Content -LiteralPath $manifestFile.FullName -Raw | ConvertFrom-Json
if ($manifest.formatVersion -ne 1 -or $manifest.fileName -notmatch '^[a-zA-Z0-9_-]+\.dump$') { throw 'Некорректный манифест резервной копии.' }
$dumpPath=Join-Path $manifestFile.DirectoryName $manifest.fileName
if ((Get-FileHash -LiteralPath $dumpPath -Algorithm SHA256).Hash.ToLowerInvariant() -ne $manifest.sha256) { throw 'Контрольная сумма копии не совпала. Восстановление отменено.' }
$createCommand=Join-Path $PostgresBin 'createdb.exe'
$restoreCommand=Join-Path $PostgresBin 'pg_restore.exe'
if (-not (Test-Path -LiteralPath $createCommand) -or -not (Test-Path -LiteralPath $restoreCommand)) { throw 'Укажите каталог PostgreSQL 17 через PostgresBin.' }
& $createCommand --host $DatabaseHost --port $Port --username $Username --no-password -- $TargetDatabase
if ($LASTEXITCODE -ne 0) { throw 'Новая база не создана. Существующие базы не очищаются и не перезаписываются.' }
& $restoreCommand --host $DatabaseHost --port $Port --username $Username --dbname $TargetDatabase --no-password --exit-on-error -- $dumpPath
if ($LASTEXITCODE -ne 0) { throw 'Восстановление не завершено. Новая база оставлена для диагностики; автоматического удаления нет.' }
Write-Output ('Копия восстановлена в новую базу: '+$TargetDatabase)
Write-Output 'Проверьте запуск совместимой версии приложения, вход, историческое меню и покупки.'
