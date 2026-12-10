Команды запуска

``` powershell
$env:VALKEY_NODE_COUNT = "4" 
``` 

``` powershell
docker compose up -d --build --scale valkey=4  
```

#пересобрать сервер

``` powershell
docker compose up -d --build --no-deps feature-store
```

#Посмотреть как ключи распределились

``` powershell
docker compose exec --index 4 valkey valkey-cli DBSIZE
```

#Очистить базы

``` powershell
 1..4 | ForEach-Object {
docker compose exec -T --index $_ valkey valkey-cli FLUSHALL
}
```

#Посмотреть сколько осталось на каждой ноде

``` powershell
1..4 | ForEach-Object {
    docker compose exec -T --index $_ valkey valkey-cli DBSIZE
}
```

#запрос действия

``` powershell
.\gradlew.bat clientService --console=plain
```

#проверка распределения ключей

``` powershell 1..4 | ForEach-Object {                    
  docker compose exec -T --index $_ valkey valkey-cli DBSIZE                                                                                                                                       
}   
```                                                                                                                                                                                                 

# проверить распределение ключей по нодам

``` powershell                    
1..4 | ForEach-Object {
Write-Host "Valkey-$_"
docker compose exec -T --index $_ valkey valkey-cli DBSIZE
}
```

# Логи сервера

``` powershell
docker compose logs --tail=50 feature-store
```

# Проверка ключа на нодах

```powershell
1..4 | ForEach-Object {
Write-Host "Valkey-$_"
docker compose exec -T --index $_ valkey valkey-cli EXISTS patient148
}
```

# Проверка ключей на нодах

```powershell
1..4 | ForEach-Object {
    Write-Host "`n========== Valkey-$_ =========="
    docker compose exec -T --index $_ valkey valkey-cli --scan
}
```

# Проверка какие ключи не записались
```powershell
$found = [System.Collections.Generic.HashSet[string]]::new()

# Собираем ключи со всех четырех нод
1..4 | ForEach-Object {
    $nodeIndex = $_

    $nodeKeys = docker compose exec -T --index $nodeIndex valkey valkey-cli --scan --pattern "patient*"

    foreach ($key in $nodeKeys) {
        [void]$found.Add($key.Trim())
    }
}

# Находим ключи, которые отсутствуют на всех нодах
$missing = @(
    1..1000 | ForEach-Object {
        "patient$_"
    } | Where-Object {
        -not $found.Contains($_)
    }
)

Write-Host "Missing keys count: $($missing.Count)"
Write-Host "Missing keys: $($missing -join ', ')"
```


