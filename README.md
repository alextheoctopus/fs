Команды запуска

``` powershell
$env:VALKEY_NODE_COUNT = "4"                          
docker compose up -d --build --scale valkey=4  
#Посмотреть как ключи распределились
docker compose exec --index 4 valkey valkey-cli DBSIZE
#Очистить базы
 1..4 | ForEach-Object {
docker compose exec -T --index $_ valkey valkey-cli FLUSHALL
}
#Посмотреть сколько осталось на каждой ноде
1..4 | ForEach-Object {
    docker compose exec -T --index $_ valkey valkey-cli DBSIZE
}
#запрос действия
.\gradlew.bat clientService --console=plain
#проверка распределения ключей
PS C:\Users\Feb2022\Desktop\ITMO Master\Custom_fs\fs> 1..4 | ForEach-Object {                    
>>     docker compose exec -T --index $_ valkey valkey-cli DBSIZE                                                                                                                                       
>> }                                                                                                                                                                                                    
235
245
260
260

```