param(
    [Parameter(Mandatory)][string] $SourceDatabase,
    [Parameter(Mandatory)][string] $RestoredDatabase,
    [string] $PgBin = '',
    [int] $Port = 5432,
    [string] $User = 'food_test'
)
$ErrorActionPreference = 'Stop'
if ($SourceDatabase -notlike '*_test' -or $RestoredDatabase -notlike '*_test' -or $SourceDatabase -eq $RestoredDatabase) {
    throw 'Use distinct local acceptance databases ending in _test.'
}

$pgDump = if ($PgBin) { Join-Path $PgBin 'pg_dump.exe' } else { 'pg_dump' }
$psql = if ($PgBin) { Join-Path $PgBin 'psql.exe' } else { 'psql' }
$connection = @('-h', '127.0.0.1', '-p', $Port, '-U', $User, '-w')

function Get-NormalizedSchema([string] $database) {
    $lines = & $pgDump @connection -d $database --schema-only --no-owner --no-privileges
    if ($LASTEXITCODE) { throw "Cannot read the schema for $database." }

    $schema = ($lines | Where-Object { $_ -notmatch '^\s*\\(un)?restrict ' }) -join "`n"
    # PostgreSQL can distribute an array's text cast to its constant elements on replay.
    $varcharConstants = "(?:'[^']*'::character varying)(?:, '[^']*'::character varying)*"
    return [regex]::Replace($schema, "\(ARRAY\[($varcharConstants)\]\)::text\[\]", {
        param($match)
        'ARRAY[' + [regex]::Replace($match.Groups[1].Value, "'[^']*'::character varying", '($0)::text') + ']'
    })
}

if ((Get-NormalizedSchema $SourceDatabase) -cne (Get-NormalizedSchema $RestoredDatabase)) {
    throw 'The schemas differ after restoration.'
}

$tables = @(
    'dishes', 'dish_versions', 'ingredients', 'ingredient_prices',
    'meal_plans', 'meal_plan_items', 'plan_item_ingredients', 'databasechangelog'
)
foreach ($table in $tables) {
    $query = @"
SELECT count(*), md5(coalesce(string_agg(row_data, chr(10) ORDER BY row_data COLLATE "C"), ''))
FROM (SELECT to_jsonb(t)::text AS row_data FROM $table t) AS rows
"@
    $original = & $psql @connection -d $SourceDatabase -X -v ON_ERROR_STOP=1 -At -c $query
    if ($LASTEXITCODE) { throw "Cannot read $table in the source database." }
    $restored = & $psql @connection -d $RestoredDatabase -X -v ON_ERROR_STOP=1 -At -c $query
    if ($LASTEXITCODE) { throw "Cannot read $table in the restored database." }
    if ($original -cne $restored) { throw "Rows differ after restoring $table." }
    $count = [long]($restored.Split('|')[0])
    if ($table -in @('meal_plans', 'meal_plan_items', 'plan_item_ingredients') -and $count -eq 0) {
        throw "The source database has no historical records in $table."
    }
    "Verified $table rows: $count"
}
