param(
    [Parameter(Mandatory=$true)][string]$Database,
    [string]$DatabaseHost='localhost',
    [int]$Port=5432,
    [string]$Username='postgres',
    [string]$OutputDirectory='.cache/backups',
    [string]$PostgresBin='C:\Program Files\PostgreSQL\17\bin'
)
$ErrorActionPreference='Stop'
if ($Database -notmatch '^[a-zA-Z0-9_]+$') { throw 'Недопустимое имя базы.' }
$dumpCommand=Join-Path $PostgresBin 'pg_dump.exe'
if (-not (Test-Path -LiteralPath $dumpCommand)) { throw 'Укажите каталог PostgreSQL 17 через PostgresBin.' }
$outputPath=[IO.Path]::GetFullPath($OutputDirectory)
New-Item -ItemType Directory -Path $outputPath -Force | Out-Null
$stamp=[DateTime]::UtcNow.ToString('yyyyMMddTHHmmssfffZ')
$dumpPath=Join-Path $outputPath ($Database+'-'+$stamp+'.dump')
& $dumpCommand --host $DatabaseHost --port $Port --username $Username --dbname $Database --format=custom --no-password --file $dumpPath
if ($LASTEXITCODE -ne 0) { throw 'pg_dump завершился с ошибкой. Незавершённый файл не является резервной копией.' }
$manifest=[ordered]@{
    formatVersion=1
    database=$Database
    createdAtUtc=[DateTime]::UtcNow.ToString('o')
    fileName=[IO.Path]::GetFileName($dumpPath)
    sha256=(Get-FileHash -LiteralPath $dumpPath -Algorithm SHA256).Hash.ToLowerInvariant()
    bytes=(Get-Item -LiteralPath $dumpPath).Length
}
$manifest | ConvertTo-Json | Set-Content -LiteralPath ($dumpPath+'.json') -Encoding utf8
Write-Output ('Копия создана: '+$dumpPath)
Write-Output 'Перед использованием проверьте восстановление. Для пароля используйте PGPASSWORD или защищённый pgpass, не аргумент командной строки.'
