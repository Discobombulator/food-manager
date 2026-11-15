function Initialize-FoodManagerJava {
    $candidates=@($env:JAVA_HOME,(Join-Path $env:ProgramFiles 'Java/jdk-21'))
    $javaDirectory=Join-Path $env:ProgramFiles 'Java'
    if (Test-Path -LiteralPath $javaDirectory) {
        $candidates+=@(Get-ChildItem -LiteralPath $javaDirectory -Directory -Filter 'jdk-21*' | Select-Object -ExpandProperty FullName)
    }
    foreach ($candidate in $candidates) {
        if ([string]::IsNullOrWhiteSpace($candidate)) { continue }
        $executable=Join-Path $candidate 'bin/java.exe'
        $release=Join-Path $candidate 'release'
        if ((Test-Path -LiteralPath $executable) -and (Test-Path -LiteralPath $release) -and
            (Get-Content -LiteralPath $release -Raw) -match 'JAVA_VERSION="21(?:\.|\+|")') {
            $env:JAVA_HOME=$candidate
            $env:Path=(Join-Path $candidate 'bin')+';'+$env:Path
            return $executable
        }
    }
    throw 'Установите JDK 21 или укажите его каталог в JAVA_HOME.'
}
